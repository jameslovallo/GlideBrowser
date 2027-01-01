package com.example.web

import java.security.MessageDigest

/**
 * Decodes the non-standard `#EXT-X-MOUFLON` segment tags used by Stripchat's Doppio CDN
 * HLS playlists (ported from SideHos's MouflonPlaylistDecoder).
 *
 * The CDN serves a placeholder `media.mp4` line and puts the real, encrypted segment URI
 * in the preceding `#EXT-X-MOUFLON:URI:` tag. Keep [KEYS] and [DEFAULT_PKEY] in one place
 * so future Stripchat key rotations are a one-line update.
 */
object MouflonPlaylistDecoder {
    const val DEFAULT_PKEY = "Fq6m2TO2ZeBkRPm9"

    private val KEYS =
        mapOf(
            "Zokee2OhPh9kugh4" to "Quean4cai9boJa5a",
            "Zeechoej4aleeshi" to "ubahjae7goPoodi6",
            "Ook7quaiNgiyuhai" to "EQueeGh2kaewa3ch",
            "Fq6m2TO2ZeBkRPm9" to "xb6di1NF9EFXHUwb",
            "GrRncsoByZmsiT6L" to "NigHYyOD9l4rvAEb",
            "1Dzcc6OjP73LKbtI" to "Y64UVwX5RrIWnOLp",
            "N2oLovTIXb0o28Uj" to "ABE7Sj8jh3oPM2ae",
            "NTK9aqcLmNFMWrpQ" to "tOcYOap4Ty1l9Jzb",
            "7uUnbD0jMCB9GH32" to "lzCQ6QBTnLpB0zMF",
            "Ohi7eTRBpkAuML0l" to "kExe29N2sLFrHGqu",
            "OLzu7QlySkG2fVRn" to "CsovScFH9VirSJ4Z",
        )

    private val TOKEN_REGEX = Regex("_([A-Za-z0-9+/=]{10,})")

    fun decryptUri(uri: String, pkey: String): String {
        if (uri.isEmpty()) return uri
        val match = TOKEN_REGEX.find(uri) ?: return uri
        val token = match.groupValues[1]
        val decoded = decrypt(token, pkey, reverseToken = true)
        if (decoded.isEmpty() || decoded == token) return uri
        val tokenRange = match.groups[1]!!.range
        return uri.replaceRange(tokenRange, decoded)
    }

    fun decryptFile(token: String, pkey: String): String = decrypt(token, pkey, reverseToken = false)

    private fun decrypt(token: String, pkey: String, reverseToken: Boolean): String {
        if (token.isEmpty()) return token
        val candidate = if (reverseToken) token.reversed() else token
        val data = decodeBase64(candidate)
        if (data.isEmpty()) return token
        val key = KEYS[pkey] ?: KEYS[DEFAULT_PKEY]!!
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val builder = StringBuilder(data.size)
        for (i in data.indices) {
            val value = (data[i].toInt() xor hash[i % hash.size].toInt()).toChar()
            if (value.code >= 0x20 && value.code != 0x7F) {
                builder.append(value)
            }
        }
        return builder.toString()
    }

    private fun decodeBase64(text: String): ByteArray {
        val bytes = ArrayList<Byte>(text.length * 3 / 4)
        var buffer = 0
        var bits = 0
        for (ch in text) {
            if (ch == '=') break
            val value =
                when (ch) {
                    in 'A'..'Z' -> ch - 'A'
                    in 'a'..'z' -> ch - 'a' + 26
                    in '0'..'9' -> ch - '0' + 52
                    '+' -> 62
                    '/' -> 63
                    else -> continue
                }
            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                bytes.add(((buffer shr bits) and 0xFF).toByte())
            }
        }
        return bytes.toByteArray()
    }
}
