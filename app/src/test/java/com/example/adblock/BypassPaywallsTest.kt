package com.example.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BypassPaywallsTest {
    private val baseSitesJs =
        """
        var defaultSites = {
          "* BPC settings": { domain: "###" },
          "Example News (free articles only)": {
            domain: "example.com",
            allow_cookies: 1,
            block_regex: /\.tinypass\.com\//,
            cs_code: [{hide_elem: "div.old-gate"}],
          },
          "Grouped": {
            domain: "###_group",
            group: ["group-a.com", "group-b.com"],
            allow_cookies: 1,
            block_regex: "paywall\\.{domain}\\/meter\\.js",
            exception: [{
              domain: ["group-b.com"],
              allow_cookies: 1,
              block_regex: /\.exception-wall\.com\//
            }]
          },
          "Amp General": {
            domain: "###_amp",
            block_regex_general: /\.ampproject\.org\/amp-access-.+\.js/,
            excluded_domains: ["cdn.ampproject.org"]
          },
          "Other Site": {
            domain: "other-site.com",
            cs_code: [{hide_elem: "div.gate"}]
          },
          "Metered": {
            domain: "metered.com",
            remove_cookies_select_drop: ["meter_count"]
          },
          "Cleared": {
            domain: "cleared.example"
          }
        };
        """.trimIndent()

    private val updatesJson =
        """
        {
          "Example News": {
            "domain": "example.com",
            "allow_cookies": 1,
            "block_regex": "\\.updated-wall\\.com\\/paywall\\.js",
            "amp_redirect": "div.paywall",
            "cs_code": "[{\"cond\":\"aside#gate\",\"rm_attrib\":\"hidden|class\"}]"
          },
          "New Site": {
            "domain": "new-site.com",
            "allow_cookies": 1,
            "block_regex": "cdn\\.new-site\\.com\\/gate\\.js"
          }
        }
        """.trimIndent()

    private val filterText =
        """
        example-filter.com##.filtered-ad
        ||filter-script.com^${'$'}script,third-party
        """.trimIndent()

    private fun engine(): BypassPaywallsEngine =
        BypassPaywallsCompiler.compile(baseSitesJs, updatesJson, filterText)

    @Test
    fun parsesUpdatesGroupsExceptionsAndGeneralRules() {
        val engine = engine()
        assertTrue(engine.siteCount >= 6)
        assertTrue(engine.ruleCount > engine.siteCount)

        // The update replaces the matching default title (ignoring the parenthetical suffix).
        assertTrue(
            engine.shouldBlock(
                "https://cdn.updated-wall.com/paywall.js",
                "https://www.example.com/article",
                RequestType.SCRIPT,
            )
        )
        assertFalse(
            engine.shouldBlock(
                "https://cdn.updated-wall.com/paywall.js",
                "https://www.example.com/article",
                RequestType.IMAGE,
            )
        )
        assertFalse(
            engine.shouldBlock(
                "https://cdn.updated-wall.com/paywall.js",
                "https://unrelated.example/",
                RequestType.SCRIPT,
            )
        )
        assertFalse(
            engine.shouldBlock(
                "https://cdn.tinypass.com/x.js",
                "https://www.example.com/article",
                RequestType.SCRIPT,
            )
        )

        // Group rules expand to each group domain and substitute {domain}.
        assertTrue(
            engine.shouldBlock(
                "https://group-a.com/paywall.group-a.com/meter.js",
                "https://www.group-a.com/story",
                RequestType.SCRIPT,
            )
        )
        // Device-specific exceptions replace the group rule for that domain.
        assertFalse(
            engine.shouldBlock(
                "https://group-b.com/paywall.group-b.com/meter.js",
                "https://www.group-b.com/story",
                RequestType.SCRIPT,
            )
        )
        assertTrue(
            engine.shouldBlock(
                "https://cdn.exception-wall.com/gate.js",
                "https://www.group-b.com/story",
                RequestType.XHR,
            )
        )

        // General rules apply across sites except listed initiators.
        assertTrue(
            engine.shouldBlock(
                "https://cdn.ampproject.org/amp-access-0.1.js",
                "https://any-news.example/story",
                RequestType.SCRIPT,
            )
        )
        assertFalse(
            engine.shouldBlock(
                "https://cdn.ampproject.org/amp-access-0.1.js",
                "https://cdn.ampproject.org/",
                RequestType.SCRIPT,
            )
        )

        // A new post-release site is active without a base entry.
        assertTrue(
            engine.shouldBlock(
                "https://cdn.new-site.com/gate.js",
                "https://new-site.com/story",
                RequestType.SCRIPT,
            )
        )

        // The official uBlock-style BPC filter list is compiled into the same engine.
        assertTrue(
            engine.shouldBlock(
                "https://filter-script.com/a.js",
                "https://hello.example/",
                RequestType.SCRIPT,
            )
        )
        assertTrue(engine.cosmeticCss("https://example-filter.com/").contains(".filtered-ad"))
    }

    @Test
    fun appliesDomElementCookieAndStorageRules() {
        val engine = engine()

        val otherRule = engine.siteRuleFor("https://www.other-site.com/story")
        assertNotNull(otherRule)
        assertTrue(engine.cosmeticCss("https://other-site.com/").contains("div.gate"))
        assertTrue(otherRule!!.clearLocalStorage)
        val script = engine.pageScript("https://other-site.com/")
        assertNotNull(script)
        assertTrue(script!!.contains("div.gate"))

        val exampleRule = engine.siteRuleFor("https://example.com/story")
        assertNotNull(exampleRule)
        assertFalse(exampleRule!!.clearLocalStorage)
        assertEquals("div.paywall", exampleRule.ampRedirect)
        val exampleScript = engine.pageScript("https://example.com/story")
        assertNotNull(exampleScript)
        assertTrue(exampleScript!!.contains("rm_attrib"))
        assertTrue(exampleScript.contains("div.paywall"))

        val meteredPolicy = engine.cookiePolicy("https://metered.com/story")
        assertNotNull(meteredPolicy)
        assertTrue(meteredPolicy!!.removes("meter_count"))
        assertFalse(meteredPolicy.removes("consent_status"))
        assertFalse(meteredPolicy.removes("some_other_cookie"))

        val clearedRule = engine.siteRuleFor("https://cleared.example/story")
        assertTrue(clearedRule!!.clearLocalStorage)
        assertFalse(clearedRule.cookiePolicy.removeAll)
        assertNull(engine.cookiePolicy("https://cleared.example/story"))
    }

    @Test
    fun parsesQuotedJsSyntaxRegexFlagsAndJsonEncodedCsCode() {
        val sites =
            """
            var defaultSites = {
              // comment before a key
              'Single quoted key': {
                domain: 'single.example',
                allow_cookies: 1,
                block_regex: /https?:\/\/[a-z.]+\/PAY\.js/i,
              },
              "Encoded": {
                domain: "encoded.example",
                cs_code: "[{\"hide_elem\":\"div[data-x='a,b']\"}]",
              },
            };
            """.trimIndent()
        val engine = BypassPaywallsCompiler.compile(sites, "{}", null)
        assertTrue(
            engine.shouldBlock(
                "https://cdn.example/PAY.js",
                "https://single.example/story",
                RequestType.SCRIPT,
            )
        )
        assertTrue(engine.cosmeticCss("https://encoded.example/").contains("data-x='a,b'"))
        assertNotNull(engine.pageScript("https://encoded.example/"))
    }

    @Test
    fun compilesHeaderSpoofingInlineBlockAndBpcPayload() {
        val sites =
            """
            var defaultSites = {
              "Google News": {
                domain: "googlenews.example",
                useragent: "googlebot",
                headers_filter: /\/story\//,
                block_js_inline: /\/story\//,
              },
              "Custom Headers": {
                domain: "customheaders.example",
                allow_cookies: 1,
                referer_custom: "https://www.drudgereport.com/",
                headers_custom: {ismobileapp: "true", platform: "app"},
                headers_filter: /\/api\//,
                cs_param: {article_sel: "div.body", count: 2},
                ld_json: "div.pay|div.article",
              },
              "Random IP": {
                domain: "randomip.example",
                random_ip: "eu",
              },
              "Strip Cookies": {
                domain: "strip.example",
                block_js_inline: /^https?:\/\/strip\.example\//,
              },
            };
            """.trimIndent()
        val engine = BypassPaywallsCompiler.compile(sites, "{}", null)

        val google = engine.headersForRequest("https://www.googlenews.example/story/1")
        assertTrue(google["User-Agent"]!!.contains("Googlebot"))
        assertEquals("https://www.google.com/", google["Referer"])
        assertEquals("66.249.66.1", google["X-Forwarded-For"])
        assertTrue(engine.headersForRequest("https://www.googlenews.example/other").isEmpty())
        assertTrue(engine.shouldBlockInlineScripts("https://www.googlenews.example/story/1"))
        assertFalse(engine.shouldBlockInlineScripts("https://www.googlenews.example/other"))

        val custom = engine.headersForRequest("https://customheaders.example/api/data")
        assertEquals("https://www.drudgereport.com/", custom["Referer"])
        assertEquals("true", custom["ismobileapp"])
        assertEquals("app", custom["platform"])
        assertTrue(engine.headersForRequest("https://customheaders.example/page").isEmpty())

        val random = engine.headersForRequest("https://randomip.example/a")
        assertTrue(random["X-Forwarded-For"]!!.startsWith("185."))
        assertTrue(engine.shouldStripRequestCookies("https://strip.example/article"))
        assertFalse(engine.shouldStripRequestCookies("https://customheaders.example/"))
        assertTrue(engine.shouldBlockInlineScripts("https://strip.example/article"))

        val script =
            engine.pageScript(
                "https://customheaders.example/api/data",
                runtimeForLocale = { locale -> "/*RUNTIME:" + locale + "*/" },
                bridgeNonce = "nonce123",
            )
        assertNotNull(script)
        assertTrue(script!!.contains("/*RUNTIME:en*/"))
        assertTrue(script.contains("\"bridgeNonce\":\"nonce123\""))
        assertTrue(script.contains("\"cs_param\""))
        assertTrue(script.contains("article_sel"))
        assertTrue(script.contains("\"ld_json\""))
        assertTrue(script.contains("https://www.drudgereport.com/"))
        assertTrue(script.contains("ismobileapp"))
        assertEquals("fr", BypassPaywallsScripts.localeFor("https://www.lefigaro.fr/politique/article"))
        assertEquals("de", BypassPaywallsScripts.localeFor("https://www.handelsblatt.com/"))
        assertEquals("es.pt", BypassPaywallsScripts.localeFor("https://elpais.com/"))
        assertEquals("en", BypassPaywallsScripts.localeFor("https://www.nytimes.com/"))
    }
}
