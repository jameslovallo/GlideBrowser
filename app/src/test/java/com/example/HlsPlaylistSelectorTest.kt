package com.example

import com.example.web.HlsPlaylistSelector
import com.example.web.UrlUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsPlaylistSelectorTest {

    private val sampleMaster = """
        #EXTM3U
        #EXT-X-VERSION:4
        #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
        360p/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=1400000,RESOLUTION=854x480
        480p/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=2800000,RESOLUTION=1280x720
        720p/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=5200000,RESOLUTION=1920x1080
        1080p/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=15000000,RESOLUTION=3840x2160
        2160p/index.m3u8
    """.trimIndent()

    @Test
    fun isM3u8Url_matchesValidPlaylistsAndRejectsNonHls() {
        assertTrue(UrlUtils.isM3u8Url("https://cdn.example.com/video/master.m3u8"))
        assertTrue(UrlUtils.isM3u8Url("https://cdn.example.com/live/playlist.m3u8?token=abc&sig=123"))
        assertFalse(UrlUtils.isM3u8Url("https://cdn.example.com/video/clip.mp4"))
        assertFalse(UrlUtils.isM3u8Url("blob:https://example.com/1234-5678"))
        assertFalse(UrlUtils.isM3u8Url("javascript:alert(1)"))
    }

    @Test
    fun parsePlaylist_parsesMasterVariantsAndResolvesRelativeUrls() {
        val parsed = HlsPlaylistSelector.parsePlaylist(sampleMaster, "https://cdn.example.com/stream/master.m3u8")
        assertTrue(parsed.isMaster)
        assertFalse(parsed.hasSeparateMediaTracks)
        assertEquals(5, parsed.variants.size)
        assertEquals("https://cdn.example.com/stream/1080p/index.m3u8", parsed.variants[3].url)
        assertEquals(1920, parsed.variants[3].width)
        assertEquals(1080, parsed.variants[3].height)
    }

    @Test
    fun parsePlaylist_detectsSeparateAudioTracks() {
        val demuxed = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",URI="audio/en.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=2800000,RESOLUTION=1280x720,AUDIO="audio"
            720p.m3u8
        """.trimIndent()
        val parsed = HlsPlaylistSelector.parsePlaylist(demuxed, "https://cdn.example.com/master.m3u8")
        assertTrue(parsed.isMaster)
        assertTrue(parsed.hasSeparateMediaTracks)
    }

    @Test
    fun chooseBestVariant_picksMatchingScreenResolution() {
        val parsed = HlsPlaylistSelector.parsePlaylist(sampleMaster, "https://cdn.example.com/master.m3u8")

        val phone1080 = HlsPlaylistSelector.chooseBestVariant(parsed.variants, 1080, 2400)
        assertNotNull(phone1080)
        assertEquals("https://cdn.example.com/1080p/index.m3u8", phone1080!!.url)

        val compact720 = HlsPlaylistSelector.chooseBestVariant(parsed.variants, 720, 1280)
        assertNotNull(compact720)
        assertEquals("https://cdn.example.com/720p/index.m3u8", compact720!!.url)

        val hugeScreen = HlsPlaylistSelector.chooseBestVariant(parsed.variants, 5120, 2880)
        assertNotNull(hugeScreen)
        assertEquals("https://cdn.example.com/2160p/index.m3u8", hugeScreen!!.url)
    }

    @Test
    fun prioritizeCandidates_ranksMasterAheadOfSingleRenditions() {
        val ordered = HlsPlaylistSelector.prioritizeCandidates(
            listOf(
                "https://cdn.example.com/video/360p/chunklist.m3u8",
                "https://cdn.example.com/video/720p/index.m3u8",
                "https://cdn.example.com/video/master.m3u8",
            )
        )
        assertEquals("https://cdn.example.com/video/master.m3u8", ordered.first())
    }
}
