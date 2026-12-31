package com.example.web

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

data class ResolvedSiteIcon(
    val bitmap: Bitmap?,
    val sourceUrl: String?,
    val isManifestIcon: Boolean,
)

/**
 * Fetches and caches website icons preferring Web App Manifest icons first,
 * then page favicons (<link rel="icon">, apple-touch-icon, /favicon.ico).
 */
class SiteIconResolver(
    private val httpClient: OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
) {
    private val maxResponseBytes = 2 * 1024 * 1024 // 2 MB cap
    private val maxManifestBytes = 256 * 1024 // 256 KB cap

    private val bitmapCache =
        object : LruCache<String, Bitmap>(48) {
            override fun sizeOf(key: String, value: Bitmap): Int = 1
        }
    private val manifestUrlCache = LruCache<String, String>(64)

    fun getCachedBitmap(url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        return bitmapCache.get(url)
    }

    suspend fun resolveIcon(
        pageUrl: String,
        manifestUrl: String?,
        faviconCandidates: List<String>,
    ): ResolvedSiteIcon =
        withContext(Dispatchers.IO) {
            val origin = UrlUtils.extractOrigin(pageUrl)

            // 1. Prefer Web App Manifest icons first.
            val resolvedManifestUrl =
                manifestUrl?.let { UrlUtils.resolveRelativeUrl(pageUrl, it) }
            if (resolvedManifestUrl != null && UrlUtils.isSafePublicFetchUrl(resolvedManifestUrl)) {
                val manifestIconUrl = fetchBestManifestIconUrl(resolvedManifestUrl)
                if (manifestIconUrl != null) {
                    val bitmap = downloadBitmap(manifestIconUrl)
                    if (bitmap != null) {
                        origin?.let { manifestUrlCache.put(it, manifestIconUrl) }
                        return@withContext ResolvedSiteIcon(
                            bitmap = bitmap,
                            sourceUrl = manifestIconUrl,
                            isManifestIcon = true,
                        )
                    }
                }
            }

            // 2. Fallback to HTML-declared favicons and apple-touch-icons.
            val normalizedCandidates =
                buildList {
                    faviconCandidates.forEach { raw ->
                        UrlUtils.resolveRelativeUrl(pageUrl, raw)?.let { add(it) }
                    }
                    origin?.let { add("$it/favicon.ico") }
                }
                    .distinct()

            for (candidate in normalizedCandidates) {
                if (!UrlUtils.isSafePublicFetchUrl(candidate)) continue
                val bitmap = downloadBitmap(candidate)
                if (bitmap != null) {
                    return@withContext ResolvedSiteIcon(
                        bitmap = bitmap,
                        sourceUrl = candidate,
                        isManifestIcon = false,
                    )
                }
            }

            ResolvedSiteIcon(bitmap = null, sourceUrl = null, isManifestIcon = false)
        }

    suspend fun loadBitmapFromUrl(iconUrl: String?): Bitmap? =
        withContext(Dispatchers.IO) {
            if (iconUrl.isNullOrBlank() || !UrlUtils.isSafePublicFetchUrl(iconUrl)) return@withContext null
            downloadBitmap(iconUrl)
        }

    private fun fetchBestManifestIconUrl(manifestUrl: String): String? {
        val text = downloadText(manifestUrl, maxManifestBytes) ?: return null
        return try {
            val json = JSONObject(text)
            val icons = json.optJSONArray("icons") ?: return null
            var bestUrl: String? = null
            var bestScore = Int.MIN_VALUE

            for (i in 0 until icons.length()) {
                val entry = icons.optJSONObject(i) ?: continue
                val src = entry.optString("src").trim()
                if (src.isEmpty()) continue
                val resolved = UrlUtils.resolveRelativeUrl(manifestUrl, src) ?: continue
                val type = entry.optString("type").lowercase()
                // Skip SVGs since BitmapFactory decodes raster formats cleanly.
                if (type.contains("svg") || resolved.lowercase().substringBefore('?').endsWith(".svg")) {
                    continue
                }
                val sizeScore = scoreIconSize(entry.optString("sizes"))
                val purpose = entry.optString("purpose").lowercase()
                val maskableBonus = if (purpose.contains("any") || purpose.isEmpty()) 20 else 5
                val pngBonus = if (type.contains("png") || type.contains("webp") || resolved.contains(".png")) 30 else 10
                val total = sizeScore + maskableBonus + pngBonus
                if (total > bestScore) {
                    bestScore = total
                    bestUrl = resolved
                }
            }
            bestUrl
        } catch (_: Exception) {
            null
        }
    }

    private fun scoreIconSize(sizesAttr: String): Int {
        if (sizesAttr.isBlank()) return 20
        val parts = sizesAttr.lowercase().split(Regex("\\s+"))
        var best = 0
        for (part in parts) {
            val dim = part.substringBefore('x').toIntOrNull() ?: continue
            // Prefer crisp icons in the 96px..192px range for capsule tab pills.
            val score =
                when {
                    dim in 96..192 -> 100
                    dim in 64..95 -> 80
                    dim in 193..512 -> 70
                    dim in 32..63 -> 50
                    else -> 25
                }
            if (score > best) best = score
        }
        return best
    }

    private fun downloadText(url: String, limitBytes: Int): String? {
        val bytes = downloadBytes(url, limitBytes) ?: return null
        return bytes.toString(Charsets.UTF_8)
    }

    private fun downloadBitmap(url: String): Bitmap? {
        bitmapCache.get(url)?.let { return it }
        val bytes = downloadBytes(url, maxResponseBytes) ?: return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sampleSize = 1
            while (maxDim / sampleSize > 256) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)?.also { bmp ->
                bitmapCache.put(url, bmp)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun downloadBytes(url: String, limitBytes: Int): ByteArray? {
        if (!UrlUtils.isSafePublicFetchUrl(url)) return null
        val request =
            Request.Builder()
                .url(url)
                .header("Accept", "image/webp,image/png,image/x-icon,application/manifest+json,application/json,*/*")
                .build()
        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                // Validate redirect target didn't end up on a non-public URL.
                if (!UrlUtils.isSafePublicFetchUrl(response.request.url.toString())) return null
                val body = response.body ?: return null
                val contentLength = body.contentLength()
                if (contentLength > limitBytes) return null
                val input = body.byteStream()
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    total += read
                    if (total > limitBytes) return null
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        } catch (_: Exception) {
            null
        }
    }
}
