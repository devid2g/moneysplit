package com.moneysplit.core

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Esito della lettura del vault da disco. */
sealed interface VaultLoadResult {
    /** Nessun vault salvato: primo avvio. */
    data object Missing : VaultLoadResult

    /**
     * Vault letto. [restoredFromBackup] = il file principale era danneggiato o assente
     * ed è stata ripristinata la copia `.bak` (ultima versione valida precedente).
     */
    data class Loaded(val vault: EventVault, val restoredFromBackup: Boolean) : VaultLoadResult

    /**
     * File principale illeggibile e nessuna copia valida. Il file danneggiato è stato
     * spostato in [preservedFile] e non viene mai sovrascritto.
     */
    data class Corrupt(val preservedFile: File) : VaultLoadResult
}

/**
 * Gestione su file del vault, senza dipendenze Android (testabile in JVM).
 *
 * Scrittura: nuovo contenuto in `.tmp` + fsync, poi rename `main -> .bak` e `.tmp -> main`.
 * Uno spegnimento in qualunque punto lascia sempre almeno un file valido fra main, `.tmp` e `.bak`.
 *
 * Lettura: main -> (se assente) `.tmp` -> `.bak`. Un main illeggibile non viene mai cancellato:
 * è rinominato in `.corrupt-<data>` prima di qualunque ripristino.
 */
class VaultFileStore(
    private val dir: File,
    private val clock: () -> Date = { Date() }
) {
    val mainFile = File(dir, MAIN_NAME)
    val tmpFile = File(dir, "$MAIN_NAME.tmp")
    val backupFile = File(dir, "$MAIN_NAME.bak")
    private val restoreNoticeFile = File(dir, "$MAIN_NAME.restored")
    /** Presente finché, dopo un vault danneggiato senza copia, non viene salvato un nuovo vault. */
    private val corruptPendingFile = File(dir, "$MAIN_NAME.corrupt-pending")

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Synchronized
    fun load(): VaultLoadResult {
        val mainExists = mainFile.exists()
        if (mainExists) {
            parse(mainFile)?.let { return VaultLoadResult.Loaded(it, restoredFromBackup = false) }
        } else {
            // Spegnimento fra i due rename del salvataggio: il .tmp è la versione più recente.
            val fromTmp = parse(tmpFile)
            if (fromTmp != null && tmpFile.renameTo(mainFile)) {
                return VaultLoadResult.Loaded(fromTmp, restoredFromBackup = false)
            }
        }

        val preserved = if (mainExists) preserveCorrupt() else null

        val fromBackup = parse(backupFile)
        if (fromBackup != null) {
            writeAtomically(mainFile, backupFile.readBytes())
            restoreNoticeFile.writeText(clock().time.toString())
            return VaultLoadResult.Loaded(fromBackup, restoredFromBackup = true)
        }

        if (preserved != null) {
            corruptPendingFile.writeText(preserved.name)
            return VaultLoadResult.Corrupt(preserved)
        }
        // Main già spostato da una lettura precedente e mai sostituito.
        if (corruptPendingFile.exists()) {
            val name = corruptPendingFile.readText().trim()
            return VaultLoadResult.Corrupt(File(dir, name))
        }
        return VaultLoadResult.Missing
    }

    @Synchronized
    fun save(vault: EventVault) {
        val bytes = json.encodeToString(vault).toByteArray(Charsets.UTF_8)
        writeFully(tmpFile, bytes)
        if (mainFile.exists() && !mainFile.renameTo(backupFile)) {
            mainFile.copyTo(backupFile, overwrite = true)
        }
        if (!tmpFile.renameTo(mainFile)) {
            throw IOException("Impossibile salvare i dati: rinomina di ${tmpFile.name} fallita")
        }
        corruptPendingFile.delete()
    }

    @Synchronized
    fun clear() {
        mainFile.delete()
        tmpFile.delete()
        backupFile.delete()
        restoreNoticeFile.delete()
        corruptPendingFile.delete()
    }

    /** true se è stato fatto un ripristino automatico dalla copia `.bak` non ancora segnalato all'utente. */
    fun hasPendingRestoreNotice(): Boolean = restoreNoticeFile.exists()

    fun clearRestoreNotice() {
        restoreNoticeFile.delete()
    }

    private fun parse(file: File): EventVault? {
        if (!file.exists() || file.length() == 0L) return null
        return try {
            json.decodeFromString<EventVault>(file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }

    private fun preserveCorrupt(): File {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(clock())
        var target = File(dir, "$MAIN_NAME$CORRUPT_INFIX$stamp")
        var n = 1
        while (target.exists()) target = File(dir, "$MAIN_NAME$CORRUPT_INFIX$stamp-${n++}")
        if (!mainFile.renameTo(target)) {
            mainFile.copyTo(target, overwrite = false)
            mainFile.delete()
        }
        return target
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        writeFully(tmpFile, bytes)
        if (!tmpFile.renameTo(target)) {
            throw IOException("Impossibile salvare i dati: rinomina di ${tmpFile.name} fallita")
        }
    }

    private fun writeFully(file: File, bytes: ByteArray) {
        FileOutputStream(file).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
    }

    companion object {
        const val MAIN_NAME = "moneysplit_vault_v1.json"
        private const val CORRUPT_INFIX = ".corrupt-"
    }
}
