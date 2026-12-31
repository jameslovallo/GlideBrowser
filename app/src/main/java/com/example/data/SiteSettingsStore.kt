package com.example.data

import android.content.Context

/** Broad site permission groups shown in the site settings sheet. */
enum class SitePermission {
    NOTIFICATIONS,
    LOCATION,
    CAMERA,
    MICROPHONE,
    CLIPBOARD,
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

    internal fun encode(): String =
        listOf(notifications, location, camera, microphone, clipboard)
            .joinToString(",") { if (it) "1" else "0" }

    companion object {
        internal fun decode(raw: String): SitePermissions? {
            val parts = raw.split(",")
            if (parts.size != 5 || parts.any { it != "0" && it != "1" }) return null
            return SitePermissions(
                notifications = parts[0] == "1",
                location = parts[1] == "1",
                camera = parts[2] == "1",
                microphone = parts[3] == "1",
                clipboard = parts[4] == "1",
            )
        }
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
