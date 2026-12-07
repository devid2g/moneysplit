package com.moneysplit.core

import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Errore di cifratura da mostrare all'utente. */
class CryptoException(message: String) : Exception(message)

/** Usi distinti della chiave di evento: ogni uso ha la sua chiave derivata. */
enum class KeyPurpose(val info: String) {
    /** Scambio dei dati tra telefoni (LAN, file .msync). */
    SYNC("ms-sync-v1"),

    /** Link via WhatsApp: spesa (#e=), riepilogo (#r=), aggiornamento (#s=). */
    LINK("ms-link-v1"),

    /** Etichetta pubblica dell'evento annunciata in rete. */
    TAG("ms-tag-v1")
}

/**
 * Cifratura per evento (docs/SPEC.md §6.1).
 *
 * - Segreto di evento: 128 bit casuali (base32), condiviso solo tramite l'invito.
 * - Chiavi: HKDF-SHA256 (RFC 5869), ikm = segreto, salt = id evento, info = uso ([KeyPurpose]).
 *   Stesse primitive di WebCrypto, così la pagina web può derivare le stesse chiavi.
 * - Messaggio: `[versione=1][IV 12 byte][AES-256-GCM(testo) + tag 16 byte]`, AAD = id evento.
 */
object EventCrypto {
    const val FORMAT_VERSION: Byte = 1
    private const val IV_SIZE = 12
    private const val TAG_BITS = 128
    private const val SECRET_BYTES = 16
    private val random = SecureRandom()

    fun isValidSecret(secret: String): Boolean =
        runCatching { Base32.decode(secret).size == SECRET_BYTES }.getOrDefault(false)

    fun deriveKey(secret: String, eventId: String, purpose: KeyPurpose): ByteArray {
        val ikm = runCatching { Base32.decode(secret) }.getOrNull()
        if (ikm == null || ikm.size != SECRET_BYTES) throw CryptoException("Chiave dell'evento non valida.")
        return hkdfSha256(ikm, eventId.toByteArray(Charsets.UTF_8), purpose.info.toByteArray(Charsets.UTF_8), 32)
    }

    fun encrypt(key: ByteArray, eventId: String, plain: ByteArray): ByteArray {
        val iv = ByteArray(IV_SIZE).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(eventId.toByteArray(Charsets.UTF_8))
        return byteArrayOf(FORMAT_VERSION) + iv + cipher.doFinal(plain)
    }

    fun decrypt(key: ByteArray, eventId: String, message: ByteArray): ByteArray {
        if (message.size < 1 + IV_SIZE + TAG_BITS / 8) throw CryptoException("Dati incompleti.")
        if (message[0] != FORMAT_VERSION) {
            throw CryptoException("Formato non compatibile: aggiorna Moneysplit su tutti i telefoni.")
        }
        val iv = message.copyOfRange(1, 1 + IV_SIZE)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(eventId.toByteArray(Charsets.UTF_8))
        return try {
            cipher.doFinal(message, 1 + IV_SIZE, message.size - 1 - IV_SIZE)
        } catch (_: AEADBadTagException) {
            throw CryptoException("Dati non leggibili: chiave dell'evento diversa o dati alterati.")
        }
    }

    /**
     * Etichetta pubblica dell'evento (16 caratteri esadecimali): permette di riconoscere un evento
     * in comune su un altro telefono senza rivelarne id o nome.
     */
    fun eventTag(secret: String, eventId: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(deriveKey(secret, eventId, KeyPurpose.TAG), "HmacSHA256"))
        return mac.doFinal("tag".toByteArray(Charsets.UTF_8)).take(8).joinToString("") { "%02x".format(it) }
    }

    /** HKDF-SHA256 (RFC 5869): extract + expand. */
    internal fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        require(length in 1..255 * 32)
        val mac = Mac.getInstance("HmacSHA256")
        val effectiveSalt = if (salt.isEmpty()) ByteArray(32) else salt
        mac.init(SecretKeySpec(effectiveSalt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val out = java.io.ByteArrayOutputStream(length)
        var block = ByteArray(0)
        var counter = 1
        while (out.size() < length) {
            mac.update(block)
            mac.update(info)
            mac.update(counter.toByte())
            block = mac.doFinal()
            out.write(block, 0, minOf(block.size, length - out.size()))
            counter++
        }
        return out.toByteArray()
    }
}
