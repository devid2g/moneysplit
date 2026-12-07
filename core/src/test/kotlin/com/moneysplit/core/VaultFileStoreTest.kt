package com.moneysplit.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class VaultFileStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun store() = VaultFileStore(tmp.root)
    private fun vault(name: String) = EventVault(deviceId = "d1", deviceName = name)
    private fun corruptFiles(): List<File> =
        tmp.root.listFiles()!!.filter { it.name.contains(".corrupt-") && !it.name.endsWith("pending") }

    @Test
    fun missingWhenNothingSaved() {
        assertEquals(VaultLoadResult.Missing, store().load())
    }

    @Test
    fun saveKeepsPreviousVersionAsBackup() {
        val s = store()
        s.save(vault("Prima"))
        s.save(vault("Seconda"))
        val loaded = s.load() as VaultLoadResult.Loaded
        assertEquals("Seconda", loaded.vault.deviceName)
        assertFalse(loaded.restoredFromBackup)
        assertTrue(s.backupFile.exists())
        assertFalse(s.tmpFile.exists())
    }

    @Test
    fun corruptMainIsRestoredFromBackupAndPreserved() {
        val s = store()
        s.save(vault("Prima"))
        s.save(vault("Seconda"))
        s.mainFile.writeText("{ troncato")

        val loaded = s.load() as VaultLoadResult.Loaded
        assertEquals("Prima", loaded.vault.deviceName)
        assertTrue(loaded.restoredFromBackup)
        assertTrue(s.hasPendingRestoreNotice())
        assertEquals(1, corruptFiles().size)
        assertEquals("{ troncato", corruptFiles().single().readText())

        // Il main ripristinato ora è valido.
        val again = s.load() as VaultLoadResult.Loaded
        assertFalse(again.restoredFromBackup)
        s.clearRestoreNotice()
        assertFalse(s.hasPendingRestoreNotice())
    }

    @Test
    fun emptyMainIsTreatedAsCorrupt() {
        val s = store()
        s.save(vault("Prima"))
        s.save(vault("Seconda"))
        s.mainFile.writeBytes(ByteArray(0))
        val loaded = s.load() as VaultLoadResult.Loaded
        assertTrue(loaded.restoredFromBackup)
    }

    @Test
    fun corruptWithoutBackupIsNeverReportedAsFirstRun() {
        val s = store()
        s.save(vault("Unica"))
        s.mainFile.writeText("garbage")

        val first = s.load()
        assertTrue(first is VaultLoadResult.Corrupt)
        assertEquals("garbage", (first as VaultLoadResult.Corrupt).preservedFile.readText())

        // Seconda lettura (es. app dopo il servizio): resta "danneggiato", non "primo avvio".
        assertTrue(s.load() is VaultLoadResult.Corrupt)

        // Un nuovo salvataggio non tocca il file conservato.
        s.save(vault("Nuovo"))
        assertEquals("Nuovo", (s.load() as VaultLoadResult.Loaded).vault.deviceName)
        assertEquals("garbage", corruptFiles().single().readText())
    }

    @Test
    fun crashBetweenRenamesRecoversNewestFromTmp() {
        val s = store()
        s.save(vault("Prima"))
        s.save(vault("Seconda"))
        // Simula spegnimento dopo "main -> .bak" e prima di ".tmp -> main".
        s.mainFile.copyTo(s.tmpFile, overwrite = true)
        s.mainFile.renameTo(s.backupFile)

        val loaded = s.load() as VaultLoadResult.Loaded
        assertEquals("Seconda", loaded.vault.deviceName)
        assertFalse(loaded.restoredFromBackup)
        assertTrue(s.mainFile.exists())
    }

    @Test
    fun clearRemovesVaultAndBackup() {
        val s = store()
        s.save(vault("Prima"))
        s.save(vault("Seconda"))
        s.clear()
        assertEquals(VaultLoadResult.Missing, s.load())
    }

    @Test
    fun clearAfterCorruptionIsFirstRunAgain() {
        val s = store()
        s.save(vault("Unica"))
        s.mainFile.writeText("garbage")
        assertTrue(s.load() is VaultLoadResult.Corrupt)
        s.save(vault("Nuovo"))
        s.clear()
        assertEquals(VaultLoadResult.Missing, s.load())
        assertEquals(1, corruptFiles().size)
    }
}
