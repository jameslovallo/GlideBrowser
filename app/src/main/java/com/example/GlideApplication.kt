package com.example

import android.app.Application
import androidx.media3.cast.Cast

/**
 * Initializes Media3 Cast once for the process so the docked video player can transfer
 * playback to Cast devices. Devices without Google Play Services fail this setup
 * asynchronously and keep playing locally.
 */
class GlideApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching { Cast.getSingletonInstance(this).initialize() }
    }
}
