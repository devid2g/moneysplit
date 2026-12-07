package com.moneysplit.app.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.moneysplit.core.EventVault
import com.moneysplit.core.MergeStats
import com.moneysplit.core.SyncHost
import com.moneysplit.core.SyncMerge
import com.moneysplit.core.SyncPayload
import com.moneysplit.core.SyncProtocol
import com.moneysplit.core.SyncReport
import com.moneysplit.core.SyncServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlin.coroutines.resume

/** Telefono vicino trovato in rete. */
data class NearbyPhone(
    val deviceId: String,
    val name: String,
    val address: String,
    val port: Int,
    /** Ultimo scambio riuscito (millis), 0 = mai. */
    val lastSyncMillis: Long = 0L,
    val failing: Boolean = false
)

/** Esito da mostrare all'utente. */
sealed interface SyncNotice {
    data class Updated(val report: SyncReport) : SyncNotice
    data class Failed(val message: String) : SyncNotice
}

/**
 * Sincronizzazione in rete locale (docs/SPEC.md §6.3), attiva solo con l'app in primo piano:
 * - server TCP ([SyncServer]) annunciato con NSD (`_moneysplit._tcp`);
 * - ricerca degli altri telefoni con NSD e scambio automatico appena trovati;
 * - nuovo scambio con tutti i vicini a ogni modifica locale (dopo una breve pausa):
 *   così le spese si propagano per passaparola.
 */
class LanSync private constructor(context: Context, private val repo: VaultRepository) {
    private val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _phones = MutableStateFlow<Map<String, NearbyPhone>>(emptyMap())
    val phones: StateFlow<Map<String, NearbyPhone>> = _phones.asStateFlow()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val _notices = MutableSharedFlow<SyncNotice>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val notices: SharedFlow<SyncNotice> = _notices.asSharedFlow()

    private val host = object : SyncHost {
        override fun current(): EventVault = repo.vault.value ?: error("Dati non ancora caricati")

        override fun merge(payloads: List<SyncPayload>): Map<String, MergeStats> = runBlocking {
            repo.update { v ->
                var next = v
                val stats = LinkedHashMap<String, MergeStats>()
                for (p in payloads) {
                    // Un evento tolto da questo telefono nel frattempo si ignora.
                    if (next.event(p.eventId) == null) continue
                    val (m, s) = SyncMerge.mergeInto(next, p)
                    next = m
                    stats[p.eventId] = (stats[p.eventId] ?: MergeStats()) + s
                }
                next to stats
            }
        }
    }

    private var server: SyncServer? = null
    private var serviceName: String? = null
    private var registration: NsdManager.RegistrationListener? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private var watchJob: Job? = null
    private val resolveLock = Mutex()
    private val peerLocks = HashMap<String, Mutex>()

    // ---------- Ciclo di vita (onStart / onStop dell'activity) ----------

    @Volatile
    private var wanted = false

    @Synchronized
    fun start() {
        wanted = true
        if (_running.value) return
        val vault = repo.vault.value ?: run {
            // Dati non ancora caricati: riprova appena ci sono (se nel frattempo l'app è ancora aperta).
            scope.launch { repo.vault.filterNotNull().first(); if (wanted) start() }
            return
        }
        val srv = SyncServer(
            host,
            onReport = { report -> touch(report.peer.deviceId, ok = true); publish(report) },
            onError = { e -> Log.d(TAG, "server: ${e.message}") }
        )
        // Porta fissa se libera: il QR di ripiego resta valido anche dopo una pausa dell'app.
        val port = runCatching { srv.start(PREFERRED_PORT) }.recoverCatching { srv.start(0) }.getOrElse {
            Log.w(TAG, "server non avviato", it)
            return
        }
        server = srv
        _running.value = true
        register(vault, port)
        discover(vault.deviceId)
        watchLocalChanges()
    }

    @Synchronized
    fun stop() {
        wanted = false
        if (!_running.value) return
        _running.value = false
        watchJob?.cancel()
        registration?.let { runCatching { nsd.unregisterService(it) } }
        discovery?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        registration = null
        discovery = null
        server?.shutdown()
        server = null
        _phones.value = emptyMap()
    }

    // ---------- Scambi ----------

    /** "Sincronizza": scambio con tutti i telefoni vicini. */
    fun syncAll(manual: Boolean = false) {
        scope.launch {
            val targets = _phones.value.values.toList()
            if (targets.isEmpty()) {
                if (manual) _notices.tryEmit(SyncNotice.Failed("Nessun telefono vicino trovato. Prova “Sincronizza con QR”."))
                return@launch
            }
            _syncing.value = true
            try {
                var changed = false
                for (p in targets) {
                    val r = exchange(p.deviceId, listOf(p.address), p.port, manual)
                    if (r != null && r.changes.isNotEmpty()) changed = true
                }
                if (manual && !changed) _notices.tryEmit(SyncNotice.Failed("Già tutto aggiornato."))
            } finally {
                _syncing.value = false
            }
        }
    }

    /** Collegamento diretto da QR: prova gli indirizzi nell'ordine. */
    fun syncWithAddresses(deviceId: String, addresses: List<String>, port: Int) {
        scope.launch {
            _syncing.value = true
            try {
                val r = exchange(deviceId, addresses, port, manual = true)
                if (r != null && r.changes.isEmpty()) {
                    _notices.tryEmit(
                        SyncNotice.Failed(
                            if (r.commonEvents == 0) "Collegato a ${r.peer.deviceName}, ma non avete eventi in comune."
                            else "Collegato a ${r.peer.deviceName}: già tutto aggiornato."
                        )
                    )
                }
            } finally {
                _syncing.value = false
            }
        }
    }

    /** Porta del server e indirizzi IPv4 locali, per il QR di ripiego. null se il server è spento. */
    fun endpoint(): Pair<List<String>, Int>? {
        val port = server?.port ?: return null
        return localAddresses() to port
    }

    private suspend fun exchange(deviceId: String, addresses: List<String>, port: Int, manual: Boolean): SyncReport? {
        val lock = synchronized(peerLocks) { peerLocks.getOrPut(deviceId) { Mutex() } }
        return lock.withLock {
            var lastError: Exception? = null
            for (address in addresses) {
                try {
                    val report = withContext(Dispatchers.IO) { SyncProtocol.connect(address, port, host) }
                    touch(report.peer.deviceId, ok = true)
                    publish(report)
                    return@withLock report
                } catch (e: Exception) {
                    lastError = e
                }
            }
            touch(deviceId, ok = false)
            Log.d(TAG, "scambio fallito con $deviceId: ${lastError?.message}")
            if (manual) {
                _notices.tryEmit(SyncNotice.Failed("Collegamento non riuscito: siete sulla stessa rete Wi-Fi o hotspot?"))
            }
            null
        }
    }

    private fun publish(report: SyncReport) {
        if (report.changes.isNotEmpty()) _notices.tryEmit(SyncNotice.Updated(report))
    }

    private fun touch(deviceId: String, ok: Boolean) {
        _phones.update { map ->
            val p = map[deviceId] ?: return@update map
            map + (deviceId to if (ok) p.copy(lastSyncMillis = System.currentTimeMillis(), failing = false) else p.copy(failing = true))
        }
    }

    @OptIn(FlowPreview::class)
    private fun watchLocalChanges() {
        watchJob?.cancel()
        watchJob = scope.launch {
            repo.vault.filterNotNull()
                .map { v -> v.events to (v.participants to (v.expenses to v.tombstones)) }
                .distinctUntilChanged()
                .drop(1)
                .debounce(1_500)
                .collect { if (_phones.value.isNotEmpty()) syncAll() }
        }
    }

    // ---------- NSD ----------

    private fun register(vault: EventVault, port: Int) {
        val info = NsdServiceInfo().apply {
            serviceName = "Moneysplit-" + vault.deviceId.take(8)
            serviceType = SyncProtocol.SERVICE_TYPE
            setPort(port)
            setAttribute("id", vault.deviceId)
            setAttribute("n", vault.deviceName.take(40))
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                serviceName = info.serviceName
            }

            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "annuncio non riuscito: $errorCode")
            }

            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
        }
        registration = listener
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure { Log.w(TAG, "annuncio non riuscito", it) }
    }

    private fun discover(myId: String) {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "ricerca non avviata: $errorCode")
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}

            override fun onServiceFound(info: NsdServiceInfo) {
                if (info.serviceName == serviceName || info.serviceName == "Moneysplit-" + myId.take(8)) return
                scope.launch { resolveAndSync(info, myId) }
            }

            override fun onServiceLost(info: NsdServiceInfo) {
                _phones.update { map -> map.filterValues { "Moneysplit-" + it.deviceId.take(8) != info.serviceName } }
            }
        }
        discovery = listener
        runCatching { nsd.discoverServices(SyncProtocol.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure { Log.w(TAG, "ricerca non avviata", it) }
    }

    private suspend fun resolveAndSync(found: NsdServiceInfo, myId: String) {
        val info = resolveLock.withLock { withTimeoutOrNull(10_000) { resolve(found) } } ?: return
        @Suppress("DEPRECATION")
        val address = info.host?.hostAddress ?: return
        val attrs = info.attributes
        val id = attrs["id"]?.toString(Charsets.UTF_8) ?: return
        if (id == myId || !_running.value) return
        val name = attrs["n"]?.toString(Charsets.UTF_8).orEmpty().ifBlank { "Telefono" }
        _phones.update { it + (id to (it[id]?.copy(name = name, address = address, port = info.port) ?: NearbyPhone(id, name, address, info.port))) }

        // Si collega chi ha l'id minore; l'altro aspetta e si collega solo se non è arrivato nessuno.
        if (myId > id) delay(4_000)
        val phone = _phones.value[id] ?: return
        if (System.currentTimeMillis() - phone.lastSyncMillis < 10_000) return
        exchange(id, listOf(phone.address), phone.port, manual = false)
    }

    @Suppress("DEPRECATION")
    private suspend fun resolve(info: NsdServiceInfo): NsdServiceInfo? = suspendCancellableCoroutine { cont ->
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                if (cont.isActive) cont.resume(null)
            }

            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                if (cont.isActive) cont.resume(serviceInfo)
            }
        })
    }

    companion object {
        private const val TAG = "LanSync"
        const val PREFERRED_PORT = 47_321

        @Volatile
        private var instance: LanSync? = null

        fun get(context: Context): LanSync =
            instance ?: synchronized(this) {
                instance ?: LanSync(context.applicationContext, VaultRepository.get(context)).also { instance = it }
            }

        /** IPv4 delle interfacce attive (Wi-Fi, hotspot), escluse loopback e rete mobile. */
        fun localAddresses(): List<String> = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.name.startsWith("rmnet") && !it.name.startsWith("ccmni") }
                .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("ap") || it.name.startsWith("swlan")) 0 else 1 }
                .flatMap { nif -> nif.inetAddresses.toList().filterIsInstance<Inet4Address>().map { it.hostAddress.orEmpty() } }
                .filter { it.isNotEmpty() }
                .distinct()
        }.getOrDefault(emptyList())
    }
}
