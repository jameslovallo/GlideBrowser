package com.example.ui.browser

import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.example.web.UrlUtils
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit

/**
 * Narrow bridge used by BPC's bundled content scripts for cross-origin reads and cookie cleanup.
 * Every call must carry the per-WebView random nonce, which page scripts cannot read.
 */
internal class PaywallNativeBridge(webView: WebView, private val nonce: String) {
    private val webViewRef = WeakReference(webView)
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun fetch(requestNonce: String, requestId: Int, url: String, optionsJson: String) {
        if (requestNonce != nonce) {
            sendResult(requestId, 0, "")
            return
        }
        val target = url.trim()
        if (!UrlUtils.isSafeHttpUrl(target) || !UrlUtils.isSafePublicFetchUrl(target)) {
            sendResult(requestId, 0, "")
            return
        }
        val options =
            runCatching { JSONObject(optionsJson.ifBlank { "{}" }) }.getOrNull()
                ?: JSONObject()
        val method = options.optString("method", "GET").trim().uppercase().ifEmpty { "GET" }
        if (method != "GET" && method != "POST" && method != "HEAD") {
            sendResult(requestId, 0, "")
            return
        }
        val headers = LinkedHashMap<String, String>()
        val rawHeaders = options.optJSONObject("headers")
        if (rawHeaders != null) {
            var count = 0
            val names = rawHeaders.keys()
            while (names.hasNext() && count < 32) {
                val name = names.next().trim()
                val value = rawHeaders.optString(name, "")
                if (
                    isAllowedRequestHeader(name) &&
                        value.length <= 4096 &&
                        !value.contains('\n') &&
                        !value.contains('\r')
                ) {
                    headers[name] = value
                    count++
                }
            }
        }
        val bodyText =
            if (method == "POST" || method == "PUT") options.optString("body", "") else ""
        if (bodyText.length > 512 * 1024) {
            sendResult(requestId, 0, "")
            return
        }
        try {
            val builder = Request.Builder().url(target).header("User-Agent", "GlideBrowser (Android)")
            for ((name, value) in headers) {
                runCatching { builder.header(name, value) }
            }
            if (method == "POST") {
                val contentType =
                    headers.entries
                        .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                        ?.value
                        ?.substringBefore(';')
                        ?.trim()
                        ?: "application/json"
                builder.post(bodyText.toRequestBody(contentType.toMediaTypeOrNull()))
            } else if (method == "HEAD") {
                builder.head()
            } else {
                builder.get()
            }
            client.newCall(builder.build()).enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        sendResult(requestId, 0, "")
                    }

                    override fun onResponse(call: Call, response: Response) {
                        response.use { res ->
                            val length = res.body?.contentLength() ?: -1L
                            if (length > MAX_RESPONSE_BYTES) {
                                sendResult(requestId, res.code, "")
                                return
                            }
                            val text =
                                runCatching {
                                        res.body?.byteStream()?.use { input ->
                                            val out = ByteArrayOutputStream()
                                            val buffer = ByteArray(8192)
                                            var total = 0
                                            while (true) {
                                                val read = input.read(buffer)
                                                if (read == -1) break
                                                total += read
                                                if (total > MAX_RESPONSE_BYTES) {
                                                    return@use ""
                                                }
                                                out.write(buffer, 0, read)
                                            }
                                            out.toString(Charsets.UTF_8.name())
                                        } ?: ""
                                    }
                                    .getOrElse { "" }
                            sendResult(requestId, res.code, text)
                        }
                    }
                }
            )
        } catch (_: Exception) {
            sendResult(requestId, 0, "")
        }
    }

    @JavascriptInterface
    fun clearCookies(requestNonce: String, rawDomain: String) {
        if (requestNonce != nonce) return
        val domain =
            rawDomain.trim().lowercase().removePrefix("www.").trimEnd('.')
        if (
            domain.isEmpty() ||
                domain.length > 253 ||
                !domain.matches(Regex("""[a-z0-9.-]+""")) ||
                !domain.contains('.')
        ) {
            return
        }
        mainHandler.post {
            val cookieManager = CookieManager.getInstance()
            val hosts = listOf(domain, "www.$domain").distinct()
            for (host in hosts) {
                for (scheme in listOf("https", "http")) {
                    val origin = "$scheme://$host/"
                    val names =
                        cookieManager
                            .getCookie(origin)
                            .orEmpty()
                            .split(';')
                            .mapNotNull { part ->
                                part.substringBefore('=').trim().takeIf { it.isNotEmpty() }
                            }
                            .distinct()
                    if (names.isEmpty()) continue
                    val domains = listOf(host, ".$host").distinct()
                    for (name in names) {
                        val expired =
                            "$name=; Max-Age=0; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/"
                        runCatching { cookieManager.setCookie(origin, expired) }
                        for (cookieDomain in domains) {
                            runCatching {
                                cookieManager.setCookie(origin, "$expired; domain=$cookieDomain")
                            }
                        }
                    }
                }
            }
            runCatching { cookieManager.flush() }
        }
    }

    private fun sendResult(requestId: Int, status: Int, body: String) {
        val view = webViewRef.get() ?: return
        val js =
            "(function(){try{if(window.__glidePaywallFetchResult){" +
                "window.__glidePaywallFetchResult(" +
                JSONObject.quote(nonce) +
                "," +
                requestId +
                "," +
                status +
                "," +
                JSONObject.quote(body) +
                ");}}catch(e){}})();"
        view.post { runCatching { view.evaluateJavascript(js, null) } }
    }

    private fun isAllowedRequestHeader(name: String): Boolean {
        if (name.isEmpty() || name.length > 128) return false
        if (!name.matches(Regex("""[A-Za-z0-9!#${'$'}%&'*+.^_`|~-]+"""))) return false
        return name.lowercase() !in
            setOf(
                "host",
                "content-length",
                "connection",
                "transfer-encoding",
                "upgrade",
                "cookie",
                "origin",
                "referer",
            )
    }

    private companion object {
        const val MAX_RESPONSE_BYTES = 8 * 1024 * 1024
        val client: OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .callTimeout(45, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
    }
}
