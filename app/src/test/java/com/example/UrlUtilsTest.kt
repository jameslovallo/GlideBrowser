package com.example

import com.example.web.UrlUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlUtilsTest {

    @Test
    fun normalizeInputToUrl_handlesDomainsSearchesAndBlocksUnsafeSchemes() {
        assertEquals("https://example.com", UrlUtils.normalizeInputToUrl("example.com"))
        assertEquals("https://news.ycombinator.com/newest", UrlUtils.normalizeInputToUrl("https://news.ycombinator.com/newest"))
        assertEquals("https://www.google.com/search?q=material+3+expressive", UrlUtils.normalizeInputToUrl("material 3 expressive"))
        assertNull(UrlUtils.normalizeInputToUrl("javascript:alert(1)"))
        assertNull(UrlUtils.normalizeInputToUrl("file:///etc/passwd"))
        assertNull(UrlUtils.normalizeInputToUrl("content://media/external"))
        assertNull(UrlUtils.normalizeInputToUrl("   "))
    }

    @Test
    fun isSafePublicFetchUrl_blocksLoopbackAndPrivateHosts() {
        assertTrue(UrlUtils.isSafePublicFetchUrl("https://example.com/manifest.json"))
        assertFalse(UrlUtils.isSafePublicFetchUrl("http://localhost/icon.png"))
        assertFalse(UrlUtils.isSafePublicFetchUrl("http://127.0.0.1/icon.png"))
        assertFalse(UrlUtils.isSafePublicFetchUrl("http://169.254.169.254/latest/meta-data/"))
        assertFalse(UrlUtils.isSafePublicFetchUrl("http://192.168.1.1/favicon.ico"))
        assertFalse(UrlUtils.isSafePublicFetchUrl("javascript:alert(1)"))
    }

    @Test
    fun parseCssColorToArgb_parsesRgbHexAndRejectsTransparent() {
        assertEquals(0xFF1C78F7.toInt(), UrlUtils.parseCssColorToArgb("#1C78F7"))
        assertEquals(0xFFFFFFFF.toInt(), UrlUtils.parseCssColorToArgb("#fff"))
        assertEquals(0xFF123456.toInt(), UrlUtils.parseCssColorToArgb("rgb(18, 52, 86)"))
        assertEquals(0xFF123456.toInt(), UrlUtils.parseCssColorToArgb("rgba(18, 52, 86, 0.95)"))
        assertNull(UrlUtils.parseCssColorToArgb("rgba(0, 0, 0, 0)"))
        assertNull(UrlUtils.parseCssColorToArgb("transparent"))
    }

    @Test
    fun resolveRelativeUrl_resolvesIconPathsSafely() {
        assertEquals(
            "https://example.com/icons/app-192.png",
            UrlUtils.resolveRelativeUrl("https://example.com/docs/page.html", "/icons/app-192.png"),
        )
        assertNull(
            UrlUtils.resolveRelativeUrl("https://example.com/", "javascript:alert(1)"),
        )
    }

    @Test
    fun extractDomain_stripsWwwPrefix() {
        assertEquals("example.com", UrlUtils.extractDomain("https://www.example.com/path"))
    }
}
