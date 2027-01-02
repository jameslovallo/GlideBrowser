package com.example.adblock

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process-wide ad blocking state. Holds the compiled filter engines, persists settings, and
 * downloads/compiles the official filter lists on demand and on a WorkManager schedule.
 */
class AdBlocker private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val updateMutex = Mutex()
    private val engineMutex = Mutex()
    private val started = AtomicBoolean(false)

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<AdBlockUiState> = _state.asStateFlow()

    @Volatile private var adEngine: FilterEngine = FilterEngine.EMPTY
    @Volatile private var cookieEngine: FilterEngine = FilterEngine.EMPTY
    @Volatile private var paywallEngine: BypassPaywallsEngine = BypassPaywallsEngine.EMPTY
    @Volatile private var snapshot =
        AdBlockSnapshot(
            false,
            false,
            false,
            FilterEngine.EMPTY,
            FilterEngine.EMPTY,
            BypassPaywallsEngine.EMPTY,
        )
    @Volatile private var lastAttemptAt = 0L

    fun currentSnapshot(): AdBlockSnapshot = snapshot

    /** Loads saved rules locally and schedules/updates the periodic rule download. */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        updateSnapshot()
        ensureScheduled(recreate = false)
        scope.launch {
            cleanupRemovedLists()
            loadEnginesFromDisk()
            maybeUpdateOnLaunch()
        }
    }

    private fun cleanupRemovedLists() {
        val dir = listsDir()
        listOf("easyprivacy", "ublock-badware").forEach { id ->
            File(dir, "$id.txt").delete()
            File(dir, "$id.txt.tmp").delete()
            if (prefs.contains(KEY_FILTER_LIST_PREFIX + id)) {
                prefs.edit().remove(KEY_FILTER_LIST_PREFIX + id).apply()
            }
        }
    }

    fun setAdBlockEnabled(enabled: Boolean) {
        if (_state.value.adBlockEnabled == enabled) return
        prefs.edit().putBoolean(KEY_ADBLOCK_ENABLED, enabled).apply()
        _state.update { it.copy(adBlockEnabled = enabled) }
        updateSnapshot()
    }

    fun setCookieAutoAccept(enabled: Boolean) {
        if (_state.value.cookieAutoAccept == enabled) return
        prefs.edit().putBoolean(KEY_COOKIE_AUTO_ACCEPT, enabled).apply()
        _state.update { it.copy(cookieAutoAccept = enabled) }
        updateSnapshot()
    }

    fun setPaywallBypass(enabled: Boolean) {
        if (_state.value.paywallBypassEnabled == enabled) return
        prefs.edit().putBoolean(KEY_PAYWALL_BYPASS, enabled).apply()
        _state.update { it.copy(paywallBypassEnabled = enabled) }
        updateSnapshot()
    }

    fun setFilterListEnabled(id: String, enabled: Boolean) {
        if (DEFAULT_FILTER_SOURCES.none { it.id == id }) return
        val current = _state.value.enabledFilterListIds
        if ((id in current) == enabled) return
        val updated = if (enabled) current + id else current - id
        prefs.edit().putBoolean(KEY_FILTER_LIST_PREFIX + id, enabled).apply()
        _state.update { it.copy(enabledFilterListIds = updated) }
        scope.launch { loadEnginesFromDisk() }
    }

    fun setAutoUpdateEnabled(enabled: Boolean) {
        if (_state.value.autoUpdateEnabled == enabled) return
        prefs.edit().putBoolean(KEY_AUTO_UPDATE, enabled).apply()
        _state.update { it.copy(autoUpdateEnabled = enabled) }
        ensureScheduled(recreate = false)
        if (enabled) {
            scope.launch { maybeUpdateOnLaunch() }
        }
    }

    fun setUpdateIntervalHours(hours: Int) {
        if (hours !in UPDATE_INTERVAL_OPTIONS) return
        if (_state.value.updateIntervalHours == hours) return
        prefs.edit().putInt(KEY_UPDATE_INTERVAL_HOURS, hours).apply()
        _state.update { it.copy(updateIntervalHours = hours) }
        ensureScheduled(recreate = true)
    }

    fun updateNow() {
        scope.launch { performUpdate(manual = true) }
    }

    /** Called by the scheduled background worker. */
    suspend fun runScheduledUpdate(): Boolean = performUpdate(manual = false)

    private fun ensureScheduled(recreate: Boolean) {
        val current = _state.value
        val workManager = WorkManager.getInstance(appContext)
        if (!current.autoUpdateEnabled) {
            workManager.cancelUniqueWork(WORK_NAME)
            return
        }
        val request =
            PeriodicWorkRequestBuilder<AdBlockUpdateWorker>(
                    current.updateIntervalHours.toLong(),
                    TimeUnit.HOURS,
                )
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .build()
        val policy =
            if (recreate) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE
            else ExistingPeriodicWorkPolicy.UPDATE
        workManager.enqueueUniquePeriodicWork(WORK_NAME, policy, request)
    }

    private suspend fun maybeUpdateOnLaunch() {
        val current = _state.value
        if (!current.autoUpdateEnabled) return
        val hasLists = hasRuleFiles()
        val intervalMillis = current.updateIntervalHours * 3_600_000L
        val stale =
            current.lastUpdatedMillis == 0L ||
                System.currentTimeMillis() - current.lastUpdatedMillis >= intervalMillis
        if (!hasLists || stale) {
            performUpdate(manual = false)
        }
    }

    private fun hasRuleFiles(): Boolean {
        val hasFilterLists =
            listsDir().listFiles()?.any { it.isFile && it.name.endsWith(".txt") } == true
        val paywallDir = BypassPaywallsUpdater.rulesDir(appContext)
        val hasPaywallRules =
            listOf(
                    BypassPaywallsUpdater.SITES_FILE,
                    BypassPaywallsUpdater.UPDATES_FILE,
                    BypassPaywallsUpdater.FILTER_FILE,
                )
                .all { File(paywallDir, it).isFile }
        return hasFilterLists && hasPaywallRules
    }

    private suspend fun performUpdate(manual: Boolean): Boolean {
        return updateMutex.withLock {
            val now = System.currentTimeMillis()
            if (!manual) {
                val current = _state.value
                val hasLists = hasRuleFiles()
                val intervalMillis = current.updateIntervalHours * 3_600_000L
                val fresh =
                    hasLists &&
                        current.lastUpdatedMillis > 0L &&
                        now - current.lastUpdatedMillis < intervalMillis
                if (fresh) return@withLock true
                if (now - lastAttemptAt < 60_000L) return@withLock hasLists
            }
            lastAttemptAt = now
            _state.update { it.copy(isUpdating = true, lastUpdateHadErrors = false) }
            var updatedAny = false
            try {
                val outcome = FilterUpdater(appContext).updateAll()
                val paywallOutcome = BypassPaywallsUpdater(appContext).updateAll()
                updatedAny = outcome.updated + paywallOutcome.updated > 0
                if (updatedAny) {
                    loadEnginesFromDisk()
                }
                val hadErrors =
                    outcome.failed.isNotEmpty() || paywallOutcome.failed.isNotEmpty()
                val newLastUpdated =
                    if (updatedAny) System.currentTimeMillis()
                    else _state.value.lastUpdatedMillis
                prefs
                    .edit()
                    .putLong(KEY_LAST_UPDATED, newLastUpdated)
                    .putBoolean(KEY_LAST_UPDATE_HAD_ERRORS, hadErrors)
                    .apply()
                _state.update {
                    it.copy(
                        lastUpdatedMillis = newLastUpdated,
                        lastUpdateHadErrors = hadErrors,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                prefs.edit().putBoolean(KEY_LAST_UPDATE_HAD_ERRORS, true).apply()
                _state.update { it.copy(lastUpdateHadErrors = true) }
            } finally {
                _state.update { it.copy(isUpdating = false) }
            }
            updatedAny
        }
    }

    private suspend fun loadEnginesFromDisk() {
        engineMutex.withLock {
            val enabledIds = _state.value.enabledFilterListIds
            val (ad, cookie, paywall) =
                withContext(Dispatchers.Default) {
                    val adEngineCompiled =
                        FilterEngine.compile(readGroup(FilterGroup.AD, enabledIds))
                    val cookieEngineCompiled =
                        FilterEngine.compile(readGroup(FilterGroup.COOKIE, enabledIds))
                    val paywallDir = BypassPaywallsUpdater.rulesDir(appContext)
                    val paywallCompiled =
                        BypassPaywallsCompiler.compile(
                            sitesJs =
                                readOptionalText(
                                    File(paywallDir, BypassPaywallsUpdater.SITES_FILE)
                                ),
                            sitesUpdatedJson =
                                readOptionalText(
                                    File(paywallDir, BypassPaywallsUpdater.UPDATES_FILE)
                                ),
                            filterText =
                                readOptionalText(
                                    File(paywallDir, BypassPaywallsUpdater.FILTER_FILE)
                                ),
                        )
                    Triple(adEngineCompiled, cookieEngineCompiled, paywallCompiled)
                }
            adEngine = ad
            cookieEngine = cookie
            paywallEngine = paywall
            updateSnapshot()
            _state.update {
                it.copy(
                    networkRuleCount = ad.networkRuleCount + cookie.networkRuleCount,
                    cosmeticRuleCount = ad.cosmeticRuleCount + cookie.cosmeticRuleCount,
                    paywallRuleCount = paywall.ruleCount,
                    isRulesReady = true,
                )
            }
        }
    }

    private fun readOptionalText(file: File): String? {
        if (!file.isFile) return null
        return try {
            file.readText(Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private fun readGroup(group: FilterGroup, enabledIds: Set<String>): List<String> {
        val dir = listsDir()
        val texts = ArrayList<String>()
        for (source in DEFAULT_FILTER_SOURCES) {
            if (source.group != group || source.id !in enabledIds) continue
            val file = File(dir, "${source.id}.txt")
            if (!file.isFile) continue
            try {
                texts.add(file.readText(Charsets.UTF_8))
            } catch (_: Exception) {
                // Skip unreadable list files; the other lists still load.
            }
        }
        return texts
    }

    private fun listsDir(): File =
        FilterUpdater.listsDir(appContext).apply { if (!exists()) mkdirs() }

    private fun updateSnapshot() {
        val current = _state.value
        snapshot =
            AdBlockSnapshot(
                adBlockEnabled = current.adBlockEnabled,
                cookieAutoAcceptEnabled = current.cookieAutoAccept,
                paywallBypassEnabled = current.paywallBypassEnabled,
                adEngine = adEngine,
                cookieEngine = cookieEngine,
                paywallEngine = paywallEngine,
            )
    }

    private fun loadInitialState(): AdBlockUiState {
        val storedInterval = prefs.getInt(KEY_UPDATE_INTERVAL_HOURS, 24)
        return AdBlockUiState(
            adBlockEnabled = prefs.getBoolean(KEY_ADBLOCK_ENABLED, true),
            cookieAutoAccept = prefs.getBoolean(KEY_COOKIE_AUTO_ACCEPT, true),
            paywallBypassEnabled = prefs.getBoolean(KEY_PAYWALL_BYPASS, false),
            autoUpdateEnabled = prefs.getBoolean(KEY_AUTO_UPDATE, true),
            updateIntervalHours =
                if (storedInterval in UPDATE_INTERVAL_OPTIONS) storedInterval else 24,
            lastUpdatedMillis = prefs.getLong(KEY_LAST_UPDATED, 0L),
            lastUpdateHadErrors = prefs.getBoolean(KEY_LAST_UPDATE_HAD_ERRORS, false),
            enabledFilterListIds =
                DEFAULT_FILTER_SOURCES
                    .filter { prefs.getBoolean(KEY_FILTER_LIST_PREFIX + it.id, true) }
                    .map { it.id }
                    .toSet(),
        )
    }

    companion object {
        private const val PREFS_NAME = "glide_adblock"
        private const val KEY_ADBLOCK_ENABLED = "adblock_enabled"
        private const val KEY_COOKIE_AUTO_ACCEPT = "cookie_auto_accept"
        private const val KEY_PAYWALL_BYPASS = "paywall_bypass_enabled"
        private const val KEY_AUTO_UPDATE = "auto_update"
        private const val KEY_UPDATE_INTERVAL_HOURS = "update_interval_hours"
        private const val KEY_LAST_UPDATED = "last_updated_millis"
        private const val KEY_LAST_UPDATE_HAD_ERRORS = "last_update_had_errors"
        private const val KEY_FILTER_LIST_PREFIX = "filter_list_enabled_"
        private const val WORK_NAME = "glide_adblock_rule_update"

        @Volatile private var instance: AdBlocker? = null

        fun getInstance(context: Context): AdBlocker {
            instance?.let { return it }
            return synchronized(this) {
                instance
                    ?: AdBlocker(context.applicationContext).also { instance = it }
            }
        }
    }
}
