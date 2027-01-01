package com.example.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaStreamDetectorTest {

    @Test
    fun `classifies HLS DASH and progressive URLs`() {
        assertEquals(
            MediaStreamKind.HLS,
            MediaStreamDetector.classifyUrl("https://cdn.example.com/live/master.m3u8?token=abc"),
        )
        assertEquals(
            MediaStreamKind.DASH,
            MediaStreamDetector.classifyUrl("https://cdn.example.com/movie/manifest.mpd"),
        )
        assertEquals(
            MediaStreamKind.PROGRESSIVE,
            MediaStreamDetector.classifyUrl("https://cdn.example.com/video/clip.mp4"),
        )
    }

    @Test
    fun `ignores segments noise playlists and non-https URLs`() {
        assertNull(MediaStreamDetector.classifyUrl("https://cdn.example.com/live/segment-1.ts"))
        assertNull(MediaStreamDetector.classifyUrl("https://cdn.example.com/video/init.mp4"))
        assertNull(MediaStreamDetector.classifyUrl("https://cdn.example.com/video/seg-12.mp4"))
        assertNull(MediaStreamDetector.classifyUrl("https://cdn.example.com/live/ping.m3u8"))
        assertNull(MediaStreamDetector.classifyUrl("http://cdn.example.com/video/clip.mp4"))
        assertNull(MediaStreamDetector.classifyUrl("blob:https://example.com/uuid"))
        assertNull(MediaStreamDetector.classifyUrl("https://cdn.example.com/app.js"))
    }

    @Test
    fun `classifies extensionless requests from headers and query hints`() {
        assertEquals(
            MediaStreamKind.HLS,
            MediaStreamDetector.classifyRequest(
                "https://cdn.example.com/q/1",
                mapOf("Accept" to "application/vnd.apple.mpegurl"),
            ),
        )
        assertEquals(
            MediaStreamKind.DASH,
            MediaStreamDetector.classifyRequest(
                "https://cdn.example.com/stream",
                mapOf("accept" to "application/dash+xml"),
            ),
        )
        assertEquals(
            MediaStreamKind.PROGRESSIVE,
            MediaStreamDetector.classifyRequest(
                "https://rr1.googlevideo.com/videoplayback?id=1&mime=video%2Fmp4",
                null,
            ),
        )
        assertEquals(
            MediaStreamKind.PROGRESSIVE,
            MediaStreamDetector.classifyRequest(
                "https://cdn.example.com/watch",
                mapOf("sec-fetch-dest" to "video"),
            ),
        )
        assertNull(
            MediaStreamDetector.classifyRequest(
                "https://cdn.example.com/page.html",
                mapOf("sec-fetch-dest" to "video"),
            ),
        )
    }

    @Test
    fun `sanitizes headers to the safe allow list`() {
        val sanitized =
            MediaStreamDetector.sanitizeHeaders(
                mapOf(
                    "Referer" to "https://player.example.com/embed/1",
                    "Origin" to "https://player.example.com",
                    "User-Agent" to "Mozilla/5.0",
                    "Cookie" to "a=1; b=2",
                    "Accept-Encoding" to "gzip",
                    "Host" to "evil.example.com",
                    "Authorization" to "Bearer token\r\ninjected",
                    "Range" to "bytes=0-",
                )
            )
        assertEquals(
            setOf("Referer", "Origin", "User-Agent", "Cookie"),
            sanitized.keys,
        )
        assertEquals("https://player.example.com/embed/1", sanitized["Referer"])
    }

    @Test
    fun `pickBest prefers HLS over DASH over progressive and ignores stale entries`() {
        val now = 100_000L
        val candidates =
            listOf(
                MediaStreamCandidate(
                    url = "https://cdn.example.com/preview.mp4",
                    kind = MediaStreamKind.PROGRESSIVE,
                    discoveredAtMs = now - 500L,
                    sequence = 5L,
                ),
                MediaStreamCandidate(
                    url = "https://cdn.example.com/stream.mpd",
                    kind = MediaStreamKind.DASH,
                    discoveredAtMs = now - 400L,
                    sequence = 4L,
                ),
                MediaStreamCandidate(
                    url = "https://cdn.example.com/live/master.m3u8",
                    kind = MediaStreamKind.HLS,
                    discoveredAtMs = now - 900L,
                    sequence = 3L,
                ),
                MediaStreamCandidate(
                    url = "https://cdn.example.com/old/master.m3u8",
                    kind = MediaStreamKind.HLS,
                    discoveredAtMs = now - 20 * 60 * 1000L,
                    sequence = 9L,
                ),
            )
        val best = MediaStreamDetector.pickBest(candidates, now)
        assertEquals("https://cdn.example.com/live/master.m3u8", best?.url)
    }

    @Test
    fun `pickBest uses the newest candidate of the same kind`() {
        val now = 50_000L
        val best =
            MediaStreamDetector.pickBest(
                listOf(
                    MediaStreamCandidate(
                        url = "https://cdn.example.com/old.mp4",
                        kind = MediaStreamKind.PROGRESSIVE,
                        discoveredAtMs = now - 2_000L,
                        sequence = 1L,
                    ),
                    MediaStreamCandidate(
                        url = "https://cdn.example.com/new.mp4",
                        kind = MediaStreamKind.PROGRESSIVE,
                        discoveredAtMs = now - 100L,
                        sequence = 2L,
                    ),
                ),
                now,
            )
        assertEquals("https://cdn.example.com/new.mp4", best?.url)
        assertTrue(MediaStreamDetector.pickBest(emptyList(), now) == null)
    }

    @Test
    fun `playable URL check requires https`() {
        assertTrue(MediaStreamDetector.isPlayableUrl("https://example.com/video.mp4"))
        assertTrue(!MediaStreamDetector.isPlayableUrl("http://example.com/video.mp4"))
        assertTrue(!MediaStreamDetector.isPlayableUrl("https://"))
        assertTrue(!MediaStreamDetector.isPlayableUrl(null))
    }
}
