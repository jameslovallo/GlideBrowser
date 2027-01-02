package com.example.adblock

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadLocalRandom
import java.util.regex.Pattern

/**
 * Cookie cleanup requested by a Bypass Paywalls Clean site rule. Consent cookies are always
 * kept, matching BPC's remove_cookies_fn behavior.
 */
internal data class PaywallCookiePolicy(
    val removeAll: Boolean = false,
    val dropNames: List<String> = emptyList(),
    val holdNames: List<String> = emptyList(),
) {
    val isEmpty: Boolean
        get() = !removeAll && dropNames.isEmpty() && holdNames.isEmpty()

    /** True when a cookie with this name should be removed. */
    fun removes(name: String): Boolean {
        if (isEmpty || name.isBlank()) return false
        if (CONSENT_COOKIE.containsMatchIn(name)) return false
        return when {
            holdNames.isNotEmpty() -> name !in holdNames
            dropNames.isNotEmpty() -> name in dropNames
            else -> removeAll
        }
    }

    /** Names that should be expired even when JavaScript cannot see them (HttpOnly cookies). */
    fun explicitDropNames(): List<String> = if (removeAll) emptyList() else dropNames

    private companion object {
        val CONSENT_COOKIE = Regex("(consent|^optanon)", RegexOption.IGNORE_CASE)
    }
}

internal data class PaywallHeaderRule(
    val domain: String,
    val userAgent: String?,
    val referer: String?,
    val customHeaders: Map<String, String>,
    val googlebot: Boolean,
    val randomIpMode: String?,
    val filterPattern: Pattern?,
    val filterSource: String?,
    val filterFlags: String?,
) {
    val hasModifiers: Boolean
        get() =
            userAgent != null ||
                referer != null ||
                customHeaders.isNotEmpty() ||
                googlebot ||
                randomIpMode != null
}

internal data class PaywallDomainRule(
    val siteName: String,
    val domain: String = "",
    val blockRegexes: List<Pattern>,
    val blockJsInline: Pattern? = null,
    val headers: PaywallHeaderRule? = null,
    val allowCookies: Boolean = true,
    val bpcData: Map<String, Any?> = emptyMap(),
    val csCode: Any?,
    val initialCss: String,
    val ampRedirect: String?,
    val ampUnhide: Boolean,
    val clearLocalStorage: Boolean,
    val cookiePolicy: PaywallCookiePolicy,
) {
    val hasScript: Boolean
        get() =
            csCode != null ||
                !initialCss.isBlank() ||
                !ampRedirect.isNullOrBlank() ||
                ampUnhide ||
                clearLocalStorage ||
                !cookiePolicy.isEmpty ||
                headers?.hasModifiers == true
}

internal data class PaywallGeneralRule(
    val pattern: Pattern,
    val excludedDomains: List<String>,
)

/**
 * Compiled Bypass Paywalls Clean rules. Immutable and safe to read from WebView IO threads.
 *
 * BPC's rule data is MIT-licensed: Copyright (c) 2020, magnolia1234.
 * Sources: https://gitflic.ru/project/magnolia1234/bypass-paywalls-chrome-clean
 *          https://gitflic.ru/project/magnolia1234/bypass-paywalls-clean-filters
 */
internal class BypassPaywallsEngine internal constructor(
    private val domainRules: Map<String, PaywallDomainRule>,
    private val generalRules: List<PaywallGeneralRule>,
    private val filterEngine: FilterEngine,
    val siteCount: Int,
    val ruleCount: Int,
) {
    private val pageScriptCache = ConcurrentHashMap<String, String>()

    /**
     * Checks a subresource against BPC's block_regex/block_regex_general rules and the official
     * BPC filter list. Request types mirror BPC's script/xmlhttprequest gating, with UNKNOWN
     * allowed because WebView cannot always infer the type.
     */
    fun shouldBlock(url: String, pageUrl: String?, type: RequestType): Boolean {
        if (url.isBlank() || type == RequestType.DOCUMENT) return false
        val pageHost = pageUrl?.let { hostOfUrl(it) }.orEmpty()
        val regexTypeApplies =
            when (type) {
                RequestType.SCRIPT,
                RequestType.XHR,
                RequestType.OTHER,
                RequestType.UNKNOWN -> true
                RequestType.STYLESHEET ->
                    pageHost == "bloomberg.com" ||
                        pageHost.endsWith(".bloomberg.com") ||
                        hostOfUrl(url).endsWith("bwbx.io")
                else -> false
            }
        if (regexTypeApplies) {
            val rule = findRule(pageHost)
            if (rule != null) {
                for (pattern in rule.blockRegexes) {
                    if (pattern.matcher(url).find()) return true
                }
            }
            for (general in generalRules) {
                if (isExcludedDomain(pageHost, general.excludedDomains)) continue
                if (general.pattern.matcher(url).find()) return true
            }
        }
        return filterEngine.shouldBlock(url, pageUrl, type)
    }

    fun cosmeticCss(pageUrl: String?): String {
        if (pageUrl.isNullOrBlank()) return ""
        val rule = findRule(hostOfUrl(pageUrl))
        val filterCss = filterEngine.cosmeticCss(pageUrl)
        val initialCss = rule?.initialCss.orEmpty()
        return when {
            filterCss.isEmpty() -> initialCss
            initialCss.isEmpty() -> filterCss
            else -> filterCss + initialCss
        }
    }

    fun headersForRequest(requestUrl: String): Map<String, String> {
        if (requestUrl.isBlank()) return emptyMap()
        val rule = findRule(hostOfUrl(requestUrl)) ?: return emptyMap()
        val headerRule = rule.headers ?: return emptyMap()
        if (!headerRule.hasModifiers) return emptyMap()
        if (headerRule.filterPattern != null &&
            !headerRule.filterPattern.matcher(requestUrl).find()
        ) {
            return emptyMap()
        }
        val out = LinkedHashMap<String, String>()
        headerRule.userAgent?.let { out["User-Agent"] = it }
        headerRule.referer?.let { out["Referer"] = it }
        for ((name, value) in headerRule.customHeaders) out[name] = value
        if (headerRule.googlebot) {
            out["X-Forwarded-For"] = GOOGLEBOT_IP
        } else {
            headerRule.randomIpMode?.let { out["X-Forwarded-For"] = randomIp(it) }
        }
        return out
    }

    fun shouldStripRequestCookies(pageUrl: String?): Boolean {
        if (pageUrl.isNullOrBlank()) return false
        return findRule(hostOfUrl(pageUrl))?.allowCookies == false
    }

    fun shouldBlockInlineScripts(pageUrl: String?): Boolean {
        if (pageUrl.isNullOrBlank()) return false
        val rule = findRule(hostOfUrl(pageUrl)) ?: return false
        val pattern = rule.blockJsInline ?: return false
        return pattern.matcher(pageUrl).find()
    }

    fun pageScript(
        pageUrl: String?,
        runtimeForLocale: ((String) -> String)? = null,
        bridgeNonce: String? = null,
    ): String? {
        if (pageUrl.isNullOrBlank()) return null
        val key = pageUrl.substringBefore('#')
        val cacheKey = (bridgeNonce ?: "") + "|" + key
        pageScriptCache[cacheKey]?.let { return it.ifEmpty { null } }
        val rule = findRule(hostOfUrl(key))
        val script =
            if (rule != null) {
                val locale = BypassPaywallsScripts.localeFor(key)
                val runtime = runtimeForLocale?.invoke(locale).orEmpty()
                PaywallBypassScript.build(rule, key, runtime, bridgeNonce)
            } else {
                null
            }
        if (pageScriptCache.size > 24) pageScriptCache.clear()
        pageScriptCache[cacheKey] = script ?: ""
        return script
    }

    fun cookiePolicy(pageUrl: String?): PaywallCookiePolicy? {
        if (pageUrl.isNullOrBlank()) return null
        return findRule(hostOfUrl(pageUrl))?.cookiePolicy?.takeIf { !it.isEmpty }
    }

    fun siteRuleFor(pageUrl: String?): PaywallDomainRule? =
        if (pageUrl.isNullOrBlank()) null else findRule(hostOfUrl(pageUrl))

    private fun findRule(host: String): PaywallDomainRule? {
        if (host.isEmpty()) return null
        var suffix = host
        while (true) {
            domainRules[suffix]?.let { return it }
            val dot = suffix.indexOf('.')
            if (dot == -1) return null
            suffix = suffix.substring(dot + 1)
        }
    }

    private fun isExcludedDomain(host: String, excluded: Collection<String>): Boolean {
        if (host.isEmpty()) return false
        for (domain in excluded) {
            if (host == domain || host.endsWith(".$domain")) return true
        }
        return false
    }

    companion object {
        private val GOOGLEBOT_MOBILE =
            "Chrome/150.0.0.0 Mobile Safari/537.36 (compatible ; Googlebot/2.1 ; +http://www.google.com/bot.html)"
        private val BINGBOT_MOBILE =
            "Chrome/150.0.0.0 Mobile Safari/537.36 (compatible; bingbot/2.0; +http://www.bing.com/bingbot.htm)"
        private const val FACEBOOKBOT =
            "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)"
        private const val GOOGLE_REFERER = "https://www.google.com/"
        private const val FACEBOOK_REFERER = "https://www.facebook.com/"
        private const val TWITTER_REFERER = "https://t.co/"
        private const val GOOGLEBOT_IP = "66.249.66.1"

        internal fun resolveUserAgent(raw: Any?): String? =
            when ((raw as? String)?.trim()?.lowercase()) {
                "googlebot" -> GOOGLEBOT_MOBILE
                "bingbot" -> BINGBOT_MOBILE
                "facebookbot" -> FACEBOOKBOT
                else -> null
            }

        internal fun resolveReferer(raw: Any?): String? =
            when ((raw as? String)?.trim()?.lowercase()) {
                "google" -> GOOGLE_REFERER
                "facebook" -> FACEBOOK_REFERER
                "twitter" -> TWITTER_REFERER
                else -> (raw as? String)?.trim()?.takeIf { it.isNotEmpty() }
            }

        internal fun randomIp(mode: String?): String {
            val random = ThreadLocalRandom.current()
            val first =
                when (mode) {
                    "eu" -> 185
                    "private_lan" -> 10
                    else -> random.nextInt(224)
                }
            return "$first.${random.nextInt(255) + 1}.${random.nextInt(255) + 1}.${random.nextInt(255) + 1}"
        }

        val EMPTY =
            BypassPaywallsEngine(
                domainRules = emptyMap(),
                generalRules = emptyList(),
                filterEngine = FilterEngine.EMPTY,
                siteCount = 0,
                ruleCount = 0,
            )
    }
}

/**
 * Compiles BPC's `sites.js`, its post-release `sites_updated.json`, and the official BPC filter
 * list. Invalid components are skipped so the remaining valid rules still load.
 */
internal object BypassPaywallsCompiler {
    private val CLEAR_STORAGE_EXCLUDED =
        setOf(
            "britannica.com",
            "nationalreview.com",
            "thecritic.co.uk",
            "bnd.com",
            "charlotteobserver.com",
            "elnuevoherald.com",
            "fresnobee.com",
            "kansas.com",
            "kansascity.com",
            "kentucky.com",
            "mcclatchydc.com",
            "miamiherald.com",
            "newsobserver.com",
            "sacbee.com",
            "star-telegram.com",
            "thestate.com",
            "tri-cityherald.com",
        )

    fun compile(
        sitesJs: String?,
        sitesUpdatedJson: String?,
        filterText: String?,
    ): BypassPaywallsEngine {
        val base =
            sitesJs?.let {
                runCatching { BypassPaywallsParser.parseSitesJs(it) }.getOrNull()
            } ?: emptyMap()
        val updates =
            sitesUpdatedJson?.let {
                runCatching { BypassPaywallsParser.parseJsonObject(it) }.getOrNull()
            } ?: emptyMap()
        val filterEngine =
            filterText?.takeIf { it.isNotBlank() }?.let {
                runCatching { FilterEngine.compile(listOf(it)) }.getOrNull()
            } ?: FilterEngine.EMPTY
        return compileParsed(base, updates, filterEngine)
    }

    fun compileParsed(
        base: Map<String, Any?>,
        updates: Map<String, Any?>,
        filterEngine: FilterEngine = FilterEngine.EMPTY,
    ): BypassPaywallsEngine {
        val effective = mergeRules(base, updates)
        val domainRules = HashMap<String, PaywallDomainRule>()
        val generalRules = ArrayList<PaywallGeneralRule>()
        val seenGeneral = HashSet<String>()

        for ((siteName, rule) in effective) {
            if (truthy(rule["nofix"])) continue

            val generalRaw = rule["block_regex_general"]
            if (generalRaw != null) {
                val pattern = compileBpcRegex(generalRaw, null)
                if (pattern != null) {
                    val excluded =
                        BypassPaywallsParser.stringList(rule["excluded_domains"])
                            .map { it.lowercase() }
                    val key = pattern.pattern() + "\u0000" + excluded.joinToString("|")
                    if (seenGeneral.add(key)) {
                        generalRules.add(PaywallGeneralRule(pattern, excluded))
                    }
                }
            }

            val primary = (rule["domain"] as? String)?.trim()?.lowercase().orEmpty()
            val group =
                BypassPaywallsParser.stringList(rule["group"])
                    .map { it.trim().lowercase() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") }
            val targets = LinkedHashSet<String>()
            if (primary.isNotEmpty() && !primary.startsWith("#")) targets.add(primary)
            targets.addAll(group)
            if (targets.isEmpty()) continue

            val exceptions = rule["exception"] as? List<*> ?: emptyList<Any?>()
            for (target in targets) {
                if (!isValidDomainKey(target)) continue
                val exceptionRule = findException(exceptions, target)
                val selected = exceptionRule ?: rule
                domainRules[target] = parseDomainRule(siteName, target, selected)
            }
        }

        val filterCount = filterEngine.networkRuleCount + filterEngine.cosmeticRuleCount
        return BypassPaywallsEngine(
            domainRules = domainRules,
            generalRules = generalRules,
            filterEngine = filterEngine,
            siteCount = domainRules.size,
            ruleCount = domainRules.size + generalRules.size + filterCount,
        )
    }

    private fun mergeRules(
        baseRaw: Map<String, Any?>,
        updatesRaw: Map<String, Any?>,
    ): Map<String, MutableMap<String, Any?>> {
        val effective = LinkedHashMap<String, MutableMap<String, Any?>>()
        for ((title, value) in baseRaw) {
            val map = toStringMap(value) ?: continue
            effective[title] = map
        }
        expandGroupRules(effective, null)

        val updates = LinkedHashMap<String, MutableMap<String, Any?>>()
        for ((title, value) in updatesRaw) {
            val map = toStringMap(value) ?: continue
            updates[title] = map
        }
        expandGroupRules(updates, effective)

        for (rule in updates.values) {
            val domains = BypassPaywallsParser.stringList(rule["group_rule_domains"])
            if (domains.isEmpty()) continue
            for (domain in domains) {
                val entry =
                    effective.entries.firstOrNull { (_, value) ->
                        (value["domain"] as? String)?.equals(domain, ignoreCase = true) == true
                    } ?: continue
                for ((key, value) in rule) {
                    if (key != "group_rule_domains") entry.value[key] = value
                }
            }
        }

        for ((title, rule) in updates) {
            val matchKey =
                effective.keys.firstOrNull { key ->
                    BypassPaywallsParser.compareKey(key, title)
                }
            if (matchKey != null) {
                effective[matchKey] = rule
            } else {
                val domain = (rule["domain"] as? String).orEmpty()
                if (domain.isNotBlank() && !domain.startsWith("#")) {
                    effective[title] = rule
                }
            }
        }
        expandGroupRules(effective, null)
        return effective
    }

    private fun expandGroupRules(
        target: MutableMap<String, MutableMap<String, Any?>>,
        fallback: Map<String, MutableMap<String, Any?>>?,
    ) {
        for (key in target.keys.toList()) {
            resolveGroupRule(key, target, fallback, HashSet())
        }
    }

    private fun resolveGroupRule(
        key: String,
        target: MutableMap<String, MutableMap<String, Any?>>,
        fallback: Map<String, MutableMap<String, Any?>>?,
        visiting: MutableSet<String>,
    ): Map<String, Any?> {
        val rule = target[key] ?: return emptyMap()
        val ref = rule["group_rule"] as? String ?: return rule
        val visitKey = "$key\u0000$ref"
        if (!visiting.add(visitKey)) return rule
        val parentTarget = target[ref]
        val parent =
            if (parentTarget != null) {
                resolveGroupRule(ref, target, fallback, visiting)
            } else {
                fallback?.get(ref)
            }
        if (parent == null) return rule
        val merged = LinkedHashMap<String, Any?>(rule)
        for ((parentKey, parentValue) in parent) {
            if (parentKey != "group_rule_domains" && parentKey != "group_rule") {
                merged[parentKey] = parentValue
            }
        }
        target[key] = merged
        return merged
    }

    private fun parseDomainRule(
        siteName: String,
        domain: String,
        rule: Map<String, Any?>,
    ): PaywallDomainRule {
        val hasAllowCookies = rule.containsKey("allow_cookies")
        val hasDrop = rule.containsKey("remove_cookies_select_drop")
        val hasHold = rule.containsKey("remove_cookies_select_hold")
        val removeFlag =
            numeric(rule["remove_cookies"]) > 0 ||
                hasDrop ||
                hasHold
        val dropNames =
            BypassPaywallsParser.stringList(rule["remove_cookies_select_drop"])
        val holdNames =
            when (val raw = rule["remove_cookies_select_hold"]) {
                is List<*> -> BypassPaywallsParser.stringList(raw)
                is String -> listOf(raw.trim()).filter { it.isNotEmpty() }
                else -> emptyList()
            }
        val cookiePolicy =
            when {
                !removeFlag -> PaywallCookiePolicy()
                dropNames.isNotEmpty() -> PaywallCookiePolicy(dropNames = dropNames)
                holdNames.isNotEmpty() -> PaywallCookiePolicy(holdNames = holdNames)
                else -> PaywallCookiePolicy(removeAll = true)
            }
        val shouldClearStorage =
            (removeFlag ||
                !(hasAllowCookies || hasDrop) ||
                truthy(rule["cs_clear_lclstrg"])) &&
                CLEAR_STORAGE_EXCLUDED.none { domain == it || domain.endsWith(".$it") }

        val blockRegexes = ArrayList<Pattern>()
        val blockRaw = rule["block_regex"]
        if (blockRaw != null) {
            compileBpcRegex(blockRaw, domain)?.let { blockRegexes.add(it) }
        }

        val csCode = sanitizeCsCode(rule["cs_code"])
        val ampRedirect =
            (rule["amp_redirect"] as? String)?.trim()?.takeIf { it.isNotEmpty() }

        val allowCookies = truthy(rule["allow_cookies"])
        val blockJsInline = compileBpcRegex(rule["block_js_inline"], domain)
        val filterInfo = compileBpcRegexInfo(rule["headers_filter"], domain)
        val uaMode = (rule["useragent"] as? String)?.trim()?.lowercase()
        val googlebot = uaMode == "googlebot"
        val userAgent =
            if (uaMode == "googlebot" || uaMode == "bingbot" || uaMode == "facebookbot") {
                BypassPaywallsEngine.resolveUserAgent(uaMode)
            } else {
                (rule["useragent_custom"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            }
        val referer =
            if (googlebot) {
                "https://www.google.com/"
            } else {
                BypassPaywallsEngine.resolveReferer(rule["referer"])
                    ?: (rule["referer_custom"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            }
        val customHeaders = LinkedHashMap<String, String>()
        (rule["headers_custom"] as? Map<*, *>)?.forEach { (key, value) ->
            val name = key?.toString()?.trim().orEmpty()
            if (name.isNotEmpty() && value != null) customHeaders[name] = value.toString()
        }
        val randomIpMode =
            (rule["random_ip"] as? String)?.trim()?.takeIf {
                it.isNotEmpty() && it != "0" && !it.equals("false", true)
            }
        val headerRule =
            if (
                userAgent != null ||
                    referer != null ||
                    customHeaders.isNotEmpty() ||
                    randomIpMode != null ||
                    googlebot
            ) {
                PaywallHeaderRule(
                    domain = domain,
                    userAgent = userAgent,
                    referer = referer,
                    customHeaders = customHeaders,
                    googlebot = googlebot,
                    randomIpMode = randomIpMode,
                    filterPattern = filterInfo?.pattern,
                    filterSource = filterInfo?.source,
                    filterFlags = filterInfo?.flags,
                )
            } else {
                null
            }

        val bpcData = LinkedHashMap<String, Any?>()
        if (truthy(rule["cs_block"])) bpcData["cs_block"] = 1
        fun putBpcData(key: String, raw: Any?) {
            if (raw == null) return
            val value = sanitizeValue(raw) ?: return
            if (value is String && value.isEmpty()) return
            if (value is Map<*, *> && value.isEmpty()) return
            if (value is List<*> && value.isEmpty()) return
            bpcData[key] = value
        }
        putBpcData("cs_param", rule["cs_param"])
        for (key in BPC_CUSTOM_DATA_KEYS) putBpcData(key, rule[key])
        val addExtCss = (rule["add_ext_link"] as? String)?.trim()
        val addExtType = (rule["add_ext_link_type"] as? String)?.trim()
        if (!addExtCss.isNullOrEmpty() && !addExtType.isNullOrEmpty()) {
            bpcData["add_ext_link"] =
                linkedMapOf("css" to addExtCss, "type" to addExtType)
        }

        return PaywallDomainRule(
            siteName = siteName,
            domain = domain,
            blockRegexes = blockRegexes,
            blockJsInline = blockJsInline,
            headers = headerRule,
            allowCookies = allowCookies,
            bpcData = bpcData,
            csCode = csCode,
            initialCss = buildInitialCss(csCode),
            ampRedirect = ampRedirect,
            ampUnhide = truthy(rule["amp_unhide"]),
            clearLocalStorage = shouldClearStorage,
            cookiePolicy = cookiePolicy,
        )
    }

    private val BPC_CUSTOM_DATA_KEYS =
        listOf(
            "ld_json",
            "ld_json_next",
            "ld_json_source",
            "ld_json_url",
            "ld_archive_is",
            "ld_audio",
            "nofix_msg",
        )

    private fun findException(
        exceptions: List<*>,
        target: String,
    ): Map<String, Any?>? {
        for (item in exceptions) {
            val map = toStringMap(item) ?: continue
            val domainValue = map["domain"] ?: continue
            val matches =
                when (domainValue) {
                    is String -> domainValue.equals(target, ignoreCase = true)
                    is List<*> ->
                        domainValue.any { entry ->
                            (entry as? String)?.trim()?.equals(target, ignoreCase = true) == true
                        }
                    else -> false
                }
            if (matches) return map
        }
        return null
    }

    private fun sanitizeCsCode(raw: Any?): Any? {
        val parsed =
            when (raw) {
                is String -> runCatching { BypassPaywallsParser.parseValue(raw) }.getOrNull()
                else -> raw
            } ?: return null
        val sanitized = sanitizeValue(parsed)
        return when (sanitized) {
            is List<*> -> sanitized.takeIf { it.isNotEmpty() }
            is Map<*, *> -> if (sanitized.isEmpty()) null else listOf(sanitized)
            else -> null
        }
    }

    private fun sanitizeValue(value: Any?): Any? =
        when (value) {
            null, is String, is Boolean, is Number -> value
            is BpcRegexLiteral -> value.source
            is Map<*, *> -> {
                val map = LinkedHashMap<String, Any?>()
                for ((key, item) in value) {
                    val stringKey = key?.toString() ?: continue
                    map[stringKey] = sanitizeValue(item)
                }
                map
            }
            is Iterable<*> -> value.map { sanitizeValue(it) }
            else -> null
        }

    private fun buildInitialCss(csCode: Any?): String {
        val sb = StringBuilder()
        fun visit(value: Any?) {
            when (value) {
                is Map<*, *> -> {
                    val hide = value["hide_elem"] as? String
                    if (!hide.isNullOrBlank()) {
                        sb.append(hide.trim()).append("{display:none!important}").append('\n')
                    }
                    val style = value["add_style"] as? String
                    if (!style.isNullOrBlank()) {
                        sb.append(style.trim()).append('\n')
                    }
                    value["elems"]?.let { visit(it) }
                }
                is Iterable<*> -> value.forEach { visit(it) }
            }
        }
        visit(csCode)
        return sb.toString()
    }

    private data class CompiledBpcRegex(
        val pattern: Pattern,
        val source: String,
        val flags: String,
    )

    private fun compileBpcRegex(raw: Any?, domain: String?): Pattern? =
        compileBpcRegexInfo(raw, domain)?.pattern

    private fun compileBpcRegexInfo(raw: Any?, domain: String?): CompiledBpcRegex? {
        var source: String
        val flags: String
        when (raw) {
            is BpcRegexLiteral -> {
                source = raw.source
                flags = raw.flags
            }
            is String -> {
                source = raw
                flags = ""
            }
            else -> return null
        }
        if (domain != null) {
            source = source.replace("{domain}", domain.replace(".", "\\."))
        }
        if (raw is String) {
            source = source.removePrefix("/")
            source = source.replace("//", "/")
            if (source.endsWith("/") && !source.endsWith("\\/")) {
                source = source.dropLast(1)
            }
        }
        val jsFlags =
            buildString {
                if ('i' in flags) append('i')
                if ('m' in flags) append('m')
                if ('s' in flags) append('s')
            }
        val patternSource = if (jsFlags.isNotEmpty()) "(?$jsFlags)$source" else source
        val pattern = runCatching { Pattern.compile(patternSource) }.getOrNull() ?: return null
        return CompiledBpcRegex(pattern, source, jsFlags)
    }

    private fun isValidDomainKey(domain: String): Boolean =
        domain.length in 3..253 &&
            domain.contains('.') &&
            domain.none { it.isWhitespace() || it == '/' || it == '#' || it == ':' }

    private fun truthy(value: Any?): Boolean =
        when (value) {
            null -> false
            is Boolean -> value
            is Number -> value.toDouble() != 0.0
            is String -> value.isNotEmpty() && value != "0" && !value.equals("false", true)
            else -> true
        }

    private fun numeric(value: Any?): Double =
        when (value) {
            is Number -> value.toDouble()
            is Boolean -> if (value) 1.0 else 0.0
            is String -> value.toDoubleOrNull() ?: 0.0
            else -> 0.0
        }

    private fun toStringMap(value: Any?): MutableMap<String, Any?>? {
        val map = value as? Map<*, *> ?: return null
        val result = LinkedHashMap<String, Any?>()
        for ((key, item) in map) {
            result[key?.toString() ?: continue] = item
        }
        return result
    }
}
