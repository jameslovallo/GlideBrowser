package com.example.adblock

import android.content.Context
import com.example.web.UrlUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * Downloads Bypass Paywalls Clean's rule data from its official GitFlic repositories:
 * - `sites.js` from the current release archive,
 * - `sites_updated.json` from the post-release rule updates repository,
 * - the official uBlock-style BPC paywall filter list.
 *
 * Files are validated before replacing the last working copy, and the update runs in the same
 * scheduled pass as the ad and cookie filter lists.
 */
class BypassPaywallsUpdater(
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
            val dir = rulesDir(context)
            if (!dir.exists()) dir.mkdirs()
            var updated = 0
            val failed = ArrayList<String>()

            if (updateFile(dir, SITES_FILE) { downloadSitesJs() }) {
                updated++
            } else {
                failed.add("Bypass Paywalls Clean sites")
            }
            if (updateFile(dir, UPDATES_FILE) { downloadUpdates() }) {
                updated++
            } else {
                failed.add("Bypass Paywalls Clean rule updates")
            }
            if (updateFile(dir, FILTER_FILE) { downloadFilter() }) {
                updated++
            } else {
                failed.add("Bypass Paywalls Clean filter")
            }
            UpdateOutcome(updated = updated, failed = failed, total = TOTAL_SOURCES)
        }

    private fun updateFile(
        dir: File,
        fileName: String,
        download: () -> String,
    ): Boolean {
        return try {
            val content = download()
            if (content.isBlank()) throw IOException("Empty rules")
            writeAtomically(File(dir, fileName), content)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private fun writeAtomically(target: File, content: String) {
        val temp = File(target.parentFile, "${target.name}.tmp")
        try {
            temp.writeText(content, Charsets.UTF_8)
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        } catch (e: Exception) {
            runCatching { temp.delete() }
            throw e
        }
    }

    private fun downloadSitesJs(): String {
        val archive = fetchBytes(SITES_ZIP_URL, MAX_ZIP_BYTES)
        val sitesJs = extractSitesJs(archive)
        val parsed = BypassPaywallsParser.parseSitesJs(sitesJs)
        if (parsed.isEmpty()) throw IOException("No site rules")
        return sitesJs
    }

    private fun extractSitesJs(archive: ByteArray): String {
        ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.trimStart('/')
                if (!entry.isDirectory && (name == "sites.js" || name.endsWith("/sites.js"))) {
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = zip.read(buffer)
                        if (read == -1) break
                        total += read
                        if (total > MAX_SITES_JS_BYTES) throw IOException("sites.js too large")
                        out.write(buffer, 0, read)
                    }
                    return out.toString(Charsets.UTF_8.name())
                }
                zip.closeEntry()
            }
        }
        throw IOException("sites.js not found in archive")
    }

    private fun downloadUpdates(): String {
        val bytes = fetchBytes(UPDATES_URL, MAX_UPDATES_BYTES)
        val text = bytes.toString(Charsets.UTF_8)
        BypassPaywallsParser.parseJsonObject(text)
        return text
    }

    private fun downloadFilter(): String {
        val bytes = fetchBytes(FILTER_URL, MAX_FILTER_BYTES)
        val text = bytes.toString(Charsets.UTF_8)
        if (text.isBlank()) throw IOException("Empty filter")
        val engine = FilterEngine.compile(listOf(text))
        if (engine.networkRuleCount + engine.cosmeticRuleCount == 0) {
            throw IOException("Filter has no usable rules")
        }
        return text
    }

    private fun fetchBytes(url: String, maxBytes: Int): ByteArray {
        if (!UrlUtils.isSafePublicFetchUrl(url)) throw IOException("Unsafe rules URL")
        val request =
            Request.Builder()
                .url(url)
                .header("User-Agent", "GlideBrowser (Android)")
                .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("Empty body")
            if (body.contentLength() > maxBytes) throw IOException("Response too large")
            val out = ByteArrayOutputStream()
            body.byteStream().use { input ->
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    total += read
                    if (total > maxBytes) throw IOException("Response too large")
                    out.write(buffer, 0, read)
                }
            }
            val bytes = out.toByteArray()
            if (bytes.isEmpty()) throw IOException("Empty body")
            return bytes
        }
    }

    companion object {
        const val RULES_DIR = "paywall"
        const val SITES_FILE = "sites.js"
        const val UPDATES_FILE = "sites_updated.json"
        const val FILTER_FILE = "bpc-paywall-filter.txt"

        // Official BPC data sources, documented in its README:
        // https://gitflic.ru/project/magnolia1234/bypass-paywalls-chrome-clean
        // https://gitflic.ru/project/magnolia1234/bypass-paywalls-clean-filters
        const val SITES_ZIP_URL =
            "https://gitflic.ru/project/magnolia1234/bpc_uploads/blob/raw?file=bypass-paywalls-chrome-clean-master.zip"
        const val UPDATES_URL =
            "https://gitflic.ru/project/magnolia1234/bpc_updates/blob/raw?file=sites_updated.json"
        const val FILTER_URL =
            "https://gitflic.ru/project/magnolia1234/bypass-paywalls-clean-filters/blob/raw?file=bpc-paywall-filter.txt"

        private const val TOTAL_SOURCES = 3
        private const val MAX_ZIP_BYTES = 8 * 1024 * 1024
        private const val MAX_SITES_JS_BYTES = 4 * 1024 * 1024
        private const val MAX_UPDATES_BYTES = 4 * 1024 * 1024
        private const val MAX_FILTER_BYTES = 4 * 1024 * 1024

        fun rulesDir(context: Context): File =
            File(context.applicationContext.filesDir, RULES_DIR)
    }
}
