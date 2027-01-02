package com.example.adblock

/** A regular-expression literal as written in Bypass Paywalls Clean's JavaScript rule files. */
internal data class BpcRegexLiteral(val source: String, val flags: String = "")

/**
 * Parser for Bypass Paywalls Clean's declarative rule files.
 *
 * It reads the JavaScript object literal in `sites.js` and the JSON in `sites_updated.json`
 * without executing downloaded code. Only the data grammar used by those files is supported:
 * objects, arrays, strings, numbers, booleans, null, and regular-expression literals.
 */
internal object BypassPaywallsParser {
    private const val MAX_DEPTH = 64
    private val SITES_OBJECT = Regex("""(?:^|[^\w$])defaultSites\s*=""")

    fun parseSitesJs(source: String): Map<String, Any?> {
        val match =
            SITES_OBJECT.find(source)
                ?: throw IllegalArgumentException("defaultSites assignment was not found")
        val value = JsValueParser(source, match.range.last + 1).parseValue()
        @Suppress("UNCHECKED_CAST")
        return value as? Map<String, Any?>
            ?: throw IllegalArgumentException("defaultSites is not an object")
    }

    fun parseJsonObject(source: String): Map<String, Any?> {
        val value = JsValueParser(source, 0).parseValue()
        @Suppress("UNCHECKED_CAST")
        return value as? Map<String, Any?>
            ?: throw IllegalArgumentException("Expected a JSON object")
    }

    fun parseValue(source: String): Any? = JsValueParser(source, 0).parseValue()

    /** Normalizes BPC's comma-separated or array-style string lists. */
    fun stringList(value: Any?): List<String> =
        when (value) {
            is String ->
                value.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            is List<*> ->
                value.mapNotNull { item ->
                    (item as? String)?.trim()?.takeIf { it.isNotEmpty() }
                }
            else -> emptyList()
        }

    /** Mirrors BPC's compareKey: ignores a trailing parenthetical suffix and ignores case. */
    fun compareKey(a: String, b: String): Boolean =
        normalizeTitle(a) == normalizeTitle(b)

    private fun normalizeTitle(value: String): String =
        value.lowercase().replace(Regex("""\s\(.*\)"""), "")

    private class JsValueParser(private val source: String, start: Int) {
        private var pos = start
        private var depth = 0

        fun parseValue(): Any? {
            skipSpaceAndComments()
            if (pos >= source.length) fail("Unexpected end of input")
            depth++
            if (depth > MAX_DEPTH) fail("Rule nesting is too deep")
            try {
                val c = source[pos]
                return when {
                    c == '{' -> parseObject()
                    c == '[' -> parseArray()
                    c == '"' || c == '\'' -> parseString()
                    c == '/' -> parseRegex()
                    c == '-' || c == '+' || c.isDigit() ||
                        (c == '.' && pos + 1 < source.length && source[pos + 1].isDigit()) ->
                        parseNumber()
                    c.isLetter() || c == '_' || c == '$' -> parseIdentifierValue()
                    else -> fail("Unexpected character '$c'")
                }
            } finally {
                depth--
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            val result = LinkedHashMap<String, Any?>()
            skipSpaceAndComments()
            if (peek('}')) {
                pos++
                return result
            }
            while (true) {
                skipSpaceAndComments()
                if (peek('}')) {
                    pos++
                    break
                }
                val key =
                    if (peek('"') || peek('\'')) parseString()
                    else parseIdentifier()
                if (key.isEmpty()) fail("Empty object key")
                skipSpaceAndComments()
                expect(':')
                result[key] = parseValue()
                skipSpaceAndComments()
                when {
                    peek(',') -> {
                        pos++
                        skipSpaceAndComments()
                        if (peek('}')) {
                            pos++
                            break
                        }
                    }
                    peek('}') -> {
                        pos++
                        break
                    }
                    else -> fail("Expected ',' or '}' in object")
                }
            }
            return result
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            val result = ArrayList<Any?>()
            skipSpaceAndComments()
            if (peek(']')) {
                pos++
                return result
            }
            while (true) {
                skipSpaceAndComments()
                if (peek(']')) {
                    pos++
                    break
                }
                result.add(parseValue())
                skipSpaceAndComments()
                when {
                    peek(',') -> {
                        pos++
                        skipSpaceAndComments()
                        if (peek(']')) {
                            pos++
                            break
                        }
                    }
                    peek(']') -> {
                        pos++
                        break
                    }
                    else -> fail("Expected ',' or ']' in array")
                }
            }
            return result
        }

        private fun parseString(): String {
            val quote = source[pos++]
            val sb = StringBuilder()
            while (pos < source.length) {
                val c = source[pos++]
                if (c == quote) return sb.toString()
                if (c != '\\') {
                    sb.append(c)
                    continue
                }
                if (pos >= source.length) fail("Unterminated escape sequence")
                val escaped = source[pos++]
                when (escaped) {
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'v' -> sb.append('\u000B')
                    '0' -> sb.append('\u0000')
                    'x' -> sb.append(readHex(2).toChar())
                    'u' -> {
                        if (peek('{')) {
                            pos++
                            val end = source.indexOf('}', pos)
                            if (end == -1) fail("Unterminated Unicode escape")
                            val hex = source.substring(pos, end)
                            val codePoint = hex.toIntOrNull(16) ?: fail("Invalid Unicode escape")
                            if (codePoint !in 0..0x10FFFF) fail("Invalid Unicode code point")
                            sb.appendCodePoint(codePoint)
                            pos = end + 1
                        } else {
                            sb.append(readHex(4).toChar())
                        }
                    }
                    '\n' -> Unit
                    '\r' -> if (peek('\n')) pos++
                    else -> sb.append(escaped)
                }
            }
            fail("Unterminated string")
        }

        private fun parseRegex(): BpcRegexLiteral {
            expect('/')
            val sb = StringBuilder()
            var inCharacterClass = false
            while (pos < source.length) {
                val c = source[pos++]
                if (c == '\\') {
                    if (pos >= source.length) fail("Unterminated regular expression")
                    sb.append(c).append(source[pos++])
                    continue
                }
                if (c == '[') {
                    inCharacterClass = true
                } else if (c == ']') {
                    inCharacterClass = false
                } else if (c == '/' && !inCharacterClass) {
                    val flagsStart = pos
                    while (pos < source.length && source[pos].isLetter()) pos++
                    return BpcRegexLiteral(sb.toString(), source.substring(flagsStart, pos))
                }
                sb.append(c)
            }
            fail("Unterminated regular expression")
        }

        private fun parseNumber(): Double {
            val start = pos
            if (peek('-') || peek('+')) pos++
            while (pos < source.length && source[pos].isDigit()) pos++
            if (peek('.')) {
                pos++
                while (pos < source.length && source[pos].isDigit()) pos++
            }
            if (peek('e') || peek('E')) {
                pos++
                if (peek('-') || peek('+')) pos++
                while (pos < source.length && source[pos].isDigit()) pos++
            }
            return source.substring(start, pos).toDoubleOrNull() ?: fail("Invalid number")
        }

        private fun parseIdentifier(): String {
            val start = pos
            while (pos < source.length) {
                val c = source[pos]
                if (c.isLetterOrDigit() || c == '_' || c == '$') pos++ else break
            }
            return source.substring(start, pos)
        }

        private fun parseIdentifierValue(): Any? =
            when (val name = parseIdentifier()) {
                "true" -> true
                "false" -> false
                "null", "undefined", "NaN", "Infinity" -> null
                else -> name
            }

        private fun readHex(length: Int): Int {
            if (pos + length > source.length) fail("Invalid hex escape")
            val hex = source.substring(pos, pos + length)
            val value = hex.toIntOrNull(16) ?: fail("Invalid hex escape")
            pos += length
            return value
        }

        private fun skipSpaceAndComments() {
            while (pos < source.length) {
                val c = source[pos]
                when {
                    c == '\uFEFF' || c.isWhitespace() -> pos++
                    c == '/' && pos + 1 < source.length && source[pos + 1] == '/' -> {
                        pos += 2
                        while (pos < source.length && source[pos] != '\n' && source[pos] != '\r') {
                            pos++
                        }
                    }
                    c == '/' && pos + 1 < source.length && source[pos + 1] == '*' -> {
                        val end = source.indexOf("*/", pos + 2)
                        if (end == -1) fail("Unterminated comment")
                        pos = end + 2
                    }
                    else -> return
                }
            }
        }

        private fun peek(c: Char): Boolean = pos < source.length && source[pos] == c

        private fun expect(c: Char) {
            if (!peek(c)) fail("Expected '$c'")
            pos++
        }

        private fun fail(message: String): Nothing =
            throw IllegalArgumentException("$message at offset $pos")
    }
}

/** Minimal JSON writer used to embed parsed rule data safely in injected JavaScript. */
internal object BypassPaywallsJson {
    fun write(value: Any?): String {
        val sb = StringBuilder()
        writeValue(sb, value)
        return sb.toString()
    }

    private fun writeValue(sb: StringBuilder, value: Any?) {
        when (value) {
            null -> sb.append("null")
            is Boolean -> sb.append(if (value) "true" else "false")
            is Number -> {
                val d = value.toDouble()
                if (d.isFinite() && d == d.toLong().toDouble()) {
                    sb.append(d.toLong())
                } else if (d.isFinite()) {
                    sb.append(d)
                } else {
                    sb.append("null")
                }
            }
            is String -> writeString(sb, value)
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((key, item) in value) {
                    if (!first) sb.append(',')
                    first = false
                    writeString(sb, key?.toString() ?: "")
                    sb.append(':')
                    writeValue(sb, item)
                }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('[')
                var first = true
                for (item in value) {
                    if (!first) sb.append(',')
                    first = false
                    writeValue(sb, item)
                }
                sb.append(']')
            }
            else -> writeString(sb, value.toString())
        }
    }

    private fun writeString(sb: StringBuilder, value: String) {
        sb.append('"')
        for (c in value) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\u2028' -> sb.append("\\u2028")
                '\u2029' -> sb.append("\\u2029")
                else ->
                    if (c < ' ') {
                        sb.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                    } else {
                        sb.append(c)
                    }
            }
        }
        sb.append('"')
    }
}
