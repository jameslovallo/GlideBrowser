package com.example.web

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StripchatStreamProxyTest {
    private val proxyPrefix = "http://127.0.0.1:47831/proxy/tok/"
    private fun map(uri: URI): String = proxyPrefix + uri.toASCIIString()

    @Test
    fun `rewrites MOUFLON media playlist and decrypts segment paths`() {
        val playlist =
            listOf(
                "#EXTM3U",
                "#EXT-X-VERSION:6",
                "#EXT-X-MOUFLON:PSCH:v2:Fq6m2TO2ZeBkRPm9",
                "#EXT-X-TARGETDURATION:2",
                "#EXT-X-MEDIA-SEQUENCE:1028",
                "#EXT-X-MAP:URI=\"https://media-hls.doppiocdn.net/b-hls-28/296988889/296988889_init_OftM92sVyYFsLlVs.mp4\"",
                "#EXTINF:1.998,",
                "#EXT-X-MOUFLON:URI:https://media-hls.doppiocdn.net/b-hls-28/296988889/296988889_1028_QzMc9HgYHQ89gN5LIIBLnC_1798196809.mp4",
                "https://media-hls.doppiocdn.net/b-hls-28/media.mp4",
                "#EXTINF:1.960,",
                "#EXT-X-MOUFLON:URI:https://media-hls.doppiocdn.net/b-hls-28/296988889/296988889_1007_QvEgubsolEeRld1LqAInlF_1798196767.mp4",
                "https://media-hls.doppiocdn.net/b-hls-28/media.mp4",
                "",
            ).joinToString("\n")
        val baseUri =
            URI("https://media-hls.doppiocdn.net/b-hls-28/296988889/296988889.m3u8?psch=v2&pkey=Fq6m2TO2ZeBkRPm9")

        val result = HlsPlaylistRewriter.rewrite(playlist, baseUri, ::map)

        val expected =
            listOf(
                "#EXTM3U",
                "#EXT-X-VERSION:6",
                "#EXT-X-TARGETDURATION:2",
                "#EXT-X-MEDIA-SEQUENCE:1028",
                "#EXT-X-MAP:URI=\"${proxyPrefix}https://media-hls.doppiocdn.net/b-hls-28/296988889/296988889_init_OftM92sVyYFsLlVs.mp4\"",
                "#EXTINF:1.998,",
                "${proxyPrefix}https://media-hls.doppiocdn.net/b-hls-28/296988889/296988889_1028_iGSRniroz3jU7UjD_1798196809.mp4",
                "#EXTINF:1.960,",
                "${proxyPrefix}https://media-hls.doppiocdn.net/b-hls-28/296988889/296988889_1007_ulZpNe24XaFYFjb4_1798196767.mp4",
                "",
            ).joinToString("\n")
        assertEquals(expected, result)
        assertFalse(result.contains("MOUFLON"))
        assertFalse(result.contains("/media.mp4"))
    }

    @Test
    fun `rewrites master variants and relative references`() {
        val playlist =
            listOf(
                "#EXTM3U",
                "#EXT-X-STREAM-INF:BANDWIDTH=224153,RESOLUTION=1280x720",
                "https://media-hls.doppiocdn.net/b-hls-28/296988889/296988889.m3u8?psch=v2&pkey=Fq6m2TO2ZeBkRPm9",
                "#EXT-X-KEY:METHOD=AES-128,URI=\"keys/key.bin\"",
                "seg-1.ts",
                "",
            ).joinToString("\n")
        val baseUri = URI("https://edge-hls.doppiocdn.net/hls/296988889/master/296988889_auto.m3u8")

        val result = HlsPlaylistRewriter.rewrite(playlist, baseUri, ::map)

        assertTrue(
            result.contains(
                "${proxyPrefix}https://media-hls.doppiocdn.net/b-hls-28/296988889/296988889.m3u8?psch=v2&pkey=Fq6m2TO2ZeBkRPm9",
            ),
        )
        assertTrue(
            result.contains(
                "#EXT-X-KEY:METHOD=AES-128,URI=\"${proxyPrefix}https://edge-hls.doppiocdn.net/hls/296988889/master/keys/key.bin\"",
            ),
        )
        assertTrue(
            result.contains(
                "\n${proxyPrefix}https://edge-hls.doppiocdn.net/hls/296988889/master/seg-1.ts",
            ),
        )
    }

    @Test
    fun `resolves Stripchat CDN URLs and builds the canonical master URL`() {
        val info =
            StripchatStreamResolver.parseCdnUrl(
                "https://edge-hls.doppiocdn.com/hls/296988889/master/296988889_auto.m3u8?token=abc",
            )
        assertNotNull(info)
        assertEquals("296988889", info?.modelId)
        assertEquals("doppiocdn.com", info?.hlsStreamHost)
        assertEquals(
            "https://edge-hls.doppiocdn.com/hls/296988889/master/296988889_auto.m3u8" +
                "?psch=v2&pkey=${MouflonPlaylistDecoder.DEFAULT_PKEY}&_HLS_msn=1&_HLS_part=0",
            StripchatStreamResolver.buildMasterUrl(info!!),
        )
    }

    @Test
    fun `extracts Stripchat state matching the room`() {
        val html =
            "<script>window.__PRELOADED_STATE__ = " +
                "{\"viewCam\":{\"streamName\":\"296988889\",\"model\":{\"id\":296988889," +
                "\"username\":\"alice\",\"name\":\"Alice\",\"isLive\":true,\"status\":\"public\"}}," +
                "\"configV3\":{\"initialCommon\":{\"hlsStreamHost\":\"doppiocdn.com\"}}};</script>"
        val info = StripchatStreamResolver.extractStripchatStateFromHtml(html)
        assertNotNull(info)
        assertEquals("296988889", info?.modelId)
        assertEquals("alice", info?.username)
        assertEquals("doppiocdn.com", info?.hlsStreamHost)
        assertTrue(info?.isLive == true)
        assertTrue(StripchatStreamResolver.isStripchatPage("https://stripchat.com/alice"))
    }
}
