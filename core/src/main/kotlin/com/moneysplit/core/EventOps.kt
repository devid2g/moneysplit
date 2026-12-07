package com.moneysplit.core

import java.security.SecureRandom
import java.util.UUID

/** Errore di validazione da mostrare all'utente (messaggio in italiano). */
class DomainException(message: String) : IllegalArgumentException(message)

/** Dati di una spesa (o rimborso) inseriti dall'utente. */
data class ExpenseInput(
    val description: String,
    val date: String,
    val paidBy: String,
    val beneficiaries: List<String>,
    val originalAmountCents: Long,
    val originalCurrency: String,
    /** Ignorato se la valuta coincide con la base dell'evento. */
    val rateNanos: Long = RATE_SCALE,
    val kind: ExpenseKind = ExpenseKind.EXPENSE,
    val source: ExpenseSource = ExpenseSource.APP
)

object Secrets {
    private val random = SecureRandom()

    /** Segreto di evento: 128 bit casuali in base32 (26 caratteri). */
    fun newEventSecret(): String = Base32.encode(ByteArray(16).also { random.nextBytes(it) })
}

/**
 * Operazioni sul vault: funzioni pure (vault in -> vault out), deterministiche dati
 * [now] e il generatore di id. Ogni modifica a un record ne aumenta la versione.
 */
class EventOps(
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val newSecret: () -> String = { Secrets.newEventSecret() }
) {
    // ---------- Vault ----------

    fun newVault(deviceName: String): EventVault = EventVault(deviceId = newId(), deviceName = deviceName.trim())

    fun setDeviceName(vault: EventVault, name: String): EventVault = vault.copy(deviceName = name.trim())

    fun setRateCache(vault: EventVault, cache: RateCache): EventVault = vault.copy(rateCache = cache)

    // ---------- Eventi ----------

    /** Crea l'evento con i partecipanti; [myIndex] = posizione di "io" in [participantNames]. Restituisce anche l'id. */
    fun createEvent(
        vault: EventVault,
        name: String,
        startDate: String,
        endDate: String?,
        baseCurrency: String,
        participantNames: List<String>,
        myIndex: Int?,
        now: String
    ): Pair<EventVault, String> {
        val cleanName = requireName(name, "Dai un nome all'evento.")
        val end = validateDates(startDate, endDate)
        val names = participantNames.map { it.trim() }.filter { it.isNotEmpty() }
        if (names.isEmpty()) throw DomainException("Aggiungi almeno un partecipante.")
        requireUniqueNames(names)
        requireCurrency(baseCurrency)

        val event = Event(
            id = newId(), name = cleanName, startDate = startDate, endDate = end,
            baseCurrency = baseCurrency, createdAt = now, updatedAt = now, updatedBy = vault.deviceId
        )
        val participants = names.mapIndexed { i, n ->
            Participant(
                id = newId(), eventId = event.id, name = n, color = PALETTE[i % PALETTE.size],
                createdAt = now, updatedAt = now, updatedBy = vault.deviceId
            )
        }
        val me = myIndex?.let { participants.getOrNull(it) }
        val next = vault.copy(
            events = vault.events + event,
            participants = vault.participants + participants,
            eventKeys = vault.eventKeys + EventKey(event.id, newSecret()),
            myParticipant = if (me != null) vault.myParticipant + (event.id to me.id) else vault.myParticipant,
            recentCurrencies = pushRecent(vault.recentCurrencies, baseCurrency)
        )
        return next to event.id
    }

    /** Nome e date; la valuta base non si cambia dopo la creazione. */
    fun updateEvent(vault: EventVault, eventId: String, name: String, startDate: String, endDate: String?, now: String): EventVault {
        val event = requireEvent(vault, eventId)
        val cleanName = requireName(name, "Dai un nome all'evento.")
        val end = validateDates(startDate, endDate)
        return replaceEvent(vault, stamp(event.copy(name = cleanName, startDate = startDate, endDate = end), event, vault, now))
    }

    fun setArchived(vault: EventVault, eventId: String, archived: Boolean, now: String): EventVault {
        val event = requireEvent(vault, eventId)
        if (event.archived == archived) return vault
        return replaceEvent(vault, stamp(event.copy(archived = archived), event, vault, now))
    }

    /** Toglie l'evento da questo telefono (dati e chiave). Non è una cancellazione condivisa. */
    fun removeEventLocally(vault: EventVault, eventId: String): EventVault = vault.copy(
        events = vault.events.filterNot { it.id == eventId },
        participants = vault.participants.filterNot { it.eventId == eventId },
        expenses = vault.expenses.filterNot { it.eventId == eventId },
        tombstones = vault.tombstones.filterNot { it.eventId == eventId },
        eventKeys = vault.eventKeys.filterNot { it.eventId == eventId },
        myParticipant = vault.myParticipant - eventId
    )

    fun setMyParticipant(vault: EventVault, eventId: String, participantId: String?): EventVault {
        requireEvent(vault, eventId)
        if (participantId == null) return vault.copy(myParticipant = vault.myParticipant - eventId)
        requireParticipant(vault, eventId, participantId)
        return vault.copy(myParticipant = vault.myParticipant + (eventId to participantId))
    }

    // ---------- Invito ----------

    /** Invito con l'istantanea attuale di evento e partecipanti. */
    fun inviteFor(vault: EventVault, eventId: String): Invite {
        val event = requireEvent(vault, eventId)
        val key = vault.eventKeys.firstOrNull { it.eventId == eventId }
            ?: throw DomainException("Chiave dell'evento mancante: impossibile invitare.")
        return Invite(
            id = event.id, k = key.secret, n = event.name, s = event.startDate, e = event.endDate,
            b = event.baseCurrency, p = vault.participantsOf(eventId).map { InvitePerson(it.id, it.name, it.color) }
        )
    }

    /**
     * Entra in un evento da invito. Se l'evento c'è già sul telefono non cambia nulla.
     * Evento e partecipanti dell'istantanea hanno versione 0 e orario vuoto: alla prima
     * sincronizzazione vince sempre il record vero del telefono che ha invitato.
     * Restituisce anche true se l'evento è stato appena aggiunto.
     */
    fun joinEvent(vault: EventVault, invite: Invite): Pair<EventVault, Boolean> {
        if (!InviteLink.isValid(invite)) throw DomainException("Invito non valido.")
        if (vault.event(invite.id) != null) {
            // Già presente: si aggiunge la chiave solo se mancasse.
            if (vault.eventKeys.any { it.eventId == invite.id }) return vault to false
            return vault.copy(eventKeys = vault.eventKeys + EventKey(invite.id, invite.k)) to false
        }
        if (vault.tombstones.any { it.id == invite.id && it.kind == TombstoneKind.EVENT }) {
            throw DomainException("Questo evento è stato eliminato.")
        }
        val event = Event(
            id = invite.id, name = invite.n, startDate = invite.s, endDate = invite.e,
            baseCurrency = invite.b, version = 0
        )
        val people = invite.p.map { Participant(id = it.id, eventId = invite.id, name = it.n, color = it.c, version = 0) }
        return vault.copy(
            events = vault.events + event,
            participants = vault.participants.filterNot { it.eventId == invite.id } + people,
            eventKeys = vault.eventKeys.filterNot { it.eventId == invite.id } + EventKey(invite.id, invite.k),
            recentCurrencies = pushRecent(vault.recentCurrencies, invite.b)
        ) to true
    }

    /** "Non sono in elenco": aggiunge il partecipante e lo imposta come "io" su questo telefono. */
    fun addMe(vault: EventVault, eventId: String, name: String, now: String): Pair<EventVault, String> {
        val (v, id) = addParticipant(vault, eventId, name, now)
        return v.copy(myParticipant = v.myParticipant + (eventId to id)) to id
    }

    // ---------- Partecipanti ----------

    fun addParticipant(vault: EventVault, eventId: String, name: String, now: String): Pair<EventVault, String> {
        requireEditable(vault, eventId)
        val clean = requireName(name, "Scrivi il nome del partecipante.")
        val existing = vault.participantsOf(eventId)
        requireUniqueNames(existing.map { it.name } + clean)
        val p = Participant(
            id = newId(), eventId = eventId, name = clean, color = PALETTE[existing.size % PALETTE.size],
            createdAt = now, updatedAt = now, updatedBy = vault.deviceId
        )
        return vault.copy(participants = vault.participants + p) to p.id
    }

    fun renameParticipant(vault: EventVault, eventId: String, participantId: String, name: String, now: String): EventVault {
        requireEditable(vault, eventId)
        val p = requireParticipant(vault, eventId, participantId)
        val clean = requireName(name, "Scrivi il nome del partecipante.")
        requireUniqueNames(vault.participantsOf(eventId).filterNot { it.id == participantId }.map { it.name } + clean)
        val updated = stamp(p.copy(name = clean), p, vault, now)
        return vault.copy(participants = vault.participants.map { if (it.id == participantId) updated else it })
    }

    fun isParticipantInUse(vault: EventVault, eventId: String, participantId: String): Boolean =
        vault.expensesOf(eventId).any { it.paidBy == participantId || participantId in it.beneficiaries }

    /** Solo se non compare in nessuna spesa: altrimenti si può solo rinominare. */
    fun deleteParticipant(vault: EventVault, eventId: String, participantId: String, now: String): EventVault {
        requireEditable(vault, eventId)
        val p = requireParticipant(vault, eventId, participantId)
        if (isParticipantInUse(vault, eventId, participantId)) {
            throw DomainException("${p.name} compare in alcune spese: puoi solo rinominarlo.")
        }
        val mine = vault.myParticipant[eventId] == participantId
        return vault.copy(
            participants = vault.participants.filterNot { it.id == participantId },
            tombstones = vault.tombstones + Tombstone(participantId, TombstoneKind.PARTICIPANT, eventId, now),
            myParticipant = if (mine) vault.myParticipant - eventId else vault.myParticipant
        )
    }

    // ---------- Spese ----------

    fun addExpense(vault: EventVault, eventId: String, input: ExpenseInput, now: String): Pair<EventVault, String> {
        val event = requireEditable(vault, eventId)
        val (rate, amount) = validateExpense(vault, event, input)
        val expense = Expense(
            id = newId(), eventId = eventId, kind = input.kind, description = input.description.trim(),
            date = input.date, paidBy = input.paidBy, beneficiaries = input.beneficiaries.distinct(),
            originalAmountCents = input.originalAmountCents, originalCurrency = input.originalCurrency,
            rateNanos = rate, amountCents = amount, source = input.source,
            createdAt = now, updatedAt = now, updatedBy = vault.deviceId
        )
        val next = vault.copy(
            expenses = vault.expenses + expense,
            recentCurrencies = pushRecent(vault.recentCurrencies, input.originalCurrency)
        )
        return next to expense.id
    }

    fun updateExpense(vault: EventVault, eventId: String, expenseId: String, input: ExpenseInput, now: String): EventVault {
        val event = requireEditable(vault, eventId)
        val old = vault.expenses.firstOrNull { it.id == expenseId && it.eventId == eventId }
            ?: throw DomainException("Spesa non trovata.")
        val (rate, amount) = validateExpense(vault, event, input)
        val updated = stamp(
            old.copy(
                kind = input.kind, description = input.description.trim(), date = input.date,
                paidBy = input.paidBy, beneficiaries = input.beneficiaries.distinct(),
                originalAmountCents = input.originalAmountCents, originalCurrency = input.originalCurrency,
                rateNanos = rate, amountCents = amount
            ),
            old, vault, now
        )
        return vault.copy(
            expenses = vault.expenses.map { if (it.id == expenseId) updated else it },
            recentCurrencies = pushRecent(vault.recentCurrencies, input.originalCurrency)
        )
    }

    fun deleteExpense(vault: EventVault, eventId: String, expenseId: String, now: String): EventVault {
        requireEditable(vault, eventId)
        if (vault.expenses.none { it.id == expenseId && it.eventId == eventId }) return vault
        return vault.copy(
            expenses = vault.expenses.filterNot { it.id == expenseId },
            tombstones = vault.tombstones + Tombstone(expenseId, TombstoneKind.EXPENSE, eventId, now)
        )
    }

    /** "Segna come pagato": rimborso nella valuta base da [fromId] a [toId]. */
    fun recordSettlement(
        vault: EventVault,
        eventId: String,
        fromId: String,
        toId: String,
        amountCents: Long,
        date: String,
        now: String
    ): Pair<EventVault, String> {
        val event = requireEvent(vault, eventId)
        val to = requireParticipant(vault, eventId, toId)
        return addExpense(
            vault, eventId,
            ExpenseInput(
                description = "Rimborso a ${to.name}", date = date, paidBy = fromId, beneficiaries = listOf(toId),
                originalAmountCents = amountCents, originalCurrency = event.baseCurrency, kind = ExpenseKind.TRANSFER
            ),
            now
        )
    }

    // ---------- Supporto ----------

    private fun validateExpense(vault: EventVault, event: Event, input: ExpenseInput): Pair<Long, Long> {
        if (input.originalAmountCents <= 0L) throw DomainException("Inserisci un importo maggiore di zero.")
        if (!Format.isValidIsoDate(input.date)) throw DomainException("Data non valida.")
        requireCurrency(input.originalCurrency)
        val ids = vault.participantsOf(event.id).map { it.id }.toSet()
        if (input.paidBy !in ids) throw DomainException("Scegli chi ha pagato.")
        val beneficiaries = input.beneficiaries.distinct()
        if (beneficiaries.isEmpty()) throw DomainException("Scegli tra chi dividere la spesa.")
        if (beneficiaries.any { it !in ids }) throw DomainException("Partecipante sconosciuto.")
        if (input.kind == ExpenseKind.TRANSFER) {
            if (beneficiaries.size != 1 || beneficiaries[0] == input.paidBy) {
                throw DomainException("Un rimborso va da una persona a un'altra.")
            }
        }
        val rate = if (input.originalCurrency == event.baseCurrency) RATE_SCALE else input.rateNanos
        if (rate <= 0L) throw DomainException("Inserisci un cambio valido.")
        val amount = Money.convert(input.originalAmountCents, rate)
        if (amount <= 0L) throw DomainException("Importo troppo piccolo dopo il cambio.")
        return rate to amount
    }

    private fun requireEvent(vault: EventVault, eventId: String): Event =
        vault.event(eventId) ?: throw DomainException("Evento non trovato.")

    private fun requireEditable(vault: EventVault, eventId: String): Event {
        val event = requireEvent(vault, eventId)
        if (event.archived) throw DomainException("Evento archiviato: riaprilo per modificarlo.")
        return event
    }

    private fun requireParticipant(vault: EventVault, eventId: String, participantId: String): Participant =
        vault.participants.firstOrNull { it.id == participantId && it.eventId == eventId }
            ?: throw DomainException("Partecipante non trovato.")

    private fun requireName(raw: String, message: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) throw DomainException(message)
        if (clean.length > 60) throw DomainException("Nome troppo lungo (max 60 caratteri).")
        return clean
    }

    private fun requireUniqueNames(names: List<String>) {
        val dup = names.groupBy { it.lowercase() }.values.firstOrNull { it.size > 1 }
        if (dup != null) throw DomainException("C'è già un partecipante di nome ${dup.first()}.")
    }

    private fun requireCurrency(code: String) {
        if (!Regex("^[A-Z]{3}$").matches(code)) throw DomainException("Valuta non valida.")
    }

    /** Restituisce la data di fine normalizzata (null se uguale all'inizio). */
    private fun validateDates(start: String, end: String?): String? {
        if (!Format.isValidIsoDate(start)) throw DomainException("Data di inizio non valida.")
        if (end == null || end == start) return null
        if (!Format.isValidIsoDate(end)) throw DomainException("Data di fine non valida.")
        if (end < start) throw DomainException("La fine non può essere prima dell'inizio.")
        return end
    }

    private fun replaceEvent(vault: EventVault, event: Event): EventVault =
        vault.copy(events = vault.events.map { if (it.id == event.id) event else it })

    private fun stamp(updated: Event, old: Event, vault: EventVault, now: String) =
        updated.copy(version = old.version + 1, updatedAt = Timestamps.monotonic(now, old.updatedAt), updatedBy = vault.deviceId)

    private fun stamp(updated: Participant, old: Participant, vault: EventVault, now: String) =
        updated.copy(version = old.version + 1, updatedAt = Timestamps.monotonic(now, old.updatedAt), updatedBy = vault.deviceId)

    private fun stamp(updated: Expense, old: Expense, vault: EventVault, now: String) =
        updated.copy(version = old.version + 1, updatedAt = Timestamps.monotonic(now, old.updatedAt), updatedBy = vault.deviceId)

    private fun pushRecent(recent: List<String>, code: String): List<String> =
        (listOf(code) + recent.filterNot { it == code }).take(MAX_RECENT)

    companion object {
        const val MAX_RECENT = 5

        /** Colori dei partecipanti (leggibili su sfondo chiaro con testo bianco). */
        val PALETTE = listOf(
            "#0F766E", "#D97706", "#2563EB", "#DB2777", "#7C3AED",
            "#059669", "#DC2626", "#0891B2", "#65A30D", "#9333EA"
        )

        /** true se [date] è fuori dalle date dell'evento (la spesa è accettata, con avviso). */
        fun isOutsideEvent(event: Event, date: String): Boolean = date < event.startDate || date > event.lastDate
    }
}
