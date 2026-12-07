package com.moneysplit.app.data

import android.content.Context
import com.moneysplit.core.ExpenseSource
import com.moneysplit.core.GuestHost
import com.moneysplit.core.GuestServer
import com.moneysplit.core.GuestState
import com.moneysplit.core.Secrets
import com.moneysplit.core.Timestamps
import com.moneysplit.core.WebExpense
import com.moneysplit.core.WebImport
import com.moneysplit.core.WebImporter
import kotlinx.coroutines.runBlocking

/**
 * Modulo locale per un ospite senza app (docs/SPEC.md §7.1): server HTTP con la pagina web
 * (asset `web/`) e un token casuale. Vive finché la schermata "Ospite" è aperta, al massimo [MAX_MILLIS].
 */
class GuestSession(
    context: Context,
    private val repo: VaultRepository,
    val eventId: String,
    onImported: (WebImport) -> Unit
) {
    private val assets = context.applicationContext.assets
    val token: String = Secrets.newEventSecret()
    val startedAt: Long = System.currentTimeMillis()

    private val host = object : GuestHost {
        override fun state(): GuestState? = repo.vault.value?.let { GuestServer.stateOf(it, eventId) }

        override fun addExpense(expense: WebExpense): WebImport = runBlocking {
            repo.update { v ->
                WebImporter.import(v, eventId, expense, ExpenseSource.WEB_LOCAL, Timestamps.fromMillis(System.currentTimeMillis()))
            }
        }
    }

    private val server = GuestServer(
        host, token,
        assets = { path -> runCatching { assets.open("web/$path").use { it.readBytes() } }.getOrNull() },
        onImported = onImported
    )

    /** Porta in ascolto (preferita fissa, altrimenti una libera). */
    val port: Int = runCatching { server.start(PREFERRED_PORT) }.recoverCatching { server.start(0) }.getOrThrow()

    /** Indirizzi da mettere nel QR (Wi-Fi o hotspot di questo telefono). */
    fun urls(): List<String> = LanSync.localAddresses().map { "http://$it:$port/?t=$token" }

    fun stop() = server.stop()

    companion object {
        const val PREFERRED_PORT = 47_322
        const val MAX_MILLIS = 30 * 60_000L
    }
}
