package com.example.adblock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterEngineTest {
    private fun compile(vararg texts: String): FilterEngine = FilterEngine.compile(texts.toList())

    @Test
    fun blocksHostAndSubdomains() {
        val engine = compile("||ads.example.com^\n||cdn.example.net/ads/\n")
        assertTrue(engine.shouldBlock("https://ads.example.com/banner.js", "https://site.com/", RequestType.SCRIPT))
        assertTrue(engine.shouldBlock("https://a.b.ads.example.com/x.png", "https://site.com/", RequestType.IMAGE))
        assertTrue(engine.shouldBlock("https://cdn.example.net/ads/pixel.gif", "https://site.com/", RequestType.IMAGE))
        assertFalse(engine.shouldBlock("https://example.com/", "https://site.com/", RequestType.SCRIPT))
        assertTrue(engine.shouldBlock("https://ads.example.com/banner.js", "https://ads.example.com/", RequestType.SCRIPT))
        assertFalse(engine.shouldBlock("https://ads.example.org/banner.js", "https://site.com/", RequestType.SCRIPT))
    }

    @Test
    fun respectsExceptionsThirdPartyAndDomains() {
        val engine =
            compile(
                "||tracker.net^\$third-party\n" +
                    "@@||tracker.net/allowed.js\$script\n" +
                    "||promo.example^\$domain=news.example|~sub.news.example\n" +
                    "||always.example^\$important\n" +
                    "@@||always.example^\n"
            )
        assertTrue(engine.shouldBlock("https://tracker.net/t.js", "https://site.com/", RequestType.SCRIPT))
        assertFalse(engine.shouldBlock("https://tracker.net/t.js", "https://tracker.net/", RequestType.SCRIPT))
        assertFalse(engine.shouldBlock("https://tracker.net/allowed.js", "https://site.com/", RequestType.SCRIPT))
        assertTrue(engine.shouldBlock("https://promo.example/a", "https://news.example/", RequestType.UNKNOWN))
        assertFalse(engine.shouldBlock("https://promo.example/a", "https://sub.news.example/", RequestType.UNKNOWN))
        assertFalse(engine.shouldBlock("https://promo.example/a", "https://other.example/", RequestType.UNKNOWN))
        assertTrue(engine.shouldBlock("https://always.example/a", "https://always.example/", RequestType.UNKNOWN))
    }

    @Test
    fun handlesHostsFileAndBadfilter() {
        val engine =
            compile(
                "0.0.0.0 ads.test-domain.com\n" +
                    "||blocked.example^\n" +
                    "||blocked.example^\$badfilter\n"
            )
        assertTrue(engine.shouldBlock("https://ads.test-domain.com/x", "https://site.com/", RequestType.IMAGE))
        assertFalse(engine.shouldBlock("https://blocked.example/x", "https://site.com/", RequestType.IMAGE))
    }

    @Test
    fun elementHidingAndPageAllowlist() {
        val engine =
            compile(
                "##.ad-banner\n" +
                    "example.com##.site-ad\n" +
                    "other.org#@#.ad-banner\n" +
                    "@@||whitelisted.example^\$document\n" +
                    "||ads.example^"
            )
        val exampleCss = engine.cosmeticCss("https://www.example.com/page")
        assertTrue(exampleCss.contains(".ad-banner{display:none!important}"))
        assertTrue(exampleCss.contains(".site-ad{display:none!important}"))
        val unrelatedCss = engine.cosmeticCss("https://unrelated.net/")
        assertTrue(unrelatedCss.contains(".ad-banner{display:none!important}"))
        assertFalse(unrelatedCss.contains(".site-ad{display:none!important}"))
        assertTrue(engine.pagePolicy("https://whitelisted.example/x").allowAll)
        assertFalse(engine.shouldBlock("https://ads.example/x", "https://whitelisted.example/", RequestType.SCRIPT))
        assertTrue(engine.cosmeticCss("https://whitelisted.example/x").isEmpty())
    }

    @Test
    fun parsesPreprocessorAndIgnoresUnsupportedOptions() {
        val engine =
            compile(
                "!#if env_mobile\n" +
                    "||mobile-ads.example^\n" +
                    "!#endif\n" +
                    "!#if env_firefox\n" +
                    "||firefox-ads.example^\n" +
                    "!#endif\n" +
                    "||redirect.example^\$redirect=noopjs.js\n" +
                    "||remove.example^\$removeparam=utm_source\n" +
                    "example.com##+js(set, foo, bar)\n" +
                    "example.com##.visible-ad:has-text(Ad)\n"
            )
        assertTrue(engine.shouldBlock("https://mobile-ads.example/x", "https://site.com/", RequestType.IMAGE))
        assertFalse(engine.shouldBlock("https://firefox-ads.example/x", "https://site.com/", RequestType.IMAGE))
        assertFalse(engine.shouldBlock("https://redirect.example/x", "https://site.com/", RequestType.IMAGE))
        assertFalse(engine.shouldBlock("https://remove.example/x?utm_source=1", "https://site.com/", RequestType.UNKNOWN))
        assertFalse(engine.cosmeticCss("https://example.com/").contains("visible-ad"))
    }

    @Test
    fun infersRequestTypes() {
        assertTrue(inferRequestType("https://cdn.example/app.js", null) == RequestType.SCRIPT)
        assertTrue(inferRequestType("https://cdn.example/a.png", null) == RequestType.IMAGE)
        assertTrue(inferRequestType("https://fonts.example/a.woff2", null) == RequestType.FONT)
        assertTrue(inferRequestType("https://api.example/items", mapOf("Accept" to "application/json")) == RequestType.XHR)
        assertTrue(inferRequestType("wss://socket.example/", null) == RequestType.WEBSOCKET)
        assertTrue(inferRequestType("https://api.example/items", null) == RequestType.UNKNOWN)
    }
}
