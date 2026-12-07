package com.moneysplit.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Accesso al vault del telefono durante uno scambio (l'app lo implementa sopra il repository). */
interface SyncHost {
    fun current(): EventVault

    /** Fonde gli stati ricevuti sotto il lock del vault e salva; statistiche per id evento. */
    fun merge(payloads: List<SyncPayload>): Map<String, MergeStats>
}

/** Host in memoria (test, strumenti). */
class MemorySyncHost(initial: EventVault) : SyncHost {
    @Volatile
    var vault: EventVault = initial
        private set

    override fun current(): EventVault = vault

    @Synchronized
    override fun merge(payloads: List<SyncPayload>): Map<String, MergeStats> {
        val stats = LinkedHashMap<String, MergeStats>()
        var v = vault
        for (p in payloads) {
            val (next, s) = SyncMerge.mergeInto(v, p)
            v = next
            stats[p.eventId] = (stats[p.eventId] ?: MergeStats()) + s
        }
        vault = v
        return stats
    }
}

data class PeerInfo(val deviceId: String, val deviceName: String)

/** Esito di uno scambio con un telefono. */
data class SyncReport(
    val peer: PeerInfo,
    /** Eventi in comune scambiati. */
    val commonEvents: Int,
    /** Cosa è cambiato qui, per id evento (solo eventi cambiati). */
    val changes: Map<String, MergeStats>,
    /** Eventi ricevuti ma non leggibili (chiave diversa, dati alterati). */
    val rejected: Int = 0
)

class SyncProtocolException(message: String) : IOException(message)

/**
 * Scambio in rete locale (docs/SPEC.md §6.3), sopra una connessione TCP qualsiasi.
 *
 * Messaggi con lunghezza (int a 4 byte) + contenuto:
 * 1. client → server: Hello (id e nome del telefono, tag degli eventi);
 * 2. server → client: Hello;
 * 3. client → server: numero N + N coppie (tag, dati cifrati) degli eventi in comune;
 * 4. il server fonde e risponde con il suo stato GIÀ fuso degli stessi eventi;
 * 5. il client fonde: alla fine i due telefoni hanno lo stesso stato.
 *
 * I tag sono pubblici; senza il segreto dell'evento i dati non si leggono né si falsificano (GCM).
 */
object SyncProtocol {
    const val PROTOCOL = "moneysplit-lan"
    const val VERSION = 1
    const val SERVICE_TYPE = "_moneysplit._tcp."
    private const val MAX_FRAME = 32 * 1024 * 1024
    private const val MAX_EVENTS = 1000

    @Serializable
    data class Hello(
        val p: String = PROTOCOL,
        val v: Int = VERSION,
        val id: String,
        val name: String = "",
        val tags: List<String> = emptyList()
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun hello(vault: EventVault) =
        Hello(id = vault.deviceId, name = vault.deviceName, tags = SyncCodec.tagsOf(vault).keys.sorted())

    /** Lato di chi si collega. */
    fun runClient(input: DataInputStream, output: DataOutputStream, host: SyncHost): SyncReport {
        val mine = hello(host.current())
        writeHello(output, mine)
        val theirs = readHello(input, mine)
        val common = mine.tags.intersect(theirs.tags.toSet()).sorted()

        writeEvents(output, host.current(), common)
        val received = readEvents(input)
        return apply(host, theirs, common, received)
    }

    /** Lato di chi accetta la connessione. */
    fun runServer(input: DataInputStream, output: DataOutputStream, host: SyncHost): SyncReport {
        val mine = hello(host.current())
        val theirs = readHello(input, mine)
        writeHello(output, mine)
        val common = mine.tags.intersect(theirs.tags.toSet()).sorted()

        val received = readEvents(input)
        val report = apply(host, theirs, common, received)
        writeEvents(output, host.current(), common)
        return report
    }

    /** Si collega a [address]:[port] e sincronizza (bloccante). */
    fun connect(address: String, port: Int, host: SyncHost, timeoutMs: Int = 10_000): SyncReport =
        Socket().use { socket ->
            socket.connect(InetSocketAddress(address, port), timeoutMs)
            socket.soTimeout = timeoutMs * 3
            socket.tcpNoDelay = true
            runClient(
                DataInputStream(BufferedInputStream(socket.getInputStream())),
                DataOutputStream(BufferedOutputStream(socket.getOutputStream())),
                host
            )
        }

    private fun apply(host: SyncHost, theirs: Hello, common: List<String>, received: List<SealedEvent>): SyncReport {
        val vault = host.current()
        val allowed = common.toSet()
        val payloads = mutableListOf<SyncPayload>()
        var rejected = 0
        for (sealed in received) {
            if (sealed.tag !in allowed) continue
            when (val r = SyncCodec.open(vault, sealed)) {
                is OpenResult.Ok -> payloads += r.payload
                else -> rejected++
            }
        }
        val changes = if (payloads.isEmpty()) emptyMap() else host.merge(payloads).filterValues { it.changed }
        return SyncReport(PeerInfo(theirs.id, theirs.name), common.size, changes, rejected)
    }

    private fun writeHello(out: DataOutputStream, h: Hello) {
        writeFrame(out, json.encodeToString(Hello.serializer(), h).toByteArray(Charsets.UTF_8))
        out.flush()
    }

    private fun readHello(input: DataInputStream, mine: Hello): Hello {
        val h = runCatching { json.decodeFromString(Hello.serializer(), readFrame(input).toString(Charsets.UTF_8)) }
            .getOrElse { throw SyncProtocolException("L'altro dispositivo non è Moneysplit.") }
        if (h.p != PROTOCOL) throw SyncProtocolException("L'altro dispositivo non è Moneysplit.")
        if (h.v != VERSION) throw SyncProtocolException("Versioni di Moneysplit diverse: aggiorna l'app su tutti i telefoni.")
        if (h.id == mine.id) throw SyncProtocolException("Connessione con sé stesso.")
        if (h.tags.size > MAX_EVENTS) throw SyncProtocolException("Troppi eventi.")
        return h
    }

    private fun writeEvents(out: DataOutputStream, vault: EventVault, tags: List<String>) {
        val byTag = SyncCodec.tagsOf(vault)
        val sealed = tags.mapNotNull { tag -> byTag[tag]?.let { SyncCodec.seal(vault, it) } }
        out.writeInt(sealed.size)
        for (s in sealed) {
            writeFrame(out, s.tag.toByteArray(Charsets.UTF_8))
            writeFrame(out, s.data)
        }
        out.flush()
    }

    private fun readEvents(input: DataInputStream): List<SealedEvent> {
        val n = input.readInt()
        if (n !in 0..MAX_EVENTS) throw SyncProtocolException("Dati non validi.")
        return List(n) { SealedEvent(readFrame(input).toString(Charsets.UTF_8), readFrame(input)) }
    }

    private fun writeFrame(out: DataOutputStream, bytes: ByteArray) {
        out.writeInt(bytes.size)
        out.write(bytes)
    }

    private fun readFrame(input: DataInputStream): ByteArray {
        val len = input.readInt()
        if (len !in 0..MAX_FRAME) throw SyncProtocolException("Dati non validi.")
        return ByteArray(len).also { input.readFully(it) }
    }
}

/**
 * Server TCP che accetta gli scambi degli altri telefoni (uno alla volta per connessione,
 * più connessioni in parallelo). Gira solo mentre l'app è aperta.
 */
class SyncServer(
    private val host: SyncHost,
    private val onReport: (SyncReport) -> Unit,
    private val onError: (Exception) -> Unit = {},
    private val timeoutMs: Int = 30_000
) {
    private val running = AtomicBoolean(false)
    private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "moneysplit-sync").apply { isDaemon = true } }

    /** Avvia l'ascolto su tutte le interfacce; restituisce la porta scelta dal sistema. */
    @Synchronized
    fun start(port: Int = 0): Int {
        server?.let { return it.localPort }
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(port))
        server = s
        running.set(true)
        pool.execute { acceptLoop(s) }
        return s.localPort
    }

    val port: Int? get() = server?.localPort

    @Synchronized
    fun stop() {
        running.set(false)
        runCatching { server?.close() }
        server = null
    }

    fun shutdown() {
        stop()
        pool.shutdownNow()
    }

    private fun acceptLoop(s: ServerSocket) {
        while (running.get() && !s.isClosed) {
            val socket = try {
                s.accept()
            } catch (_: SocketException) {
                break
            } catch (e: IOException) {
                onError(e); continue
            }
            pool.execute { handle(socket) }
        }
    }

    private fun handle(socket: Socket) {
        socket.use {
            try {
                it.soTimeout = timeoutMs
                it.tcpNoDelay = true
                val report = SyncProtocol.runServer(
                    DataInputStream(BufferedInputStream(it.getInputStream())),
                    DataOutputStream(BufferedOutputStream(it.getOutputStream())),
                    host
                )
                onReport(report)
            } catch (e: Exception) {
                onError(e)
            }
        }
    }
}

/** Dati del QR "Sincronizza con QR": indirizzi e porta del telefono che lo mostra. */
data class LanTarget(val deviceId: String, val addresses: List<String>, val port: Int)

/**
 * QR di ripiego quando la ricerca automatica non trova nessuno (reti che bloccano il multicast):
 * `moneysplit://lan?d=<id telefono>&h=<ip1>,<ip2>&p=<porta>`. Nessun dato dell'evento: per
 * scambiare serve comunque il segreto, che ha solo chi è stato invitato.
 */
object LanLink {
    fun url(target: LanTarget): String =
        "${InviteLink.APP_SCHEME}://lan?d=${target.deviceId}&h=${target.addresses.joinToString(",")}&p=${target.port}"

    fun parse(text: String): LanTarget? {
        val raw = text.trim()
        if (!raw.startsWith("${InviteLink.APP_SCHEME}://lan?")) return null
        val params = raw.substringAfter('?').split('&').mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i) to it.substring(i + 1)
        }.toMap()
        val id = params["d"]?.takeIf { Regex("^[A-Za-z0-9_\\-]{1,64}$").matches(it) } ?: return null
        val port = params["p"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val ipv4 = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")
        val hosts = params["h"].orEmpty().split(',').filter { h ->
            ipv4.matchEntire(h)?.groupValues?.drop(1)?.all { it.toInt() in 0..255 } == true
        }.take(8)
        if (hosts.isEmpty()) return null
        return LanTarget(id, hosts, port)
    }
}
