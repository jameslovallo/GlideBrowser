package com.example.adblock

import android.content.Context
import com.example.web.UrlUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Downloads the official filter lists into app storage. `!#include` directives are resolved
 * inline (only same-host HTTPS includes) so the compiler receives flat list files.
 */
class FilterUpdater(
    private val context: Context,
    private val client: OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
) {
    data class UpdateOutcome(
        val updated: Int,
        val failed: List<String>,
        val total: Int,
    )

    suspend fun updateAll(): UpdateOutcome =
        withContext(Dispatchers.IO) {
            val dir = listsDir(context)
            if (!dir.exists()) dir.mkdirs()
            var updated = 0
            val failed = ArrayList<String>()
            for (source in DEFAULT_FILTER_SOURCES) {
                try {
                    val flattened =
                        downloadFlattened(source.url, depth = 0, visited = HashSet(), parentHost = null)
                    if (flattened.isBlank()) throw IOException("Empty list")
                    val target = File(dir, "${source.id}.txt")
                    val temp = File(dir, "${source.id}.txt.tmp")
                    temp.writeText(flattened, Charsets.UTF_8)
                    if (target.exists() && !target.delete()) throw IOException("Could not replace file")
                    if (!temp.renameTo(target)) {
                        temp.copyTo(target, overwrite = true)
                        temp.delete()
                    }
                    updated++
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failed.add(source.title)
                }
            }
            UpdateOutcome(updated = updated, failed = failed, total = DEFAULT_FILTER_SOURCES.size)
        }

    private fun downloadFlattened(
        url: String,
        depth: Int,
        visited: MutableSet<String>,
        parentHost: String?,
    ): String {
        if (depth > 4) return ""
        if (!visited.add(url)) return ""
        if (!UrlUtils.isSafePublicFetchUrl(url)) throw IOException("Unsafe list URL")
        val host = URI(url).host?.lowercase() ?: throw IOException("Invalid list URL")
        if (parentHost != null && host != parentHost) throw IOException("Cross-host include")
        val body = fetch(url)
        if (!body.contains("!#include ")) return body

        val sb = StringBuilder(body.length + 8192)
        val baseUri = URI(url)
        for (line in body.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("!#include ")) {
                val includePath = trimmed.removePrefix("!#include ").trim()
                val resolved =
                    try {
                        baseUri.resolve(includePath).toString()
                    } catch (_: Exception) {
                        null
                    }
                if (resolved != null && resolved.startsWith("https://")) {
                    try {
                        sb.append(downloadFlattened(resolved, depth + 1, visited, host))
                        sb.append('\n')
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Skip an include that cannot be fetched, but keep the rest of the list.
                    }
                }
            } else {
                sb.append(line).append('\n')
            }
        }
        return sb.toString()
    }

    private fun fetch(url: String): String {
        val request =
            Request.Builder()
                .url(url)
                .header("User-Agent", "GlideBrowser (Android)")
                .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("Empty body")
            val bytes = body.bytes()
            if (bytes.isEmpty()) throw IOException("Empty body")
            if (bytes.size > MAX_LIST_BYTES) throw IOException("List too large")
            return bytes.toString(Charsets.UTF_8)
        }
    }

    companion object {
        const val LISTS_DIR = "adblock"
        private const val MAX_LIST_BYTES = 12 * 1024 * 1024

        fun listsDir(context: Context): File =
            File(context.applicationContext.filesDir, LISTS_DIR)
    }
}
