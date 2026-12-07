package com.moneysplit.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Dati e operazioni che il server per l'ospite chiede all'app. */
interface GuestHost {
    /** Stato attuale dell'evento, null se non c'è più. */
    fun state(): GuestState?

    /** Importa la spesa dell'ospite (source = WEB_LOCAL); DomainException se non valida. */
    fun addExpense(expense: WebExpense): WebImport
}

/** Risposta di GET /api/state: stesso stato della sync più le valute con un cambio noto. */
@Serializable
data class GuestState(
    val state: SyncPayload,
    /** Valute accettate (base + quelle con cambio sul telefono), la base per prima. */
    val currencies: List<String>
)

/**
 * Modulo locale per chi non ha l'app (docs/SPEC.md §7.1): server HTTP minimo sul telefono.
 * - GET dei file della pagina (`web/`, letti con [assets]);
 * - GET /api/state?t=… e POST /api/expense?t=… protetti dal [token].
 * Una richiesta per connessione, corpi piccoli. HTTP in chiaro in rete locale: la protezione è il
 * token (128 bit) più la password della Wi-Fi/hotspot. Il server vive solo finché la schermata è aperta.
 */
class GuestServer(
    private val host: GuestHost,
    private val token: String,
    private val assets: (String) -> ByteArray?,
    private val onImported: (WebImport) -> Unit = {},
    private val onError: (Exception) -> Unit = {}
) {
    private val running = AtomicBoolean(false)
    private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "moneysplit-guest").apply { isDaemon = true } }
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; explicitNulls = false }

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

    private class Request(val method: String, val path: String, val query: Map<String, String>, val body: ByteArray)
    private class Response(val status: Int, val type: String, val body: ByteArray)

    private fun handle(socket: Socket) {
        socket.use {
            try {
                it.soTimeout = 15_000
                val req = read(BufferedInputStream(it.getInputStream())) ?: return
                write(it.getOutputStream(), route(req))
            } catch (e: Exception) {
                onError(e)
                runCatching { write(it.getOutputStream(), error(400, "Richiesta non valida.")) }
            }
        }
    }

    private fun route(req: Request): Response {
        if (req.path.startsWith("/api/")) {
            if (!tokenOk(req.query["t"])) return error(403, "Accesso scaduto: inquadra di nuovo il QR.")
            return when {
                req.method == "GET" && req.path == "/api/state" -> {
                    val state = host.state() ?: return error(404, "Evento non più disponibile.")
                    ok(json.encodeToString(GuestState.serializer(), state))
                }
                req.method == "POST" && req.path == "/api/expense" -> {
                    val e = runCatching { json.decodeFromString(WebExpense.serializer(), req.body.toString(Charsets.UTF_8)) }
                        .getOrElse { return error(400, "Spesa non leggibile.") }
                    try {
                        val r = host.addExpense(e)
                        if (r.added) onImported(r)
                        ok("""{"ok":true,"added":${r.added}}""")
                    } catch (d: DomainException) {
                        error(422, d.message ?: "Spesa non valida.")
                    }
                }
                else -> error(404, "Non trovato.")
            }
        }
        if (req.method != "GET") return error(405, "Metodo non ammesso.")
        val path = if (req.path == "/" || req.path.isEmpty()) "index.html" else req.path.removePrefix("/")
        if (path.contains("..") || !Regex("^[A-Za-z0-9_\\-./]{1,80}$").matches(path)) return error(404, "Non trovato.")
        val bytes = assets(path) ?: return error(404, "Non trovato.")
        return Response(200, mime(path), bytes)
    }

    private fun tokenOk(given: String?): Boolean =
        given != null && MessageDigest.isEqual(given.toByteArray(), token.toByteArray())

    private fun ok(body: String) = Response(200, "application/json; charset=utf-8", body.toByteArray(Charsets.UTF_8))

    private fun error(status: Int, message: String) =
        Response(status, "application/json; charset=utf-8", json.encodeToString(ErrorBody.serializer(), ErrorBody(message)).toByteArray(Charsets.UTF_8))

    @Serializable
    private data class ErrorBody(val error: String)

    private fun read(input: InputStream): Request? {
        val head = ByteArrayOutputStream()
        // Intestazioni fino a \r\n\r\n (max 16 KB).
        var last4 = 0
        while (true) {
            val b = input.read()
            if (b < 0) return null
            head.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) break
            if (head.size() > 16 * 1024) throw IOException("Intestazioni troppo lunghe")
        }
        val lines = head.toString(Charsets.ISO_8859_1.name()).split("\r\n")
        val parts = lines.first().split(" ")
        if (parts.size < 2) throw IOException("Richiesta non valida")
        val headers = lines.drop(1).filter { it.contains(':') }
            .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        if (length !in 0..MAX_BODY) throw IOException("Corpo troppo grande")
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(body, read, length - read)
            if (n < 0) break
            read += n
        }
        val target = parts[1]
        val query = target.substringAfter('?', "").split('&').filter { it.contains('=') }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
        return Request(parts[0].uppercase(), target.substringBefore('?'), query, body)
    }

    private fun write(out: OutputStream, r: Response) {
        val reason = when (r.status) {
            200 -> "OK"; 400 -> "Bad Request"; 403 -> "Forbidden"; 404 -> "Not Found"
            405 -> "Method Not Allowed"; 422 -> "Unprocessable Entity"; else -> "Error"
        }
        val head = "HTTP/1.1 ${r.status} $reason\r\n" +
            "Content-Type: ${r.type}\r\n" +
            "Content-Length: ${r.body.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "X-Content-Type-Options: nosniff\r\n" +
            "Referrer-Policy: no-referrer\r\n" +
            "Connection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.write(r.body)
        out.flush()
    }

    companion object {
        const val MAX_BODY = 64 * 1024

        fun mime(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
            "html" -> "text/html; charset=utf-8"
            "js", "mjs" -> "text/javascript; charset=utf-8"
            "css" -> "text/css; charset=utf-8"
            "svg" -> "image/svg+xml"
            "json", "webmanifest" -> "application/json"
            "png" -> "image/png"
            else -> "application/octet-stream"
        }

        /** Stato per l'ospite: evento + valute con un cambio disponibile sul telefono. */
        fun stateOf(vault: EventVault, eventId: String): GuestState? {
            val event = vault.event(eventId) ?: return null
            val withRate = CurrencyCatalog.ordered(vault.recentCurrencies, event.baseCurrency).map { it.code }
                .filter { Money.rateNanos(vault.rateCache, it, event.baseCurrency) != null }
            return GuestState(SyncMerge.payloadOf(vault, eventId), (listOf(event.baseCurrency) + withRate).distinct())
        }
    }
}
