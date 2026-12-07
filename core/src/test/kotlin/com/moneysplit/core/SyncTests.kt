package com.moneysplit.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class SyncTests {
    private val ops = EventOps()
    private val t0 = "2026-12-07T10:00:00.000Z"
    private fun t(min: Int) = Timestamps.fromMillis(Timestamps.toMillis(t0)!! + min * 60_000L)

    /** Telefono A crea "Gita" con Anna, Bruno, Carla; gli altri telefoni entrano da invito. */
    private class World(val ops: EventOps, n: Int, t0: String) {
        val eventId: String
        val phones = mutableListOf<EventVault>()
        val people: List<String>

        init {
            val (a, id) = ops.createEvent(ops.newVault("A"), "Gita", "2026-12-05", "2026-12-07", "EUR", listOf("Anna", "Bruno", "Carla"), 0, t0)
            eventId = id
            phones += a
            val invite = ops.inviteFor(a, id)
            repeat(n - 1) { i -> phones += ops.joinEvent(ops.newVault("P${i + 1}"), invite).first }
            people = a.participantsOf(id).map { it.id }
        }

        fun state(i: Int) = SyncMerge.payloadOf(phones[i], eventId)

        /** Scambio completo tra i e j (come il protocollo LAN). */
        fun exchange(i: Int, j: Int) {
            val (vi, _) = SyncMerge.mergeInto(phones[i], state(j))
            phones[i] = vi
            val (vj, _) = SyncMerge.mergeInto(phones[j], state(i))
            phones[j] = vj
        }
    }

    private fun exp(world: World, payer: Int, cents: Long) =
        ExpenseInput("Spesa", "2026-12-06", world.people[payer], world.people, cents, "EUR")

    @Test
    fun `invite snapshot is replaced by real records`() {
        val w = World(ops, 2, t0)
        assertEquals(0L, w.phones[1].event(w.eventId)!!.version)
        val (v, stats) = SyncMerge.mergeInto(w.phones[1], w.state(0))
        assertEquals(1L, v.event(w.eventId)!!.version)
        assertEquals(w.phones[0].event(w.eventId), v.event(w.eventId))
        assertTrue(stats.eventChanged)
        // Il telefono che ha invitato non cambia ricevendo l'istantanea.
        val (back, s2) = SyncMerge.mergeInto(w.phones[0], SyncMerge.payloadOf(w.phones[1], w.eventId))
        assertEquals(w.phones[0], back)
        assertFalse(s2.changed)
    }

    @Test
    fun `merge is idempotent and reports nothing when equal`() {
        val w = World(ops, 2, t0)
        w.phones[0] = ops.addExpense(w.phones[0], w.eventId, exp(w, 0, 3000), t(1)).first
        w.exchange(0, 1)
        val before = w.phones[1]
        val (after, stats) = SyncMerge.mergeInto(before, w.state(0))
        assertEquals(before, after)
        assertFalse(stats.changed)
    }

    @Test
    fun `last writer wins by version then time then device`() {
        val w = World(ops, 2, t0)
        val (a1, eid) = ops.addExpense(w.phones[0], w.eventId, exp(w, 0, 3000), t(1))
        w.phones[0] = a1
        w.exchange(0, 1)
        // Due modifiche concorrenti con la stessa versione: vince l'orario più recente.
        w.phones[0] = ops.updateExpense(w.phones[0], w.eventId, eid, exp(w, 0, 4000), t(5))
        w.phones[1] = ops.updateExpense(w.phones[1], w.eventId, eid, exp(w, 0, 5000), t(6))
        w.exchange(0, 1)
        assertEquals(5000L, w.phones[0].expenses.single().amountCents)
        assertEquals(w.state(0), w.state(1))
        // Versione più alta vince anche se più vecchia.
        val twice = ops.updateExpense(ops.updateExpense(w.phones[0], w.eventId, eid, exp(w, 0, 100), t(2)), w.eventId, eid, exp(w, 0, 200), t(2))
        val (merged, _) = SyncMerge.mergeInto(w.phones[1], SyncMerge.payloadOf(twice, w.eventId))
        assertEquals(200L, merged.expenses.single().amountCents)
    }

    @Test
    fun `deleted expense does not come back but a later edit survives`() {
        val w = World(ops, 3, t0)
        val (a1, e1) = ops.addExpense(w.phones[0], w.eventId, exp(w, 0, 3000), t(1))
        w.phones[0] = a1
        w.exchange(0, 1); w.exchange(0, 2)
        w.phones[0] = ops.deleteExpense(w.phones[0], w.eventId, e1, t(5))
        // Il telefono 2 ha ancora la spesa: scambiando con 1 non la fa ricomparire su 0.
        w.exchange(0, 1); w.exchange(1, 2); w.exchange(2, 0)
        assertTrue((0..2).all { w.phones[it].expenses.isEmpty() })

        // Modifica dopo la cancellazione: la spesa sopravvive.
        val (a2, e2) = ops.addExpense(w.phones[0], w.eventId, exp(w, 0, 1000), t(10))
        w.phones[0] = a2
        w.exchange(0, 1)
        w.phones[0] = ops.deleteExpense(w.phones[0], w.eventId, e2, t(11))
        w.phones[1] = ops.updateExpense(w.phones[1], w.eventId, e2, exp(w, 0, 1500), t(12))
        w.exchange(0, 1)
        assertEquals(1500L, w.phones[0].expenses.single().amountCents)
        assertEquals(w.state(0), w.state(1))
    }

    @Test
    fun `deleted participant used elsewhere is kept`() {
        val w = World(ops, 2, t0)
        w.exchange(0, 1)
        w.phones[0] = ops.deleteParticipant(w.phones[0], w.eventId, w.people[2], t(2))
        w.phones[1] = ops.addExpense(w.phones[1], w.eventId, exp(w, 2, 900), t(3)).first
        w.exchange(0, 1)
        assertTrue(w.phones[0].participants.any { it.id == w.people[2] })
        assertEquals(w.state(0), w.state(1))
        val s = Balances.summary(w.phones[0], w.eventId)
        assertEquals(900L, s.totalSpentCents)
    }

    @Test
    fun `my participant is cleared when removed elsewhere`() {
        val w = World(ops, 2, t0)
        w.exchange(0, 1)
        w.phones[1] = ops.setMyParticipant(w.phones[1], w.eventId, w.people[2])
        w.phones[0] = ops.deleteParticipant(w.phones[0], w.eventId, w.people[2], t(2))
        w.exchange(1, 0)
        assertNull(w.phones[1].myParticipant[w.eventId])
    }

    @Test
    fun `N phones converge whatever the exchange order`() {
        repeat(20) { round ->
            val rnd = Random(round)
            val w = World(EventOps(), 5, t0)
            val ids = mutableListOf<String>()
            for (step in 0 until 60) {
                val i = rnd.nextInt(5)
                val now = t(step + 1)
                when (rnd.nextInt(6)) {
                    0, 1 -> ops.addExpense(w.phones[i], w.eventId, exp(w, rnd.nextInt(3), rnd.nextLong(1, 10_000)), now)
                        .let { (v, id) -> w.phones[i] = v; ids += id }
                    2 -> w.phones[i].expensesOf(w.eventId).randomOrNull(rnd)?.let {
                        w.phones[i] = ops.updateExpense(w.phones[i], w.eventId, it.id, exp(w, rnd.nextInt(3), rnd.nextLong(1, 10_000)), now)
                    }
                    3 -> w.phones[i].expensesOf(w.eventId).randomOrNull(rnd)?.let {
                        w.phones[i] = ops.deleteExpense(w.phones[i], w.eventId, it.id, now)
                    }
                    4 -> if (rnd.nextBoolean()) {
                        w.phones[i] = ops.addParticipant(w.phones[i], w.eventId, "P$round-$step", now).first
                    } else {
                        w.phones[i] = ops.renameParticipant(w.phones[i], w.eventId, w.people[rnd.nextInt(3)], "N$step", now)
                    }
                    else -> {
                        val j = (i + 1 + rnd.nextInt(4)) % 5
                        w.exchange(i, j)
                    }
                }
            }
            // Passaparola in ordine casuale finché tutti hanno visto tutti.
            val order = (0 until 5).shuffled(rnd)
            for (k in 0 until 4) w.exchange(order[k], order[k + 1])
            for (k in 3 downTo 0) w.exchange(order[k], order[k + 1])
            val reference = w.state(0)
            for (i in 1 until 5) assertEquals("round $round phone $i", reference, w.state(i))
            // Stessi saldi su tutti i telefoni.
            val summary = Balances.summary(w.phones[0], w.eventId)
            for (i in 1 until 5) assertEquals(summary, Balances.summary(w.phones[i], w.eventId))
        }
    }

    @Test
    fun `merge is commutative`() {
        val w = World(ops, 2, t0)
        w.phones[0] = ops.addExpense(w.phones[0], w.eventId, exp(w, 0, 100), t(1)).first
        w.phones[1] = ops.addExpense(w.phones[1], w.eventId, exp(w, 1, 200), t(2)).first
        w.phones[1] = ops.addParticipant(w.phones[1], w.eventId, "Dario", t(3)).first
        assertEquals(SyncMerge.merge(w.state(0), w.state(1)), SyncMerge.merge(w.state(1), w.state(0)))
    }

    // ---------- Pacchetto cifrato ----------

    @Test
    fun `sealed payload round trip via text and link`() {
        val w = World(ops, 2, t0)
        w.phones[0] = ops.addExpense(w.phones[0], w.eventId, exp(w, 0, 3000), t(1)).first
        val sealed = SyncCodec.seal(w.phones[0], w.eventId)
        val link = SyncCodec.linkOrNull(sealed)
        assertNotNull(link)
        assertTrue(link!!.startsWith(InviteLink.BASE_URL + "#s="))
        assertTrue(SyncCodec.looksLikeSync(link))
        for (text in listOf(link, "moneysplit://sync?s=" + SyncCodec.toText(sealed), SyncCodec.toText(sealed) + "\n")) {
            val parsed = SyncCodec.parseText(text)!!
            val r = SyncCodec.open(w.phones[1], parsed)
            assertTrue(r is OpenResult.Ok)
            assertEquals(w.state(0), (r as OpenResult.Ok).payload)
        }
        assertFalse(SyncCodec.looksLikeSync(InviteLink.url(ops.inviteFor(w.phones[0], w.eventId))))
    }

    @Test
    fun `stranger cannot open and tampering is rejected`() {
        val w = World(ops, 1, t0)
        val sealed = SyncCodec.seal(w.phones[0], w.eventId)
        val stranger = ops.createEvent(ops.newVault("X"), "Altro", "2026-12-05", null, "EUR", listOf("Z"), 0, t0).first
        assertEquals(OpenResult.UnknownEvent, SyncCodec.open(stranger, sealed))
        val bad = sealed.data.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        assertTrue(SyncCodec.open(w.phones[0], SealedEvent(sealed.tag, bad)) is OpenResult.Invalid)
        // La chiave non compare nei dati in chiaro.
        val secret = w.phones[0].eventKeys.single().secret
        assertFalse(String(sealed.data, Charsets.ISO_8859_1).contains(secret))
    }

    @Test
    fun `large event falls back to file`() {
        val w = World(ops, 1, t0)
        var v = w.phones[0]
        repeat(300) { i ->
            v = ops.addExpense(v, w.eventId, ExpenseInput("Spesa ${UUID.randomUUID()}", "2026-12-06", w.people[i % 3], w.people, 100L + i, "EUR"), t(i)).first
        }
        assertNull(SyncCodec.linkOrNull(SyncCodec.seal(v, w.eventId)))
    }

    // ---------- Protocollo LAN (socket veri) ----------

    @Test
    fun `lan exchange syncs only common events in both directions`() {
        val w = World(ops, 2, t0)
        val (a1, _) = ops.addExpense(w.phones[0], w.eventId, exp(w, 0, 3000), t(1))
        val (b1, _) = ops.addExpense(w.phones[1], w.eventId, exp(w, 1, 1200), t(2))
        // Un evento solo su A: non deve arrivare a B.
        val (a2, privateId) = ops.createEvent(a1, "Privato", "2026-12-01", null, "EUR", listOf("Anna"), 0, t(3))
        val hostA = MemorySyncHost(a2)
        val hostB = MemorySyncHost(b1)

        val reports = mutableListOf<SyncReport>()
        val done = CountDownLatch(1)
        val server = SyncServer(hostA, onReport = { reports += it; done.countDown() }, onError = { it.printStackTrace(); done.countDown() })
        val port = server.start()
        try {
            val clientReport = SyncProtocol.connect("127.0.0.1", port, hostB)
            assertTrue(done.await(10, TimeUnit.SECONDS))
            assertEquals(1, clientReport.commonEvents)
            assertEquals("A", clientReport.peer.deviceName)
            assertEquals(1, clientReport.changes.getValue(w.eventId).expensesAdded)
            assertEquals(1, reports.single().changes.getValue(w.eventId).expensesAdded)
            assertEquals(SyncMerge.payloadOf(hostA.vault, w.eventId), SyncMerge.payloadOf(hostB.vault, w.eventId))
            assertNull(hostB.vault.event(privateId))

            // Secondo scambio: niente da fare.
            val again = SyncProtocol.connect("127.0.0.1", port, hostB)
            assertTrue(again.changes.isEmpty())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `lan rejects self connection`() {
        val host = MemorySyncHost(World(ops, 1, t0).phones[0])
        val server = SyncServer(host, onReport = {})
        val port = server.start()
        try {
            val e = runCatching { SyncProtocol.connect("127.0.0.1", port, host) }.exceptionOrNull()
            assertTrue(e is SyncProtocolException)
        } finally {
            server.shutdown()
        }
    }
}

class LanLinkTests {
    @Test
    fun `lan link round trip and validation`() {
        val t = LanTarget("dev-1", listOf("192.168.43.1", "10.0.0.5"), 40123)
        assertEquals(t, LanLink.parse(LanLink.url(t)))
        assertNull(LanLink.parse("moneysplit://lan?d=x&h=999.1.1.1&p=10"))
        assertNull(LanLink.parse("moneysplit://lan?d=x&h=1.2.3.4&p=0"))
        assertNull(LanLink.parse("moneysplit://join?j=abc"))
        assertEquals(listOf("1.2.3.4"), LanLink.parse("moneysplit://lan?d=x&h=evil.com,1.2.3.4&p=5")!!.addresses)
    }
}
