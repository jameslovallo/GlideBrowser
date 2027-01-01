package com.example.web

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

data class ProxySessionHandle(
    val token: String,
    val proxyUrl: String,
)

/**
 * Small localhost HTTP proxy used for protected HLS streams such as Stripchat.
 * It attaches captured headers/cookies upstream, rewrites playlists (including
 * Stripchat's `#EXT-X-MOUFLON` tags) so every variant, key, and segment also loads
 * through this proxy, and streams the media back to ExoPlayer.
 *
 * Ported from SideHos's StreamProxy and ProxyUrlBuilder.
 */
class LocalStreamProxy {
    private data class ProxySession(
        val token: String,
        val initialHost: String,
        val headers: Map<String, String>,
        val cookie: String?,
    )

    private val httpClient =
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessions = ConcurrentHashMap<String, ProxySession>()
    private val startLock = Any()

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var listeningPort: Int = 0

    /**
     * Starts the proxy if needed and registers one upstream session. [headers] should
     * already be sanitized. Returns null when the server cannot bind or the URL is invalid.
     */
    fun openSession(
        upstreamUrl: String,
        headers: Map<String, String>,
        cookie: String? = null,
    ): ProxySessionHandle? {
        val target = runCatching { URI(upstreamUrl) }.getOrNull() ?: return null
        if (!isHttpUri(target)) return null
        val port = ensureStarted() ?: return null
        val token = UUID.randomUUID().toString().replace("-", "")
        val cleanHeaders = LinkedHashMap<String, String>()
        for ((name, value) in headers) {
            val cleanName = name.trim()
            if (cleanName.isEmpty() || cleanName.contains(':') || cleanName.contains('\r') || cleanName.contains('\n')) {
                continue
            }
            if (value.contains('\r') || value.contains('\n')) continue
            cleanHeaders[cleanName] = value
        }
        val session =
            ProxySession(
                token = token,
                initialHost = target.host.orEmpty().lowercase(),
                headers = cleanHeaders,
                cookie = cookie?.takeIf { it.isNotBlank() },
            )
        sessions[token] = session
        return ProxySessionHandle(token, buildProxyUrl(port, token, target))
    }

    fun releaseSession(token: String?) {
        if (!token.isNullOrBlank()) sessions.remove(token)
    }

    fun close() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        listeningPort = 0
        sessions.clear()
        scope.cancel()
        runCatching { httpClient.connectionPool.evictAll() }
        runCatching { httpClient.dispatcher.executorService.shutdown() }
    }

    private fun ensureStarted(): Int? =
        synchronized(startLock) {
            val existing = serverSocket
            if (existing != null && !existing.isClosed && listeningPort > 0) {
                return listeningPort
            }
            try {
                val socket = ServerSocket()
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 50)
                serverSocket = socket
                listeningPort = socket.localPort
                scope.launch { acceptLoop(socket) }
                listeningPort
            } catch (_: Exception) {
                null
            }
        }

    private fun acceptLoop(socket: ServerSocket) {
        try {
            while (!socket.isClosed) {
                val client = socket.accept()
                scope.launch { handleClient(client) }
            }
        } catch (_: Exception) {
            // Server socket closed.
        }
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.use { client ->
                client.soTimeout = 30_000
                val input = BufferedInputStream(client.getInputStream())
                val requestLine = readLine(input)?.trim().orEmpty()
                if (requestLine.isEmpty()) return
                val parts = requestLine.split(Regex("\\s+"), limit = 3)
                if (parts.size < 2) {
                    sendError(client, 400)
                    return
                }
                val method = parts[0].uppercase()
                val rawTarget = parts[1]
                var rangeHeader: String? = null
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon <= 0) continue
                    val name = line.substring(0, colon).trim().lowercase()
                    val value = line.substring(colon + 1).trim()
                    if (name == "range") rangeHeader = value
                }
                if (!rawTarget.startsWith("/proxy/")) {
                    sendError(client, 400)
                    return
                }
                val rest = rawTarget.removePrefix("/proxy/")
                val slash = rest.indexOf('/')
                if (slash <= 0) {
                    sendError(client, 400)
                    return
                }
                val token = rest.substring(0, slash)
                val targetText = rest.substring(slash + 1)
                val session = sessions[token]
                if (session == null) {
                    sendError(client, 403)
                    return
                }
                val targetUri = runCatching { URI(targetText) }.getOrNull()
                if (targetUri == null || !isHttpUri(targetUri)) {
                    sendError(client, 400)
                    return
                }
                if (method != "GET" && method != "HEAD") {
                    sendError(client, 405)
                    return
                }
                val output = BufferedOutputStream(client.getOutputStream())
                handleUpstream(session, targetUri, method, rangeHeader, output)
                runCatching { output.flush() }
            }
        } catch (_: Exception) {
            runCatching { socket.close() }
        }
    }

    private fun handleUpstream(
        session: ProxySession,
        targetUri: URI,
        method: String,
        rangeHeader: String?,
        output: BufferedOutputStream,
    ) {
        var currentUri = stripFragment(targetUri)
        var currentMethod = method
        var redirects = 0
        while (true) {
            val response =
                try {
                    executeUpstream(session, currentUri, currentMethod, rangeHeader)
                } catch (_: Exception) {
                    sendError(output, 502)
                    return
                }
            if (isRedirect(response.code)) {
                val location = response.header("Location")
                val next =
                    if (location != null && redirects < MAX_REDIRECTS) {
                        runCatching { currentUri.resolve(location) }.getOrNull()
                    } else {
                        null
                    }
                if (next != null && isHttpUri(next)) {
                    val switchToGet = response.code == 303 && currentMethod != "HEAD"
                    response.close()
                    currentUri = stripFragment(next)
                    if (switchToGet) currentMethod = "GET"
                    redirects++
                    continue
                }
                response.close()
                sendError(output, 502)
                return
            }
            response.use { resp ->
                try {
                    val contentType = resp.header("Content-Type")
                    if (resp.isSuccessful && currentMethod != "HEAD" && looksLikeHls(currentUri, contentType)) {
                        val bytes = resp.body?.bytes() ?: ByteArray(0)
                        val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
                        if (text.contains("#EXTM3U")) {
                            val port = listeningPort
                            val rewritten =
                                HlsPlaylistRewriter.rewrite(text, currentUri) { uri ->
                                    buildProxyUrl(port, session.token, uri)
                                }
                            sendBytes(
                                output,
                                resp.code,
                                "application/vnd.apple.mpegurl; charset=utf-8",
                                rewritten.toByteArray(Charsets.UTF_8),
                                listOf("Cache-Control" to "no-store, no-cache, must-revalidate"),
                            )
                        } else {
                            sendBytes(
                                output,
                                resp.code,
                                contentType,
                                bytes,
                                forwardedHeaders(resp),
                            )
                        }
                    } else {
                        sendUpstreamResponse(output, resp, currentMethod)
                    }
                } catch (_: Exception) {
                    // Client disconnected or stream ended; nothing more to send.
                }
            }
            return
        }
    }

    private fun executeUpstream(
        session: ProxySession,
        uri: URI,
        method: String,
        rangeHeader: String?,
    ): Response {
        val builder = Request.Builder().url(uri.toString())
        val targetHost = uri.host.orEmpty().lowercase()
        var hasAccept = false
        for ((name, value) in session.headers) {
            val lower = name.lowercase()
            if (lower == "cookie" || lower == "range" || lower == "host" || lower == "connection" ||
                lower == "content-length" || lower == "transfer-encoding"
            ) {
                continue
            }
            if (lower == "authorization" && !isSameSiteOrSubdomain(session.initialHost, targetHost)) {
                continue
            }
            if (lower == "accept") hasAccept = true
            builder.header(name, value)
        }
        if (!hasAccept) builder.header("Accept", "*/*")
        if (session.cookie != null && isSameSiteOrSubdomain(session.initialHost, targetHost)) {
            builder.header("Cookie", session.cookie)
        }
        if (!rangeHeader.isNullOrBlank() && method != "HEAD") {
            builder.header("Range", rangeHeader.trim())
        }
        return httpClient.newCall(builder.build()).execute()
    }

    private fun sendBytes(
        output: BufferedOutputStream,
        status: Int,
        contentType: String?,
        bytes: ByteArray,
        extraHeaders: List<Pair<String, String>>,
    ) {
        val header = StringBuilder()
        header.append("HTTP/1.1 ").append(status).append(' ').append(reasonPhrase(status)).append("\r\n")
        if (!contentType.isNullOrBlank()) header.append("Content-Type: ").append(contentType).append("\r\n")
        for ((name, value) in extraHeaders) {
            if (name.equals("Content-Length", true) ||
                name.equals("Content-Type", true) ||
                name.equals("Connection", true) ||
                name.equals("Transfer-Encoding", true)
            ) {
                continue
            }
            header.append(name).append(": ").append(value).append("\r\n")
        }
        header.append("Content-Length: ").append(bytes.size).append("\r\n")
        header.append("Connection: close\r\n\r\n")
        output.write(header.toString().toByteArray(Charsets.ISO_8859_1))
        output.write(bytes)
        output.flush()
    }

    private fun sendUpstreamResponse(output: BufferedOutputStream, response: Response, method: String) {
        val header = StringBuilder()
        header.append("HTTP/1.1 ").append(response.code).append(' ').append(reasonPhrase(response.code)).append("\r\n")
        response.header("Content-Type")?.let { header.append("Content-Type: ").append(it).append("\r\n") }
        for (name in FORWARDED_RESPONSE_HEADERS) {
            if (name.equals("Content-Length", true)) continue
            response.header(name)?.let { header.append(name).append(": ").append(it).append("\r\n") }
        }
        val body = response.body
        val contentLength =
            response.header("Content-Length")?.toLongOrNull()
                ?: body?.contentLength()?.takeIf { it >= 0L }
                ?: -1L
        val sendBody = method != "HEAD"
        val chunked = sendBody && contentLength < 0L
        if (contentLength >= 0L) {
            header.append("Content-Length: ").append(contentLength).append("\r\n")
        } else if (chunked) {
            header.append("Transfer-Encoding: chunked\r\n")
        }
        header.append("Connection: close\r\n\r\n")
        output.write(header.toString().toByteArray(Charsets.ISO_8859_1))

        val stream = body?.byteStream()
        if (!sendBody || stream == null) {
            output.flush()
            return
        }
        val input = stream
        val buffer = ByteArray(16 * 1024)
        if (chunked) {
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                output.write(Integer.toHexString(read).toByteArray(Charsets.ISO_8859_1))
                output.write(CRLF)
                output.write(buffer, 0, read)
                output.write(CRLF)
            }
            output.write("0\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        } else {
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                output.write(buffer, 0, read)
            }
        }
        output.flush()
    }

    private fun sendError(client: Socket, status: Int) {
        runCatching {
            val output = BufferedOutputStream(client.getOutputStream())
            val message = reasonPhrase(status)
            sendBytes(
                output,
                status,
                "text/plain; charset=utf-8",
                message.toByteArray(Charsets.UTF_8),
                emptyList(),
            )
        }
    }

    private fun sendError(output: BufferedOutputStream, status: Int) {
        val message = reasonPhrase(status)
        sendBytes(
            output,
            status,
            "text/plain; charset=utf-8",
            message.toByteArray(Charsets.UTF_8),
            emptyList(),
        )
    }

    private fun forwardedHeaders(response: Response): List<Pair<String, String>> =
        FORWARDED_RESPONSE_HEADERS.mapNotNull { name ->
            response.header(name)?.let { name to it }
        }

    private fun looksLikeHls(uri: URI, contentType: String?): Boolean {
        val mediaType = contentType?.substringBefore(';')?.trim()?.lowercase()
        if (mediaType != null && mediaType in HLS_CONTENT_TYPES) return true
        val path = uri.path?.lowercase() ?: return false
        return path.endsWith(".m3u8") || path.endsWith(".m3u")
    }

    private fun buildProxyUrl(port: Int, token: String, target: URI): String {
        val clean = stripFragment(target).toASCIIString()
        return "http://127.0.0.1:$port/proxy/$token/$clean"
    }

    private fun stripFragment(uri: URI): URI {
        val text = uri.toString()
        val hash = text.indexOf('#')
        return if (hash < 0) uri else runCatching { URI(text.substring(0, hash)) }.getOrDefault(uri)
    }

    private fun isHttpUri(uri: URI): Boolean {
        val scheme = uri.scheme?.lowercase()
        return (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
    }

    private fun isRedirect(code: Int): Boolean =
        code == 301 || code == 302 || code == 303 || code == 307 || code == 308

    private fun isSameSiteOrSubdomain(originalHost: String, targetHost: String): Boolean {
        val a = originalHost.trimEnd('.').lowercase()
        val b = targetHost.trimEnd('.').lowercase()
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        return b.endsWith(".$a") || a.endsWith(".$b")
    }

    private fun readLine(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        var seenAny = false
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (seenAny) out.toString(Charsets.ISO_8859_1.name()) else null
            }
            seenAny = true
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
        }
        return out.toString(Charsets.ISO_8859_1.name())
    }

    private fun reasonPhrase(code: Int): String =
        when (code) {
            200 -> "OK"
            201 -> "Created"
            204 -> "No Content"
            206 -> "Partial Content"
            301 -> "Moved Permanently"
            302 -> "Found"
            303 -> "See Other"
            304 -> "Not Modified"
            307 -> "Temporary Redirect"
            308 -> "Permanent Redirect"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            416 -> "Range Not Satisfiable"
            429 -> "Too Many Requests"
            500 -> "Internal Server Error"
            502 -> "Bad Gateway"
            503 -> "Service Unavailable"
            504 -> "Gateway Timeout"
            else -> "Response"
        }

    companion object {
        private const val MAX_REDIRECTS = 5
        private val CRLF = "\r\n".toByteArray(Charsets.ISO_8859_1)
        private val HLS_CONTENT_TYPES =
            setOf(
                "application/vnd.apple.mpegurl",
                "application/x-mpegurl",
                "application/mpegurl",
                "audio/mpegurl",
                "audio/x-mpegurl",
                "vnd.apple.mpegurl",
            )
        private val FORWARDED_RESPONSE_HEADERS =
            listOf(
                "Content-Range",
                "Accept-Ranges",
                "Last-Modified",
                "ETag",
                "Cache-Control",
                "Expires",
                "Content-Disposition",
                "Content-Language",
            )
    }
}
