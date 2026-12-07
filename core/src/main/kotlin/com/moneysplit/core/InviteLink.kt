package com.moneysplit.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Partecipante nell'istantanea dell'invito. */
@Serializable
data class InvitePerson(
    val id: String,
    val n: String,
    val c: String = "#0F766E"
)

/**
 * Contenuto dell'invito (docs/SPEC.md §5). Nomi dei campi brevi per tenere piccolo il QR.
 * Chi possiede l'invito ha accesso completo all'evento (come un link di gruppo).
 */
@Serializable
data class Invite(
    val v: Int = VERSION,
    /** id evento */
    val id: String,
    /** segreto base32 */
    val k: String,
    /** nome */
    val n: String,
    /** data inizio */
    val s: String,
    /** data fine (null = un giorno) */
    val e: String? = null,
    /** valuta base */
    val b: String = "EUR",
    /** partecipanti */
    val p: List<InvitePerson> = emptyList()
) {
    companion object {
        const val VERSION = 1
    }
}

/**
 * Link d'invito: `https://devid2g.github.io/moneysplit/#j=<base64url(JSON)>`.
 * Il frammento dopo `#` non viene mai inviato al server della pagina.
 * L'app accetta anche `moneysplit://join?j=<…>` (pulsante "Apri in Moneysplit" della pagina).
 */
object InviteLink {
    const val BASE_URL = "https://devid2g.github.io/moneysplit/"
    const val APP_SCHEME = "moneysplit"

    private val json = Json { encodeDefaults = false; ignoreUnknownKeys = true; explicitNulls = false }

    fun payload(invite: Invite): String = Base64Url.encode(json.encodeToString(invite).toByteArray(Charsets.UTF_8))

    fun url(invite: Invite): String = BASE_URL + "#j=" + payload(invite)

    /** Accetta URL completo, link dell'app o il solo valore base64url. null se non è un invito valido. */
    fun parse(text: String): Invite? {
        val raw = text.trim()
        val value = Regex("""[#?&]j=([A-Za-z0-9_\-]+)""").find(raw)?.groupValues?.get(1)
            ?: raw.takeIf { Regex("^[A-Za-z0-9_\\-]{20,}$").matches(it) }
            ?: return null
        val invite = runCatching {
            json.decodeFromString<Invite>(Base64Url.decode(value).toString(Charsets.UTF_8))
        }.getOrNull() ?: return null
        return invite.takeIf { isValid(it) }
    }

    fun isValid(i: Invite): Boolean =
        i.v == Invite.VERSION &&
            i.id.isNotBlank() && i.id.length <= 64 &&
            EventCrypto.isValidSecret(i.k) &&
            i.n.isNotBlank() &&
            Format.isValidIsoDate(i.s) &&
            (i.e == null || (Format.isValidIsoDate(i.e) && i.e >= i.s)) &&
            Regex("^[A-Z]{3}$").matches(i.b) &&
            i.p.all { it.id.isNotBlank() && it.n.isNotBlank() } &&
            i.p.map { it.id }.toSet().size == i.p.size
}
