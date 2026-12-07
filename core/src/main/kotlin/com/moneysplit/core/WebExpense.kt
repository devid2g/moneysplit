package com.moneysplit.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Spesa inserita da chi non ha l'app (pagina web, docs/SPEC.md §7). Nomi brevi: finisce in un link.
 * L'importo è nella valuta originale: la conversione nella valuta base la fa l'app che importa.
 */
@Serializable
data class WebExpense(
    val v: Int = VERSION,
    /** id della spesa, generato dal browser: importare due volte lo stesso link non duplica. */
    val id: String,
    /** chi ha pagato (id partecipante, eventualmente quello nuovo [np]) */
    val by: String,
    /** tra chi dividere */
    val bn: List<String>,
    /** importo in centesimi della valuta [c] */
    val a: Long,
    val c: String,
    /** descrizione */
    val d: String = "",
    /** data yyyy-MM-dd */
    val dt: String,
    /** "Non sono in elenco": partecipante nuovo da aggiungere insieme alla spesa */
    val np: InvitePerson? = null
) {
    companion object {
        const val VERSION = 1
    }
}

/**
 * Link `#e=<tag>.<base64url(AES-GCM(JSON))>` con la chiave LINK dell'evento (AAD = id evento).
 * Generato dalla pagina web, aperto dall'app di un partecipante.
 */
object WebExpenseLink {
    private val json = Json { encodeDefaults = false; ignoreUnknownKeys = true; explicitNulls = false }
    private val TEXT = Regex("""[#?&]e=([0-9a-f]{16})\.([A-Za-z0-9_\-]{20,})""")

    fun looksLike(text: String): Boolean = TEXT.containsMatchIn(text)

    /** Usato dai test e per generare i vettori condivisi con la pagina web. */
    fun url(vault: EventVault, eventId: String, e: WebExpense): String {
        val secret = vault.eventKeys.first { it.eventId == eventId }.secret
        val key = EventCrypto.deriveKey(secret, eventId, KeyPurpose.LINK)
        val data = EventCrypto.encrypt(key, eventId, json.encodeToString(WebExpense.serializer(), e).toByteArray(Charsets.UTF_8))
        return InviteLink.BASE_URL + "#e=" + EventCrypto.eventTag(secret, eventId) + "." + Base64Url.encode(data)
    }

    /** (id evento, spesa) oppure DomainException con il motivo. */
    fun open(vault: EventVault, text: String): Pair<String, WebExpense> {
        val m = TEXT.find(text) ?: throw DomainException("Link della spesa incompleto.")
        val eventId = SyncCodec.tagsOf(vault)[m.groupValues[1]]
            ?: throw DomainException("È la spesa di un evento che non hai su questo telefono: fatti mandare prima l'invito.")
        val secret = vault.eventKeys.first { it.eventId == eventId }.secret
        val plain = try {
            EventCrypto.decrypt(EventCrypto.deriveKey(secret, eventId, KeyPurpose.LINK), eventId, Base64Url.decode(m.groupValues[2]))
        } catch (e: CryptoException) {
            throw DomainException(e.message ?: "Link non leggibile.")
        } catch (e: IllegalArgumentException) {
            throw DomainException("Link della spesa rovinato.")
        }
        val e = runCatching { json.decodeFromString(WebExpense.serializer(), plain.toString(Charsets.UTF_8)) }
            .getOrElse { throw DomainException("Spesa non leggibile.") }
        if (e.v != WebExpense.VERSION) throw DomainException("Link di una versione diversa: aggiorna Moneysplit.")
        return eventId to e
    }
}

/** Esito dell'importazione di una spesa dal web. */
data class WebImport(
    val expenseId: String,
    /** false se era già stata importata (o cancellata): nessuna modifica. */
    val added: Boolean,
    val payerName: String,
    /** Partecipante aggiunto con "Non sono in elenco", se c'era. */
    val newParticipant: String? = null
)

object WebImporter {
    private val ID = Regex("^[A-Za-z0-9_\\-]{8,64}$")

    /**
     * Aggiunge la spesa all'evento. Idempotente sull'id della spesa.
     * Valuta diversa dalla base: convertita con i cambi del telefono ([EventVault.rateCache]).
     */
    fun import(vault: EventVault, eventId: String, e: WebExpense, source: ExpenseSource, now: String): Pair<EventVault, WebImport> {
        val event = vault.event(eventId) ?: throw DomainException("Evento non trovato.")
        if (!ID.matches(e.id)) throw DomainException("Spesa non valida.")
        val already = vault.expenses.any { it.id == e.id } ||
            vault.tombstones.any { it.id == e.id && it.kind == TombstoneKind.EXPENSE }
        val existingPayer = vault.participants.firstOrNull { it.eventId == eventId && it.id == e.by }
        if (already) return vault to WebImport(e.id, false, existingPayer?.name ?: e.np?.n.orEmpty())
        if (event.archived) throw DomainException("«${event.name}» è archiviato: riaprilo per importare la spesa.")

        // "Non sono in elenco": stesso nome di un partecipante esistente → si usa quello.
        var v = vault
        var newName: String? = null
        val idMap = HashMap<String, String>()
        e.np?.let { np ->
            val people = v.participantsOf(eventId)
            val sameId = people.firstOrNull { it.id == np.id }
            val sameName = people.firstOrNull { it.name.equals(np.n.trim(), ignoreCase = true) }
            when {
                sameId != null -> Unit
                sameName != null -> idMap[np.id] = sameName.id
                else -> {
                    if (!ID.matches(np.id) || np.n.isBlank() || np.n.length > 60) throw DomainException("Partecipante non valido.")
                    val p = Participant(
                        id = np.id, eventId = eventId, name = np.n.trim(),
                        color = EventOps.PALETTE[people.size % EventOps.PALETTE.size],
                        createdAt = now, updatedAt = now, updatedBy = v.deviceId
                    )
                    v = v.copy(participants = v.participants + p)
                    newName = p.name
                }
            }
        }
        fun map(id: String) = idMap[id] ?: id

        val rate = if (e.c == event.baseCurrency) RATE_SCALE else Money.rateNanos(v.rateCache, e.c, event.baseCurrency)
            ?: throw DomainException("Manca il cambio ${e.c} → ${event.baseCurrency}: aggiorna i cambi (Impostazioni) e riapri il link.")
        val input = ExpenseInput(
            description = e.d.take(120), date = e.dt, paidBy = map(e.by), beneficiaries = e.bn.map(::map),
            originalAmountCents = e.a, originalCurrency = e.c, rateNanos = rate, source = source
        )
        val ops = EventOps(newId = { e.id })
        val (next, id) = ops.addExpense(v, eventId, input, now)
        val payer = next.participants.first { it.id == map(e.by) }.name
        return next to WebImport(id, true, payer, newName)
    }
}
