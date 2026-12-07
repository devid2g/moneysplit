package com.moneysplit.core

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainTests {
    private var counter = 0
    private val ops = EventOps(newId = { "id${++counter}" }, newSecret = { "SECRET" })
    private val t0 = "2026-12-07T10:00:00.000Z"
    private val t1 = "2026-12-07T11:00:00.000Z"

    /** Evento "Gita" con Anna (io), Bruno, Carla; restituisce vault, id evento e id partecipanti. */
    private fun setup(base: String = "EUR"): Triple<EventVault, String, List<String>> {
        val (v, eventId) = ops.createEvent(
            ops.newVault("Pixel"), "Gita", "2026-12-05", "2026-12-07", base,
            listOf("Anna", " Bruno ", "Carla", ""), myIndex = 0, now = t0
        )
        return Triple(v, eventId, v.participantsOf(eventId).map { it.id })
    }

    private fun expense(paidBy: String, to: List<String>, cents: Long, cur: String = "EUR", rate: Long = RATE_SCALE) =
        ExpenseInput("Cena", "2026-12-06", paidBy, to, cents, cur, rate)

    // ---------- Eventi e partecipanti ----------

    @Test
    fun `create event trims names and sets me and key`() {
        val (v, eventId, ids) = setup()
        assertEquals(listOf("Anna", "Bruno", "Carla"), v.participantsOf(eventId).map { it.name })
        assertEquals(ids[0], v.myParticipant[eventId])
        assertEquals("SECRET", v.eventKeys.single().secret)
        assertTrue(v.event(eventId)!!.isMultiDay)
        assertEquals(listOf("EUR"), v.recentCurrencies)
    }

    @Test
    fun `create event validates input`() {
        val v = ops.newVault("Pixel")
        assertThrows(DomainException::class.java) { ops.createEvent(v, " ", "2026-12-05", null, "EUR", listOf("A"), 0, t0) }
        assertThrows(DomainException::class.java) { ops.createEvent(v, "X", "2026-12-05", null, "EUR", emptyList(), null, t0) }
        assertThrows(DomainException::class.java) { ops.createEvent(v, "X", "2026-12-05", "2026-12-01", "EUR", listOf("A"), 0, t0) }
        assertThrows(DomainException::class.java) { ops.createEvent(v, "X", "2026-12-05", null, "EUR", listOf("Anna", "anna"), 0, t0) }
        // Fine uguale all'inizio -> evento di un giorno
        val (v2, id) = ops.createEvent(v, "Cena", "2026-12-05", "2026-12-05", "EUR", listOf("A"), null, t0)
        assertNull(v2.event(id)!!.endDate)
    }

    @Test
    fun `participant in use cannot be deleted but can be renamed`() {
        val (v0, eventId, ids) = setup()
        val (v1, _) = ops.addExpense(v0, eventId, expense(ids[0], listOf(ids[0], ids[1]), 3000), t1)
        assertThrows(DomainException::class.java) { ops.deleteParticipant(v1, eventId, ids[1], t1) }
        val renamed = ops.renameParticipant(v1, eventId, ids[1], "Bruno R.", t1)
        val p = renamed.participants.first { it.id == ids[1] }
        assertEquals("Bruno R.", p.name)
        assertEquals(2L, p.version)
        val deleted = ops.deleteParticipant(v1, eventId, ids[2], t1)
        assertEquals(2, deleted.participantsOf(eventId).size)
        assertEquals(TombstoneKind.PARTICIPANT, deleted.tombstones.single().kind)
    }

    @Test
    fun `archived event is read only until reopened`() {
        val (v0, eventId, ids) = setup()
        val archived = ops.setArchived(v0, eventId, true, t1)
        assertThrows(DomainException::class.java) { ops.addExpense(archived, eventId, expense(ids[0], ids, 100), t1) }
        val reopened = ops.setArchived(archived, eventId, false, t1)
        assertEquals(3L, reopened.event(eventId)!!.version)
        ops.addExpense(reopened, eventId, expense(ids[0], ids, 100), t1)
    }

    @Test
    fun `remove event locally drops everything of that event`() {
        val (v0, eventId, ids) = setup()
        val (v1, _) = ops.addExpense(v0, eventId, expense(ids[0], ids, 100), t1)
        val removed = ops.removeEventLocally(v1, eventId)
        assertTrue(removed.events.isEmpty() && removed.participants.isEmpty() && removed.expenses.isEmpty())
        assertTrue(removed.eventKeys.isEmpty() && removed.myParticipant.isEmpty())
    }

    // ---------- Spese ----------

    @Test
    fun `expense validation`() {
        val (v, eventId, ids) = setup()
        assertThrows(DomainException::class.java) { ops.addExpense(v, eventId, expense(ids[0], ids, 0), t1) }
        assertThrows(DomainException::class.java) { ops.addExpense(v, eventId, expense("x", ids, 100), t1) }
        assertThrows(DomainException::class.java) { ops.addExpense(v, eventId, expense(ids[0], emptyList(), 100), t1) }
        assertThrows(DomainException::class.java) {
            ops.addExpense(v, eventId, expense(ids[0], listOf(ids[0]), 100).copy(kind = ExpenseKind.TRANSFER), t1)
        }
    }

    @Test
    fun `update bumps version and keeps time monotonic, delete leaves tombstone`() {
        val (v0, eventId, ids) = setup()
        val (v1, exId) = ops.addExpense(v0, eventId, expense(ids[0], ids, 900), t1)
        val v2 = ops.updateExpense(v1, eventId, exId, expense(ids[1], ids, 1200), "2026-12-01T00:00:00.000Z")
        val e = v2.expenses.single()
        assertEquals(2L, e.version)
        assertEquals(1200L, e.amountCents)
        assertTrue(Timestamps.compare(e.updatedAt, t1) > 0) // orologio indietro: l'orario non torna indietro
        val v3 = ops.deleteExpense(v2, eventId, exId, t1)
        assertTrue(v3.expenses.isEmpty())
        assertEquals(exId, v3.tombstones.single().id)
    }

    @Test
    fun `foreign currency expense is converted with frozen rate and becomes recent`() {
        val (v0, eventId, ids) = setup()
        // 100,00 USD a 0,92 EUR = 92,00 EUR
        val (v1, _) = ops.addExpense(v0, eventId, expense(ids[0], ids, 10_000, "USD", 920_000_000), t1)
        val e = v1.expenses.single()
        assertEquals(9_200L, e.amountCents)
        assertEquals(listOf("USD", "EUR"), v1.recentCurrencies)
        // Stessa valuta della base: il cambio passato viene ignorato
        val (v2, _) = ops.addExpense(v1, eventId, expense(ids[0], ids, 500, "EUR", 123), t1)
        assertEquals(RATE_SCALE, v2.expenses.last().rateNanos)
        assertEquals(500L, v2.expenses.last().amountCents)
    }

    // ---------- Saldi ----------

    @Test
    fun `summary balances and transfers`() {
        val (v0, eventId, ids) = setup()
        val (anna, bruno, carla) = ids
        var v = v0
        v = ops.addExpense(v, eventId, expense(anna, ids, 9_000), t1).first          // cena 90 tra 3
        v = ops.addExpense(v, eventId, expense(bruno, listOf(bruno, carla), 3_000), t1).first // taxi 30 tra 2
        val s = Balances.summary(v, eventId)
        assertEquals(12_000L, s.totalSpentCents)
        assertEquals(6_000L, s.balanceOf(anna)!!.netCents)   // 90 - 30
        assertEquals(-1_500L, s.balanceOf(bruno)!!.netCents) // 30 - 45
        assertEquals(-4_500L, s.balanceOf(carla)!!.netCents) // 0 - 45
        assertEquals(0L, s.balances.sumOf { it.netCents })
        assertEquals(listOf(Transfer(carla, anna, 4_500), Transfer(bruno, anna, 1_500)), s.transfers)

        // Rimborsi registrati -> conti in pari, il totale spese non cambia
        for (t in s.transfers) v = ops.recordSettlement(v, eventId, t.fromId, t.toId, t.amountCents, "2026-12-07", t1).first
        val after = Balances.summary(v, eventId)
        assertTrue(after.isSettled)
        assertEquals(12_000L, after.totalSpentCents)
    }

    @Test
    fun `split remainder does not depend on beneficiary order`() {
        val e1 = Expense("e", "ev", date = "2026-12-06", paidBy = "a", beneficiaries = listOf("a", "b", "c"),
            originalAmountCents = 100, originalCurrency = "EUR", amountCents = 100)
        val e2 = e1.copy(beneficiaries = listOf("c", "a", "b"))
        assertEquals(Balances.shares(e1), Balances.shares(e2))
        assertEquals(100L, Balances.shares(e1).values.sum())
    }

    @Test
    fun `text summary lists balances and transfers`() {
        val (v0, eventId, ids) = setup()
        val (v1, _) = ops.addExpense(v0, eventId, expense(ids[0], ids, 9_000), t1)
        val text = Balances.textSummary(v1, eventId)
        assertTrue(text.contains("Gita (05/12/2026 – 07/12/2026)"))
        assertTrue(text.contains("Totale spese: 90,00 €"))
        assertTrue(text.contains("Bruno → Anna: 30,00 €"))
    }

    @Test
    fun `date outside event is detected`() {
        val (v, eventId, _) = setup()
        val ev = v.event(eventId)!!
        assertTrue(EventOps.isOutsideEvent(ev, "2026-12-04"))
        assertFalse(EventOps.isOutsideEvent(ev, "2026-12-07"))
        assertTrue(EventOps.isOutsideEvent(ev, "2026-12-08"))
    }

    // ---------- Valute ----------

    @Test
    fun `money conversion rounds half even`() {
        assertEquals(2L, Money.convert(5, 500_000_000))   // 2,5 -> 2
        assertEquals(4L, Money.convert(7, 500_000_000))   // 3,5 -> 4
        assertEquals(10_000L, Money.convert(10_000, RATE_SCALE))
        assertEquals(1_000_000_000_000L, Money.convert(1_000_000_000_000L, RATE_SCALE))
    }

    @Test
    fun `rate parsing and formatting`() {
        assertEquals(1_081_200_000L, Money.parseRate("1,0812"))
        assertEquals(1_081_200_000L, Money.parseRate(" 1.0812 "))
        assertNull(Money.parseRate("0"))
        assertNull(Money.parseRate("1,2,3"))
        assertNull(Money.parseRate("abc"))
        assertEquals("1,0812", Money.formatRate(1_081_200_000L))
        assertEquals("1", Money.formatRate(RATE_SCALE))
    }

    @Test
    fun `ecb file parsing and cross rates`() {
        val xml = """
            <gesmes:Envelope><Cube><Cube time='2026-12-04'>
            <Cube currency='USD' rate='1.0800'/><Cube currency='JPY' rate='162.45'/>
            <Cube currency='IDR' rate='17000.5'/><Cube currency='GBP' rate='0.8500'/>
            </Cube></Cube></gesmes:Envelope>
        """.trimIndent()
        val cache = EcbRates.parse(xml, fetchedAt = t0)!!
        assertEquals("2026-12-04", cache.date)
        assertEquals(1_080_000_000L, cache.perEurNanos["USD"])
        // 1 USD in EUR = 1/1,08
        assertEquals(925_925_926L, Money.rateNanos(cache, "USD", "EUR"))
        // 1 EUR in USD
        assertEquals(1_080_000_000L, Money.rateNanos(cache, "EUR", "USD"))
        // Incrociato: 1 GBP in USD = 1,08 / 0,85
        assertEquals(1_270_588_235L, Money.rateNanos(cache, "GBP", "USD"))
        // Valute "piccole": 100.000 IDR in EUR = 5,88 €, errore < 1 centesimo
        assertEquals(588L, Money.convert(10_000_000L, Money.rateNanos(cache, "IDR", "EUR")!!))
        assertNull(Money.rateNanos(cache, "XYZ", "EUR"))
        assertNull(EcbRates.parse("<html>errore</html>"))
    }

    @Test
    fun `currency list puts base and recent first`() {
        val list = CurrencyCatalog.ordered(recent = listOf("USD", "EUR"), base = "CHF").map { it.code }
        assertEquals(listOf("CHF", "USD", "EUR"), list.take(3))
        assertEquals(CurrencyCatalog.all.size, list.size)
        assertEquals("12,00 $", Money.format(1_200, "USD"))
        assertEquals("-3,50 CHF", Money.format(-350, "CHF"))
    }

    // ---------- Serializzazione ----------

    @Test
    fun `vault survives json round trip and ignores unknown fields`() {
        val (v0, eventId, ids) = setup()
        val (v1, _) = ops.addExpense(v0, eventId, expense(ids[0], ids, 10_000, "USD", 920_000_000), t1)
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        val text = json.encodeToString(v1)
        assertTrue(text.contains("\"rate_nanos\":920000000"))
        assertEquals(v1, json.decodeFromString<EventVault>(text))
        val withExtra = text.replaceFirst("{", "{\"campo_futuro\":1,")
        assertEquals(v1, json.decodeFromString<EventVault>(withExtra))
    }

    @Test
    fun `event secret is 26 base32 chars and random`() {
        val a = Secrets.newEventSecret()
        assertEquals(26, a.length)
        assertTrue(a.all { it in 'A'..'Z' || it in '2'..'7' })
        assertTrue(a != Secrets.newEventSecret())
    }
}
