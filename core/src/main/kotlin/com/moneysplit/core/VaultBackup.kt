package com.moneysplit.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Contenuto (in chiaro, prima della cifratura) di un file `.msbak`. */
@Serializable
data class BackupFile(
    val format: String = FORMAT,
    val v: Int = VERSION,
    @SerialName("created_at") val createdAt: String,
    val vault: EventVault
) {
    companion object {
        const val FORMAT = "moneysplit-backup"
        const val VERSION = 1
    }
}

/** Esito di un ripristino per unione. */
data class RestoreStats(
    val eventsAdded: Int = 0,
    val eventsMerged: Int = 0,
    val changes: MergeStats = MergeStats()
) {
    fun describe(): String {
        val parts = mutableListOf<String>()
        if (eventsAdded > 0) parts += if (eventsAdded == 1) "1 evento ripristinato" else "$eventsAdded eventi ripristinati"
        changes.describe().takeIf { it.isNotEmpty() }?.let { parts += it }
        return if (parts.isEmpty()) "Nessuna novità: i dati erano già aggiornati." else parts.joinToString(", ").replaceFirstChar { it.uppercase() } + "."
    }
}

/**
 * Backup completo del telefono (docs/SPEC.md §8): tutti gli eventi con le loro chiavi, cifrato con
 * password ([BackupCrypto], magic `MSENC1`).
 *
 * Il ripristino **unisce** il backup ai dati presenti, con la stessa fusione della sync: nessuna
 * spesa presente sul telefono va persa e gli eventi mancanti (anche quelli tolti dal telefono)
 * tornano. Restano quelli del telefono: id e nome del telefono, cambi BCE, valute recenti.
 */
object VaultBackup {
    const val FILE_EXTENSION = "msbak"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun export(vault: EventVault, passphrase: String, now: String): ByteArray {
        val plain = json.encodeToString(BackupFile.serializer(), BackupFile(createdAt = now, vault = vault))
        return BackupCrypto.encryptBackup(plain.toByteArray(Charsets.UTF_8), passphrase)
    }

    /** Legge il file; DomainException se non è un backup di Moneysplit o la password è sbagliata. */
    fun read(bytes: ByteArray, passphrase: String): BackupFile {
        if (!BackupCrypto.isEncryptedBackup(bytes)) throw DomainException("Questo file non è un backup di Moneysplit.")
        val plain = try {
            BackupCrypto.decryptBackup(bytes, passphrase)
        } catch (e: IllegalArgumentException) {
            throw DomainException(e.message ?: "Password errata o file danneggiato.")
        }
        val file = runCatching { json.decodeFromString(BackupFile.serializer(), plain.toString(Charsets.UTF_8)) }
            .getOrElse { throw DomainException("Backup non leggibile.") }
        if (file.format != BackupFile.FORMAT) throw DomainException("Questo file non è un backup di Moneysplit.")
        if (file.v > BackupFile.VERSION) throw DomainException("Backup di una versione più recente: aggiorna Moneysplit.")
        return file
    }

    fun restore(current: EventVault, backup: EventVault): Pair<EventVault, RestoreStats> {
        var v = current
        var stats = RestoreStats()
        for (event in backup.events) {
            val id = event.id
            val key = backup.eventKeys.firstOrNull { it.eventId == id }
            if (v.event(id) != null) {
                val (merged, s) = SyncMerge.mergeInto(v, SyncMerge.payloadOf(backup, id))
                v = merged
                if (key != null && v.eventKeys.none { it.eventId == id }) v = v.copy(eventKeys = v.eventKeys + key)
                stats = stats.copy(eventsMerged = stats.eventsMerged + 1, changes = stats.changes + s)
            } else {
                v = v.copy(
                    events = v.events + event,
                    participants = v.participants + backup.participantsOf(id),
                    expenses = v.expenses + backup.expensesOf(id),
                    tombstones = v.tombstones + backup.tombstones.filter { it.eventId == id },
                    eventKeys = if (key != null) v.eventKeys.filterNot { it.eventId == id } + key else v.eventKeys
                )
                stats = stats.copy(eventsAdded = stats.eventsAdded + 1)
            }
            // "Io sono" dal backup solo se sul telefono non è già impostato.
            val me = backup.myParticipant[id]
            if (me != null && id !in v.myParticipant && v.participants.any { it.id == me && it.eventId == id }) {
                v = v.copy(myParticipant = v.myParticipant + (id to me))
            }
        }
        if (v.rateCache == null && backup.rateCache != null) v = v.copy(rateCache = backup.rateCache)
        return v to stats
    }
}
