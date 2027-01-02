package com.example.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat

/** Broad site permission groups shown in the site settings sheet. */
enum class SitePermission {
    MICROPHONE,
    CAMERA,
    LOCATION,
    NOTIFICATIONS,
    CLIPBOARD,
    ;

    val isSupportedInWebView: Boolean
        get() =
            when (this) {
                MICROPHONE,
                CAMERA,
                LOCATION -> true
                NOTIFICATIONS,
                CLIPBOARD -> false
            }

    fun androidPermissions(): List<String> =
        when (this) {
            MICROPHONE -> listOf(Manifest.permission.RECORD_AUDIO)
            CAMERA -> listOf(Manifest.permission.CAMERA)
            LOCATION ->
                listOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                )
            NOTIFICATIONS,
            CLIPBOARD -> emptyList()
        }

    fun isAndroidPermissionGranted(context: Context): Boolean =
        when (this) {
            MICROPHONE ->
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
            CAMERA ->
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
            LOCATION ->
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                ) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                    ) == PackageManager.PERMISSION_GRANTED
            NOTIFICATIONS,
            CLIPBOARD -> false
        }
}

/**
 * Per-site permission choices. Everything defaults to allowed so the browser stays
 * permissive until the user turns a permission off for a specific origin.
 */
data class SitePermissions(
    val notifications: Boolean = true,
    val location: Boolean = true,
    val camera: Boolean = true,
    val microphone: Boolean = true,
    val clipboard: Boolean = true,
    /** Per-site ad blocking override; null follows the global setting. */
    val blockAds: Boolean? = null,
    /** Per-site cookie banner override; null follows the global setting. */
    val cookieAutoAccept: Boolean? = null,
    /** Per-site paywall bypass override; null follows the global setting. */
    val paywallBypass: Boolean? = null,
) {
    fun isAllowed(permission: SitePermission): Boolean =
        when (permission) {
            SitePermission.NOTIFICATIONS -> notifications
            SitePermission.LOCATION -> location
            SitePermission.CAMERA -> camera
            SitePermission.MICROPHONE -> microphone
            SitePermission.CLIPBOARD -> clipboard
        }

    fun withPermission(permission: SitePermission, allowed: Boolean): SitePermissions =
        when (permission) {
            SitePermission.NOTIFICATIONS -> copy(notifications = allowed)
            SitePermission.LOCATION -> copy(location = allowed)
            SitePermission.CAMERA -> copy(camera = allowed)
            SitePermission.MICROPHONE -> copy(microphone = allowed)
            SitePermission.CLIPBOARD -> copy(clipboard = allowed)
        }

    internal fun encode(): String {
        val permissions =
            listOf(notifications, location, camera, microphone, clipboard)
                .joinToString(",") { if (it) "1" else "0" }
        val blockAdsValue = blockAds?.let { if (it) "1" else "0" } ?: ""
        val cookieValue = cookieAutoAccept?.let { if (it) "1" else "0" } ?: ""
        val paywallValue = paywallBypass?.let { if (it) "1" else "0" } ?: ""
        return "$permissions,$blockAdsValue,$cookieValue,$paywallValue"
    }

    companion object {
        internal fun decode(raw: String): SitePermissions? {
            val parts = raw.split(",")
            if (parts.size != 5 && parts.size != 7 && parts.size != 8) return null
            val bits = parts.subList(0, 5)
            if (bits.any { it != "0" && it != "1" }) return null
            val blockAds =
                when (parts.getOrNull(5)) {
                    null,
                    "" -> null
                    "1" -> true
                    "0" -> false
                    else -> return null
                }
            val cookieAutoAccept =
                when (parts.getOrNull(6)) {
                    null,
                    "" -> null
                    "1" -> true
                    "0" -> false
                    else -> return null
                }
            val paywallBypass =
                when (parts.getOrNull(7)) {
                    null,
                    "" -> null
                    "1" -> true
                    "0" -> false
                    else -> return null
                }
            return SitePermissions(
                notifications = parts[0] == "1",
                location = parts[1] == "1",
                camera = parts[2] == "1",
                microphone = parts[3] == "1",
                clipboard = parts[4] == "1",
                blockAds = blockAds,
                cookieAutoAccept = cookieAutoAccept,
                paywallBypass = paywallBypass,
            )
        }
    }
}

/** Tracks whether Android runtime permission dialogs have already been shown. */
object RuntimePermissionTracker {
    private const val PREFS_NAME = "glide_runtime_permissions"
    private const val REQUESTED_PREFIX = "requested:"

    fun markRequested(context: Context, permissions: Collection<String>) {
        if (permissions.isEmpty()) return
        val editor =
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
        permissions.forEach { perm -> editor.putBoolean(REQUESTED_PREFIX + perm, true) }
        editor.apply()
    }

    fun wasRequested(context: Context, permissions: Collection<String>): Boolean {
        if (permissions.isEmpty()) return false
        val prefs =
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return permissions.any { perm -> prefs.getBoolean(REQUESTED_PREFIX + perm, false) }
    }
}

/** Stores per-origin permission choices in SharedPreferences. */
class SiteSettingsStore(context: Context) {
    private val prefs =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): Map<String, SitePermissions> =
        prefs.all
            .mapNotNull { (key, value) ->
                if (!key.startsWith(ORIGIN_PREFIX) || value !is String) return@mapNotNull null
                val origin = key.removePrefix(ORIGIN_PREFIX)
                SitePermissions.decode(value)?.let { origin to it }
            }
            .toMap()

    fun save(origin: String, permissions: SitePermissions) {
        prefs.edit().putString(ORIGIN_PREFIX + origin, permissions.encode()).apply()
    }

    private companion object {
        const val PREFS_NAME = "glide_site_settings"
        const val ORIGIN_PREFIX = "origin:"
    }
}
