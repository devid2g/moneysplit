package com.moneysplit.core

/** Base32 RFC 4648 senza padding (alfabeto A-Z, 2-7), usato per i segreti di evento. */
object Base32 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun encode(bytes: ByteArray): String {
        val sb = StringBuilder((bytes.size * 8 + 4) / 5)
        var buffer = 0
        var bits = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bits += 8
            while (bits >= 5) {
                sb.append(ALPHABET[(buffer shr (bits - 5)) and 0x1F])
                bits -= 5
            }
        }
        if (bits > 0) sb.append(ALPHABET[(buffer shl (5 - bits)) and 0x1F])
        return sb.toString()
    }

    /** Ignora maiuscole/minuscole, spazi e trattini; IllegalArgumentException su caratteri non validi. */
    fun decode(text: String): ByteArray {
        val clean = text.uppercase().filterNot { it == ' ' || it == '-' || it == '=' }
        val out = java.io.ByteArrayOutputStream(clean.length * 5 / 8)
        var buffer = 0
        var bits = 0
        for (c in clean) {
            val v = ALPHABET.indexOf(c)
            require(v >= 0) { "Carattere base32 non valido: $c" }
            buffer = (buffer shl 5) or v
            bits += 5
            if (bits >= 8) {
                out.write((buffer shr (bits - 8)) and 0xFF)
                bits -= 8
            }
        }
        return out.toByteArray()
    }
}

/** Base64 URL-safe senza padding (per i link: niente '+', '/', '='). */
object Base64Url {
    fun encode(bytes: ByteArray): String =
        Base64Codec.encode(bytes).trimEnd('=').replace('+', '-').replace('/', '_')

    fun decode(text: String): ByteArray {
        val std = text.trim().replace('-', '+').replace('_', '/')
        val padded = std + "=".repeat((4 - std.length % 4) % 4)
        return Base64Codec.decode(padded)
    }
}
