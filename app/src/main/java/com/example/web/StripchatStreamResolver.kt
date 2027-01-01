package com.example.web

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class StripchatInfo(
    val modelId: String = "",
    val streamName: String = "",
    val username: String = "",
    val name: String = "",
    val isLive: Boolean = false,
    val status: String = "",
    val hlsStreamHost: String = "",
)

data class StripchatResolution(
    val info: StripchatInfo,
    val masterUrl: String,
    val title: String,
)

/**
 * Resolves a Stripchat room to its canonical standard HLS master playlist, following
 * SideHos's approach. This avoids the page's WebRTC low-latency stream and the short
 * decoy video. State comes from the page (`__PRELOADED_STATE__`), then the room HTML,
 * then observed CDN URLs, then the public model listing API.
 */
class StripchatStreamResolver(
    private val httpClient: OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
) {
    fun resolve(
        pageUrl: String,
        jsInfo: StripchatInfo?,
        observedUrls: List<String>,
        userAgent: String?,
        pageCookie: String?,
    ): StripchatResolution? {
        if (!isStripchatPage(pageUrl)) return null
        val roomName = extractRoomName(pageUrl)
        val baseUrl = UrlUtils.extractOrigin(pageUrl) ?: "https://stripchat.com"

        var info = jsInfo?.takeIf { matchesRoom(it, roomName) }
        if (info == null) {
            info = fetchStripchatState(pageUrl, roomName, userAgent, pageCookie)
        }
        if (info == null) {
            info = observedUrls.asSequence().mapNotNull { parseCdnUrl(it) }.firstOrNull { matchesRoom(it, roomName) }
        }
        if (info == null && roomName.isNotBlank()) {
            info = resolveStripchatList(roomName, baseUrl, userAgent, pageCookie)
        }
        if (info == null || !matchesRoom(info, roomName)) return null
        if (!info.isLive) return null
        if (info.status.isNotBlank() && !info.status.equals("public", ignoreCase = true)) return null
        val masterUrl = buildMasterUrl(info) ?: return null
        val title = info.name.ifBlank { info.username }.ifBlank { "Stripchat" }
        return StripchatResolution(info = info, masterUrl = masterUrl, title = title)
    }

    fun close() {
        runCatching { httpClient.connectionPool.evictAll() }
        runCatching { httpClient.dispatcher.executorService.shutdown() }
    }

    private fun fetchStripchatState(
        pageUrl: String,
        roomName: String,
        userAgent: String?,
        pageCookie: String?,
    ): StripchatInfo? {
        val baseUrl = UrlUtils.extractOrigin(pageUrl) ?: "https://stripchat.com"
        for (attempt in 0 until 3) {
            try {
                val builder =
                    Request.Builder()
                        .url(pageUrl)
                        .header(
                            "Accept",
                            "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                        )
                        .header("Referer", "$baseUrl/")
                if (!userAgent.isNullOrBlank()) builder.header("User-Agent", userAgent)
                if (!pageCookie.isNullOrBlank()) builder.header("Cookie", pageCookie)
                httpClient.newCall(builder.build()).execute().use { response ->
                    if (response.isSuccessful) {
                        val html = response.body?.string().orEmpty()
                        if (html.contains("__PRELOADED_STATE__")) {
                            val info = extractStripchatStateFromHtml(html)
                            if (info != null && matchesRoom(info, roomName)) return info
                        }
                    }
                }
            } catch (_: Exception) {
                // Retry and fall back to observed URLs/API.
            }
            if (attempt < 2) {
                runCatching { Thread.sleep(300) }
            }
        }
        return null
    }

    private fun resolveStripchatList(
        roomName: String,
        baseUrl: String,
        userAgent: String?,
        pageCookie: String?,
    ): StripchatInfo? {
        for (tag in listOf("girls", "couples", "trans", "men")) {
            val url = "$baseUrl/api/front/v2/models?limit=50&offset=0&primaryTag=$tag"
            val data = fetchJson(url, baseUrl, userAgent, pageCookie) ?: continue
            val blocks = data.optJSONArray("blocks") ?: continue
            for (i in 0 until blocks.length()) {
                val models = blocks.optJSONObject(i)?.optJSONArray("models") ?: continue
                for (j in 0 until models.length()) {
                    val model = models.optJSONObject(j) ?: continue
                    val username = model.optString("username").trim()
                    if (!username.equals(roomName, ignoreCase = true)) continue
                    val modelId = idToString(model.opt("id"))
                    return StripchatInfo(
                        modelId = modelId,
                        username = username,
                        name = model.optString("name").trim(),
                        isLive = model.optBoolean("isLive", false),
                        status = model.optString("status").trim(),
                        hlsStreamHost = "doppiocdn.com",
                    )
                }
            }
        }
        return null
    }

    private fun fetchJson(
        url: String,
        baseUrl: String,
        userAgent: String?,
        pageCookie: String?,
    ): JSONObject? {
        return try {
            val builder =
                Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .header("Referer", "$baseUrl/")
                    .header("Origin", baseUrl)
                    .header("X-Requested-With", "XMLHttpRequest")
            if (!userAgent.isNullOrBlank()) builder.header("User-Agent", userAgent)
            if (!pageCookie.isNullOrBlank()) builder.header("Cookie", pageCookie)
            httpClient.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return null
                val text = response.body?.string().orEmpty()
                if (text.isBlank()) return null
                JSONObject(text)
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private val GENERIC_ROOM_SEGMENTS =
            setOf(
                "live", "models", "model", "cam", "cams", "chat", "content",
                "en", "de", "fr", "es", "it", "pt", "ru", "profile",
                "room", "rooms", "video", "videos", "home", "index",
                "girls", "guys", "couples", "trans", "tags", "tag", "search",
                "top", "new", "apps", "community", "support", "blog", "login",
                "register", "signup", "terms", "privacy", "dmca", "faq", "mobile",
                "download", "affiliate", "become-a-model", "streaming", "tokens",
                "stories", "photos", "categories", "category", "live-cams", "members",
                "pricing", "help", "contact", "about", "api", "embed", "static",
            )
        private val MARKER_REGEX = Regex("__PRELOADED_STATE__\\s*=")
        private val CDN_HOST_REGEX = Regex("^(?:edge|media)-hls\\.(.+)$", RegexOption.IGNORE_CASE)
        private val DOPPIO_BASE_REGEX = Regex("(^|\\.)doppiocdn\\.(?:net|com|org)$", RegexOption.IGNORE_CASE)
        private val CDN_PATH_REGEX =
            Regex("^/hls/([^/]+)/master/[^/]+\\.m3u8$", RegexOption.IGNORE_CASE)
        private val CDN_PATH_FALLBACK_REGEX =
            Regex("^/[^/]+/([^/]+)/[^/]+\\.m3u8$", RegexOption.IGNORE_CASE)
        private val MODEL_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")
        private val HOST_REGEX = Regex("^[A-Za-z0-9.-]+$")

        fun isStripchatPage(url: String?): Boolean {
            val host =
                runCatching { URI(url.orEmpty()).host }
                    .getOrNull()
                    ?.trimEnd('.')
                    ?.lowercase()
                    ?: return false
            return host == "stripchat.com" || host.endsWith(".stripchat.com")
        }

        fun infoFromJson(json: JSONObject?): StripchatInfo? {
            if (json == null) return null
            fun text(name: String): String =
                json.optString(name).takeUnless { it == "null" }.orEmpty().trim()
            return StripchatInfo(
                modelId = text("modelId"),
                streamName = text("streamName"),
                username = text("username"),
                name = text("name"),
                isLive = json.optBoolean("isLive", false),
                status = text("status"),
                hlsStreamHost = text("hlsStreamHost"),
            )
        }

        fun buildMasterUrl(info: StripchatInfo): String? {
            val streamName = info.modelId.trim().ifEmpty { info.streamName.trim() }
            if (streamName.isEmpty()) return null
            var host = info.hlsStreamHost.trim()
            if (
                host.isEmpty() ||
                    !HOST_REGEX.matches(host) ||
                    host.startsWith(".") ||
                    host.endsWith(".") ||
                    host.contains("..")
            ) {
                host = "doppiocdn.com"
            }
            val encoded = URLEncoder.encode(streamName, "UTF-8").replace("+", "%20")
            return "https://edge-hls.$host/hls/$encoded/master/${encoded}_auto.m3u8" +
                "?psch=v2&pkey=${MouflonPlaylistDecoder.DEFAULT_PKEY}&_HLS_msn=1&_HLS_part=0"
        }

        fun parseCdnUrl(url: String?): StripchatInfo? {
            if (url.isNullOrBlank()) return null
            val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
            val host = uri.host ?: return null
            val hostMatch = CDN_HOST_REGEX.find(host) ?: return null
            val baseHost = hostMatch.groupValues[1].lowercase().trimEnd('.')
            if (!DOPPIO_BASE_REGEX.containsMatchIn(baseHost)) return null
            val path = uri.path ?: return null
            val match = CDN_PATH_REGEX.find(path) ?: CDN_PATH_FALLBACK_REGEX.find(path) ?: return null
            val rawId = match.groupValues[1]
            val modelId = runCatching { URLDecoder.decode(rawId, "UTF-8") }.getOrDefault(rawId)
            if (!MODEL_ID_REGEX.matches(modelId)) return null
            return StripchatInfo(
                modelId = modelId,
                isLive = true,
                status = "public",
                hlsStreamHost = baseHost,
            )
        }

        fun extractStripchatStateFromHtml(html: String): StripchatInfo? {
            if (!html.contains("__PRELOADED_STATE__")) return null
            for (match in MARKER_REGEX.findAll(html)) {
                val afterMarker = match.range.last + 1
                val braceIndex = html.indexOf('{', afterMarker)
                if (braceIndex < 0) break
                if (html.substring(afterMarker, braceIndex).trim().isNotEmpty()) continue
                val stateText = extractBalancedJsonAt(html, braceIndex) ?: continue
                try {
                    val info = interpretStripchatState(JSONObject(stateText))
                    if (info != null) return info
                } catch (_: Exception) {
                    // Not the real assignment; keep scanning.
                }
            }
            return null
        }

        private fun interpretStripchatState(state: JSONObject): StripchatInfo? {
            val viewCam = state.optJSONObject("viewCam") ?: return null
            val model = viewCam.optJSONObject("model") ?: return null
            val modelId = idToString(model.opt("id"))
            val config = state.optJSONObject("configV3")
            val initialCommon = config?.optJSONObject("initialCommon")
            val statics = config?.optJSONObject("static")
            fun optionalString(obj: JSONObject?, name: String): String? =
                obj?.optString(name)?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
            val host =
                optionalString(initialCommon, "hlsStreamHost")
                    ?: optionalString(statics, "hlsStreamHost")
                    ?: optionalString(initialCommon, "defaultHlsStreamHost")
                    .orEmpty()
            return StripchatInfo(
                modelId = modelId,
                streamName = viewCam.optString("streamName").trim(),
                username = model.optString("username").trim(),
                name = model.optString("name").trim(),
                isLive = model.optBoolean("isLive", false),
                status = model.optString("status").trim(),
                hlsStreamHost = host,
            )
        }

        private fun extractBalancedJsonAt(text: String, openIndex: Int): String? {
            if (openIndex < 0 || openIndex >= text.length) return null
            val open = text[openIndex]
            if (open != '{' && open != '[') return null
            var depth = 0
            var inString = false
            var escaped = false
            for (index in openIndex until text.length) {
                val ch = text[index]
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (ch == '\\') {
                        escaped = true
                    } else if (ch == '"') {
                        inString = false
                    }
                    continue
                }
                when (ch) {
                    '"' -> inString = true
                    '{', '[' -> depth++
                    '}', ']' -> {
                        depth--
                        if (depth == 0) return text.substring(openIndex, index + 1)
                    }
                }
            }
            return null
        }

        private fun extractRoomName(pageUrl: String): String {
            val uri = runCatching { URI(pageUrl) }.getOrNull() ?: return ""
            val segments =
                uri.path.orEmpty()
                    .split('/')
                    .filter { it.isNotBlank() }
                    .map { segment ->
                        runCatching { URLDecoder.decode(segment, "UTF-8") }.getOrDefault(segment)
                    }
            for (index in segments.lastIndex downTo 0) {
                if (!GENERIC_ROOM_SEGMENTS.contains(segments[index].lowercase())) {
                    return segments[index]
                }
            }
            val query = uri.query.orEmpty()
            if (query.isNotBlank()) {
                for (pair in query.split('&')) {
                    val key = pair.substringBefore('=').lowercase()
                    val value = pair.substringAfter('=', "")
                    if (key in setOf("model", "b", "username", "name", "nick") && value.isNotBlank()) {
                        return runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
                    }
                }
            }
            return ""
        }

        private fun matchesRoom(info: StripchatInfo, roomName: String): Boolean {
            val username = info.username.trim()
            if (username.isEmpty() || roomName.isBlank()) return true
            return username.equals(roomName, ignoreCase = true)
        }

        private fun idToString(value: Any?): String =
            when (value) {
                is Number -> value.toLong().toString()
                is String -> value.trim()
                else -> ""
            }
    }
}
