package com.example.adblock

import java.util.regex.Pattern

/**
 * Compiles Adblock Plus / uBlock Origin filter list syntax into a [FilterEngine].
 * Supports network filters (with common options and exceptions), hosts-file entries,
 * element hiding rules, cosmetic exceptions, `!#if` preprocessor blocks, and `$badfilter`.
 */
internal class FilterCompiler {
    private class ParsedNetworkRule(
        val key: String,
        val isBadfilter: Boolean,
        val host: String?,
        val rule: NetworkRule,
    )

    private class CondFrame(val parentActive: Boolean, var taken: Boolean)

    private inner class ConditionParser(private val tokens: List<String>) {
        private var pos = 0

        fun parse(): Boolean {
            var result = parseOr()
            if (pos < tokens.size) result = false
            return result
        }

        private fun parseOr(): Boolean {
            var value = parseAnd()
            while (pos < tokens.size && tokens[pos] == "||") {
                pos++
                val rhs = parseAnd()
                value = value || rhs
            }
            return value
        }

        private fun parseAnd(): Boolean {
            var value = parseNot()
            while (pos < tokens.size && tokens[pos] == "&&") {
                pos++
                val rhs = parseNot()
                value = value && rhs
            }
            return value
        }

        private fun parseNot(): Boolean {
            if (pos < tokens.size && tokens[pos] == "!") {
                pos++
                return !parseNot()
            }
            if (pos < tokens.size && tokens[pos] == "(") {
                pos++
                val value = parseOr()
                if (pos < tokens.size && tokens[pos] == ")") pos++
                return value
            }
            if (pos < tokens.size) {
                val name = tokens[pos]
                pos++
                return isEnvFlagEnabled(name)
            }
            return false
        }
    }

    private val parsedNetwork = ArrayList<ParsedNetworkRule>()
    private val genericSelectors = LinkedHashSet<String>()
    private val domainSelectors = HashMap<String, MutableList<CosmeticRule>>()
    private val wildcardSelectors = ArrayList<WildcardCosmeticRule>()
    private val domainCosmeticExceptions = HashMap<String, MutableSet<String>>()
    private val globalCosmeticExceptions = HashSet<String>()

    fun parse(text: String) {
        forEachActiveLine(text) { line -> handleLine(line) }
    }

    fun build(): FilterEngine {
        val badfilterKeys = HashSet<String>()
        for (parsed in parsedNetwork) {
            if (parsed.isBadfilter) badfilterKeys.add(parsed.key)
        }
        val blockHosts = HashSet<String>()
        val exceptionHosts = HashSet<String>()
        val hostRules = HashMap<String, MutableList<NetworkRule>>()
        val patternRules = ArrayList<NetworkRule>()
        val seenKeys = HashSet<String>()
        var networkCount = 0

        for (parsed in parsedNetwork) {
            if (parsed.isBadfilter) continue
            if (parsed.key in badfilterKeys) continue
            if (!seenKeys.add(parsed.key)) continue
            networkCount++
            val rule = parsed.rule
            val host = parsed.host
            if (host != null) {
                val optionFree =
                    rule.typeMask == 0 &&
                        rule.excludedTypeMask == 0 &&
                        rule.party == Party.ANY &&
                        !rule.important &&
                        rule.domainOption == null &&
                        rule.denyAllowOption == null
                if (optionFree) {
                    if (rule.isException) exceptionHosts.add(host) else blockHosts.add(host)
                } else {
                    hostRules.getOrPut(host) { ArrayList() }.add(rule)
                }
            } else {
                patternRules.add(rule)
            }
        }

        val tokenIndexMutable = HashMap<String, MutableList<Int>>()
        val shortRules = ArrayList<NetworkRule>()
        for ((index, rule) in patternRules.withIndex()) {
            val token = rule.token
            if (token != null) {
                tokenIndexMutable.getOrPut(token) { ArrayList() }.add(index)
            } else {
                shortRules.add(rule)
            }
        }
        val tokenIndex = HashMap<String, IntArray>(tokenIndexMutable.size)
        for ((token, indices) in tokenIndexMutable) {
            tokenIndex[token] = indices.toIntArray()
        }

        val genericEffective = ArrayList<String>(genericSelectors.size)
        for (selector in genericSelectors) {
            if (selector !in globalCosmeticExceptions) genericEffective.add(selector)
        }
        genericEffective.sortBy { it.length }
        val cappedGeneric =
            if (genericEffective.size > GENERIC_COSMETIC_LIMIT) {
                genericEffective.subList(0, GENERIC_COSMETIC_LIMIT)
            } else {
                genericEffective
            }
        val genericCss = FilterEngine.buildCss(cappedGeneric)

        val domainMap = HashMap<String, List<CosmeticRule>>(domainSelectors.size)
        var specificCount = 0
        for ((domain, list) in domainSelectors) {
            val seen = HashSet<String>()
            val unique = ArrayList<CosmeticRule>(list.size)
            for (rule in list) {
                val dedupeKey =
                    rule.selector + "\u0000" + (rule.excludeDomains?.joinToString("|") ?: "")
                if (seen.add(dedupeKey)) unique.add(rule)
            }
            specificCount += unique.size
            domainMap[domain] = unique
        }

        val cosmeticExceptions = HashMap<String, Set<String>>(domainCosmeticExceptions.size)
        for ((domain, set) in domainCosmeticExceptions) {
            cosmeticExceptions[domain] = set
        }

        val cosmeticCount = cappedGeneric.size + specificCount + wildcardSelectors.size
        return FilterEngine.create(
            blockHosts = blockHosts,
            exceptionHosts = exceptionHosts,
            hostRules = hostRules,
            patternRules = patternRules,
            tokenIndex = tokenIndex,
            shortRules = shortRules,
            genericCss = genericCss,
            domainCosmetic = domainMap,
            wildcardCosmetic = wildcardSelectors,
            cosmeticExceptions = cosmeticExceptions,
            globalCosmeticExceptions = globalCosmeticExceptions,
            networkRuleCount = networkCount,
            cosmeticRuleCount = cosmeticCount,
        )
    }

    private fun forEachActiveLine(text: String, action: (String) -> Unit) {
        var pos = 0
        val n = text.length
        val stack = ArrayList<CondFrame>()
        var active = true
        while (pos < n) {
            var end = text.indexOf('\n', pos)
            if (end == -1) end = n
            var line = text.substring(pos, end)
            pos = if (end < n) end + 1 else n
            if (line.endsWith("\r")) line = line.substring(0, line.length - 1)
            val s = line.trim()
            if (s.isEmpty()) continue
            if (s.startsWith("!#")) {
                when {
                    s.startsWith("!#if ") -> {
                        val cond = evaluateCondition(s.substring(5).trim())
                        stack.add(CondFrame(active, cond))
                        active = active && cond
                    }
                    s == "!#else" || s.startsWith("!#else ") -> {
                        val frame = stack.lastOrNull() ?: continue
                        active = frame.parentActive && !frame.taken
                        frame.taken = true
                    }
                    s == "!#endif" -> {
                        val frame = stack.removeLastOrNull() ?: continue
                        active = frame.parentActive
                    }
                }
                continue
            }
            if (!active) continue
            if (s.startsWith("!") || s.startsWith("[")) continue
            action(s)
        }
    }

    private fun evaluateCondition(expr: String): Boolean {
        if (expr.isEmpty()) return false
        val tokens = ArrayList<String>()
        var i = 0
        while (i < expr.length) {
            val c = expr[i]
            when {
                c.isWhitespace() -> i++
                c == '!' || c == '(' || c == ')' -> {
                    tokens.add(c.toString())
                    i++
                }
                c == '&' && i + 1 < expr.length && expr[i + 1] == '&' -> {
                    tokens.add("&&")
                    i += 2
                }
                c == '|' && i + 1 < expr.length && expr[i + 1] == '|' -> {
                    tokens.add("||")
                    i += 2
                }
                c.isLetterOrDigit() || c == '_' -> {
                    val start = i
                    while (i < expr.length && (expr[i].isLetterOrDigit() || expr[i] == '_')) i++
                    tokens.add(expr.substring(start, i))
                }
                else -> i++
            }
        }
        return try {
            ConditionParser(tokens).parse()
        } catch (_: Exception) {
            false
        }
    }

    private fun handleLine(s: String) {
        if (
            s.startsWith("0.0.0.0 ") ||
                s.startsWith("127.0.0.1 ") ||
                s.startsWith(":: ")
        ) {
            val parts = s.split(' ', '\t')
            if (parts.size >= 2) {
                val domain = parts[1].trim().substringBefore('#').trim().lowercase()
                if (isValidHostName(domain)) addHostEntry(domain)
            }
            return
        }
        val separator = findCosmeticSeparator(s)
        if (separator != null) {
            handleCosmeticLine(s, separator)
            return
        }
        if (s.startsWith("#")) return
        if (s.any { it.isWhitespace() }) return
        handleNetworkLine(s)
    }

    private fun addHostEntry(domain: String) {
        val rule =
            NetworkRule(
                pattern = "",
                regexBody = null,
                isException = false,
                important = false,
                matchCase = false,
                typeMask = 0,
                excludedTypeMask = 0,
                party = Party.ANY,
                domainOption = null,
                denyAllowOption = null,
                token = null,
            )
        parsedNetwork.add(
            ParsedNetworkRule(
                key = "||$domain^",
                isBadfilter = false,
                host = domain,
                rule = rule,
            )
        )
    }

    private fun findCosmeticSeparator(s: String): String? {
        // Skip network rules that contain a '#' only after a host/path? Cosmetic separators are
        // distinctive enough to check directly; longer/separation-specific tokens come first.
        for (sep in COSMETIC_SEPARATORS) {
            if (s.contains(sep)) return sep
        }
        return null
    }

    private fun handleCosmeticLine(s: String, separator: String) {
        if (separator != "##" && separator != "#@#") return
        val idx = s.indexOf(separator)
        if (idx < 0) return
        val domainPart = s.substring(0, idx).trim()
        val selector = s.substring(idx + separator.length).trim()
        if (selector.isEmpty()) return
        if (selector.startsWith("+js(")) return
        if (selector.length > 512) return
        if (selector.any { it == '{' || it == '}' || it == '<' || it == '\u0000' }) return
        if (PROCEDURAL_SELECTOR.matcher(selector).find()) return

        val positives = ArrayList<String>()
        val negatives = ArrayList<String>()
        if (domainPart.isNotEmpty()) {
            for (entryRaw in domainPart.split(',')) {
                var entry = entryRaw.trim().lowercase()
                if (entry.isEmpty()) continue
                if (entry.startsWith("~")) {
                    entry = entry.substring(1)
                    if (entry.isNotEmpty() && !entry.contains('*')) negatives.add(entry)
                } else {
                    if (entry.startsWith(".")) entry = entry.substring(1)
                    if (entry.isNotEmpty()) positives.add(entry)
                }
            }
        }
        if (separator == "#@#") {
            if (domainPart.isEmpty()) {
                globalCosmeticExceptions.add(selector)
            } else {
                for (domain in positives) {
                    if (domain.contains('*')) continue
                    domainCosmeticExceptions.getOrPut(domain) { HashSet() }.add(selector)
                }
            }
            return
        }
        val excludes = if (negatives.isEmpty()) null else negatives
        if (positives.isEmpty()) {
            // Rules like `~example.com##.ad` hide everywhere except listed sites; exclusions on
            // generic rules are ignored to keep one shared stylesheet.
            genericSelectors.add(selector)
        } else {
            for (domain in positives) {
                if (domain.contains('*')) {
                    wildcardSelectors.add(
                        WildcardCosmeticRule(
                            selector = selector,
                            includePatterns = listOf(DomainPattern(domain)),
                            excludeDomains = excludes,
                        )
                    )
                } else {
                    domainSelectors.getOrPut(domain) { ArrayList() }.add(CosmeticRule(selector, excludes))
                }
            }
        }
    }

    private fun handleNetworkLine(rawLine: String) {
        var line = rawLine
        var isException = false
        if (line.startsWith("@@")) {
            isException = true
            line = line.substring(2)
        }
        if (line.isEmpty()) return

        var body = line
        var optionsPart: String? = null
        if (body.startsWith("/")) {
            // Regex rule: find the closing unescaped '/' that is followed by options or the end.
            var close = -1
            var i = 1
            while (i < body.length) {
                val c = body[i]
                if (c == '\\') {
                    i += 2
                    continue
                }
                if (c == '/' && (i == body.length - 1 || body[i + 1] == '$')) {
                    close = i
                    break
                }
                i++
            }
            if (close <= 0) return
            val after = body.substring(close + 1)
            if (after.startsWith("$")) {
                optionsPart = after.substring(1)
            } else if (after.isNotEmpty()) {
                return
            }
            body = body.substring(0, close + 1)
        } else {
            val dollar = body.lastIndexOf('$')
            if (dollar > 0) {
                optionsPart = body.substring(dollar + 1)
                body = body.substring(0, dollar)
            }
        }
        if (body.isEmpty()) return

        var typeMask = 0
        var excludedTypeMask = 0
        var party = Party.ANY
        var domainOption: String? = null
        var denyAllowOption: String? = null
        var important = false
        var matchCase = false
        var isBadfilter = false
        var skipRule = false
        val normalizedOptions = ArrayList<String>()

        if (!optionsPart.isNullOrEmpty()) {
            for (rawOption in optionsPart.split(',')) {
                var option = rawOption.trim()
                if (option.isEmpty()) continue
                val negated = option.startsWith("~")
                if (negated) option = option.substring(1)
                if (option.isEmpty()) continue
                val lower = option.lowercase()
                val eq = lower.indexOf('=')
                val name = if (eq >= 0) lower.substring(0, eq) else lower
                val valueRaw = if (eq >= 0) option.substring(eq + 1) else null
                val value = valueRaw?.trim()?.lowercase()

                if (name == "badfilter") {
                    isBadfilter = true
                    continue
                }
                val typeBit = typeBitForOption(name)
                if (typeBit != 0) {
                    if (negated) excludedTypeMask = excludedTypeMask or typeBit
                    else typeMask = typeMask or typeBit
                    normalizedOptions.add((if (negated) "~" else "") + name)
                    continue
                }
                when (name) {
                    "third-party",
                    "3p" -> {
                        party = if (negated) Party.FIRST else Party.THIRD
                        normalizedOptions.add((if (negated) "~" else "") + "third-party")
                    }
                    "first-party",
                    "1p" -> {
                        party = if (negated) Party.THIRD else Party.FIRST
                        normalizedOptions.add((if (negated) "~" else "") + "first-party")
                    }
                    "strict3p" -> {
                        if (!negated) party = Party.THIRD
                        normalizedOptions.add((if (negated) "~" else "") + "strict3p")
                    }
                    "strict1p" -> {
                        if (!negated) party = Party.FIRST
                        normalizedOptions.add((if (negated) "~" else "") + "strict1p")
                    }
                    "domain",
                    "from" -> {
                        if (negated || value.isNullOrEmpty()) {
                            skipRule = true
                        } else {
                            val cleaned = value.trim('|')
                            domainOption =
                                if (domainOption == null) cleaned else "$domainOption|$cleaned"
                            normalizedOptions.add("$name=$cleaned")
                        }
                    }
                    "denyallow" -> {
                        if (negated || value.isNullOrEmpty()) {
                            skipRule = true
                        } else {
                            denyAllowOption = value.trim('|')
                            normalizedOptions.add("denyallow=$denyAllowOption")
                        }
                    }
                    "important" -> {
                        if (!negated) important = true
                        normalizedOptions.add((if (negated) "~" else "") + "important")
                    }
                    "match-case" -> {
                        if (!negated) matchCase = true
                        normalizedOptions.add((if (negated) "~" else "") + "match-case")
                    }
                    "ipaddress" -> {
                        normalizedOptions.add((if (negated) "~" else "") + "ipaddress")
                    }
                    "redirect",
                    "redirect-rule",
                    "csp",
                    "removeparam",
                    "queryprune",
                    "urlskip",
                    "replace",
                    "uritransform",
                    "permissions",
                    "rewrite",
                    "cookie",
                    "method",
                    "to",
                    "header",
                    "cname",
                    "reason",
                    "inline-script",
                    "dnstype",
                    "dnsrewrite",
                    "client",
                    "ctag" -> skipRule = true
                    else -> skipRule = true
                }
            }
        }
        if (skipRule) return

        val regexBody: String?
        val host: String?
        val pattern: String
        val token: String?
        if (body.startsWith("/") && body.endsWith("/") && body.length > 2) {
            regexBody = body.substring(1, body.length - 1)
            host = null
            pattern = ""
            token = longestToken(regexBody)
        } else {
            regexBody = null
            val hostCandidate = parseHostOnlyPattern(body)
            if (hostCandidate != null) {
                host = hostCandidate
                pattern = ""
                token = null
            } else {
                host = null
                val normalized = if (matchCase) body else body.lowercase()
                pattern = normalized
                token = longestToken(normalized)
            }
        }

        if (regexBody != null) {
            try {
                Pattern.compile(regexBody)
            } catch (_: Exception) {
                return
            }
        }

        val rule =
            NetworkRule(
                pattern = pattern,
                regexBody = regexBody,
                isException = isException,
                important = important,
                matchCase = matchCase,
                typeMask = typeMask,
                excludedTypeMask = excludedTypeMask,
                party = party,
                domainOption = domainOption,
                denyAllowOption = denyAllowOption,
                token = token,
            )
        val canonicalPattern =
            when {
                host != null -> "||$host^"
                regexBody != null -> "/$regexBody/"
                else -> pattern
            }
        val optKey = normalizedOptions.sorted().joinToString(",")
        val key =
            (if (isException) "@@" else "") +
                canonicalPattern +
                (if (optKey.isEmpty()) "" else "\$$optKey")
        parsedNetwork.add(ParsedNetworkRule(key, isBadfilter, host, rule))
    }

    private fun typeBitForOption(name: String): Int =
        when (name) {
            "script" -> RuleTypeBits.SCRIPT
            "image" -> RuleTypeBits.IMAGE
            "stylesheet", "css" -> RuleTypeBits.STYLESHEET
            "xmlhttprequest", "xhr" -> RuleTypeBits.XHR
            "subdocument", "frame" -> RuleTypeBits.SUBDOCUMENT
            "media" -> RuleTypeBits.MEDIA
            "font" -> RuleTypeBits.FONT
            "object", "object-subrequest" -> RuleTypeBits.OTHER
            "ping", "beacon" -> RuleTypeBits.PING
            "websocket" -> RuleTypeBits.WEBSOCKET
            "other" -> RuleTypeBits.OTHER
            "document", "doc" -> RuleTypeBits.DOCUMENT
            "popup", "popunder" -> RuleTypeBits.POPUP
            "all" -> RuleTypeBits.ALL
            "elemhide", "ehide" -> RuleTypeBits.ELEMHIDE
            "generichide", "ghide" -> RuleTypeBits.GENERICHIDE
            "specifichide", "shide" -> RuleTypeBits.SPECIFICHIDE
            else -> 0
        }

    private fun parseHostOnlyPattern(body: String): String? {
        if (!body.startsWith("||")) return null
        var rest = body.substring(2)
        if (rest.endsWith("^")) rest = rest.dropLast(1)
        else if (rest.endsWith("/")) rest = rest.dropLast(1)
        if (rest.isEmpty()) return null
        for (c in rest) {
            if (c == '/' || c == '*' || c == '^' || c == '|' || c == '?' || c == '#' || c == '$') {
                return null
            }
        }
        val lower = rest.lowercase()
        return if (isValidHostName(lower)) lower else null
    }

    private fun isValidHostName(host: String): Boolean {
        if (host.isEmpty() || host.length > 253 || !host.contains('.')) return false
        if (host.startsWith('.') || host.startsWith('-') || host.endsWith('.') || host.endsWith('-')) {
            return false
        }
        for (c in host) {
            if (!(c in 'a'..'z' || c in '0'..'9' || c == '.' || c == '-')) return false
        }
        return true
    }

    private fun longestToken(source: String): String? {
        var bestStart = -1
        var bestLen = 0
        var runStart = -1
        val n = source.length
        var i = 0
        while (i <= n) {
            val c = if (i < n) source[i].lowercaseChar() else ' '
            val isAlnum = (c in 'a'..'z') || (c in '0'..'9')
            if (isAlnum) {
                if (runStart == -1) runStart = i
            } else if (runStart != -1) {
                val len = i - runStart
                if (len > bestLen) {
                    bestLen = len
                    bestStart = runStart
                }
                runStart = -1
            }
            i++
        }
        if (bestLen < 3 || bestStart < 0) return null
        return source.substring(bestStart, bestStart + bestLen).lowercase()
    }

    private fun isEnvFlagEnabled(rawName: String): Boolean =
        when (rawName.lowercase()) {
            "env_mobile" -> true
            "env_chromium" -> true
            else -> false
        }

    companion object {
        private const val GENERIC_COSMETIC_LIMIT = 4000
        private val COSMETIC_SEPARATORS =
            arrayOf("#@?#", "#@$#", "#@%#", "#@#", "#$?#", "#$#", "#%#", "#?#", "##")
        private val PROCEDURAL_SELECTOR =
            Pattern.compile(
                ":(?:has-text|matches-css|matches-path|matches-attr|upward|nth-ancestor|xpath|" +
                    "remove|style|others|watch-attr|min-text-length|matches-property|spath|" +
                    "shadow|contains|if|if-not|compile|-abp-|-ext-)"
            )
    }
}
