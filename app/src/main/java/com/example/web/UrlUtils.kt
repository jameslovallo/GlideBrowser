package com.example.web

import java.net.InetAddress
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object UrlUtils {
    private const val SEARCH_URL_PREFIX = "https://www.google.com/search?q="
    private val ALLOWED_SCHEMES = setOf("http", "https")
    private val BLOCKED_PREFIXES = listOf("javascript:", "file:", "content:", "data:", "vbscript:", "blob:")
    private val DOMAIN_REGEX =
        Regex("^[a-zA-Z0-9-]+(\\.[a-zA-Z0-9-]+)+(:\\d{1,5})?(/.*)?$")
    private val RGB_REGEX =
        Regex(
            """rgba?\(\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(\d{1,3})(?:\s*,\s*([0-9.]+))?\s*\)""",
            RegexOption.IGNORE_CASE,
        )
    private val HEX_6_REGEX = Regex("^#([0-9a-fA-F]{6})$")
    private val HEX_3_REGEX = Regex("^#([0-9a-fA-F]{3})$")

    /**
     * Converts raw address bar input into a safe https URL or search URL.
     * Returns null if the input uses a disallowed scheme or is blank.
     */
    fun normalizeInputToUrl(rawInput: String): String? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        val lower = trimmed.lowercase()
        if (BLOCKED_PREFIXES.any { lower.startsWith(it) }) {
            return null
        }

        // Already has an explicit scheme.
        if (trimmed.contains("://")) {
            return if (isSafeHttpUrl(trimmed)) trimmed else null
        }

        // Bare domain or host/path without whitespace.
        if (!trimmed.any { it.isWhitespace() } && DOMAIN_REGEX.matches(trimmed)) {
            val candidate = "https://$trimmed"
            return if (isSafeHttpUrl(candidate)) candidate else null
        }

        // Treat anything else as a search query.
        val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())
        return SEARCH_URL_PREFIX + encoded
    }

    /** True when the input resolves to an address instead of a search query. */
    fun isUrlInput(rawInput: String): Boolean {
        val normalized = normalizeInputToUrl(rawInput) ?: return false
        return !normalized.startsWith(SEARCH_URL_PREFIX)
    }

    fun isSafeHttpUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return try {
            val uri = URI(url.trim())
            val scheme = uri.scheme?.lowercase() ?: return false
            val host = uri.host ?: return false
            scheme in ALLOWED_SCHEMES && host.isNotBlank()
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Validates that a URL fetched by the app's background HTTP client (for web app
     * manifests and favicons) uses http/https and does not target loopback, private,
     * or link-local addresses.
     */
    fun isSafePublicFetchUrl(url: String?): Boolean {
        if (!isSafeHttpUrl(url)) return false
        return try {
            val uri = URI(url!!.trim())
            val host = uri.host?.lowercase() ?: return false
            if (host == "localhost" || host.endsWith(".local") || host.endsWith(".internal")) {
                return false
            }
            // Reject literal private/loopback IP addresses without triggering blocking DNS if hostname.
            val looksLikeIp =
                host.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")) || host.contains(":")
            if (looksLikeIp) {
                val addr = InetAddress.getByName(host)
                if (
                    addr.isLoopbackAddress ||
                        addr.isAnyLocalAddress ||
                        addr.isLinkLocalAddress ||
                        addr.isSiteLocalAddress ||
                        addr.isMulticastAddress
                ) {
                    return false
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun resolveRelativeUrl(baseUrl: String, relative: String?): String? {
        val candidate = relative?.trim().orEmpty()
        if (candidate.isEmpty()) return null
        return try {
            val base = URI(baseUrl)
            val resolved = base.resolve(candidate).toString()
            if (isSafeHttpUrl(resolved)) resolved else null
        } catch (_: Exception) {
            null
        }
    }

    fun extractDomain(url: String?): String {
        if (url.isNullOrBlank()) return ""
        return try {
            val host = URI(url.trim()).host ?: return url
            host.removePrefix("www.")
        } catch (_: Exception) {
            url
        }
    }

    fun extractOrigin(url: String?): String? {
        if (!isSafeHttpUrl(url)) return null
        return try {
            val uri = URI(url!!.trim())
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host ?: return null
            val isDefaultPort =
                uri.port == -1 ||
                    (scheme == "https" && uri.port == 443) ||
                    (scheme == "http" && uri.port == 80)
            val port = if (isDefaultPort) "" else ":${uri.port}"
            "$scheme://$host$port"
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Parses CSS rgb()/rgba()/#rgb/#rrggbb strings into an opaque Android ARGB color.
     * Returns null for transparent or unparseable values.
     */
    fun parseCssColorToArgb(cssColor: String?): Int? {
        val s = cssColor?.trim().orEmpty()
        if (s.isEmpty() || s.equals("transparent", ignoreCase = true)) return null

        RGB_REGEX.matchEntire(s)?.let { match ->
            val r = match.groupValues[1].toIntOrNull()?.coerceIn(0, 255) ?: return null
            val g = match.groupValues[2].toIntOrNull()?.coerceIn(0, 255) ?: return null
            val b = match.groupValues[3].toIntOrNull()?.coerceIn(0, 255) ?: return null
            val a = match.groupValues[4].takeIf { it.isNotEmpty() }?.toFloatOrNull() ?: 1f
            if (a < 0.85f) return null
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        HEX_6_REGEX.matchEntire(s)?.let { match ->
            val rgb = match.groupValues[1].toIntOrNull(16) ?: return null
            return (0xFF shl 24) or rgb
        }

        HEX_3_REGEX.matchEntire(s)?.let { match ->
            val h = match.groupValues[1]
            val expanded = "${h[0]}${h[0]}${h[1]}${h[1]}${h[2]}${h[2]}"
            val rgb = expanded.toIntOrNull(16) ?: return null
            return (0xFF shl 24) or rgb
        }

        return null
    }

}
