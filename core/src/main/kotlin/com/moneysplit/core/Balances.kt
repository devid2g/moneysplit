package com.moneysplit.core

data class ParticipantBalance(
    val participantId: String,
    /** Quanto ha pagato (spese + rimborsi dati). */
    val paidCents: Long,
    /** Quanto gli spetta di pagare (quote + rimborsi ricevuti). */
    val shareCents: Long
) {
    /** Positivo = deve ricevere, negativo = deve dare. */
    val netCents: Long get() = paidCents - shareCents
}

data class EventSummary(
    /** Totale delle spese (rimborsi esclusi), nella valuta base. */
    val totalSpentCents: Long,
    val balances: List<ParticipantBalance>,
    val transfers: List<Transfer>
) {
    val isSettled: Boolean get() = transfers.isEmpty()
    fun balanceOf(participantId: String): ParticipantBalance? = balances.firstOrNull { it.participantId == participantId }
}

/** Saldi e conguaglio di un evento. Deterministico: stesso risultato su ogni telefono. */
object Balances {
    /**
     * Quote di una spesa per partecipante. I beneficiari sono ordinati per id prima della divisione,
     * così il centesimo di resto non dipende dall'ordine in cui sono stati scelti.
     */
    fun shares(expense: Expense): Map<String, Long> = when (expense.kind) {
        ExpenseKind.EXPENSE -> Settlement.splitEqualCents(
            expense.amountCents, expense.beneficiaries.distinct().sorted(), seed = expense.id
        )
        ExpenseKind.TRANSFER -> expense.beneficiaries.firstOrNull()?.let { mapOf(it to expense.amountCents) } ?: emptyMap()
    }

    fun summary(participants: List<Participant>, expenses: List<Expense>): EventSummary {
        val paid = LinkedHashMap<String, Long>()
        val share = LinkedHashMap<String, Long>()
        participants.forEach { paid[it.id] = 0L; share[it.id] = 0L }
        var total = 0L
        for (e in expenses) {
            paid[e.paidBy] = (paid[e.paidBy] ?: 0L) + e.amountCents
            for ((id, cents) in shares(e)) share[id] = (share[id] ?: 0L) + cents
            if (e.kind == ExpenseKind.EXPENSE) total += e.amountCents
        }
        // Partecipanti noti nell'ordine dell'evento; eventuali id sconosciuti (sync parziale) in coda.
        val ids = participants.map { it.id } + (paid.keys + share.keys).filter { id -> participants.none { it.id == id } }.distinct()
        val balances = ids.map { ParticipantBalance(it, paid[it] ?: 0L, share[it] ?: 0L) }
        val transfers = Settlement.minimalTransfers(balances.associate { it.participantId to it.netCents })
        return EventSummary(total, balances, transfers)
    }

    fun summary(vault: EventVault, eventId: String): EventSummary =
        summary(vault.participantsOf(eventId), vault.expensesOf(eventId))

    /** Riepilogo in testo semplice da condividere (WhatsApp, ecc.). */
    fun textSummary(vault: EventVault, eventId: String): String {
        val event = vault.event(eventId) ?: return ""
        val people = vault.participantsOf(eventId)
        val name = { id: String -> people.firstOrNull { it.id == id }?.name ?: "?" }
        val cur = event.baseCurrency
        val s = summary(vault, eventId)
        val dates = if (event.isMultiDay) {
            "${Format.isoDateToDisplay(event.startDate)} – ${Format.isoDateToDisplay(event.lastDate)}"
        } else {
            Format.isoDateToDisplay(event.startDate)
        }
        return buildString {
            appendLine("💸 ${event.name} ($dates)")
            appendLine("Totale spese: ${Money.format(s.totalSpentCents, cur)}")
            appendLine()
            appendLine("Saldi:")
            for (b in s.balances) {
                val tag = when {
                    b.netCents > 0 -> "riceve ${Money.format(b.netCents, cur)}"
                    b.netCents < 0 -> "deve ${Money.format(-b.netCents, cur)}"
                    else -> "in pari"
                }
                appendLine("• ${name(b.participantId)}: $tag")
            }
            appendLine()
            if (s.isSettled) {
                appendLine("✅ Conti in pari")
            } else {
                appendLine("Per pareggiare:")
                for (t in s.transfers) appendLine("• ${name(t.fromId)} → ${name(t.toId)}: ${Money.format(t.amountCents, cur)}")
            }
            append("\n— Moneysplit")
        }
    }
}
