package com.example.data

import android.content.Context
import java.io.File

/** Measures and clears Glide's own cache directory, such as cached site icons. */
class AppCacheManager(context: Context) {
    private val cacheDir: File = context.applicationContext.cacheDir

    fun cacheSizeBytes(): Long = directorySize(cacheDir)

    fun clearCache() {
        cacheDir.listFiles()?.forEach { child ->
            runCatching { child.deleteRecursively() }
        }
    }

    private fun directorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkBottomUp()
            .filter { it.isFile }
            .sumOf { it.length() }
    }
}
