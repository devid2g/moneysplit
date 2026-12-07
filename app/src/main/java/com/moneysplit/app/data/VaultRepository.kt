package com.moneysplit.app.data

import android.content.Context
import android.os.Build
import com.moneysplit.core.EventOps
import com.moneysplit.core.EventVault
import com.moneysplit.core.VaultFileStore
import com.moneysplit.core.VaultLoadResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Unico punto di accesso al vault su disco. Ogni modifica passa da [update] sotto un lock unico:
 * lettura dello stato corrente, trasformazione pura (EventOps), salvataggio atomico.
 */
class VaultRepository private constructor(context: Context) {
    private val store = VaultFileStore(context.applicationContext.filesDir)
    private val mutex = Mutex()
    private val _vault = MutableStateFlow<EventVault?>(null)
    val vault: StateFlow<EventVault?> = _vault.asStateFlow()

    /** Avviso da mostrare una volta (ripristino da copia o file danneggiato), null se tutto ok. */
    data class LoadOutcome(val vault: EventVault, val notice: String?)

    suspend fun load(): LoadOutcome = mutex.withLock {
        val outcome = withContext(Dispatchers.IO) {
            when (val r = store.load()) {
                is VaultLoadResult.Loaded -> {
                    val notice = if (store.hasPendingRestoreNotice()) {
                        store.clearRestoreNotice()
                        "I dati erano danneggiati: ripristinata l'ultima copia valida."
                    } else null
                    LoadOutcome(r.vault, notice)
                }
                VaultLoadResult.Missing -> {
                    val fresh = EventOps().newVault(defaultDeviceName())
                    store.save(fresh)
                    LoadOutcome(fresh, null)
                }
                is VaultLoadResult.Corrupt -> {
                    val fresh = EventOps().newVault(defaultDeviceName())
                    store.save(fresh)
                    LoadOutcome(fresh, "Dati illeggibili: conservati in ${r.preservedFile.name}, ripartito da zero.")
                }
            }
        }
        _vault.value = outcome.vault
        outcome
    }

    /** Applica [block] al vault corrente e salva se cambia. Le eccezioni di [block] non salvano nulla. */
    suspend fun <R> update(block: (EventVault) -> Pair<EventVault, R>): R = mutex.withLock {
        val current = _vault.value ?: withContext(Dispatchers.IO) {
            (store.load() as? VaultLoadResult.Loaded)?.vault
        } ?: error("Dati non ancora caricati")
        val (next, result) = block(current)
        if (next != current) {
            withContext(Dispatchers.IO) { store.save(next) }
            _vault.value = next
        }
        result
    }

    companion object {
        @Volatile
        private var instance: VaultRepository? = null

        fun get(context: Context): VaultRepository =
            instance ?: synchronized(this) {
                instance ?: VaultRepository(context.applicationContext).also { instance = it }
            }

        fun defaultDeviceName(): String =
            listOf(Build.MANUFACTURER, Build.MODEL).filter { !it.isNullOrBlank() }
                .joinToString(" ").replaceFirstChar { it.uppercase() }.ifBlank { "Telefono" }
    }
}
