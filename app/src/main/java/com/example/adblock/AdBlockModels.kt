package com.example.adblock

import java.util.concurrent.ConcurrentHashMap

/** Selectable automatic update intervals, in hours. */
val UPDATE_INTERVAL_OPTIONS = listOf(6, 12, 24, 168)

data class AdBlockUiState(
    val adBlockEnabled: Boolean = true,
    val cookieAutoAccept: Boolean = true,
    val paywallBypassEnabled: Boolean = false,
    val autoUpdateEnabled: Boolean = true,
    val updateIntervalHours: Int = 24,
    val isUpdating: Boolean = false,
    val lastUpdatedMillis: Long = 0L,
    val lastUpdateHadErrors: Boolean = false,
    val networkRuleCount: Int = 0,
    val cosmeticRuleCount: Int = 0,
    val paywallRuleCount: Int = 0,
    val isRulesReady: Boolean = false,
    val enabledFilterListIds: Set<String> = DEFAULT_FILTER_SOURCES.map { it.id }.toSet(),
)

/** Snapshot of the current settings and compiled rules, read from WebView IO threads. */
class AdBlockSnapshot internal constructor(
    val adBlockEnabled: Boolean,
    val cookieAutoAcceptEnabled: Boolean,
    val paywallBypassEnabled: Boolean,
    private val adEngine: FilterEngine,
    private val cookieEngine: FilterEngine,
    private val paywallEngine: BypassPaywallsEngine,
) {
    private val cssCache = ConcurrentHashMap<String, String>()

    val isActive: Boolean
        get() = adBlockEnabled || cookieAutoAcceptEnabled || paywallBypassEnabled

    fun shouldBlock(
        url: String,
        pageUrl: String?,
        type: RequestType,
        adBlock: Boolean = adBlockEnabled,
        cookieAutoAccept: Boolean = cookieAutoAcceptEnabled,
        paywallBypass: Boolean = paywallBypassEnabled,
    ): Boolean {
        if ((!adBlock && !cookieAutoAccept && !paywallBypass) || type == RequestType.DOCUMENT) {
            return false
        }
        if (adBlock && adEngine.shouldBlock(url, pageUrl, type)) return true
        if (cookieAutoAccept && cookieEngine.shouldBlock(url, pageUrl, type)) return true
        if (paywallBypass && paywallEngine.shouldBlock(url, pageUrl, type)) return true
        return false
    }

    fun cosmeticCss(
        pageUrl: String?,
        adBlock: Boolean = adBlockEnabled,
        cookieAutoAccept: Boolean = cookieAutoAcceptEnabled,
        paywallBypass: Boolean = paywallBypassEnabled,
    ): String {
        if (pageUrl.isNullOrBlank() || (!adBlock && !cookieAutoAccept && !paywallBypass)) {
            return ""
        }
        val key = pageUrl.substringBefore('#')
        val cacheKey =
            "${if (adBlock) '1' else '0'}${if (cookieAutoAccept) '1' else '0'}" +
                "${if (paywallBypass) '1' else '0'}|$key"
        cssCache[cacheKey]?.let { return it }
        val sb = StringBuilder()
        if (adBlock) sb.append(adEngine.cosmeticCss(pageUrl))
        if (cookieAutoAccept) sb.append(cookieEngine.cosmeticCss(pageUrl))
        if (paywallBypass) sb.append(paywallEngine.cosmeticCss(pageUrl))
        val css = sb.toString()
        if (cssCache.size > 96) cssCache.clear()
        cssCache[cacheKey] = css
        return css
    }

    internal fun paywallScriptFor(
        pageUrl: String?,
        runtimeForLocale: ((String) -> String)? = null,
        bridgeNonce: String? = null,
        paywallBypass: Boolean = paywallBypassEnabled,
    ): String? {
        if (!paywallBypass || pageUrl.isNullOrBlank()) return null
        return paywallEngine.pageScript(pageUrl, runtimeForLocale, bridgeNonce)
    }

    internal fun paywallHeadersFor(
        requestUrl: String?,
        paywallBypass: Boolean = paywallBypassEnabled,
    ): Map<String, String> {
        if (!paywallBypass || requestUrl.isNullOrBlank()) return emptyMap()
        return paywallEngine.headersForRequest(requestUrl)
    }

    internal fun paywallShouldStripCookies(
        pageUrl: String?,
        paywallBypass: Boolean = paywallBypassEnabled,
    ): Boolean {
        if (!paywallBypass || pageUrl.isNullOrBlank()) return false
        return paywallEngine.shouldStripRequestCookies(pageUrl)
    }

    internal fun paywallShouldBlockInlineScripts(
        pageUrl: String?,
        paywallBypass: Boolean = paywallBypassEnabled,
    ): Boolean {
        if (!paywallBypass || pageUrl.isNullOrBlank()) return false
        return paywallEngine.shouldBlockInlineScripts(pageUrl)
    }

    internal fun paywallCookiePolicyFor(
        pageUrl: String?,
        paywallBypass: Boolean = paywallBypassEnabled,
    ): PaywallCookiePolicy? {
        if (!paywallBypass || pageUrl.isNullOrBlank()) return null
        return paywallEngine.cookiePolicy(pageUrl)
    }

    fun shouldAutoAcceptCookies(
        pageUrl: String?,
        adBlock: Boolean = adBlockEnabled,
        cookieAutoAccept: Boolean = cookieAutoAcceptEnabled,
    ): Boolean {
        if (!cookieAutoAccept || pageUrl.isNullOrBlank()) return false
        if (cookieEngine.pagePolicy(pageUrl).allowAll) return false
        if (adBlock && adEngine.pagePolicy(pageUrl).allowAll) return false
        return true
    }
}

/** Infers the request type from headers and the URL path because WebView does not report it. */
fun inferRequestType(url: String, headers: Map<String, String>?): RequestType {
    val lowerUrl = url.lowercase()
    if (lowerUrl.startsWith("ws://") || lowerUrl.startsWith("wss://")) {
        return RequestType.WEBSOCKET
    }
    var accept = ""
    if (headers != null) {
        for ((name, value) in headers) {
            if (name.equals("Accept", ignoreCase = true)) {
                accept = value.lowercase()
                break
            }
        }
    }
    val path = lowerUrl.substringBefore('?').substringBefore('#')
    if (accept.startsWith("image/") || accept.contains("image/")) return RequestType.IMAGE
    if (accept.contains("text/css")) return RequestType.STYLESHEET
    if (accept.contains("text/html") || accept.contains("application/xhtml")) {
        return RequestType.SUBDOCUMENT
    }
    if (accept.contains("font/")) return RequestType.FONT
    if (accept.contains("javascript")) return RequestType.SCRIPT
    if (accept.contains("video/") || accept.contains("audio/")) return RequestType.MEDIA
    if (accept.contains("application/json") || accept.contains("text/json")) return RequestType.XHR
    if (path.endsWith(".js") || path.endsWith(".mjs")) return RequestType.SCRIPT
    if (path.endsWith(".css")) return RequestType.STYLESHEET
    if (
        path.endsWith(".png") ||
            path.endsWith(".jpg") ||
            path.endsWith(".jpeg") ||
            path.endsWith(".gif") ||
            path.endsWith(".webp") ||
            path.endsWith(".svg") ||
            path.endsWith(".ico") ||
            path.endsWith(".avif")
    ) {
        return RequestType.IMAGE
    }
    if (
        path.endsWith(".woff") ||
            path.endsWith(".woff2") ||
            path.endsWith(".ttf") ||
            path.endsWith(".otf") ||
            path.endsWith(".eot")
    ) {
        return RequestType.FONT
    }
    if (
        path.endsWith(".mp4") ||
            path.endsWith(".webm") ||
            path.endsWith(".mp3") ||
            path.endsWith(".m4a") ||
            path.endsWith(".ogg") ||
            path.endsWith(".m3u8") ||
            path.endsWith(".mpd")
    ) {
        return RequestType.MEDIA
    }
    if (path.endsWith(".html") || path.endsWith(".htm")) return RequestType.SUBDOCUMENT
    if (path.endsWith(".json")) return RequestType.XHR
    return RequestType.UNKNOWN
}
