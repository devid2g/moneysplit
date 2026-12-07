package com.moneysplit.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Modello dati di Moneysplit (docs/SPEC.md §3).
 * Importi sempre in centesimi Long; orari ISO-8601 UTC confrontati con [Timestamps].
 * Ogni record sincronizzato ha version / updatedAt / updatedBy (deviceId) per il merge LWW.
 */

/** Scala dei cambi: 1 unità originale = rateNanos / RATE_SCALE unità della valuta base. */
const val RATE_SCALE: Long = 1_000_000_000L

@Serializable
enum class ExpenseKind {
    /** Spesa divisa in parti uguali tra i beneficiari. */
    @SerialName("expense") EXPENSE,

    /** Rimborso: [Expense.paidBy] dà l'importo all'unico beneficiario. */
    @SerialName("transfer") TRANSFER
}

@Serializable
enum class ExpenseSource {
    @SerialName("app") APP,
    @SerialName("web_local") WEB_LOCAL,
    @SerialName("web_link") WEB_LINK
}

@Serializable
data class Event(
    val id: String,
    val name: String,
    @SerialName("start_date") val startDate: String,
    /** null = evento di un giorno. */
    @SerialName("end_date") val endDate: String? = null,
    /** Scelta alla creazione, poi non modificabile. */
    @SerialName("base_currency") val baseCurrency: String = "EUR",
    val archived: Boolean = false,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("updated_by") val updatedBy: String = "",
    val version: Long = 1
) {
    val lastDate: String get() = endDate ?: startDate
    val isMultiDay: Boolean get() = endDate != null && endDate != startDate
}

@Serializable
data class Participant(
    val id: String,
    @SerialName("event_id") val eventId: String,
    val name: String,
    val color: String = "#0F766E",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("updated_by") val updatedBy: String = "",
    val version: Long = 1
)

@Serializable
data class Expense(
    val id: String,
    @SerialName("event_id") val eventId: String,
    val kind: ExpenseKind = ExpenseKind.EXPENSE,
    val description: String = "",
    /** yyyy-MM-dd */
    val date: String,
    @SerialName("paid_by") val paidBy: String,
    /** Partecipanti tra cui dividere in parti uguali (TRANSFER: esattamente uno). */
    val beneficiaries: List<String>,
    @SerialName("original_amount_cents") val originalAmountCents: Long,
    @SerialName("original_currency") val originalCurrency: String,
    @SerialName("rate_nanos") val rateNanos: Long = RATE_SCALE,
    /** Importo nella valuta base dell'evento, calcolato e congelato all'inserimento. */
    @SerialName("amount_cents") val amountCents: Long,
    val source: ExpenseSource = ExpenseSource.APP,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("updated_by") val updatedBy: String = "",
    val version: Long = 1
)

object TombstoneKind {
    const val EVENT = "event"
    const val PARTICIPANT = "participant"
    const val EXPENSE = "expense"
}

@Serializable
data class Tombstone(
    val id: String,
    val kind: String,
    @SerialName("event_id") val eventId: String,
    @SerialName("deleted_at") val deletedAt: String
)

/** Segreto dell'evento (128 bit, base32). Solo locale: mai nei payload di sync. */
@Serializable
data class EventKey(
    @SerialName("event_id") val eventId: String,
    val secret: String
)

/** Cambi BCE: unità di valuta per 1 EUR, in scala [RATE_SCALE]. */
@Serializable
data class RateCache(
    /** Data di riferimento BCE (yyyy-MM-dd). */
    val date: String,
    @SerialName("per_eur_nanos") val perEurNanos: Map<String, Long>,
    @SerialName("fetched_at") val fetchedAt: String = ""
)

/** Tutti i dati del telefono: un file unico con tutti gli eventi. */
@Serializable
data class EventVault(
    @SerialName("schema_version") val schemaVersion: Int = SCHEMA_VERSION,
    @SerialName("device_id") val deviceId: String,
    @SerialName("device_name") val deviceName: String = "",
    val events: List<Event> = emptyList(),
    val participants: List<Participant> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val tombstones: List<Tombstone> = emptyList(),
    @SerialName("event_keys") val eventKeys: List<EventKey> = emptyList(),
    /** eventId -> participantId: "io sono" su questo telefono (non sincronizzato). */
    @SerialName("my_participant") val myParticipant: Map<String, String> = emptyMap(),
    @SerialName("rate_cache") val rateCache: RateCache? = null,
    /** Ultime valute usate, la più recente per prima. */
    @SerialName("recent_currencies") val recentCurrencies: List<String> = emptyList()
) {
    fun event(id: String): Event? = events.firstOrNull { it.id == id }
    fun participantsOf(eventId: String): List<Participant> = participants.filter { it.eventId == eventId }
    fun expensesOf(eventId: String): List<Expense> = expenses.filter { it.eventId == eventId }

    companion object {
        const val SCHEMA_VERSION = 1
    }
}
