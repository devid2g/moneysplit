package com.moneysplit.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.moneysplit.app.data.RatesClient
import com.moneysplit.app.data.VaultRepository
import com.moneysplit.core.DomainException
import com.moneysplit.core.EventOps
import com.moneysplit.core.EventVault
import com.moneysplit.core.ExpenseInput
import com.moneysplit.core.InviteLink
import com.moneysplit.core.Timestamps
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** Stato del download dei cambi BCE. */
enum class RatesStatus { IDLE, LOADING, OK, OFFLINE }

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = VaultRepository.get(application)
    private val ops = EventOps()

    val vault: StateFlow<EventVault?> = repo.vault

    private val _ratesStatus = MutableStateFlow(RatesStatus.IDLE)
    val ratesStatus: StateFlow<RatesStatus> = _ratesStatus.asStateFlow()

    /** Richieste di navigazione dal ViewModel (es. dopo l'ingresso da invito): route di AppRoot. */
    private val _navigation = Channel<String>(Channel.BUFFERED)
    val navigation = _navigation.receiveAsFlow()

    /** Messaggi brevi per lo snackbar (errori di validazione, conferme). */
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    init {
        viewModelScope.launch {
            val outcome = repo.load()
            outcome.notice?.let { _messages.send(it) }
            refreshRates(force = false)
        }
    }

    private fun now(): String = Timestamps.fromMillis(System.currentTimeMillis())

    /**
     * Esegue una modifica del vault; gli errori di validazione diventano un messaggio.
     * [onSuccess] riceve il risultato (es. l'id creato) sul thread principale.
     */
    private fun <R> mutate(onSuccess: (R) -> Unit = {}, block: (EventVault, String) -> Pair<EventVault, R>) {
        viewModelScope.launch {
            try {
                val result = repo.update { v -> block(v, now()) }
                onSuccess(result)
            } catch (e: DomainException) {
                _messages.send(e.message ?: "Operazione non valida.")
            } catch (e: Exception) {
                _messages.send("Errore: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun mutateVault(onSuccess: () -> Unit = {}, block: (EventVault, String) -> EventVault) =
        mutate<Unit>(onSuccess = { onSuccess() }) { v, now -> block(v, now) to Unit }

    fun say(message: String) {
        viewModelScope.launch { _messages.send(message) }
    }

    // ---------- Cambi ----------

    /** Scarica i cambi se mancano o hanno più di 12 ore ([force] = sempre). */
    fun refreshRates(force: Boolean) {
        val cache = vault.value?.rateCache
        val fetched = cache?.fetchedAt?.let { Timestamps.toMillis(it) } ?: 0L
        if (!force && System.currentTimeMillis() - fetched < 12 * 3_600_000L) return
        if (_ratesStatus.value == RatesStatus.LOADING) return
        _ratesStatus.value = RatesStatus.LOADING
        viewModelScope.launch {
            val fresh = RatesClient.fetch(now())
            if (fresh != null) {
                repo.update { v -> ops.setRateCache(v, fresh) to Unit }
                _ratesStatus.value = RatesStatus.OK
                if (force) _messages.send("Cambi BCE aggiornati.")
            } else {
                _ratesStatus.value = RatesStatus.OFFLINE
                if (force) _messages.send("Cambi non scaricati: sei offline? Resta valido l'ultimo cambio salvato.")
            }
        }
    }

    // ---------- Telefono ----------

    fun setDeviceName(name: String) = mutateVault { v, _ -> ops.setDeviceName(v, name) }

    // ---------- Eventi ----------

    fun createEvent(
        name: String,
        startDate: String,
        endDate: String?,
        baseCurrency: String,
        participantNames: List<String>,
        myIndex: Int?,
        onCreated: (String) -> Unit
    ) = mutate(onSuccess = onCreated) { v, now ->
        ops.createEvent(v, name, startDate, endDate, baseCurrency, participantNames, myIndex, now)
    }

    fun updateEvent(eventId: String, name: String, startDate: String, endDate: String?, onDone: () -> Unit) =
        mutateVault(onDone) { v, now -> ops.updateEvent(v, eventId, name, startDate, endDate, now) }

    fun setArchived(eventId: String, archived: Boolean) =
        mutateVault({ say(if (archived) "Evento archiviato." else "Evento riaperto.") }) { v, now ->
            ops.setArchived(v, eventId, archived, now)
        }

    fun removeEventLocally(eventId: String, onDone: () -> Unit) =
        mutateVault(onDone) { v, _ -> ops.removeEventLocally(v, eventId) }

    fun setMyParticipant(eventId: String, participantId: String?) =
        mutateVault { v, _ -> ops.setMyParticipant(v, eventId, participantId) }

    // ---------- Invito ----------

    /**
     * Link o QR d'invito (scansione, link esterno, pulsante della pagina web).
     * Entra nell'evento se serve, poi apre "Chi sei?" oppure direttamente l'evento.
     */
    fun handleLink(text: String) {
        val invite = InviteLink.parse(text)
        if (invite == null) {
            say("Questo QR o link non è un invito di Moneysplit valido.")
            return
        }
        mutate<Pair<Boolean, Boolean>>(onSuccess = { (added, hasMe) ->
            if (added) say("Sei entrato in «${invite.n}».")
            viewModelScope.launch { _navigation.send(if (hasMe) "event:${invite.id}" else "who:${invite.id}") }
        }) { v, _ ->
            val (next, added) = ops.joinEvent(v, invite)
            next to (added to next.myParticipant.containsKey(invite.id))
        }
    }

    fun addMe(eventId: String, name: String, onDone: () -> Unit) =
        mutate<String>(onSuccess = { onDone() }) { v, now -> ops.addMe(v, eventId, name, now) }

    // ---------- Partecipanti ----------

    fun addParticipant(eventId: String, name: String, onDone: () -> Unit) =
        mutate<String>(onSuccess = { onDone() }) { v, now -> ops.addParticipant(v, eventId, name, now) }

    fun renameParticipant(eventId: String, participantId: String, name: String, onDone: () -> Unit) =
        mutateVault(onDone) { v, now -> ops.renameParticipant(v, eventId, participantId, name, now) }

    fun deleteParticipant(eventId: String, participantId: String) =
        mutateVault { v, now -> ops.deleteParticipant(v, eventId, participantId, now) }

    // ---------- Spese ----------

    fun saveExpense(eventId: String, expenseId: String?, input: ExpenseInput, onDone: () -> Unit) {
        if (expenseId == null) {
            mutate<String>(onSuccess = { onDone() }) { v, now -> ops.addExpense(v, eventId, input, now) }
        } else {
            mutateVault(onDone) { v, now -> ops.updateExpense(v, eventId, expenseId, input, now) }
        }
    }

    fun deleteExpense(eventId: String, expenseId: String, onDone: () -> Unit) =
        mutateVault(onDone) { v, now -> ops.deleteExpense(v, eventId, expenseId, now) }

    fun recordSettlement(eventId: String, fromId: String, toId: String, amountCents: Long, date: String) =
        mutate<String>(onSuccess = { say("Rimborso registrato.") }) { v, now ->
            ops.recordSettlement(v, eventId, fromId, toId, amountCents, date, now)
        }
}
