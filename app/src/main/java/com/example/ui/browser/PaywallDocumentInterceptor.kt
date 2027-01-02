package com.example.ui.browser

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.example.web.UrlUtils
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/**
 * Applies BPC's block_js_inline rule: downloads matching HTML documents, replaces the page's
 * Content-Security-Policy with `script-src *;` (which blocks inline scripts), and returns the
 * document to WebView with the same headers and body.
 */
internal class PaywallDocumentInterceptor {
    fun intercept(
        request: WebResourceRequest,
        headers: Map<String, String>,
        stripCookies: Boolean,
        blockInlineScripts: Boolean,
    ): WebResourceResponse? {
        val method = request.method.orEmpty()
        if (!method.equals("GET", ignoreCase = true)) return null
        val url = request.url?.toString() ?: return null
        if (!UrlUtils.isSafeHttpUrl(url) || !UrlUtils.isSafePublicFetchUrl(url)) return null
        val incoming = request.requestHeaders.orEmpty()
        val accept =
            incoming.entries.firstOrNull { it.key.equals("Accept", ignoreCase = true) }?.value.orEmpty()
        if (accept.isNotEmpty() && !accept.contains("html", ignoreCase = true)) return null

        val headerNamesLower = headers.keys.map { it.lowercase() }.toSet()
        val builder = Request.Builder().url(url).get()
        for ((name, value) in incoming) {
            val lower = name.lowercase()
            if (lower in SKIP_INCOMING_HEADERS || lower in headerNamesLower) continue
            runCatching { builder.header(name, value) }
        }
        if (!stripCookies) {
            val cookies = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
            if (!cookies.isNullOrBlank()) builder.header("Cookie", cookies)
        }
        for ((name, value) in headers) {
            runCatching { builder.header(name, value) }
        }
        return try {
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return null
                val contentType = response.header("Content-Type").orEmpty()
                if (!contentType.contains("html", ignoreCase = true)) return null
                val declaredLength = response.body?.contentLength() ?: -1L
                if (declaredLength > MAX_DOCUMENT_BYTES) return null
                val bytes =
                    response.body?.byteStream()?.use { input ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            total += read
                            if (total > MAX_DOCUMENT_BYTES) return null
                            out.write(buffer, 0, read)
                        }
                        out.toByteArray()
                    } ?: ByteArray(0)
                val cookieManager = CookieManager.getInstance()
                for (setCookie in response.headers("Set-Cookie")) {
                    runCatching { cookieManager.setCookie(url, setCookie) }
                }
                runCatching { cookieManager.flush() }
                val responseHeaders = HashMap<String, String>()
                for (index in 0 until response.headers.size) {
                    val name = response.headers.name(index)
                    val value = response.headers.value(index)
                    val lower = name.lowercase()
                    if (lower in SKIP_RESPONSE_HEADERS) continue
                    if (blockInlineScripts && lower.startsWith("content-security-policy")) continue
                    responseHeaders[name] = value
                }
                if (blockInlineScripts) {
                    responseHeaders["Content-Security-Policy"] = "script-src *;"
                }
                val mime =
                    contentType.substringBefore(';').trim().lowercase().ifEmpty { "text/html" }
                val charset = extractCharset(contentType)
                WebResourceResponse(
                    mime,
                    charset,
                    response.code,
                    response.message.ifBlank { "OK" },
                    responseHeaders,
                    ByteArrayInputStream(bytes),
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractCharset(contentType: String): String? {
        val match =
            Regex("""charset\s*=\s*["']?([^;"'\s]+)""", RegexOption.IGNORE_CASE)
                .find(contentType)
        return match?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private companion object {
        const val MAX_DOCUMENT_BYTES = 8 * 1024 * 1024
        val SKIP_INCOMING_HEADERS =
            setOf(
                "host",
                "connection",
                "content-length",
                "cookie",
                "accept-encoding",
                "transfer-encoding",
                "upgrade",
            )
        val SKIP_RESPONSE_HEADERS =
            setOf(
                "content-encoding",
                "content-length",
                "transfer-encoding",
                "connection",
                "keep-alive",
                "set-cookie",
            )
        val client: OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .callTimeout(60, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
    }
}
