package com.moneysplit.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

class WebTests {
    private val t0 = "2026-12-07T10:00:00.000Z"

    /** Evento fisso (id e segreto deterministici): base per i vettori condivisi con web/test. */
    private fun fixture(): Pair<EventVault, String> {
        var n = 0
        val secret = Base32.encode(ByteArray(16) { it.toByte() })
        val ops = EventOps(newId = { "id-%04d".format(++n) }, newSecret = { secret })
        var (v, eventId) = ops.createEvent(ops.newVault("Pixel"), "Gita à Zermatt", "2026-12-05", "2026-12-07", "CHF", listOf("Anna", "Bruno", "Carla"), 0, t0)
        v = ops.setRateCache(v, RateCache("2026-12-04", mapOf("CHF" to 940_000_000L, "USD" to 1_050_000_000L), t0))
        val ids = v.participantsOf(eventId).map { it.id }
        v = ops.addExpense(v, eventId, ExpenseInput("Cena", "2026-12-05", ids[0], ids, 10_000, "CHF"), t0).first
        v = ops.addExpense(v, eventId, ExpenseInput("Funivia", "2026-12-06", ids[1], ids.take(2), 5_501, "CHF"), t0).first
        v = ops.addExpense(v, eventId, ExpenseInput("Souvenir", "2026-12-06", ids[2], ids, 2_000, "EUR", rateNanos = Money.rateNanos(v.rateCache, "EUR", "CHF")!!), t0).first
        v = ops.recordSettlement(v, eventId, ids[1], ids[0], 1_000, "2026-12-07", t0).first
        return v to eventId
    }

    private fun webExpense(by: String, bn: List<String>, a: Long = 4_500, c: String = "CHF", np: InvitePerson? = null) =
        WebExpense(id = "web-0001-abcdef", by = by, bn = bn, a = a, c = c, d = "Gelato", dt = "2026-12-06", np = np)

    @Test
    fun `web expense link round trip and import is idempotent`() {
        val (v, eventId) = fixture()
        val ids = v.participantsOf(eventId).map { it.id }
        val url = WebExpenseLink.url(v, eventId, webExpense(ids[1], ids))
        assertTrue(WebExpenseLink.looksLike(url))
        assertFalse(SyncCodec.looksLikeSync(url))
        val (eid, e) = WebExpenseLink.open(v, url)
        assertEquals(eventId, eid)
        val (v1, r1) = WebImporter.import(v, eventId, e, ExpenseSource.WEB_LINK, t0)
        assertTrue(r1.added)
        assertEquals("Bruno", r1.payerName)
        val imported = v1.expenses.single { it.id == e.id }
        assertEquals(ExpenseSource.WEB_LINK, imported.source)
        assertEquals(4_500L, imported.amountCents)
        val (v2, r2) = WebImporter.import(v1, eventId, e, ExpenseSource.WEB_LINK, t0)
        assertFalse(r2.added)
        assertEquals(v1, v2)
        // Cancellata dopo l'import: riaprire il link non la fa ricomparire.
        val deleted = EventOps().deleteExpense(v1, eventId, e.id, t0)
        assertEquals(deleted, WebImporter.import(deleted, eventId, e, ExpenseSource.WEB_LINK, t0).first)
    }

    @Test
    fun `web expense in foreign currency is converted with phone rates`() {
        val (v, eventId) = fixture()
        val ids = v.participantsOf(eventId).map { it.id }
        val (v1, _) = WebImporter.import(v, eventId, webExpense(ids[0], ids, a = 10_000, c = "USD"), ExpenseSource.WEB_LINK, t0)
        val e = v1.expenses.single { it.id == "web-0001-abcdef" }
        assertEquals(Money.rateNanos(v.rateCache, "USD", "CHF"), e.rateNanos)
        assertEquals(8_952L, e.amountCents) // 100 USD × 0,94/1,05
        val noRates = v.copy(rateCache = null)
        assertThrows(DomainException::class.java) {
            WebImporter.import(noRates, eventId, webExpense(ids[0], ids, c = "USD"), ExpenseSource.WEB_LINK, t0)
        }
    }

    @Test
    fun `new participant from the web is added or matched by name`() {
        val (v, eventId) = fixture()
        val ids = v.participantsOf(eventId).map { it.id }
        val luca = InvitePerson("web-luca-1234", "Luca")
        val (v1, r1) = WebImporter.import(v, eventId, webExpense(luca.id, ids + luca.id, np = luca), ExpenseSource.WEB_LINK, t0)
        assertEquals("Luca", r1.newParticipant)
        assertTrue(v1.participants.any { it.id == luca.id && it.name == "Luca" })
        // Stesso nome di un partecipante esistente: si usa quello, niente doppione.
        val anna2 = InvitePerson("web-anna-9999", " anna ")
        val e2 = webExpense(anna2.id, listOf(anna2.id, ids[1]), np = anna2).copy(id = "web-0002-abcdef")
        val (v2, r2) = WebImporter.import(v1, eventId, e2, ExpenseSource.WEB_LINK, t0)
        assertNull(r2.newParticipant)
        assertEquals(4, v2.participantsOf(eventId).size)
        assertEquals(ids[0], v2.expenses.single { it.id == e2.id }.paidBy)
        // Partecipante sconosciuto senza np: rifiutata.
        assertThrows(DomainException::class.java) {
            WebImporter.import(v, eventId, webExpense("sconosciuto", ids).copy(id = "web-0003-abcdef"), ExpenseSource.WEB_LINK, t0)
        }
    }

    @Test
    fun `stranger cannot open a web expense link`() {
        val (v, eventId) = fixture()
        val url = WebExpenseLink.url(v, eventId, webExpense(v.participantsOf(eventId)[0].id, v.participantsOf(eventId).map { it.id }))
        val other = EventOps().newVault("X")
        assertThrows(DomainException::class.java) { WebExpenseLink.open(other, url) }
        val tampered = url.dropLast(3) + (if (url.endsWith("AAA")) "BBB" else "AAA")
        assertThrows(DomainException::class.java) { WebExpenseLink.open(v, tampered) }
    }

    // ---------- Server per l'ospite (socket veri) ----------

    private fun http(method: String, url: String, body: String? = null): Pair<Int, String> {
        val c = URL(url).openConnection(Proxy.NO_PROXY) as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 5_000
        c.readTimeout = 5_000
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = c.responseCode
        val text = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
        return code to text
    }

    @Test
    fun `guest server serves page and api with token`() {
        val (v0, eventId) = fixture()
        var vault = v0
        val imported = mutableListOf<WebImport>()
        val host = object : GuestHost {
            override fun state() = GuestServer.stateOf(vault, eventId)
            override fun addExpense(expense: WebExpense): WebImport {
                val (next, r) = WebImporter.import(vault, eventId, expense, ExpenseSource.WEB_LOCAL, t0)
                vault = next
                return r
            }
        }
        val pages = mapOf("index.html" to "<html>ok</html>", "js/main.js" to "export {}")
        val server = GuestServer(host, "TOKEN123", { pages[it]?.toByteArray() }, onImported = { imported += it })
        val port = server.start()
        val base = "http://127.0.0.1:$port"
        try {
            assertEquals(200 to "<html>ok</html>", http("GET", "$base/?t=TOKEN123"))
            assertEquals(200, http("GET", "$base/js/main.js").first)
            assertEquals(404, http("GET", "$base/../secret").first)
            assertEquals(403, http("GET", "$base/api/state?t=SBAGLIATO").first)

            val (code, body) = http("GET", "$base/api/state?t=TOKEN123")
            assertEquals(200, code)
            val state = Json { ignoreUnknownKeys = true }.decodeFromString(GuestState.serializer(), body)
            assertEquals(listOf("CHF", "EUR", "USD"), state.currencies)
            assertEquals(4, state.state.expenses.size)

            val ids = vault.participantsOf(eventId).map { it.id }
            val e = Json.encodeToString(WebExpense.serializer(), webExpense(ids[2], ids))
            assertEquals(200, http("POST", "$base/api/expense?t=TOKEN123", e).first)
            assertEquals(200, http("POST", "$base/api/expense?t=TOKEN123", e).first) // doppio invio: nessun doppione
            assertEquals(1, imported.size)
            assertEquals(5, vault.expensesOf(eventId).size)
            assertEquals(ExpenseSource.WEB_LOCAL, vault.expenses.single { it.id == "web-0001-abcdef" }.source)

            val bad = Json.encodeToString(WebExpense.serializer(), webExpense(ids[2], emptyList()).copy(id = "web-0009-abcdef"))
            val (badCode, badBody) = http("POST", "$base/api/expense?t=TOKEN123", bad)
            assertEquals(422, badCode)
            assertTrue(badBody.contains("dividere"))
        } finally {
            server.stop()
        }
    }

    // ---------- Vettori condivisi con la pagina web ----------

    /**
     * web/test/crypto-vectors.json: chiavi, tag, un aggiornamento cifrato da Kotlin, i saldi attesi e
     * (campo `js_expense_url`) un link di spesa cifrato dal JS. Rigenerare con MS_WRITE_VECTORS=1.
     */
    @Test
    fun `shared web vectors`() {
        val file = listOf(File("../web/test/crypto-vectors.json"), File("web/test/crypto-vectors.json")).first { it.parentFile.exists() }
        val (v, eventId) = fixture()
        val secret = v.eventKeys.single().secret
        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
        val summary = Balances.summary(v, eventId)
        val splits = listOf(
            Triple(100L, listOf("a", "b", "c"), "id-0005"),
            Triple(5_501L, listOf("x", "y"), "seed-ü"),
            Triple(1L, listOf("p", "q", "r", "s"), "spesa-42")
        )

        if (System.getenv("MS_WRITE_VECTORS") == "1") {
            val old = runCatching { Json.parseToJsonElement(file.readText()).jsonObject }.getOrNull()
            val out = buildJsonObject {
                put("secret", secret)
                put("event_id", eventId)
                put("key_sync", hex(EventCrypto.deriveKey(secret, eventId, KeyPurpose.SYNC)))
                put("key_link", hex(EventCrypto.deriveKey(secret, eventId, KeyPurpose.LINK)))
                put("tag", EventCrypto.eventTag(secret, eventId))
                put("sync_text", SyncCodec.toText(SyncCodec.seal(v, eventId)))
                put("summary", buildJsonObject {
                    put("total", summary.totalSpentCents)
                    put("balances", buildJsonArray {
                        summary.balances.forEach { b ->
                            add(buildJsonObject { put("id", b.participantId); put("paid", b.paidCents); put("share", b.shareCents) })
                        }
                    })
                    put("transfers", buildJsonArray {
                        summary.transfers.forEach { t ->
                            add(buildJsonObject { put("from", t.fromId); put("to", t.toId); put("amount", t.amountCents) })
                        }
                    })
                })
                put("splits", buildJsonArray {
                    splits.forEach { (amount, ids, seed) ->
                        add(buildJsonObject {
                            put("amount", amount); put("seed", seed)
                            put("ids", JsonArray(ids.map { JsonPrimitive(it) }))
                            put("shares", JsonObject(Settlement.splitEqualCents(amount, ids, seed).mapValues { JsonPrimitive(it.value) }))
                        })
                    }
                })
                old?.get("js_expense_url")?.let { put("js_expense_url", it) }
                old?.get("js_expense")?.let { put("js_expense", it) }
            }
            file.writeText(Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), out) + "\n")
            return
        }

        val vec = Json.parseToJsonElement(file.readText()).jsonObject
        fun s(k: String) = vec.getValue(k).jsonPrimitive.content
        assertEquals(s("key_sync"), hex(EventCrypto.deriveKey(secret, eventId, KeyPurpose.SYNC)))
        assertEquals(s("key_link"), hex(EventCrypto.deriveKey(secret, eventId, KeyPurpose.LINK)))
        assertEquals(s("tag"), EventCrypto.eventTag(secret, eventId))
        val opened = SyncCodec.open(v, SyncCodec.parseText(s("sync_text"))!!)
        assertEquals(SyncMerge.payloadOf(v, eventId), (opened as OpenResult.Ok).payload)
        assertEquals(summary.totalSpentCents, vec.getValue("summary").jsonObject.getValue("total").jsonPrimitive.long)
        for (sp in vec.getValue("splits").jsonArray) {
            val o = sp.jsonObject
            val shares = Settlement.splitEqualCents(
                o.getValue("amount").jsonPrimitive.long, o.getValue("ids").jsonArray.map { it.jsonPrimitive.content },
                o.getValue("seed").jsonPrimitive.content
            )
            assertEquals(o.getValue("shares").jsonObject.mapValues { it.value.jsonPrimitive.long }, shares)
        }
        // Link di spesa cifrato dalla pagina web (WebCrypto): Kotlin lo deve aprire.
        val (eid, e) = WebExpenseLink.open(v, s("js_expense_url"))
        assertEquals(eventId, eid)
        val expected = Json.decodeFromString(WebExpense.serializer(), vec.getValue("js_expense").toString())
        assertEquals(expected, e)
    }
}
