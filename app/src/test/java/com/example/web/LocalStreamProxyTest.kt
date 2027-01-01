package com.example.web

import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalStreamProxyTest {
    @Test
    fun `proxies and rewrites HLS playlists and segments with upstream headers`() {
        val seenReferer = AtomicReference<String>()
        val seenCookie = AtomicReference<String>()
        val server =
            HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
                createContext("/master.m3u8") { exchange ->
                    seenReferer.set(exchange.requestHeaders.getFirst("Referer"))
                    seenCookie.set(exchange.requestHeaders.getFirst("Cookie"))
                    val body =
                        "#EXTM3U\n#EXTINF:2.0,\nseg.ts\n".toByteArray(Charsets.UTF_8)
                    exchange.responseHeaders.add("Content-Type", "application/vnd.apple.mpegurl")
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.use { it.write(body) }
                }
                createContext("/seg.ts") { exchange ->
                    val body = byteArrayOf(0x47, 0x40, 0x11, 0x10)
                    exchange.responseHeaders.add("Content-Type", "video/mp2t")
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.use { it.write(body) }
                }
                start()
            }
        val proxy = LocalStreamProxy()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val handle =
                proxy.openSession(
                    upstreamUrl = "$baseUrl/master.m3u8",
                    headers =
                        mapOf(
                            "Referer" to "https://stripchat.com/alice",
                            "Origin" to "https://stripchat.com",
                        ),
                    cookie = "sid=1",
                )
            assertNotNull(handle)
            val client = OkHttpClient()
            val playlist =
                client.newCall(Request.Builder().url(handle!!.proxyUrl).build()).execute().use { response ->
                    assertTrue(response.isSuccessful)
                    response.body?.string().orEmpty()
                }
            assertTrue(playlist.contains("${handle.proxyUrl.substringBefore("/proxy/")}/proxy/${handle.token}/$baseUrl/seg.ts"))
            assertTrue(playlist.startsWith("#EXTM3U\n"))
            assertEquals("https://stripchat.com/alice", seenReferer.get())
            assertEquals("sid=1", seenCookie.get())

            val segmentUrl = playlist.lines().first { it.isNotBlank() && !it.startsWith("#") }
            val segment =
                client.newCall(Request.Builder().url(segmentUrl).build()).execute().use { response ->
                    assertTrue(response.isSuccessful)
                    response.body?.bytes()
                }
            assertArrayEquals(byteArrayOf(0x47, 0x40, 0x11, 0x10), segment)
        } finally {
            proxy.close()
            server.stop(0)
        }
    }
}
