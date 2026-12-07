package com.moneysplit.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class InviteCryptoTests {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val secret = "GEZDGNBVGY3TQOJQGEZDGNBVGY"

    // ---------- Base32 / Base64Url ----------

    @Test
    fun `base32 and base64url round trip`() {
        val data = ByteArray(16) { (it * 17).toByte() }
        assertArrayEquals(data, Base32.decode(Base32.encode(data)))
        assertArrayEquals(data, Base32.decode(Base32.encode(data).lowercase()))
        assertEquals("MZXW6YTBOI", Base32.encode("foobar".toByteArray())) // RFC 4648
        for (n in 0..5) {
            val bytes = ByteArray(n) { (250 - it).toByte() }
            val enc = Base64Url.encode(bytes)
            assertFalse(enc.contains('=') || enc.contains('+') || enc.contains('/'))
            assertArrayEquals(bytes, Base64Url.decode(enc))
        }
    }

    // ---------- HKDF / AES-GCM ----------

    @Test
    fun `hkdf matches RFC 5869 test case 1`() {
        val okm = EventCrypto.hkdfSha256(
            ikm = ByteArray(22) { 0x0b },
            salt = hex("000102030405060708090a0b0c"),
            info = hex("f0f1f2f3f4f5f6f7f8f9"),
            length = 42
        )
        assertArrayEquals(hex("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"), okm)
    }

    @Test
    fun `keys differ by purpose and event`() {
        val sync = EventCrypto.deriveKey(secret, "ev1", KeyPurpose.SYNC)
        assertEquals(32, sync.size)
        assertFalse(sync.contentEquals(EventCrypto.deriveKey(secret, "ev1", KeyPurpose.LINK)))
        assertFalse(sync.contentEquals(EventCrypto.deriveKey(secret, "ev2", KeyPurpose.SYNC)))
        assertThrows(CryptoException::class.java) { EventCrypto.deriveKey("CORTO", "ev1", KeyPurpose.SYNC) }
    }

    @Test
    fun `encrypt decrypt and reject wrong key, event, tampering and version`() {
        val key = EventCrypto.deriveKey(secret, "ev1", KeyPurpose.SYNC)
        val plain = "spese della gita".toByteArray()
        val msg = EventCrypto.encrypt(key, "ev1", plain)
        assertEquals(EventCrypto.FORMAT_VERSION, msg[0])
        assertArrayEquals(plain, EventCrypto.decrypt(key, "ev1", msg))
        assertFalse(msg.contentEquals(EventCrypto.encrypt(key, "ev1", plain))) // IV casuale

        val otherKey = EventCrypto.deriveKey(Secrets.newEventSecret(), "ev1", KeyPurpose.SYNC)
        assertThrows(CryptoException::class.java) { EventCrypto.decrypt(otherKey, "ev1", msg) }
        assertThrows(CryptoException::class.java) { EventCrypto.decrypt(key, "ev2", msg) } // AAD diversa
        val tampered = msg.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        assertThrows(CryptoException::class.java) { EventCrypto.decrypt(key, "ev1", tampered) }
        val future = msg.copyOf().also { it[0] = 2 }
        assertThrows(CryptoException::class.java) { EventCrypto.decrypt(key, "ev1", future) }
        assertThrows(CryptoException::class.java) { EventCrypto.decrypt(key, "ev1", ByteArray(5)) }
    }

    @Test
    fun `event tag is stable and does not reveal the event`() {
        val tag = EventCrypto.eventTag(secret, "ev1")
        assertEquals(16, tag.length)
        assertEquals(tag, EventCrypto.eventTag(secret, "ev1"))
        assertNotEquals(tag, EventCrypto.eventTag(secret, "ev2"))
        assertFalse(tag.contains("ev1"))
    }

    // ---------- Link d'invito ----------

    private fun loadVector(): Pair<Invite, Map<String, String>> {
        // Vettore condiviso con i test della pagina web (web/test)
        val file = listOf(File("../web/test/vectors.json"), File("web/test/vectors.json")).first { it.exists() }
        val root = Json.parseToJsonElement(file.readText()).jsonObject
        val invite = Json.decodeFromJsonElement(Invite.serializer(), root.getValue("invite"))
        val strings = listOf("payload", "url", "appUrl").associateWith { root.getValue(it).jsonPrimitive.content }
        return invite to strings
    }

    @Test
    fun `invite encoding matches shared web vector`() {
        val (invite, v) = loadVector()
        assertEquals(v.getValue("payload"), InviteLink.payload(invite))
        assertEquals(v.getValue("url"), InviteLink.url(invite))
        assertEquals(invite, InviteLink.parse(v.getValue("url")))
        assertEquals(invite, InviteLink.parse(v.getValue("appUrl")))
        assertEquals(invite, InviteLink.parse(v.getValue("payload")))
        assertEquals("Gita à Zermatt", invite.n)
    }

    @Test
    fun `invalid invites are rejected`() {
        val (invite, _) = loadVector()
        assertNull(InviteLink.parse("https://example.com/"))
        assertNull(InviteLink.parse("#j=%%%"))
        assertNull(InviteLink.parse("ciao"))
        assertNull(InviteLink.parse(InviteLink.url(invite.copy(k = "CORTO"))))
        assertNull(InviteLink.parse(InviteLink.url(invite.copy(e = "2026-12-01"))))
        assertNull(InviteLink.parse(InviteLink.url(invite.copy(v = 2))))
        assertNull(InviteLink.parse(InviteLink.url(invite.copy(p = invite.p + invite.p.first()))))
    }

    @Test
    fun `invite for ten people fits comfortably in a QR`() {
        val (invite, _) = loadVector()
        val big = invite.copy(
            id = java.util.UUID.randomUUID().toString(),
            p = (1..10).map { InvitePerson(java.util.UUID.randomUUID().toString(), "Partecipante $it", "#2563EB") }
        )
        val url = InviteLink.url(big)
        assertTrue("URL di ${url.length} caratteri", url.length < 1400)
        assertEquals(big, InviteLink.parse(url))
    }

    // ---------- Ingresso nell'evento ----------

    @Test
    fun `invite round trip creates the same event on another phone`() {
        val ops = EventOps()
        val (host, eventId) = ops.createEvent(
            ops.newVault("Pixel"), "Cena", "2026-12-05", null, "EUR", listOf("Anna", "Bruno"), 0, "2026-12-05T10:00:00Z"
        )
        val invite = ops.inviteFor(host, eventId)
        val parsed = InviteLink.parse(InviteLink.url(invite))!!

        val (guest, added) = ops.joinEvent(ops.newVault("Galaxy"), parsed)
        assertTrue(added)
        val ev = guest.event(eventId)!!
        assertEquals("Cena", ev.name)
        assertEquals(0L, ev.version) // istantanea: perde sempre contro il record vero
        assertEquals(host.participantsOf(eventId).map { it.id to it.name }, guest.participantsOf(eventId).map { it.id to it.name })
        assertEquals(host.eventKeys.single(), guest.eventKeys.single())
        assertTrue(guest.myParticipant.isEmpty())

        // Stesso invito di nuovo: nessun doppione
        val (again, addedAgain) = ops.joinEvent(guest, parsed)
        assertFalse(addedAgain)
        assertEquals(guest, again)

        // "Non sono in elenco"
        val (withMe, meId) = ops.addMe(guest, eventId, "Carla", "2026-12-05T11:00:00Z")
        assertEquals(meId, withMe.myParticipant[eventId])
        assertEquals(3, withMe.participantsOf(eventId).size)
    }
}
