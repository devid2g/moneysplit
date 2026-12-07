package com.moneysplit.core

import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Stato di un evento cifrato: [tag] pubblico per riconoscere l'evento, [data] cifrati con la chiave SYNC. */
class SealedEvent(val tag: String, val data: ByteArray)

/** Esito dell'apertura di un aggiornamento ricevuto. */
sealed interface OpenResult {
    data class Ok(val payload: SyncPayload) : OpenResult
    /** Nessun evento con quel tag su questo telefono (non sei stato invitato). */
    data object UnknownEvent : OpenResult
    data class Invalid(val message: String) : OpenResult
}

/**
 * Pacchetto di sincronizzazione (docs/SPEC.md §6.1 e §6.3):
 * JSON del [SyncPayload] → gzip → AES-256-GCM con la chiave SYNC dell'evento (AAD = id evento).
 *
 * Forma testuale (link `#s=` e file `.msync`): `<tag>.<base64url(dati cifrati)>`.
 */
object SyncCodec {
    /** Oltre questa lunghezza il link diventa scomodo: si usa il file .msync. */
    const val MAX_LINK_CHARS = 8_000
    const val FILE_EXTENSION = "msync"
    private const val MAX_PLAIN_BYTES = 16 * 1024 * 1024

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    /** Tag di tutti gli eventi di cui il telefono ha la chiave: tag → id evento. */
    fun tagsOf(vault: EventVault): Map<String, String> =
        vault.eventKeys
            .filter { k -> vault.event(k.eventId) != null && EventCrypto.isValidSecret(k.secret) }
            .associate { EventCrypto.eventTag(it.secret, it.eventId) to it.eventId }

    fun seal(vault: EventVault, eventId: String): SealedEvent {
        val secret = secretOf(vault, eventId)
        val plain = gzip(json.encodeToString(SyncPayload.serializer(), SyncMerge.payloadOf(vault, eventId)).toByteArray(Charsets.UTF_8))
        val key = EventCrypto.deriveKey(secret, eventId, KeyPurpose.SYNC)
        return SealedEvent(EventCrypto.eventTag(secret, eventId), EventCrypto.encrypt(key, eventId, plain))
    }

    fun open(vault: EventVault, sealed: SealedEvent): OpenResult {
        val eventId = tagsOf(vault)[sealed.tag] ?: return OpenResult.UnknownEvent
        return try {
            val key = EventCrypto.deriveKey(secretOf(vault, eventId), eventId, KeyPurpose.SYNC)
            val plain = gunzip(EventCrypto.decrypt(key, eventId, sealed.data))
            val payload = json.decodeFromString(SyncPayload.serializer(), plain.toString(Charsets.UTF_8))
            if (payload.eventId != eventId) OpenResult.Invalid("Dati incoerenti.") else OpenResult.Ok(payload)
        } catch (e: CryptoException) {
            OpenResult.Invalid(e.message ?: "Dati non leggibili.")
        } catch (e: Exception) {
            OpenResult.Invalid("Aggiornamento non leggibile.")
        }
    }

    // ---------- Forma testuale ----------

    fun toText(sealed: SealedEvent): String = sealed.tag + "." + Base64Url.encode(sealed.data)

    /** Link da mandare via WhatsApp, o null se troppo lungo (usare il file). */
    fun linkOrNull(sealed: SealedEvent): String? =
        (InviteLink.BASE_URL + "#s=" + toText(sealed)).takeIf { it.length <= MAX_LINK_CHARS }

    /** Accetta link della pagina (`#s=`), link dell'app (`moneysplit://sync?s=`) o il contenuto di un file .msync. */
    fun parseText(text: String): SealedEvent? {
        val raw = text.trim()
        val value = Regex("""[#?&]s=([0-9a-f]{16}\.[A-Za-z0-9_\-]+)""").find(raw)?.groupValues?.get(1)
            ?: raw.takeIf { TEXT.matches(it) }
            ?: return null
        val dot = value.indexOf('.')
        val data = runCatching { Base64Url.decode(value.substring(dot + 1)) }.getOrNull() ?: return null
        return SealedEvent(value.substring(0, dot), data)
    }

    fun looksLikeSync(text: String): Boolean = Regex("""[#?&]s=[0-9a-f]{16}\.""").containsMatchIn(text) || TEXT.matches(text.trim())

    private val TEXT = Regex("""^[0-9a-f]{16}\.[A-Za-z0-9_\-]{20,}$""")

    // ---------- Supporto ----------

    private fun secretOf(vault: EventVault, eventId: String): String =
        vault.eventKeys.firstOrNull { it.eventId == eventId }?.secret
            ?: throw DomainException("Chiave dell'evento mancante.")

    private fun gzip(bytes: ByteArray): ByteArray =
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()

    private fun gunzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_PLAIN_BYTES) throw CryptoException("Aggiornamento troppo grande.")
            }
        }
        return out.toByteArray()
    }
}
