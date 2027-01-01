package com.example.web

/** The container types Glide can hand to its native player. */
enum class MediaStreamKind {
    HLS,
    DASH,
    PROGRESSIVE,
}

/**
 * A media URL seen either in a WebView network request or reported by the page.
 */
data class MediaStreamCandidate(
    val url: String,
    val kind: MediaStreamKind,
    val requestHeaders: Map<String, String> = emptyMap(),
    val discoveredAtMs: Long = 0L,
    val sequence: Long = 0L,
)

/**
 * Pure stream-sniffing rules shared by the WebView request sniffer, the long-press handler,
 * and unit tests. Mirrors the core of SideHos's extension sniffer: HLS/DASH manifests outrank
 * plain video files, and segment or health-check URLs are ignored.
 */
object MediaStreamDetector {
    const val MAX_CANDIDATES_PER_TAB = 16
    const val MAX_CANDIDATE_AGE_MS = 10 * 60 * 1000L

    private val HLS_EXTENSIONS = setOf("m3u8", "m3u")
    private val DASH_EXTENSIONS = setOf("mpd")
    private val PROGRESSIVE_EXTENSIONS = setOf("mp4", "m4v", "webm", "mkv", "mov", "ogv", "3gp")

    private val SEGMENT_NAME_REGEX =
        Regex(
            "^(?:init|seg|segment|chunk|fragment|frag|part|slice|piece|file_?sequence)" +
                "[-_]?\\d*(?:[-_](?:stream|video|audio)\\d+)?(?:[-_]\\d+)?\\.(?:mp4|m4v|webm|mkv|mov)$",
            RegexOption.IGNORE_CASE,
        )
    private val NOISE_PLAYLIST_REGEX = Regex("^(?:ping|health(?:check)?)\\.m3u8?$", RegexOption.IGNORE_CASE)

    /** Header names that are safe and useful to replay to the media host. */
    private val ALLOWED_HEADERS =
        setOf("referer", "origin", "cookie", "user-agent", "accept", "authorization")

    /** Returns true for absolute HTTPS URLs, the only scheme the app allows for media. */
    fun isPlayableUrl(rawUrl: String?): Boolean {
        val url = rawUrl?.trim().orEmpty()
        if (!url.startsWith("https://", ignoreCase = true)) return false
        val hostStart = "https://".length
        return url.length > hostStart && !url[hostStart].isWhitespace()
    }

    /**
     * Classifies a media URL by its path extension or playlist name. Returns null for
     * non-HTTPS URLs, segments, noise playlists, and unrelated resources.
     */
    fun classifyUrl(rawUrl: String?): MediaStreamKind? {
        val url = rawUrl?.trim().orEmpty()
        if (!isPlayableUrl(url)) return null
        val path = url.substringBefore('#').substringBefore('?')
        val lastSegment = path.substringAfterLast('/').lowercase()
        if (lastSegment.isEmpty()) return null
        if (NOISE_PLAYLIST_REGEX.matches(lastSegment)) return null
        if (SEGMENT_NAME_REGEX.matches(lastSegment)) return null
        val dot = lastSegment.lastIndexOf('.')
        if (dot <= 0 || dot == lastSegment.lastIndex) return null
        val extension = lastSegment.substring(dot + 1)
        return when (extension) {
            in HLS_EXTENSIONS -> MediaStreamKind.HLS
            in DASH_EXTENSIONS -> MediaStreamKind.DASH
            in PROGRESSIVE_EXTENSIONS -> MediaStreamKind.PROGRESSIVE
            else -> null
        }
    }

    /**
     * Classifies a WebView subresource request. Some hosts serve playlists or files with no
     * useful extension, so request hints (Accept, Sec-Fetch-Dest, query parameters) are used
     * as a fallback when the URL alone is inconclusive.
     */
    fun classifyRequest(rawUrl: String?, requestHeaders: Map<String, String>?): MediaStreamKind? {
        val url = rawUrl?.trim().orEmpty()
        if (!isPlayableUrl(url)) return null
        classifyUrl(url)?.let { return it }
        val accept = headerValue(requestHeaders, "accept").lowercase()
        val dest = headerValue(requestHeaders, "sec-fetch-dest").lowercase()
        val lowerUrl = url.lowercase()
        if (accept.contains("mpegurl") || lowerUrl.contains("format=m3u8") || lowerUrl.contains("type=m3u8")) {
            return MediaStreamKind.HLS
        }
        if (accept.contains("dash+xml") || lowerUrl.contains("format=mpd")) {
            return MediaStreamKind.DASH
        }
        if (dest == "video" || lowerUrl.contains("mime=video%2f") || lowerUrl.contains("mime=video/")) {
            // A <video> tag fetching a URL without a media extension is almost always a
            // progressive file; ExoPlayer's extractors identify the container.
            if (classifyUrl(url) == null && !hasNonMediaExtension(url)) {
                return MediaStreamKind.PROGRESSIVE
            }
        }
        return null
    }

    /**
     * Keeps only headers that are useful for media playback and safe to set on an HTTP
     * request. Restricted or unsupported headers are dropped.
     */
    fun sanitizeHeaders(requestHeaders: Map<String, String>?): Map<String, String> {
        if (requestHeaders.isNullOrEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for ((rawName, rawValue) in requestHeaders) {
            val name = rawName.trim()
            val lower = name.lowercase()
            if (lower !in ALLOWED_HEADERS) continue
            val value = rawValue.trim()
            if (value.isEmpty() || value.contains('\r') || value.contains('\n')) continue
            result[name] = value
        }
        return result
    }

    /**
     * Picks the most promising stream: HLS over DASH over progressive files, then the most
     * recently seen URL. Stale candidates are ignored.
     */
    fun pickBest(
        candidates: List<MediaStreamCandidate>,
        nowMs: Long,
        maxAgeMs: Long = MAX_CANDIDATE_AGE_MS,
    ): MediaStreamCandidate? {
        val fresh =
            candidates.filter { candidate ->
                isPlayableUrl(candidate.url) &&
                    (candidate.discoveredAtMs <= 0L || nowMs - candidate.discoveredAtMs <= maxAgeMs)
            }
        if (fresh.isEmpty()) return null
        return fresh
            .distinctBy { it.url }
            .sortedWith(
                compareByDescending<MediaStreamCandidate> { kindPriority(it.kind) }
                    .thenByDescending { it.discoveredAtMs }
                    .thenByDescending { it.sequence }
            )
            .firstOrNull()
    }

    private fun kindPriority(kind: MediaStreamKind): Int =
        when (kind) {
            MediaStreamKind.HLS -> 3
            MediaStreamKind.DASH -> 2
            MediaStreamKind.PROGRESSIVE -> 1
        }

    private fun headerValue(headers: Map<String, String>?, name: String): String {
        if (headers == null) return ""
        return headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value ?: ""
    }

    private fun hasNonMediaExtension(url: String): Boolean {
        val path = url.substringBefore('#').substringBefore('?')
        val lastSegment = path.substringAfterLast('/').lowercase()
        val dot = lastSegment.lastIndexOf('.')
        if (dot <= 0 || dot == lastSegment.lastIndex) return false
        val extension = lastSegment.substring(dot + 1)
        if (extension in HLS_EXTENSIONS || extension in DASH_EXTENSIONS || extension in PROGRESSIVE_EXTENSIONS) {
            return false
        }
        // Typical non-media resources accidentally requested by scripts should not be recorded.
        return extension in
            setOf("html", "htm", "js", "css", "json", "xml", "jpg", "jpeg", "png", "gif", "webp", "svg", "txt")
    }
}
