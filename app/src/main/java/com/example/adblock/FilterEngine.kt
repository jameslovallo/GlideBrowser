package com.example.adblock

import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

/** Broad resource types inferred for WebView subresource requests. */
enum class RequestType {
    DOCUMENT,
    SUBDOCUMENT,
    SCRIPT,
    STYLESHEET,
    IMAGE,
    FONT,
    MEDIA,
    XHR,
    PING,
    WEBSOCKET,
    OTHER,
    UNKNOWN,
}

internal object RuleTypeBits {
    const val DOCUMENT = 1 shl 0
    const val SUBDOCUMENT = 1 shl 1
    const val SCRIPT = 1 shl 2
    const val STYLESHEET = 1 shl 3
    const val IMAGE = 1 shl 4
    const val FONT = 1 shl 5
    const val MEDIA = 1 shl 6
    const val XHR = 1 shl 7
    const val PING = 1 shl 8
    const val WEBSOCKET = 1 shl 9
    const val OTHER = 1 shl 10
    const val POPUP = 1 shl 11
    const val ELEMHIDE = 1 shl 12
    const val GENERICHIDE = 1 shl 13
    const val SPECIFICHIDE = 1 shl 14

    const val ALL =
        DOCUMENT or SUBDOCUMENT or SCRIPT or STYLESHEET or IMAGE or FONT or MEDIA or XHR or PING or
            WEBSOCKET or OTHER
    const val LENIENT =
        SUBDOCUMENT or SCRIPT or STYLESHEET or IMAGE or FONT or MEDIA or XHR or PING or WEBSOCKET or
            OTHER

    fun bitFor(type: RequestType): Int =
        when (type) {
            RequestType.DOCUMENT -> DOCUMENT
            RequestType.SUBDOCUMENT -> SUBDOCUMENT
            RequestType.SCRIPT -> SCRIPT
            RequestType.STYLESHEET -> STYLESHEET
            RequestType.IMAGE -> IMAGE
            RequestType.FONT -> FONT
            RequestType.MEDIA -> MEDIA
            RequestType.XHR -> XHR
            RequestType.PING -> PING
            RequestType.WEBSOCKET -> WEBSOCKET
            RequestType.OTHER -> OTHER
            RequestType.UNKNOWN -> -1
        }
}

internal object Party {
    const val ANY = 0
    const val THIRD = 1
    const val FIRST = 2
}

/** Result of evaluating page-level exception rules such as `@@||site.com^$document`. */
class PagePolicy(
    val allowAll: Boolean = false,
    val elemHideDisabled: Boolean = false,
    val genericHideDisabled: Boolean = false,
)

/**
 * A parsed network filter rule. Host-only rules are indexed by hostname; all other rules are
 * indexed by a literal token so only a few candidates are tested per request.
 */
internal class NetworkRule(
    val pattern: String,
    val regexBody: String?,
    val isException: Boolean,
    val important: Boolean,
    val matchCase: Boolean,
    val typeMask: Int,
    val excludedTypeMask: Int,
    val party: Int,
    val domainOption: String?,
    val denyAllowOption: String?,
    val token: String?,
) {
    @Volatile private var compiled: Pattern? = null
    @Volatile private var compileFailed = false

    fun compiledPattern(): Pattern? {
        compiled?.let { return it }
        if (compileFailed) return null
        synchronized(this) {
            compiled?.let { return it }
            if (compileFailed) return null
            return try {
                compileRegex().also { compiled = it }
            } catch (_: Exception) {
                compileFailed = true
                null
            }
        }
    }

    private fun compileRegex(): Pattern {
        val flags = if (matchCase) 0 else Pattern.CASE_INSENSITIVE
        val body = regexBody
        if (body != null) return Pattern.compile(body, flags)
        val p = pattern
        val sb = StringBuilder(p.length + 26)
        var i = 0
        if (p.startsWith("||")) {
            // Domain anchor: matches at the start of the host name or any subdomain label.
            sb.append("^[a-z][a-z0-9+.\\-]*://(?:[^/?#]*\\.)?")
            i = 2
        } else if (p.startsWith("|")) {
            sb.append('^')
            i = 1
        }
        var end = p.length
        val endAnchor = end > i && p.endsWith("|")
        if (endAnchor) end -= 1
        val literal = StringBuilder()
        fun flushLiteral() {
            if (literal.isEmpty()) return
            appendQuoted(sb, literal.toString())
            literal.setLength(0)
        }
        while (i < end) {
            when (val c = p[i]) {
                '*' -> {
                    flushLiteral()
                    sb.append(".*")
                }
                '^' -> {
                    flushLiteral()
                    sb.append("(?:[^a-zA-Z0-9_.%\\-]|$)")
                }
                else -> literal.append(c)
            }
            i++
        }
        flushLiteral()
        if (endAnchor) sb.append('$')
        return Pattern.compile(sb.toString(), flags)
    }

    private companion object {
        fun appendQuoted(sb: StringBuilder, literal: String) {
            sb.append("\\Q")
            var idx = 0
            while (true) {
                val e = literal.indexOf("\\E", idx)
                if (e == -1) {
                    sb.append(literal.substring(idx))
                    break
                }
                sb.append(literal.substring(idx, e)).append("\\E\\\\E\\Q")
                idx = e + 2
            }
            sb.append("\\E")
        }
    }
}

internal class CosmeticRule(
    val selector: String,
    val excludeDomains: List<String>?,
) {
    fun isExcluded(host: String): Boolean {
        val ex = excludeDomains ?: return false
        for (domain in ex) {
            if (host == domain || host.endsWith(".$domain")) return true
        }
        return false
    }
}

internal class DomainPattern(raw: String) {
    private val plain: String = raw.lowercase()
    private val regex: Pattern? = if (plain.contains('*')) compileWildcard(plain) else null

    fun matches(host: String): Boolean {
        val r = regex
        if (r != null) return r.matcher(host).matches()
        return host == plain || host.endsWith(".$plain")
    }

    private fun compileWildcard(pattern: String): Pattern? {
        return try {
            val sb = StringBuilder("^")
            for (c in pattern) {
                when (c) {
                    '*' -> sb.append(".*")
                    '.', '+', '?', '^', '$', '(', ')', '[', ']', '{', '}', '|', '\\' ->
                        sb.append('\\').append(c)
                    else -> sb.append(c)
                }
            }
            sb.append('$')
            Pattern.compile(sb.toString())
        } catch (_: Exception) {
            null
        }
    }
}

internal class WildcardCosmeticRule(
    val selector: String,
    val includePatterns: List<DomainPattern>,
    val excludeDomains: List<String>?,
) {
    fun appliesTo(host: String): Boolean {
        val ex = excludeDomains
        if (ex != null) {
            for (domain in ex) {
                if (host == domain || host.endsWith(".$domain")) return false
            }
        }
        for (pattern in includePatterns) {
            if (pattern.matches(host)) return true
        }
        return false
    }
}

/** Domain options such as `domain=example.com|~sub.example.com` and `denyallow=...`. */
internal class DomainList(raw: String) {
    val positives: List<DomainPattern>
    val negatives: List<DomainPattern>

    init {
        val pos = ArrayList<DomainPattern>()
        val neg = ArrayList<DomainPattern>()
        for (entryRaw in raw.split('|')) {
            var entry = entryRaw.trim().lowercase()
            if (entry.isEmpty()) continue
            if (entry.startsWith("~")) {
                entry = entry.substring(1)
                if (entry.isNotEmpty()) neg.add(DomainPattern(entry))
            } else {
                pos.add(DomainPattern(entry))
            }
        }
        positives = pos
        negatives = neg
    }

    /** Matches a `domain=` option: applies unless excluded, and when positives exist must hit one. */
    fun matches(host: String): Boolean {
        for (n in negatives) if (n.matches(host)) return false
        if (positives.isEmpty()) return true
        for (p in positives) if (p.matches(host)) return true
        return false
    }

    /** Matches a `denyallow=` option: true when the host is listed. */
    fun anyMatches(host: String): Boolean {
        for (p in positives) if (p.matches(host)) return true
        return false
    }
}

internal object DomainLists {
    private val cache = ConcurrentHashMap<String, DomainList>()

    fun get(raw: String): DomainList = cache.getOrPut(raw) { DomainList(raw) }
}

internal fun hostOfUrl(url: String?): String {
    if (url.isNullOrEmpty()) return ""
    var start = url.indexOf("://")
    start = if (start >= 0) start + 3 else 0
    var end = url.length
    var i = start
    while (i < url.length) {
        val c = url[i]
        if (c == '/' || c == '?' || c == '#') {
            end = i
            break
        }
        i++
    }
    var host = url.substring(start, end)
    val at = host.lastIndexOf('@')
    if (at >= 0) host = host.substring(at + 1)
    if (host.startsWith("[")) {
        val close = host.indexOf(']')
        if (close >= 0) host = host.substring(1, close)
    } else {
        val colon = host.lastIndexOf(':')
        if (colon >= 0) host = host.substring(0, colon)
    }
    return host.lowercase()
}

internal fun sameSite(hostA: String, hostB: String): Boolean {
    if (hostA == hostB) return true
    return hostA.endsWith(".$hostB") || hostB.endsWith(".$hostA")
}

/**
 * Immutable compiled filter rules. Safe to read from any thread; regexes are compiled lazily
 * and cached on the rule.
 */
class FilterEngine private constructor(
    private val blockHosts: Set<String>,
    private val exceptionHosts: Set<String>,
    private val hostRules: Map<String, List<NetworkRule>>,
    private val patternRules: List<NetworkRule>,
    private val tokenIndex: Map<String, IntArray>,
    private val shortRules: List<NetworkRule>,
    private val genericCss: String,
    private val domainCosmetic: Map<String, List<CosmeticRule>>,
    private val wildcardCosmetic: List<WildcardCosmeticRule>,
    private val cosmeticExceptions: Map<String, Set<String>>,
    private val globalCosmeticExceptions: Set<String>,
    val networkRuleCount: Int,
    val cosmeticRuleCount: Int,
) {
    private val pagePolicyCache = ConcurrentHashMap<String, PagePolicy>()
    private val hostCssCache = ConcurrentHashMap<String, String>()

    fun shouldBlock(url: String, pageUrl: String?, type: RequestType): Boolean {
        if (url.isEmpty() || type == RequestType.DOCUMENT) return false
        val host = hostOfUrl(url)
        if (host.isEmpty()) return false
        val pageHost = pageUrl?.let { hostOfUrl(it) }?.takeIf { it.isNotEmpty() }
        if (pageHost != null && pagePolicy(pageUrl).allowAll) return false
        val thirdParty = pageHost != null && !sameSite(host, pageHost)
        val typeBit = RuleTypeBits.bitFor(type)

        var blockMatched = false
        var exceptionMatched = false
        var suffix = host
        while (true) {
            if (exceptionHosts.contains(suffix)) exceptionMatched = true
            if (blockHosts.contains(suffix)) blockMatched = true
            val options = hostRules[suffix]
            if (options != null) {
                for (rule in options) {
                    if (!matchesRequestRule(rule, url, host, pageHost, thirdParty, typeBit)) continue
                    if (rule.isException) {
                        exceptionMatched = true
                    } else if (rule.important) {
                        return true
                    } else {
                        blockMatched = true
                    }
                }
            }
            val dot = suffix.indexOf('.')
            if (dot == -1) break
            suffix = suffix.substring(dot + 1)
        }

        val candidates = collectPatternCandidates(url)
        if (candidates != null) {
            for (idx in candidates) {
                val rule = patternRules[idx]
                if (!matchesRequestRule(rule, url, host, pageHost, thirdParty, typeBit)) continue
                if (rule.isException) {
                    exceptionMatched = true
                } else if (rule.important) {
                    return true
                } else {
                    blockMatched = true
                }
            }
        }
        if (shortRules.isNotEmpty()) {
            for (rule in shortRules) {
                if (!matchesRequestRule(rule, url, host, pageHost, thirdParty, typeBit)) continue
                if (rule.isException) {
                    exceptionMatched = true
                } else if (rule.important) {
                    return true
                } else {
                    blockMatched = true
                }
            }
        }
        return blockMatched && !exceptionMatched
    }

    fun pagePolicy(pageUrl: String?): PagePolicy {
        if (pageUrl.isNullOrBlank()) return PagePolicy()
        val key = pageUrl.substringBefore('#')
        pagePolicyCache[key]?.let { return it }
        val computed = computePagePolicy(key)
        if (pagePolicyCache.size > 96) pagePolicyCache.clear()
        pagePolicyCache[key] = computed
        return computed
    }

    fun cosmeticCss(pageUrl: String?): String {
        if (pageUrl.isNullOrBlank()) return ""
        val policy = pagePolicy(pageUrl)
        if (policy.allowAll || policy.elemHideDisabled) return ""
        val host = hostOfUrl(pageUrl)
        if (host.isEmpty()) return ""
        val specific = specificCssForHost(host)
        if (policy.genericHideDisabled) return specific
        if (genericCss.isEmpty()) return specific
        if (specific.isEmpty()) return genericCss
        return genericCss + specific
    }

    private fun matchesRequestRule(
        rule: NetworkRule,
        url: String,
        host: String,
        pageHost: String?,
        thirdParty: Boolean,
        typeBit: Int,
    ): Boolean {
        if (typeBit == -1) {
            // The resource type could not be inferred. Apply type-constrained rules leniently,
            // but never apply document, popup, or cosmetic-only rules to subresources.
            if (rule.typeMask != 0 && (rule.typeMask and RuleTypeBits.LENIENT) == 0) return false
        } else {
            if (rule.typeMask != 0 && (rule.typeMask and typeBit) == 0) return false
            if (rule.excludedTypeMask != 0 && (rule.excludedTypeMask and typeBit) != 0) return false
        }
        when (rule.party) {
            Party.THIRD -> if (!thirdParty) return false
            Party.FIRST -> if (thirdParty) return false
        }
        val domainOption = rule.domainOption
        if (domainOption != null) {
            val ph = pageHost ?: return false
            if (!DomainLists.get(domainOption).matches(ph)) return false
        }
        val denyAllow = rule.denyAllowOption
        if (denyAllow != null && DomainLists.get(denyAllow).anyMatches(host)) return false
        if (rule.pattern.isEmpty() && rule.regexBody == null) return true
        val regex = rule.compiledPattern() ?: return false
        return regex.matcher(url).find()
    }

    private fun computePagePolicy(url: String): PagePolicy {
        val host = hostOfUrl(url)
        val allowAll = hasPageException(url, host, RuleTypeBits.DOCUMENT)
        val elemHide = !allowAll && hasPageException(url, host, RuleTypeBits.ELEMHIDE)
        val genericHide =
            !allowAll && !elemHide && hasPageException(url, host, RuleTypeBits.GENERICHIDE)
        return PagePolicy(allowAll, elemHide, genericHide)
    }

    private fun hasPageException(url: String, host: String, wantedBit: Int): Boolean {
        var suffix = host
        while (true) {
            val options = hostRules[suffix]
            if (options != null) {
                for (rule in options) {
                    if (pageExceptionMatches(rule, url, host, wantedBit)) return true
                }
            }
            val dot = suffix.indexOf('.')
            if (dot == -1) break
            suffix = suffix.substring(dot + 1)
        }
        val candidates = collectPatternCandidates(url)
        if (candidates != null) {
            for (idx in candidates) {
                if (pageExceptionMatches(patternRules[idx], url, host, wantedBit)) return true
            }
        }
        for (rule in shortRules) {
            if (pageExceptionMatches(rule, url, host, wantedBit)) return true
        }
        return false
    }

    private fun pageExceptionMatches(
        rule: NetworkRule,
        url: String,
        host: String,
        wantedBit: Int,
    ): Boolean {
        if (!rule.isException) return false
        if ((rule.typeMask and wantedBit) == 0) return false
        if ((rule.excludedTypeMask and wantedBit) != 0) return false
        if (rule.party == Party.THIRD) return false
        val domainOption = rule.domainOption
        if (domainOption != null && !DomainLists.get(domainOption).matches(host)) return false
        if (rule.pattern.isEmpty() && rule.regexBody == null) return true
        val regex = rule.compiledPattern() ?: return false
        return regex.matcher(url).find()
    }

    private fun collectPatternCandidates(url: String): IntArray? {
        if (tokenIndex.isEmpty()) return null
        val lower = url.lowercase()
        var set: HashSet<Int>? = null
        var tokenStart = -1
        val n = lower.length
        var i = 0
        while (i <= n) {
            val c = if (i < n) lower[i] else ' '
            val isAlnum = (c in 'a'..'z') || (c in '0'..'9')
            if (isAlnum) {
                if (tokenStart == -1) tokenStart = i
            } else if (tokenStart != -1) {
                if (i - tokenStart >= 3) {
                    val token = lower.substring(tokenStart, i)
                    val indices = tokenIndex[token]
                    if (indices != null) {
                        if (set == null) set = HashSet()
                        for (idx in indices) set.add(idx)
                    }
                }
                tokenStart = -1
            }
            i++
        }
        return set?.toIntArray()
    }

    private fun specificCssForHost(host: String): String {
        hostCssCache[host]?.let { return it }
        val exceptions = HashSet<String>()
        var suffix = host
        while (true) {
            cosmeticExceptions[suffix]?.let { exceptions.addAll(it) }
            val dot = suffix.indexOf('.')
            if (dot == -1) break
            suffix = suffix.substring(dot + 1)
        }
        val selectors = LinkedHashSet<String>()
        suffix = host
        while (true) {
            val rules = domainCosmetic[suffix]
            if (rules != null) {
                for (rule in rules) {
                    if (rule.selector in globalCosmeticExceptions) continue
                    if (rule.selector in exceptions) continue
                    if (!rule.isExcluded(host)) selectors.add(rule.selector)
                }
            }
            val dot = suffix.indexOf('.')
            if (dot == -1) break
            suffix = suffix.substring(dot + 1)
        }
        if (wildcardCosmetic.isNotEmpty()) {
            for (rule in wildcardCosmetic) {
                if (rule.selector in globalCosmeticExceptions) continue
                if (rule.selector in exceptions) continue
                if (rule.appliesTo(host)) selectors.add(rule.selector)
            }
        }
        val css = buildCss(selectors)
        if (hostCssCache.size > 128) hostCssCache.clear()
        hostCssCache[host] = css
        return css
    }

    companion object {
        val EMPTY: FilterEngine =
            FilterEngine(
                blockHosts = emptySet(),
                exceptionHosts = emptySet(),
                hostRules = emptyMap(),
                patternRules = emptyList(),
                tokenIndex = emptyMap(),
                shortRules = emptyList(),
                genericCss = "",
                domainCosmetic = emptyMap(),
                wildcardCosmetic = emptyList(),
                cosmeticExceptions = emptyMap(),
                globalCosmeticExceptions = emptySet(),
                networkRuleCount = 0,
                cosmeticRuleCount = 0,
            )

        fun compile(texts: List<String>): FilterEngine {
            if (texts.isEmpty()) return EMPTY
            val compiler = FilterCompiler()
            for (text in texts) compiler.parse(text)
            return compiler.build()
        }

        internal fun buildCss(selectors: Collection<String>): String {
            if (selectors.isEmpty()) return ""
            val sb = StringBuilder(selectors.size * 32)
            for (selector in selectors) {
                sb.append(selector).append("{display:none!important}")
            }
            return sb.toString()
        }

        internal fun create(
            blockHosts: Set<String>,
            exceptionHosts: Set<String>,
            hostRules: Map<String, List<NetworkRule>>,
            patternRules: List<NetworkRule>,
            tokenIndex: Map<String, IntArray>,
            shortRules: List<NetworkRule>,
            genericCss: String,
            domainCosmetic: Map<String, List<CosmeticRule>>,
            wildcardCosmetic: List<WildcardCosmeticRule>,
            cosmeticExceptions: Map<String, Set<String>>,
            globalCosmeticExceptions: Set<String>,
            networkRuleCount: Int,
            cosmeticRuleCount: Int,
        ): FilterEngine =
            FilterEngine(
                blockHosts = blockHosts,
                exceptionHosts = exceptionHosts,
                hostRules = hostRules,
                patternRules = patternRules,
                tokenIndex = tokenIndex,
                shortRules = shortRules,
                genericCss = genericCss,
                domainCosmetic = domainCosmetic,
                wildcardCosmetic = wildcardCosmetic,
                cosmeticExceptions = cosmeticExceptions,
                globalCosmeticExceptions = globalCosmeticExceptions,
                networkRuleCount = networkRuleCount,
                cosmeticRuleCount = cosmeticRuleCount,
            )
    }
}
