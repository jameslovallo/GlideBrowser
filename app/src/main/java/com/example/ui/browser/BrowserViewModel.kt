package com.example.ui.browser

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.adblock.AdBlocker
import com.example.data.FavoritesRepository
import com.example.data.OpenTabEntity
import com.example.data.OpenTabsRepository
import com.example.data.SitePermission
import com.example.data.SiteSettingsStore
import com.example.web.HlsPlaylistSelector
import com.example.web.SiteIconResolver
import com.example.web.UrlUtils
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

sealed interface WebCommand {
    data class LoadUrl(val tabId: String, val url: String) : WebCommand
    data class GoBack(val tabId: String) : WebCommand
    data class GoForward(val tabId: String) : WebCommand
    data class Reload(val tabId: String) : WebCommand
    data class ExtractArticle(val tabId: String) : WebCommand
    data class DestroyTab(val tabId: String) : WebCommand
    data class ClearSiteData(val tabId: String, val origin: String) : WebCommand
}

class BrowserViewModel(
    private val favoritesRepository: FavoritesRepository,
    private val openTabsRepository: OpenTabsRepository,
    private val siteSettingsStore: SiteSettingsStore,
    private val adBlocker: AdBlocker,
    private val iconResolver: SiteIconResolver = SiteIconResolver(),
) : ViewModel() {

    private val _uiState =
        MutableStateFlow(BrowserUiState(sitePermissions = siteSettingsStore.load()))
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    private val _commands = MutableStateFlow<List<WebCommand>>(emptyList())
    val commands: StateFlow<List<WebCommand>> = _commands.asStateFlow()

    private var accumulatedScrollDelta = 0
    private val hideThresholdPx = 56
    private val showThresholdPx = -32
    private var persistJob: Job? = null
    private var pendingIncomingUrl: String? = null

    init {
        viewModelScope.launch {
            val saved = openTabsRepository.loadSavedTabs()
            val restoredTabs =
                saved.map { entity ->
                    BrowserTab(
                        id = entity.id,
                        url = entity.url,
                        title = entity.title.ifBlank { UrlUtils.extractDomain(entity.url) },
                        iconUrl = entity.iconUrl,
                        navColorArgb = entity.navColorArgb,
                    )
                }
            val restoredActiveId =
                saved.firstOrNull { it.isActive }?.id ?: restoredTabs.firstOrNull()?.id

            val incoming = pendingIncomingUrl
            pendingIncomingUrl = null

            if (restoredTabs.isNotEmpty()) {
                _uiState.update { state ->
                    state.copy(
                        tabs = restoredTabs,
                        activeTabId = restoredActiveId,
                        isInitialized = true,
                        activeSheet = ActiveSheet.None,
                        isBottomChromeVisible = true,
                    )
                }
                // Load cached/remote icons for restored tabs in the background.
                restoredTabs.forEach { tab ->
                    val iconUrl = tab.iconUrl
                    if (iconUrl != null) {
                        viewModelScope.launch {
                            val bmp = iconResolver.loadBitmapFromUrl(iconUrl)
                            if (bmp != null) {
                                updateTab(tab.id, persist = false) { it.copy(iconBitmap = bmp) }
                            }
                        }
                    }
                }
                if (incoming != null) {
                    submitAddress(incoming)
                }
            } else if (incoming != null) {
                _uiState.update { it.copy(isInitialized = true) }
                submitAddress(incoming)
            } else {
                // No saved tabs: open straight into the new tab modal with keyboard.
                _uiState.update { state ->
                    state.copy(
                        tabs = emptyList(),
                        activeTabId = null,
                        isInitialized = true,
                        activeSheet = ActiveSheet.NewTabUrl(),
                        isBottomChromeVisible = true,
                    )
                }
            }
        }

        viewModelScope.launch {
            adBlocker.state.collect { adState ->
                _uiState.update { it.copy(adBlock = adState) }
            }
        }

        viewModelScope.launch {
            favoritesRepository.favorites.collect { list ->
                _uiState.update { it.copy(favorites = list) }
                list.forEach { fav ->
                    val iconUrl = fav.iconUrl
                    if (iconUrl != null && !_uiState.value.favoriteIcons.containsKey(fav.url)) {
                        val cached = iconResolver.getCachedBitmap(iconUrl)
                        if (cached != null) {
                            _uiState.update { state ->
                                state.copy(favoriteIcons = state.favoriteIcons + (fav.url to cached))
                            }
                        } else {
                            viewModelScope.launch {
                                val bmp = iconResolver.loadBitmapFromUrl(iconUrl)
                                if (bmp != null) {
                                    _uiState.update { state ->
                                        state.copy(favoriteIcons = state.favoriteIcons + (fav.url to bmp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun schedulePersistTabs(immediate: Boolean = false) {
        if (!_uiState.value.isInitialized) return
        persistJob?.cancel()
        persistJob =
            viewModelScope.launch {
                if (!immediate) delay(250L)
                val snapshot = _uiState.value
                val entities =
                    snapshot.tabs
                        .filter { UrlUtils.isSafeHttpUrl(it.url) }
                        .mapIndexed { index, tab ->
                            OpenTabEntity(
                                id = tab.id,
                                url = tab.url,
                                title = tab.title,
                                iconUrl = tab.iconUrl,
                                navColorArgb = tab.navColorArgb,
                                position = index,
                                isActive = tab.id == snapshot.activeTabId,
                            )
                        }
                openTabsRepository.saveTabs(entities)
            }
    }

    fun consumeCommand(command: WebCommand) {
        _commands.update { list ->
            list.drop(1).takeIf { list.firstOrNull() === command }
                ?: list.filterNot { it === command }
        }
    }

    private fun enqueueCommand(command: WebCommand) {
        _commands.update { it + command }
    }

    fun selectTab(tabId: String) {
        val current = _uiState.value
        val tappedTab = current.tabs.firstOrNull { it.id == tabId } ?: return
        if (tabId == current.activeTabId) {
            val isTabMenuOpen =
                (current.activeSheet as? ActiveSheet.TabActions)?.tabId == tabId
            val nextSheet =
                if (isTabMenuOpen) {
                    // Tapping the focused tab with its menu open transitions to the URL bar.
                    ActiveSheet.NewTabUrl(
                        replaceTabId = tabId,
                        initialText = tappedTab.url,
                    )
                } else {
                    // Tapping the focused tab opens its actions menu.
                    ActiveSheet.TabActions(tabId)
                }
            _uiState.update { state ->
                state.copy(
                    activeSheet = nextSheet,
                    isBottomChromeVisible = true,
                )
            }
            return
        }
        _uiState.update { state ->
            state.copy(
                activeTabId = tabId,
                activeSheet = ActiveSheet.None,
                isBottomChromeVisible = true,
                readingMode = ReadingModeState.Hidden,
            )
        }
        accumulatedScrollDelta = 0
        schedulePersistTabs()
    }

    fun openUrlForTab(tabId: String) {
        val tab = _uiState.value.tabs.firstOrNull { it.id == tabId } ?: return
        _uiState.update { state ->
            state.copy(
                activeTabId = tabId,
                activeSheet =
                    ActiveSheet.NewTabUrl(
                        replaceTabId = tabId,
                        initialText = tab.url,
                    ),
                isBottomChromeVisible = true,
            )
        }
        schedulePersistTabs()
    }

    fun openTabActions(tabId: String) {
        _uiState.update { state ->
            if (state.tabs.none { it.id == tabId }) return@update state
            state.copy(
                activeTabId = tabId,
                activeSheet = ActiveSheet.TabActions(tabId),
                isBottomChromeVisible = true,
            )
        }
        schedulePersistTabs()
    }

    fun openSiteSettings(tabId: String) {
        val tab = _uiState.value.tabs.firstOrNull { it.id == tabId } ?: return
        if (tab.isNewTab || UrlUtils.extractOrigin(tab.url) == null) return
        _uiState.update { state ->
            state.copy(
                activeTabId = tabId,
                activeSheet = ActiveSheet.SiteSettings(tabId),
                isBottomChromeVisible = true,
            )
        }
    }

    fun setSitePermission(origin: String?, permission: SitePermission, allowed: Boolean) {
        val normalized = UrlUtils.extractOrigin(origin) ?: return
        val current = _uiState.value.permissionsForOrigin(normalized)
        val updated = current.withPermission(permission, allowed)
        _uiState.update { state ->
            state.copy(sitePermissions = state.sitePermissions + (normalized to updated))
        }
        siteSettingsStore.save(normalized, updated)
    }

    fun clearSiteData(tabId: String) {
        val tab = _uiState.value.tabs.firstOrNull { it.id == tabId } ?: return
        val origin = UrlUtils.extractOrigin(tab.url) ?: return
        enqueueCommand(WebCommand.ClearSiteData(tabId, origin))
        _uiState.update { it.copy(statusMessage = "SITE_DATA_CLEARED") }
    }

    fun toggleUrlSheet() {
        _uiState.update { state ->
            val next =
                if (state.activeSheet is ActiveSheet.NewTabUrl) ActiveSheet.None
                else ActiveSheet.NewTabUrl()
            state.copy(
                activeSheet = next,
                isBottomChromeVisible = true,
            )
        }
    }

    fun dismissSheet() {
        _uiState.update { it.copy(activeSheet = ActiveSheet.None) }
    }

    fun openSettings() {
        _uiState.update {
            it.copy(activeSheet = ActiveSheet.Settings, isBottomChromeVisible = true)
        }
    }

    fun setAdBlockEnabled(enabled: Boolean) {
        adBlocker.setAdBlockEnabled(enabled)
    }

    fun setCookieAutoAccept(enabled: Boolean) {
        adBlocker.setCookieAutoAccept(enabled)
    }

    fun setAdAutoUpdate(enabled: Boolean) {
        adBlocker.setAutoUpdateEnabled(enabled)
    }

    fun setAdUpdateIntervalHours(hours: Int) {
        adBlocker.setUpdateIntervalHours(hours)
    }

    fun updateAdFiltersNow() {
        adBlocker.updateNow()
    }

    fun handleIncomingUrl(rawUrl: String) {
        if (!_uiState.value.isInitialized) {
            pendingIncomingUrl = rawUrl
        } else {
            submitAddress(rawUrl, forceNewTab = true)
        }
    }

    /**
     * Opens a normalized URL or search query in a new tab, or replaces the current tab URL
     * when the modal was opened by tapping the already focused tab.
     */
    fun submitAddress(rawInput: String, forceNewTab: Boolean = false): Boolean {
        val normalized = UrlUtils.normalizeInputToUrl(rawInput)
        if (normalized == null) {
            if (rawInput.trim().isNotEmpty()) {
                _uiState.update { it.copy(statusMessage = "BLOCKED_SCHEME") }
            }
            return false
        }
        val replaceId =
            if (forceNewTab) null
            else (_uiState.value.activeSheet as? ActiveSheet.NewTabUrl)?.replaceTabId
        val targetTab = replaceId?.let { id -> _uiState.value.tabs.firstOrNull { it.id == id } }

        if (targetTab != null) {
            val changedOrigin = UrlUtils.extractOrigin(targetTab.url) != UrlUtils.extractOrigin(normalized)
            updateTab(targetTab.id, persist = false) {
                it.copy(
                    url = normalized,
                    title = UrlUtils.extractDomain(normalized),
                    isLoading = true,
                    progress = 10,
                    errorMessage = null,
                    iconBitmap = if (changedOrigin) null else it.iconBitmap,
                    iconUrl = if (changedOrigin) null else it.iconUrl,
                    isManifestIcon = if (changedOrigin) false else it.isManifestIcon,
                    navColorArgb = if (changedOrigin) null else it.navColorArgb,
                    hasExtractedManifestOrFavicon = if (changedOrigin) false else it.hasExtractedManifestOrFavicon,
                    isFixedHeight = if (changedOrigin) false else it.isFixedHeight,
                )
            }
            _uiState.update {
                it.copy(
                    activeSheet = ActiveSheet.None,
                    isBottomChromeVisible = true,
                    readingMode = ReadingModeState.Hidden,
                )
            }
            enqueueCommand(WebCommand.LoadUrl(targetTab.id, normalized))
        } else {
            val newId = "tab_${UUID.randomUUID()}"
            val newTab =
                BrowserTab(
                    id = newId,
                    url = normalized,
                    title = UrlUtils.extractDomain(normalized),
                    isLoading = true,
                    progress = 10,
                )
            _uiState.update { state ->
                state.copy(
                    tabs = state.tabs + newTab,
                    activeTabId = newId,
                    activeSheet = ActiveSheet.None,
                    isBottomChromeVisible = true,
                    readingMode = ReadingModeState.Hidden,
                )
            }
            enqueueCommand(WebCommand.LoadUrl(newId, normalized))
        }
        accumulatedScrollDelta = 0
        schedulePersistTabs(immediate = true)
        return true
    }

    fun openFavorite(url: String, title: String) {
        if (!UrlUtils.isSafeHttpUrl(url)) return
        val iconBmp = _uiState.value.favoriteIcons[url]
        val replaceId = (_uiState.value.activeSheet as? ActiveSheet.NewTabUrl)?.replaceTabId
        val targetTab = replaceId?.let { id -> _uiState.value.tabs.firstOrNull { it.id == id } }

        if (targetTab != null) {
            updateTab(targetTab.id, persist = false) {
                it.copy(
                    url = url,
                    title = title,
                    isLoading = true,
                    progress = 10,
                    iconBitmap = iconBmp,
                    errorMessage = null,
                    hasExtractedManifestOrFavicon = false,
                )
            }
            _uiState.update {
                it.copy(
                    activeSheet = ActiveSheet.None,
                    isBottomChromeVisible = true,
                    readingMode = ReadingModeState.Hidden,
                )
            }
            enqueueCommand(WebCommand.LoadUrl(targetTab.id, url))
        } else {
            val newId = "tab_${UUID.randomUUID()}"
            val newTab =
                BrowserTab(
                    id = newId,
                    url = url,
                    title = title,
                    isLoading = true,
                    progress = 10,
                    iconBitmap = iconBmp,
                )
            _uiState.update { state ->
                state.copy(
                    tabs = state.tabs + newTab,
                    activeTabId = newId,
                    activeSheet = ActiveSheet.None,
                    isBottomChromeVisible = true,
                    readingMode = ReadingModeState.Hidden,
                )
            }
            enqueueCommand(WebCommand.LoadUrl(newId, url))
        }
        accumulatedScrollDelta = 0
        schedulePersistTabs(immediate = true)
    }

    fun closeTab(tabId: String) {
        val currentTabs = _uiState.value.tabs
        val idx = currentTabs.indexOfFirst { it.id == tabId }
        if (idx == -1) return
        val remaining = currentTabs.filterNot { it.id == tabId }
        enqueueCommand(WebCommand.DestroyTab(tabId))

        if (remaining.isEmpty()) {
            _uiState.update {
                it.copy(
                    tabs = emptyList(),
                    activeTabId = null,
                    activeSheet = ActiveSheet.NewTabUrl(),
                    isBottomChromeVisible = true,
                    readingMode = ReadingModeState.Hidden,
                )
            }
        } else {
            val nextActive =
                if (_uiState.value.activeTabId == tabId) {
                    remaining[idx.coerceAtMost(remaining.lastIndex)].id
                } else {
                    _uiState.value.activeTabId
                }
            _uiState.update {
                it.copy(
                    tabs = remaining,
                    activeTabId = nextActive,
                    activeSheet = ActiveSheet.None,
                    isBottomChromeVisible = true,
                    readingMode = ReadingModeState.Hidden,
                )
            }
        }
        schedulePersistTabs(immediate = true)
    }

    fun goBack(tabId: String) {
        _uiState.update { it.copy(activeSheet = ActiveSheet.None) }
        enqueueCommand(WebCommand.GoBack(tabId))
    }

    fun goForward(tabId: String) {
        _uiState.update { it.copy(activeSheet = ActiveSheet.None) }
        enqueueCommand(WebCommand.GoForward(tabId))
    }

    fun reload(tabId: String) {
        val tab = _uiState.value.tabs.firstOrNull { it.id == tabId } ?: return
        if (tab.isNewTab) return
        updateTab(tabId, persist = false) { it.copy(isLoading = true, errorMessage = null) }
        enqueueCommand(WebCommand.Reload(tabId))
    }

    fun triggerPullToRefresh() {
        val active = _uiState.value.activeTab ?: return
        if (active.isNewTab) return
        _uiState.update { it.copy(isRefreshing = true, pullProgress = 0f, isBottomChromeVisible = true) }
        updateTab(active.id, persist = false) { it.copy(isLoading = true, errorMessage = null) }
        enqueueCommand(WebCommand.Reload(active.id))
    }

    fun onPullProgress(progress: Float) {
        _uiState.update { it.copy(pullProgress = progress.coerceIn(0f, 1.5f)) }
    }

    fun toggleFavorite(tabId: String) {
        val tab = _uiState.value.tabs.firstOrNull { it.id == tabId } ?: return
        _uiState.update { it.copy(activeSheet = ActiveSheet.None) }
        if (tab.isNewTab) return
        viewModelScope.launch {
            val added = favoritesRepository.toggleFavorite(tab.url, tab.title, tab.iconUrl)
            if (added && tab.iconBitmap != null) {
                _uiState.update { state ->
                    state.copy(favoriteIcons = state.favoriteIcons + (tab.url to tab.iconBitmap))
                }
            }
        }
    }

    fun renameFavorite(url: String, newTitle: String) {
        viewModelScope.launch {
            favoritesRepository.renameFavorite(url, newTitle)
        }
    }

    fun removeFavorite(url: String) {
        viewModelScope.launch {
            favoritesRepository.removeFavorite(url)
        }
    }

    fun requestReadingMode(tabId: String) {
        val tab = _uiState.value.tabs.firstOrNull { it.id == tabId } ?: return
        if (tab.isNewTab) return
        _uiState.update {
            it.copy(
                activeSheet = ActiveSheet.None,
                readingMode = ReadingModeState.Loading,
                isBottomChromeVisible = true,
            )
        }
        enqueueCommand(WebCommand.ExtractArticle(tabId))
    }

    fun onArticleExtracted(sourceUrl: String, rawJson: String?) {
        val article = parseReadingArticle(sourceUrl, rawJson)
        _uiState.update {
            it.copy(
                readingMode =
                    if (article != null && article.blocks.isNotEmpty()) {
                        ReadingModeState.Ready(article)
                    } else {
                        ReadingModeState.Unavailable(sourceUrl)
                    },
                isBottomChromeVisible = true,
            )
        }
    }

    fun exitReadingMode() {
        _uiState.update { it.copy(readingMode = ReadingModeState.Hidden, isBottomChromeVisible = true) }
    }

    fun adjustReadingFontScale(delta: Float) {
        _uiState.update { state ->
            state.copy(readingFontScale = (state.readingFontScale + delta).coerceIn(0.85f, 1.45f))
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun onPageStarted(tabId: String, url: String, canGoBack: Boolean, canGoForward: Boolean) {
        val previous = _uiState.value.tabs.firstOrNull { it.id == tabId }
        val changedOrigin =
            UrlUtils.extractOrigin(previous?.url) != UrlUtils.extractOrigin(url)
        updateTab(tabId, persist = true) {
            it.copy(
                url = url,
                title = it.title.ifBlank { UrlUtils.extractDomain(url) },
                isLoading = true,
                progress = 10,
                canGoBack = canGoBack,
                canGoForward = canGoForward,
                errorMessage = null,
                iconBitmap = if (changedOrigin) null else it.iconBitmap,
                iconUrl = if (changedOrigin) null else it.iconUrl,
                isManifestIcon = if (changedOrigin) false else it.isManifestIcon,
                navColorArgb = if (changedOrigin) null else it.navColorArgb,
                hasExtractedManifestOrFavicon = if (changedOrigin) false else it.hasExtractedManifestOrFavicon,
                isFixedHeight = if (changedOrigin) false else it.isFixedHeight,
            )
        }
        if (tabId == _uiState.value.activeTabId) {
            _uiState.update { it.copy(isBottomChromeVisible = true) }
            accumulatedScrollDelta = 0
        }
    }

    fun onPageFinished(tabId: String, url: String, title: String?, canGoBack: Boolean, canGoForward: Boolean) {
        updateTab(tabId, persist = true) {
            it.copy(
                url = url,
                title = title?.trim()?.takeIf { t -> t.isNotEmpty() } ?: UrlUtils.extractDomain(url),
                isLoading = false,
                progress = 100,
                canGoBack = canGoBack,
                canGoForward = canGoForward,
            )
        }
        if (tabId == _uiState.value.activeTabId) {
            _uiState.update { it.copy(isRefreshing = false, pullProgress = 0f) }
        }
    }

    fun onProgressChanged(tabId: String, progress: Int) {
        updateTab(tabId, persist = false) { it.copy(progress = progress, isLoading = progress in 1..99) }
    }

    fun onTitleChanged(tabId: String, title: String?) {
        val clean = title?.trim().orEmpty()
        if (clean.isEmpty()) return
        updateTab(tabId, persist = true) { it.copy(title = clean) }
    }

    fun onHistoryChanged(tabId: String, canGoBack: Boolean, canGoForward: Boolean) {
        updateTab(tabId, persist = false) { it.copy(canGoBack = canGoBack, canGoForward = canGoForward) }
    }

    fun onPageError(tabId: String, description: String?) {
        updateTab(tabId, persist = false) {
            it.copy(
                isLoading = false,
                progress = 0,
                errorMessage = description?.takeIf { d -> d.isNotBlank() } ?: "Page unavailable",
            )
        }
        if (tabId == _uiState.value.activeTabId) {
            _uiState.update { it.copy(isRefreshing = false, pullProgress = 0f, isBottomChromeVisible = true) }
        }
    }

    fun onChromeFaviconReceived(tabId: String, bitmap: Bitmap?) {
        if (bitmap == null) return
        val tab = _uiState.value.tabs.firstOrNull { it.id == tabId } ?: return
        if (!tab.isManifestIcon && tab.iconBitmap == null) {
            updateTab(tabId, persist = false) { it.copy(iconBitmap = bitmap) }
        }
    }

    fun onMetadataExtracted(tabId: String, pageUrl: String, rawJson: String?) {
        val cleaned = decodeJsJsonString(rawJson) ?: return
        try {
            val json = JSONObject(cleaned)
            val title = json.optString("title").trim()
            val navColor = UrlUtils.parseCssColorToArgb(json.optString("navColor"))
            val isFixedHeight = json.optBoolean("isFixedHeight", false)
            val manifestUrl = json.optString("manifestUrl").trim().takeIf { it.isNotEmpty() }
            val faviconsJson = json.optJSONArray("favicons")
            val favicons =
                buildList {
                    if (faviconsJson != null) {
                        for (i in 0 until faviconsJson.length()) {
                            val candidate = faviconsJson.optString(i).trim()
                            if (candidate.isNotEmpty()) add(candidate)
                        }
                    }
                }

            updateTab(tabId, persist = true) { tab ->
                tab.copy(
                    title = title.ifEmpty { tab.title },
                    navColorArgb = navColor ?: tab.navColorArgb,
                    isFixedHeight = isFixedHeight,
                )
            }
            if (isFixedHeight && tabId == _uiState.value.activeTabId) {
                _uiState.update { it.copy(isBottomChromeVisible = true) }
            }

            viewModelScope.launch {
                val resolved = iconResolver.resolveIcon(pageUrl, manifestUrl, favicons)
                if (resolved.bitmap != null) {
                    updateTab(tabId, persist = true) { tab ->
                        if (UrlUtils.extractOrigin(tab.url) != UrlUtils.extractOrigin(pageUrl)) {
                            tab
                        } else {
                            tab.copy(
                                iconBitmap = resolved.bitmap,
                                iconUrl = resolved.sourceUrl,
                                isManifestIcon = resolved.isManifestIcon,
                                hasExtractedManifestOrFavicon = true,
                            )
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Ignore malformed page metadata safely.
        }
    }

    fun onNavColorExtracted(tabId: String, rawJsResult: String?) {
        val cleaned = decodeJsJsonString(rawJsResult) ?: return
        val argb = UrlUtils.parseCssColorToArgb(cleaned) ?: return
        var changed = false
        updateTab(tabId, persist = false) { tab ->
            if (tab.navColorArgb == argb) tab
            else {
                changed = true
                tab.copy(navColorArgb = argb)
            }
        }
        if (changed) schedulePersistTabs()
    }

    fun onFixedHeightDetected(tabId: String, rawJsResult: String?) {
        val cleaned = decodeJsJsonString(rawJsResult)?.trim() ?: return
        val isFixed = cleaned == "true"
        updateTab(tabId, persist = false) { tab ->
            if (tab.isFixedHeight == isFixed) tab
            else tab.copy(isFixedHeight = isFixed)
        }
        if (isFixed && tabId == _uiState.value.activeTabId) {
            _uiState.update { it.copy(isBottomChromeVisible = true) }
        }
    }

    fun onWebScrollChanged(tabId: String, scrollY: Int, deltaY: Int) {
        if (tabId != _uiState.value.activeTabId) return
        val active = _uiState.value.tabs.firstOrNull { it.id == tabId }
        updateTab(tabId, persist = false) { it.copy(scrollY = scrollY) }

        val state = _uiState.value
        if (
            state.activeSheet !is ActiveSheet.None ||
                state.readingMode !is ReadingModeState.Hidden ||
                active?.isFixedHeight == true
        ) {
            return
        }

        if (scrollY <= 16) {
            accumulatedScrollDelta = 0
            if (!state.isBottomChromeVisible) {
                _uiState.update { it.copy(isBottomChromeVisible = true) }
            }
            return
        }

        if ((deltaY > 0 && accumulatedScrollDelta < 0) || (deltaY < 0 && accumulatedScrollDelta > 0)) {
            accumulatedScrollDelta = 0
        }
        accumulatedScrollDelta += deltaY

        if (accumulatedScrollDelta > hideThresholdPx && state.isBottomChromeVisible) {
            _uiState.update { it.copy(isBottomChromeVisible = false) }
            accumulatedScrollDelta = 0
        } else if (accumulatedScrollDelta < showThresholdPx && !state.isBottomChromeVisible) {
            _uiState.update { it.copy(isBottomChromeVisible = true) }
            accumulatedScrollDelta = 0
        }
    }

    fun onPlayingVideoLongPressed(
        tabId: String,
        rawJsResult: String?,
        cookieHeader: String?,
        userAgent: String?,
        interceptedM3u8Urls: List<String> = emptyList(),
        targetWidthPx: Int = 1080,
        targetHeightPx: Int = 1920,
    ) {
        val cleaned = decodeJsJsonString(rawJsResult) ?: return
        if (cleaned == "null" || cleaned.isBlank()) return
        try {
            val json = JSONObject(cleaned)
            val src = json.optString("src").trim()
            val pageUrl = json.optString("pageUrl").trim()
            if (!UrlUtils.isSafeHttpUrl(pageUrl) && !UrlUtils.isSafeHttpUrl(src)) return

            val currentSeconds = json.optDouble("currentTime", 0.0)
            val startMs =
                if (currentSeconds.isFinite() && currentSeconds > 0.0) {
                    (currentSeconds * 1000.0).toLong()
                } else {
                    0L
                }
            val startSec = (startMs / 1000L).coerceAtLeast(0L)
            val width = json.optDouble("width", 16.0).toFloat()
            val height = json.optDouble("height", 9.0).toFloat()
            val aspectRatio =
                if (width > 0f && height > 0f && width.isFinite() && height.isFinite()) {
                    (width / height).coerceIn(0.42f, 2.39f)
                } else {
                    16f / 9f
                }

            val jsM3u8 = mutableListOf<String>()
            val jsArr = json.optJSONArray("m3u8Candidates")
            if (jsArr != null) {
                for (i in 0 until jsArr.length()) {
                    val c = jsArr.optString(i).trim()
                    if (UrlUtils.isM3u8Url(c)) jsM3u8 += c
                }
            }
            val allM3u8Candidates =
                buildList {
                    if (UrlUtils.isM3u8Url(src)) add(src)
                    addAll(jsM3u8)
                    addAll(interceptedM3u8Urls.filter { UrlUtils.isM3u8Url(it) })
                }.distinct()

            val isBlob = json.optBoolean("isBlob", false) || src.startsWith("blob:")
            val isDirectHttp = !isBlob && UrlUtils.isSafeHttpUrl(src)
            val youtubeEmbed = UrlUtils.extractYouTubeEmbedUrl(pageUrl, startSec)
            val title = json.optString("title").trim().ifEmpty { UrlUtils.extractDomain(pageUrl) }
            val videoId = "video_${UUID.randomUUID()}"
            val cleanCookie = cookieHeader?.takeIf { it.isNotBlank() }
            val cleanUa = userAgent?.takeIf { it.isNotBlank() }

            if (allM3u8Candidates.isNotEmpty()) {
                // Detect master .m3u8 and select the best variant for the current screen size.
                viewModelScope.launch {
                    val selected =
                        HlsPlaylistSelector.resolveBestPlaybackUrl(
                            candidates = allM3u8Candidates,
                            targetWidthPx = targetWidthPx,
                            targetHeightPx = targetHeightPx,
                            refererUrl = pageUrl,
                            cookieHeader = cleanCookie,
                            userAgent = cleanUa,
                        )
                    val chosenUrl = selected?.playbackUrl
                    val useHls = chosenUrl != null && UrlUtils.isSafeHttpUrl(chosenUrl)
                    val video =
                        DockedVideo(
                            id = videoId,
                            sourceTabId = tabId,
                            pageUrl = pageUrl,
                            mediaUrl = if (useHls) chosenUrl else if (isDirectHttp) src else "",
                            title = title,
                            aspectRatio = aspectRatio,
                            startPositionMs = startMs,
                            isBlobOrEmbed = !useHls && !isDirectHttp,
                            youtubeEmbedUrl = youtubeEmbed,
                            cookieHeader = cleanCookie,
                            userAgent = cleanUa,
                            forceWebViewFallback = !useHls && !isDirectHttp,
                            isHls = useHls,
                            maxVideoWidthPx = selected?.maxWidthPx ?: targetWidthPx,
                            maxVideoHeightPx = selected?.maxHeightPx ?: targetHeightPx,
                        )
                    _uiState.update { state ->
                        state.copy(
                            dockedVideo = video,
                            isBottomChromeVisible = true,
                        )
                    }
                }
                return
            }

            val video =
                DockedVideo(
                    id = videoId,
                    sourceTabId = tabId,
                    pageUrl = pageUrl,
                    mediaUrl = if (isDirectHttp) src else "",
                    title = title,
                    aspectRatio = aspectRatio,
                    startPositionMs = startMs,
                    isBlobOrEmbed = !isDirectHttp,
                    youtubeEmbedUrl = youtubeEmbed,
                    cookieHeader = cleanCookie,
                    userAgent = cleanUa,
                    forceWebViewFallback = !isDirectHttp,
                    isHls = false,
                    maxVideoWidthPx = targetWidthPx,
                    maxVideoHeightPx = targetHeightPx,
                )

            _uiState.update { state ->
                state.copy(
                    dockedVideo = video,
                    isBottomChromeVisible = true,
                )
            }
        } catch (_: Exception) {
            // Ignore malformed video hit-test result safely.
        }
    }

    fun updateDockedVideoAspectRatio(videoId: String, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val newRatio = (width.toFloat() / height.toFloat()).coerceIn(0.42f, 2.39f)
        _uiState.update { state ->
            val current = state.dockedVideo ?: return@update state
            if (current.id != videoId) return@update state
            if (kotlin.math.abs(current.aspectRatio - newRatio) < 0.01f) return@update state
            state.copy(dockedVideo = current.copy(aspectRatio = newRatio))
        }
    }

    fun fallbackDockedVideoToWebView(videoId: String) {
        _uiState.update { state ->
            val current = state.dockedVideo ?: return@update state
            if (current.id != videoId || current.forceWebViewFallback) return@update state
            state.copy(dockedVideo = current.copy(forceWebViewFallback = true))
        }
    }

    fun closeDockedVideo() {
        _uiState.update { it.copy(dockedVideo = null) }
    }

    fun showCastUnavailableMessage() {
        _uiState.update { it.copy(statusMessage = "CAST_UNAVAILABLE") }
    }

    private fun updateTab(
        tabId: String,
        persist: Boolean,
        transform: (BrowserTab) -> BrowserTab,
    ) {
        _uiState.update { state ->
            val updated = state.tabs.map { if (it.id == tabId) transform(it) else it }
            state.copy(tabs = updated)
        }
        if (persist) schedulePersistTabs()
    }

    private fun parseReadingArticle(sourceUrl: String, rawJsResult: String?): ReadingArticle? {
        val cleaned = decodeJsJsonString(rawJsResult) ?: return null
        return try {
            val json = JSONObject(cleaned)
            val blocksArray = json.optJSONArray("blocks") ?: return null
            val blocks =
                buildList {
                    for (i in 0 until blocksArray.length()) {
                        val obj = blocksArray.optJSONObject(i) ?: continue
                        val text = obj.optString("text").trim()
                        if (text.isEmpty()) continue
                        val type =
                            when (obj.optString("type")) {
                                "h" -> ArticleBlockType.HEADING
                                "q" -> ArticleBlockType.QUOTE
                                "li" -> ArticleBlockType.LIST_ITEM
                                else -> ArticleBlockType.PARAGRAPH
                            }
                        add(ArticleBlock(type = type, text = text))
                    }
                }
            ReadingArticle(
                title = json.optString("title").trim().ifEmpty { UrlUtils.extractDomain(sourceUrl) },
                byline = json.optString("byline").trim(),
                siteName = json.optString("siteName").trim().ifEmpty { UrlUtils.extractDomain(sourceUrl) },
                readMinutes = json.optInt("readMinutes", 1).coerceAtLeast(1),
                sourceUrl = sourceUrl,
                blocks = blocks,
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeJsJsonString(raw: String?): String? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return if (raw.startsWith("\"") && raw.endsWith("\"")) {
            try {
                JSONObject("{\"v\":$raw}").getString("v")
            } catch (_: Exception) {
                raw
            }
        } else {
            raw
        }
    }

    class Factory(
        private val favoritesRepository: FavoritesRepository,
        private val openTabsRepository: OpenTabsRepository,
        private val siteSettingsStore: SiteSettingsStore,
        private val adBlocker: AdBlocker,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BrowserViewModel(
                favoritesRepository,
                openTabsRepository,
                siteSettingsStore,
                adBlocker,
            ) as T
        }
    }
}
