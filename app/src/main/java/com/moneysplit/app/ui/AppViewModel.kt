package com.moneysplit.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.net.Uri
import com.moneysplit.app.data.GuestSession
import com.moneysplit.app.data.LanSync
import com.moneysplit.app.data.NearbyPhone
import com.moneysplit.app.data.RatesClient
import com.moneysplit.app.data.SyncNotice
import com.moneysplit.app.data.VaultRepository
import com.moneysplit.core.ExpenseSource
import com.moneysplit.core.LanLink
import com.moneysplit.core.VaultBackup
import com.moneysplit.core.WebExpenseLink
import com.moneysplit.core.WebImport
import com.moneysplit.core.WebImporter
import com.moneysplit.core.OpenResult
import com.moneysplit.core.SyncCodec
import com.moneysplit.core.SyncMerge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

    /** Sincronizzazione in rete locale (attiva con l'app in primo piano, vedi MainActivity). */
    val lan = LanSync.get(application)
    val nearby: StateFlow<Map<String, NearbyPhone>> = lan.phones
    val syncing: StateFlow<Boolean> = lan.syncing

    init {
        viewModelScope.launch {
            val outcome = repo.load()
            outcome.notice?.let { _messages.send(it) }
            refreshRates(force = false)
        }
        viewModelScope.launch {
            lan.notices.collect { notice ->
                when (notice) {
                    is SyncNotice.Failed -> _messages.send(notice.message)
                    is SyncNotice.Updated -> {
                        val v = vault.value
                        val who = notice.report.peer.deviceName.ifBlank { "un altro telefono" }
                        val lines = notice.report.changes.map { (eventId, stats) ->
                            val name = v?.event(eventId)?.name ?: "evento"
                            "«$name»: ${stats.describe()}"
                        }
                        _messages.send("Aggiornato da $who — " + lines.joinToString("; "))
                    }
                }
            }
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
        if (WebExpenseLink.looksLike(text)) {
            importWebExpense(text)
            return
        }
        if (SyncCodec.looksLikeSync(text)) {
            importUpdate(text)
            return
        }
        LanLink.parse(text)?.let { target ->
            val myId = vault.value?.deviceId
            if (target.deviceId == myId) {
                say("Questo è il QR di questo telefono: inquadralo dall'altro.")
            } else {
                say("Collegamento in corso…")
                lan.syncWithAddresses(target.deviceId, target.addresses, target.port)
            }
            return
        }
        val invite = InviteLink.parse(text)
        if (invite == null) {
            say("Questo QR o link non è di Moneysplit.")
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

    // ---------- Aggiornamenti a distanza (link #s= e file .msync) ----------

    /** Fonde un aggiornamento ricevuto via link o file e apre l'evento. */
    fun importUpdate(text: String) {
        val sealed = SyncCodec.parseText(text)
        if (sealed == null) {
            say("Aggiornamento non riconosciuto o incompleto.")
            return
        }
        viewModelScope.launch {
            try {
                val result = repo.update { v ->
                    when (val r = SyncCodec.open(v, sealed)) {
                        is OpenResult.Ok -> {
                            val (next, stats) = SyncMerge.mergeInto(v, r.payload)
                            next to (r.payload.eventId to stats.describe())
                        }
                        OpenResult.UnknownEvent -> throw DomainException(
                            "È l'aggiornamento di un evento che non hai su questo telefono: fatti mandare prima l'invito."
                        )
                        is OpenResult.Invalid -> throw DomainException(r.message)
                    }
                }
                val (eventId, what) = result
                _messages.send(if (what.isEmpty()) "Già tutto aggiornato." else "Aggiornamento importato: $what.")
                _navigation.send("event:$eventId")
            } catch (e: DomainException) {
                _messages.send(e.message ?: "Aggiornamento non valido.")
            }
        }
    }

    /** Spesa inserita da un ospite sulla pagina web (link #e=). */
    fun importWebExpense(text: String) {
        viewModelScope.launch {
            try {
                val (eventId, r) = repo.update { v ->
                    val (eventId, expense) = WebExpenseLink.open(v, text)
                    val (next, r) = WebImporter.import(v, eventId, expense, ExpenseSource.WEB_LINK, now())
                    next to (eventId to r)
                }
                val name = vault.value?.event(eventId)?.name ?: "evento"
                _messages.send(
                    when {
                        !r.added -> "Spesa già presente in «$name»."
                        r.newParticipant != null -> "Spesa di ${r.payerName} aggiunta a «$name» (nuovo partecipante: ${r.newParticipant})."
                        else -> "Spesa di ${r.payerName} aggiunta a «$name»."
                    }
                )
                _navigation.send("event:$eventId")
            } catch (e: DomainException) {
                _messages.send(e.message ?: "Link della spesa non valido.")
            }
        }
    }

    /** File .msync aperto o condiviso verso Moneysplit. */
    fun importFile(uri: Uri) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                        val bytes = input.readNBytesCompat(MAX_IMPORT_BYTES + 1)
                        if (bytes.size > MAX_IMPORT_BYTES) null else bytes.toString(Charsets.UTF_8)
                    }
                }.getOrNull()
            }
            when {
                text == null -> say("File non leggibile o troppo grande.")
                SyncCodec.parseText(text) == null -> say("Questo file non è un aggiornamento di Moneysplit.")
                else -> importUpdate(text)
            }
        }
    }

    fun syncNow() = lan.syncAll(manual = true)

    // ---------- Backup ----------

    /** Scrive il backup cifrato di tutto il telefono nel file scelto dall'utente. */
    fun exportBackup(uri: Uri, passphrase: String) {
        val v = vault.value ?: return
        viewModelScope.launch {
            val error = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = VaultBackup.export(v, passphrase, now())
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                        ?: error("file non scrivibile")
                }.exceptionOrNull()
            }
            _messages.send(
                if (error == null) "Backup salvato (${v.events.size} eventi). Conserva la password: senza non si può ripristinare."
                else "Backup non riuscito: ${error.message}"
            )
        }
    }

    /** Unisce un backup ai dati presenti: nulla di ciò che c'è sul telefono va perso. */
    fun restoreBackup(uri: Uri, passphrase: String) {
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(MAX_IMPORT_BYTES + 1) }
                } ?: throw DomainException("File non leggibile.")
                if (bytes.size > MAX_IMPORT_BYTES) throw DomainException("File troppo grande.")
                val backup = withContext(Dispatchers.Default) { VaultBackup.read(bytes, passphrase) }
                val stats = repo.update { v -> VaultBackup.restore(v, backup.vault) }
                _messages.send("Ripristino completato. ${stats.describe()}")
            } catch (e: DomainException) {
                _messages.send(e.message ?: "Ripristino non riuscito.")
            }
        }
    }

    // ---------- Ospite senza app: modulo locale ----------

    private val _guest = MutableStateFlow<GuestSession?>(null)
    val guest: StateFlow<GuestSession?> = _guest.asStateFlow()
    private val _guestReceived = MutableStateFlow<List<WebImport>>(emptyList())
    val guestReceived: StateFlow<List<WebImport>> = _guestReceived.asStateFlow()
    private var guestTimeout: kotlinx.coroutines.Job? = null

    fun startGuest(eventId: String) {
        if (_guest.value?.eventId == eventId) return
        stopGuest()
        val session = try {
            GuestSession(getApplication(), repo, eventId) { r ->
                _guestReceived.value = _guestReceived.value + r
                say("Spesa di ${r.payerName} ricevuta.")
            }
        } catch (e: Exception) {
            say("Impossibile avviare il modulo per l'ospite: ${e.message}")
            return
        }
        _guestReceived.value = emptyList()
        _guest.value = session
        guestTimeout = viewModelScope.launch {
            kotlinx.coroutines.delay(GuestSession.MAX_MILLIS)
            stopGuest()
            _messages.send("Modulo per l'ospite chiuso dopo 30 minuti.")
        }
    }

    fun stopGuest() {
        guestTimeout?.cancel()
        _guest.value?.stop()
        _guest.value = null
    }

    override fun onCleared() {
        stopGuest()
        super.onCleared()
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

    companion object {
        private const val MAX_IMPORT_BYTES = 20 * 1024 * 1024
    }
}

/** Legge al massimo [limit] byte (InputStream.readNBytes è solo da API 33). */
private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (out.size() < limit) {
        val n = read(buf, 0, minOf(buf.size, limit - out.size()))
        if (n < 0) break
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}
