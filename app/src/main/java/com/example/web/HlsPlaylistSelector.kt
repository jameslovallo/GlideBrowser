package com.example.web

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

data class HlsVariant(
    val url: String,
    val width: Int?,
    val height: Int?,
    val bandwidth: Long,
) {
    val shortEdge: Int?
        get() = if (width != null && height != null) min(width, height) else null

    val longEdge: Int?
        get() = if (width != null && height != null) max(width, height) else null
}

data class ParsedHlsPlaylist(
    val isMaster: Boolean,
    val hasSeparateMediaTracks: Boolean,
    val variants: List<HlsVariant>,
)

data class HlsSelectionResult(
    val playbackUrl: String,
    val isMasterPlaylist: Boolean,
    val maxWidthPx: Int,
    val maxHeightPx: Int,
)

/**
 * Detects, parses, and picks the best HLS (.m3u8) playlist/variant for the device's screen size.
 * Pure parsing helpers are kept decoupled from OkHttp so they are directly unit-testable.
 */
object HlsPlaylistSelector {
    private const val MAX_PLAYLIST_BYTES = 512 * 1024 // 512 KB cap
    private val RESOLUTION_REGEX = Regex("""RESOLUTION\s*=\s*(\d+)\s*x\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val BANDWIDTH_REGEX = Regex("""(?:AVERAGE-)?BANDWIDTH\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * Parses an M3U8 document into either a master playlist (with #EXT-X-STREAM-INF variants)
     * or a plain media playlist. Relative variant URLs are resolved against [baseUrl].
     */
    fun parsePlaylist(content: String, baseUrl: String): ParsedHlsPlaylist {
        val lines = content.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.none { it.startsWith("#EXTM3U", ignoreCase = true) }) {
            return ParsedHlsPlaylist(isMaster = false, hasSeparateMediaTracks = false, variants = emptyList())
        }

        val hasSeparateMedia =
            lines.any {
                it.startsWith("#EXT-X-MEDIA:", ignoreCase = true) &&
                    (it.contains("TYPE=AUDIO", ignoreCase = true) ||
                        it.contains("TYPE=SUBTITLES", ignoreCase = true))
            }

        val variants = mutableListOf<HlsVariant>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true)) {
                val resMatch = RESOLUTION_REGEX.find(line)
                val w = resMatch?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
                val h = resMatch?.groupValues?.getOrNull(2)?.toIntOrNull()?.takeIf { it > 0 }
                val bw = BANDWIDTH_REGEX.findAll(line)
                    .mapNotNull { it.groupValues.getOrNull(1)?.toLongOrNull() }
                    .maxOrNull() ?: 0L

                var nextIdx = i + 1
                while (nextIdx < lines.size && lines[nextIdx].startsWith("#")) {
                    nextIdx++
                }
                if (nextIdx < lines.size) {
                    val resolved = UrlUtils.resolveRelativeUrl(baseUrl, lines[nextIdx])
                    if (resolved != null) {
                        variants += HlsVariant(url = resolved, width = w, height = h, bandwidth = bw)
                    }
                    i = nextIdx
                }
            }
            i++
        }

        return ParsedHlsPlaylist(
            isMaster = variants.isNotEmpty(),
            hasSeparateMediaTracks = hasSeparateMedia,
            variants = variants,
        )
    }

    /**
     * Picks the best HLS variant for a target display box ([targetWidthPx] x [targetHeightPx]).
     * Prefers the smallest variant whose resolution covers the display size to avoid blurry
     * upscaling and unnecessary bandwidth/decode overhead; otherwise picks the highest available.
     */
    fun chooseBestVariant(
        variants: List<HlsVariant>,
        targetWidthPx: Int,
        targetHeightPx: Int,
    ): HlsVariant? {
        if (variants.isEmpty()) return null
        val targetShort = min(targetWidthPx, targetHeightPx).coerceAtLeast(1)
        val targetLong = max(targetWidthPx, targetHeightPx).coerceAtLeast(1)

        val sized = variants.filter { it.width != null && it.height != null }
        if (sized.isEmpty()) {
            return variants.maxByOrNull { it.bandwidth }
        }

        val covering =
            sized.filter { v ->
                val vShort = v.shortEdge ?: 0
                val vLong = v.longEdge ?: 0
                vShort >= targetShort || vLong >= targetLong
            }

        return if (covering.isNotEmpty()) {
            covering.minWithOrNull(
                compareBy<HlsVariant> { it.shortEdge ?: Int.MAX_VALUE }
                    .thenBy { (it.width?.toLong() ?: 0L) * (it.height?.toLong() ?: 0L) }
                    .thenByDescending { it.bandwidth }
            )
        } else {
            sized.maxWithOrNull(
                compareBy<HlsVariant> { it.shortEdge ?: 0 }
                    .thenBy { (it.width?.toLong() ?: 0L) * (it.height?.toLong() ?: 0L) }
                    .thenBy { it.bandwidth }
            )
        }
    }

    /**
     * Scores candidate URLs so likely master playlists are inspected first.
     */
    fun prioritizeCandidates(candidates: List<String>): List<String> {
        return candidates
            .distinct()
            .filter { UrlUtils.isM3u8Url(it) }
            .sortedByDescending { url ->
                val lower = url.lowercase()
                var score = 0
                if (lower.contains("master")) score += 100
                if (lower.contains("playlist")) score += 60
                if (lower.contains("manifest")) score += 50
                if (lower.contains("index")) score += 20
                // Penalize obvious single-rendition URLs so master playlists are checked first.
                if (Regex("""\b(144|240|360|480|720|1080|1440|2160)p\b""").containsMatchIn(lower)) {
                    score -= 40
                }
                if (lower.contains("chunklist") || lower.contains("variant")) score -= 35
                score
            }
    }

    /**
     * Fetches candidate .m3u8 playlists safely on IO, prefers any true master playlist,
     * preserves master playback when separate audio/subtitle tracks exist, and otherwise
     * picks the variant best suited for the screen size.
     */
    suspend fun resolveBestPlaybackUrl(
        candidates: List<String>,
        targetWidthPx: Int,
        targetHeightPx: Int,
        refererUrl: String?,
        cookieHeader: String?,
        userAgent: String?,
    ): HlsSelectionResult? =
        withContext(Dispatchers.IO) {
            val ordered = prioritizeCandidates(candidates).take(6)
            if (ordered.isEmpty()) return@withContext null

            var firstReachableMediaUrl: String? = null
            val safeLongMax = max(targetWidthPx, targetHeightPx).coerceAtLeast(360)
            val safeShortMax = min(targetWidthPx, targetHeightPx).coerceAtLeast(240)

            for (candidate in ordered) {
                if (!UrlUtils.isSafePublicFetchUrl(candidate)) continue
                val fetched = fetchPlaylistText(candidate, refererUrl, cookieHeader, userAgent) ?: continue
                val (finalUrl, body) = fetched
                val parsed = parsePlaylist(body, finalUrl)
                if (parsed.isMaster) {
                    val chosen = chooseBestVariant(parsed.variants, targetWidthPx, targetHeightPx)
                    val chosenLong = chosen?.longEdge ?: safeLongMax
                    val chosenShort = chosen?.shortEdge ?: safeShortMax
                    val maxEdge = max(chosenLong, safeLongMax)
                    // Keep master URL when separate audio/subtitle tracks are declared so ExoPlayer
                    // muxes them properly while capping video size to the chosen screen tier.
                    val playbackUrl =
                        if (parsed.hasSeparateMediaTracks || chosen == null) finalUrl
                        else chosen.url
                    return@withContext HlsSelectionResult(
                        playbackUrl = playbackUrl,
                        isMasterPlaylist = parsed.hasSeparateMediaTracks || chosen == null,
                        maxWidthPx = maxEdge,
                        maxHeightPx = maxEdge,
                    )
                } else if (firstReachableMediaUrl == null && body.contains("#EXTM3U", ignoreCase = true)) {
                    firstReachableMediaUrl = finalUrl
                }
            }

            // Fallback: use the best direct candidate URL if master inspection wasn't reachable.
            val fallbackUrl = firstReachableMediaUrl ?: ordered.firstOrNull() ?: return@withContext null
            HlsSelectionResult(
                playbackUrl = fallbackUrl,
                isMasterPlaylist = false,
                maxWidthPx = safeLongMax,
                maxHeightPx = safeShortMax,
            )
        }

    private fun fetchPlaylistText(
        url: String,
        refererUrl: String?,
        cookieHeader: String?,
        userAgent: String?,
    ): Pair<String, String>? {
        return try {
            val reqBuilder =
                Request.Builder()
                    .url(url)
                    .get()
                    .header("Accept", "application/vnd.apple.mpegurl, application/x-mpegURL, text/plain, */*")
            if (!userAgent.isNullOrBlank()) {
                reqBuilder.header("User-Agent", userAgent)
            }
            if (!refererUrl.isNullOrBlank() && UrlUtils.isSafeHttpUrl(refererUrl)) {
                reqBuilder.header("Referer", refererUrl)
            }
            if (!cookieHeader.isNullOrBlank()) {
                reqBuilder.header("Cookie", cookieHeader)
            }

            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) return null
                val finalUrl = response.request.url.toString()
                if (!UrlUtils.isSafePublicFetchUrl(finalUrl)) return null
                val body = response.body ?: return null
                val stream = body.byteStream()
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (total < MAX_PLAYLIST_BYTES) {
                    val read = stream.read(buffer, 0, min(buffer.size, MAX_PLAYLIST_BYTES - total))
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    total += read
                }
                val text = out.toString(Charsets.UTF_8.name())
                if (text.contains("#EXTM3U", ignoreCase = true)) {
                    finalUrl to text
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}
