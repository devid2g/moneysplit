package com.moneysplit.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Stato completo di un evento scambiato tra telefoni (docs/SPEC.md §6.1).
 * Non contiene il segreto dell'evento né dati locali ("io sono", cambi, valute recenti).
 */
@Serializable
data class SyncPayload(
    val v: Int = VERSION,
    @SerialName("event_id") val eventId: String,
    val event: Event,
    val participants: List<Participant> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val tombstones: List<Tombstone> = emptyList()
) {
    companion object {
        const val VERSION = 1
    }
}

/** Cosa è cambiato su questo telefono dopo una fusione (per l'avviso all'utente). */
data class MergeStats(
    val eventChanged: Boolean = false,
    val participantsAdded: Int = 0,
    val participantsChanged: Int = 0,
    val participantsRemoved: Int = 0,
    val expensesAdded: Int = 0,
    val expensesChanged: Int = 0,
    val expensesRemoved: Int = 0
) {
    val changed: Boolean
        get() = eventChanged || participantsAdded + participantsChanged + participantsRemoved +
            expensesAdded + expensesChanged + expensesRemoved > 0

    operator fun plus(o: MergeStats) = MergeStats(
        eventChanged || o.eventChanged,
        participantsAdded + o.participantsAdded, participantsChanged + o.participantsChanged,
        participantsRemoved + o.participantsRemoved,
        expensesAdded + o.expensesAdded, expensesChanged + o.expensesChanged, expensesRemoved + o.expensesRemoved
    )

    /** "3 spese nuove, 1 modificata, 2 persone nuove" (vuoto se nulla). */
    fun describe(): String {
        val parts = mutableListOf<String>()
        if (expensesAdded > 0) parts += if (expensesAdded == 1) "1 spesa nuova" else "$expensesAdded spese nuove"
        if (expensesChanged > 0) parts += if (expensesChanged == 1) "1 spesa modificata" else "$expensesChanged spese modificate"
        if (expensesRemoved > 0) parts += if (expensesRemoved == 1) "1 spesa eliminata" else "$expensesRemoved spese eliminate"
        if (participantsAdded > 0) parts += if (participantsAdded == 1) "1 persona nuova" else "$participantsAdded persone nuove"
        if (participantsChanged + participantsRemoved > 0) parts += "persone aggiornate"
        if (eventChanged && parts.isEmpty()) parts += "dati dell'evento aggiornati"
        return parts.joinToString(", ")
    }
}

/**
 * Fusione degli stati di un evento tra N telefoni (docs/SPEC.md §6.2).
 *
 * La fusione è commutativa, associativa e idempotente, quindi tutti i telefoni arrivano allo
 * stesso stato qualunque sia l'ordine degli scambi:
 * - record: unione per id; vince `version` più alta, poi `updatedAt` più recente, poi `updatedBy` maggiore;
 * - tombstone: unione per (tipo, id), tiene il `deletedAt` più recente;
 * - un record con tombstone sparisce se `deletedAt` ≥ `updatedAt` (una modifica successiva lo fa sopravvivere);
 * - un partecipante cancellato ma usato da una spesa sopravvissuta resta (nessuna spesa orfana).
 */
object SyncMerge {

    /** Stato dell'evento [eventId] di questo telefono, pronto da inviare. */
    fun payloadOf(vault: EventVault, eventId: String): SyncPayload {
        val event = vault.event(eventId) ?: throw DomainException("Evento non trovato.")
        return SyncPayload(
            eventId = eventId,
            event = event,
            participants = vault.participantsOf(eventId).sortedBy { it.id },
            expenses = vault.expensesOf(eventId).sortedBy { it.id },
            tombstones = normalizeTombstones(vault.tombstones.filter { it.eventId == eventId })
        )
    }

    /**
     * Fonde [incoming] nel vault. L'evento deve già essere sul telefono (lo si riceve solo da chi
     * conosce il segreto, cioè dopo l'invito). Restituisce il vault (identico se nulla cambia).
     */
    fun mergeInto(vault: EventVault, incoming: SyncPayload): Pair<EventVault, MergeStats> {
        val id = incoming.eventId
        vault.event(id) ?: throw DomainException("Evento non presente su questo telefono.")
        if (incoming.v != SyncPayload.VERSION) {
            throw DomainException("Dati di una versione diversa di Moneysplit: aggiorna l'app su tutti i telefoni.")
        }
        if (incoming.event.id != id) throw DomainException("Dati incoerenti.")

        val local = payloadOf(vault, id)
        val merged = merge(local, sanitize(incoming))
        val stats = diff(local, merged)
        if (!stats.changed && local.tombstones == merged.tombstones) return vault to stats

        val next = vault.copy(
            events = vault.events.map { if (it.id == id) merged.event else it },
            participants = vault.participants.filterNot { it.eventId == id } + merged.participants,
            expenses = vault.expenses.filterNot { it.eventId == id } + merged.expenses,
            tombstones = vault.tombstones.filterNot { it.eventId == id } + merged.tombstones,
            // "Io sono" decade se quel partecipante è stato eliminato altrove.
            myParticipant = if (vault.myParticipant[id]?.let { me -> merged.participants.none { it.id == me } } == true) {
                vault.myParticipant - id
            } else vault.myParticipant
        )
        return next to stats
    }

    /** Fusione pura di due stati dello stesso evento. */
    fun merge(a: SyncPayload, b: SyncPayload): SyncPayload {
        require(a.eventId == b.eventId)
        val tombstones = normalizeTombstones(a.tombstones + b.tombstones)
        val deletedAt = tombstones.associate { (it.kind to it.id) to it.deletedAt }
        fun dead(kind: String, id: String, updatedAt: String): Boolean {
            val d = deletedAt[kind to id] ?: return false
            return Timestamps.compare(d, updatedAt) >= 0
        }

        val expenses = pickAll(a.expenses, b.expenses, Expense::id) { x, y -> newer(x.version, x.updatedAt, x.updatedBy, y.version, y.updatedAt, y.updatedBy, x, y) }
            .filterNot { dead(TombstoneKind.EXPENSE, it.id, it.updatedAt) }
        val used = expenses.flatMap { it.beneficiaries + it.paidBy }.toSet()
        val participants = pickAll(a.participants, b.participants, Participant::id) { x, y -> newer(x.version, x.updatedAt, x.updatedBy, y.version, y.updatedAt, y.updatedBy, x, y) }
            .filterNot { dead(TombstoneKind.PARTICIPANT, it.id, it.updatedAt) && it.id !in used }
        val event = if (newer(b.event.version, b.event.updatedAt, b.event.updatedBy, a.event.version, a.event.updatedAt, a.event.updatedBy, b.event, a.event)) {
            b.event
        } else a.event

        return SyncPayload(
            eventId = a.eventId,
            event = event,
            participants = participants.sortedBy { it.id },
            expenses = expenses.sortedBy { it.id },
            tombstones = tombstones
        )
    }

    /**
     * true se il record x prevale su y. Ordine totale: versione, orario, telefono e, solo per
     * record diversi con gli stessi metadati (es. due istantanee d'invito), il contenuto.
     */
    private fun newer(xv: Long, xAt: String, xBy: String, yv: Long, yAt: String, yBy: String, x: Any, y: Any): Boolean {
        if (xv != yv) return xv > yv
        val t = Timestamps.compare(xAt, yAt)
        if (t != 0) return t > 0
        if (xBy != yBy) return xBy > yBy
        return x.toString() > y.toString()
    }

    private fun <T> pickAll(a: List<T>, b: List<T>, id: (T) -> String, xWins: (T, T) -> Boolean): List<T> {
        val out = LinkedHashMap<String, T>()
        for (r in a + b) {
            val cur = out[id(r)]
            out[id(r)] = if (cur == null || xWins(r, cur)) r else cur
        }
        return out.values.toList()
    }

    /** Un tombstone per (tipo, id), con l'orario più recente; ordinati per determinismo. */
    fun normalizeTombstones(list: List<Tombstone>): List<Tombstone> =
        list.groupBy { it.kind to it.id }.values
            .map { group -> group.reduce { x, y -> if (Timestamps.compare(y.deletedAt, x.deletedAt) > 0) y else x } }
            .sortedWith(compareBy({ it.kind }, { it.id }))

    /** Scarta i record di altri eventi: un payload contiene un solo evento. */
    private fun sanitize(p: SyncPayload): SyncPayload = p.copy(
        participants = p.participants.filter { it.eventId == p.eventId },
        expenses = p.expenses.filter { it.eventId == p.eventId },
        tombstones = p.tombstones.filter { it.eventId == p.eventId }
    )

    private fun diff(old: SyncPayload, new: SyncPayload): MergeStats {
        val oldP = old.participants.associateBy { it.id }
        val newP = new.participants.associateBy { it.id }
        val oldE = old.expenses.associateBy { it.id }
        val newE = new.expenses.associateBy { it.id }
        return MergeStats(
            eventChanged = old.event != new.event,
            participantsAdded = newP.keys.count { it !in oldP },
            participantsChanged = newP.count { (k, v) -> oldP[k]?.let { it != v } == true },
            participantsRemoved = oldP.keys.count { it !in newP },
            expensesAdded = newE.keys.count { it !in oldE },
            expensesChanged = newE.count { (k, v) -> oldE[k]?.let { it != v } == true },
            expensesRemoved = oldE.keys.count { it !in newE }
        )
    }
}
