package com.moneysplit.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class CoreTests {

    // ---------- Settlement ----------

    @Test
    fun `equal split is exact and deterministic with seed`() {
        val ids = listOf("a", "b", "c")
        val shares = Settlement.splitEqualCents(1000L, ids, seed = "spesa-1")
        assertEquals(1000L, shares.values.sum())
        assertTrue(shares.values.all { it == 333L || it == 334L })
        assertEquals(shares, Settlement.splitEqualCents(1000L, ids, seed = "spesa-1"))
        // Senza seed il centesimo di resto va al primo
        assertEquals(mapOf("a" to 501L, "b" to 500L), Settlement.splitEqualCents(1001L, listOf("a", "b")))
        assertTrue(Settlement.splitEqualCents(500L, emptyList()).isEmpty())
    }

    @Test
    fun `minimal transfers zero all balances`() {
        val net = mapOf("anna" to 6000L, "bruno" to -2000L, "carla" to -2000L, "dario" to -2000L)
        val transfers = Settlement.minimalTransfers(net)
        assertEquals(3, transfers.size)
        val after = net.toMutableMap()
        for (t in transfers) {
            after[t.fromId] = after.getValue(t.fromId) + t.amountCents
            after[t.toId] = after.getValue(t.toId) - t.amountCents
        }
        assertTrue(after.values.all { it == 0L })
    }

    @Test
    fun `minimal transfers ignore map order on ties`() {
        val a = linkedMapOf("x" to 1000L, "y" to 1000L, "p" to -1000L, "q" to -1000L)
        val b = linkedMapOf("q" to -1000L, "y" to 1000L, "p" to -1000L, "x" to 1000L)
        assertEquals(Settlement.minimalTransfers(a), Settlement.minimalTransfers(b))
        assertEquals(Transfer("p", "x", 1000L), Settlement.minimalTransfers(a).first())
        assertTrue(Settlement.minimalTransfers(mapOf("x" to 0L)).isEmpty())
    }

    // ---------- Format / Timestamps / Base64 ----------

    @Test
    fun `amount parsing and formatting in cents`() {
        assertEquals(123456L, Format.parseAmountToCents("1.234,56"))
        assertEquals(1250L, Format.parseAmountToCents("12,5"))
        assertEquals(1250L, Format.parseAmountToCents("12.50 €"))
        assertNull(Format.parseAmountToCents("0"))
        assertNull(Format.parseAmountToCents("1,234"))
        assertEquals("1.234,56 €", Format.formatCurrency(123456L))
        assertEquals("-0,05 €", Format.formatCurrency(-5L))
    }

    @Test
    fun `local date time uses device timezone`() {
        val rome = TimeZone.getTimeZone("Europe/Rome")
        assertEquals("28/11 19:45", Format.formatIsoToLocalDateTime("2026-11-28T18:45:12.345Z", rome))
        assertEquals("15/07 20:30", Format.formatIsoToLocalDateTime("2026-07-15T18:30:00Z", rome))
        assertEquals("", Format.formatIsoToLocalDateTime("   ", rome))
    }

    @Test
    fun `timestamps compare as instants and stay monotonic`() {
        assertTrue(Timestamps.compare("2026-11-10T10:00:00.500Z", "2026-11-10T10:00:00Z") > 0)
        assertTrue(Timestamps.compare("2026-11-10T11:00:00+02:00", "2026-11-10T10:00:00Z") < 0)
        assertEquals(0, Timestamps.compare("2026-11-10T10:00:00Z", "2026-11-10T10:00:00.000Z"))
        assertTrue(Timestamps.compare("", "2026-01-01T00:00:00Z") < 0)
        assertEquals(
            "2026-11-10T10:00:00.001Z",
            Timestamps.monotonic("2026-11-09T00:00:00.000Z", "2026-11-10T10:00:00.000Z")
        )
    }

    @Test
    fun `base64 round trip`() {
        val data = ByteArray(256) { it.toByte() }
        assertArrayEquals(data, Base64Codec.decode(Base64Codec.encode(data)))
        assertEquals("TWE=", Base64Codec.encode("Ma".toByteArray()))
    }

    // ---------- BackupCrypto ----------

    @Test
    fun `backup crypto round trip and rejects wrong or short passphrase`() {
        val plain = "Spese della gita in montagna".toByteArray(Charsets.UTF_8)
        val encrypted = BackupCrypto.encryptBackup(plain, "Segreta123")
        assertTrue(BackupCrypto.isEncryptedBackup(encrypted))
        assertArrayEquals(plain, BackupCrypto.decryptBackup(encrypted, "Segreta123"))
        assertThrows(IllegalArgumentException::class.java) { BackupCrypto.decryptBackup(encrypted, "Sbagliata") }
        assertThrows(IllegalArgumentException::class.java) { BackupCrypto.encryptBackup(plain, "123") }
    }

    // ---------- ReceiptParser ----------

    @Test
    fun `italian receipt parser extracts total merchant and date`() {
        val parsed = ReceiptParser.parseItalianReceiptText(ReceiptParser.getSampleReceiptTexts()[0])
        assertEquals(4479L, parsed.amountCents)
        assertEquals("Esselunga", parsed.merchant)
        assertNotNull(parsed.dateIso)
    }
}
