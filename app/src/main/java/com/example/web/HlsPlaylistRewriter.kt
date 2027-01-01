package com.example.web

import java.net.URI

/**
 * Rewrites every HTTP(S) URI in an HLS playlist so it loads through the local stream proxy,
 * and resolves Stripchat's `#EXT-X-MOUFLON` obfuscated segment URIs into ordinary lines.
 * Ported from SideHos's HlsPlaylistRewriter.
 */
object HlsPlaylistRewriter {
    private const val MOUFLON_PSCH_PREFIX = "#EXT-X-MOUFLON:PSCH:"
    private const val MOUFLON_URI_PREFIX = "#EXT-X-MOUFLON:URI:"
    private const val MOUFLON_FILE_PREFIX = "#EXT-X-MOUFLON:FILE:"
    private const val MOUFLON_TAG_PREFIX = "#EXT-X-MOUFLON:"
    private val URI_ATTRIBUTE_REGEX = Regex("URI=\"([^\"]*)\"")

    fun rewrite(playlist: String, playlistUri: URI, mapUri: (URI) -> String): String {
        val text = playlist.removePrefix("\uFEFF")
        val newline = if (text.contains("\r\n")) "\r\n" else "\n"
        val hadTrailingNewline = text.endsWith('\n')
        val lines = ArrayList<String>()
        var mouflonPkey = MouflonPlaylistDecoder.DEFAULT_PKEY
        var pendingMouflon: String? = null

        val rawLines = text.split('\n')
        val sourceLines =
            if (rawLines.isNotEmpty() && rawLines.last().isEmpty()) rawLines.dropLast(1) else rawLines
        for (rawLine in sourceLines) {
            val line = rawLine.trimEnd('\r')
            val trimmedStart = line.trimStart()
            if (trimmedStart.startsWith('#')) {
                if (trimmedStart.startsWith(MOUFLON_PSCH_PREFIX)) {
                    var value = trimmedStart.removePrefix(MOUFLON_PSCH_PREFIX)
                    val colon = value.lastIndexOf(':')
                    if (colon >= 0) value = value.substring(colon + 1)
                    if (value.isNotEmpty()) mouflonPkey = value
                    continue
                }
                if (trimmedStart.startsWith(MOUFLON_URI_PREFIX)) {
                    pendingMouflon =
                        MouflonPlaylistDecoder.decryptUri(
                            trimmedStart.removePrefix(MOUFLON_URI_PREFIX),
                            mouflonPkey,
                        )
                    continue
                }
                if (trimmedStart.startsWith(MOUFLON_FILE_PREFIX)) {
                    pendingMouflon =
                        MouflonPlaylistDecoder.decryptFile(
                            trimmedStart.removePrefix(MOUFLON_FILE_PREFIX),
                            mouflonPkey,
                        )
                    continue
                }
                if (trimmedStart.startsWith(MOUFLON_TAG_PREFIX)) {
                    continue
                }
                lines.add(
                    URI_ATTRIBUTE_REGEX.replace(line) { match ->
                        val mapped = tryMapReference(match.groupValues[1], playlistUri, mapUri)
                        if (mapped == null) match.value else "URI=\"$mapped\""
                    }
                )
            } else if (trimmedStart.isNotEmpty()) {
                // A MOUFLON URI/FILE tag overrides the placeholder URI line that follows it.
                val reference = pendingMouflon ?: line.trim()
                pendingMouflon = null
                lines.add(tryMapReference(reference, playlistUri, mapUri) ?: line)
            } else {
                lines.add(line)
            }
        }

        var output = lines.joinToString(newline)
        if (hadTrailingNewline && lines.isNotEmpty()) {
            output += newline
        }
        return output
    }

    private fun tryMapReference(reference: String, baseUri: URI, mapUri: (URI) -> String): String? {
        if (reference.isBlank()) return null
        val resolved =
            try {
                baseUri.resolve(reference.trim())
            } catch (_: Exception) {
                null
            } ?: return null
        val scheme = resolved.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        return mapUri(resolved)
    }
}
