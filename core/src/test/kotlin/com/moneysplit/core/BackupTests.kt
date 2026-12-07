package com.moneysplit.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTests {
    private val ops = EventOps()
    private val t0 = "2026-12-07T10:00:00.000Z"
    private val t1 = "2026-12-07T11:00:00.000Z"

    private fun phone(): Pair<EventVault, String> {
        val (v, id) = ops.createEvent(ops.newVault("Pixel"), "Gita", "2026-12-05", null, "EUR", listOf("Anna", "Bruno"), 0, t0)
        val ids = v.participantsOf(id).map { it.id }
        return ops.addExpense(v, id, ExpenseInput("Cena", "2026-12-05", ids[0], ids, 3000, "EUR"), t0).first to id
    }

    @Test
    fun `export and read round trip, wrong password rejected`() {
        val (v, _) = phone()
        val bytes = VaultBackup.export(v, "segreta1", t0)
        assertTrue(BackupCrypto.isEncryptedBackup(bytes))
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("Cena"))
        assertEquals(v, VaultBackup.read(bytes, "segreta1").vault)
        assertThrows(DomainException::class.java) { VaultBackup.read(bytes, "sbagliata") }
        assertThrows(DomainException::class.java) { VaultBackup.read("ciao".toByteArray(), "segreta1") }
        assertThrows(IllegalArgumentException::class.java) { VaultBackup.export(v, "corta", t0) }
    }

    @Test
    fun `restore on a new phone brings back events, keys and me`() {
        val (old, id) = phone()
        val fresh = ops.newVault("Nuovo")
        val (restored, stats) = VaultBackup.restore(fresh, VaultBackup.read(VaultBackup.export(old, "segreta1", t0), "segreta1").vault)
        assertEquals(1, stats.eventsAdded)
        assertEquals(fresh.deviceId, restored.deviceId)
        assertEquals("Nuovo", restored.deviceName)
        assertEquals(SyncMerge.payloadOf(old, id), SyncMerge.payloadOf(restored, id))
        assertEquals(old.eventKeys, restored.eventKeys)
        assertEquals(old.myParticipant, restored.myParticipant)
        assertEquals(Balances.summary(old, id), Balances.summary(restored, id))
    }

    @Test
    fun `restore merges without losing newer local data and is idempotent`() {
        val (v0, id) = phone()
        val backup = v0
        val ids = v0.participantsOf(id).map { it.id }
        // Dopo il backup: una spesa nuova e una cancellata sul telefono.
        var now = ops.addExpense(v0, id, ExpenseInput("Bar", "2026-12-05", ids[1], ids, 800, "EUR"), t1).first
        val cena = now.expenses.first { it.description == "Cena" }.id
        now = ops.deleteExpense(now, id, cena, t1)
        val (r1, s1) = VaultBackup.restore(now, backup)
        assertEquals(now, r1)
        assertFalse(s1.changes.changed)
        assertEquals(1, s1.eventsMerged)
        // Evento tolto dal telefono: il ripristino lo riporta.
        val removed = ops.removeEventLocally(now, id)
        val (r2, s2) = VaultBackup.restore(removed, backup)
        assertEquals(1, s2.eventsAdded)
        assertTrue(r2.eventKeys.any { it.eventId == id })
        assertEquals(r2, VaultBackup.restore(r2, backup).first)
    }
}
