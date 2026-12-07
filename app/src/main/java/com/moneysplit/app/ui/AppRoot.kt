package com.moneysplit.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.moneysplit.app.ui.screens.EventDetailScreen
import com.moneysplit.app.ui.screens.EventFormScreen
import com.moneysplit.app.ui.screens.EventsScreen
import com.moneysplit.app.ui.screens.GuestScreen
import com.moneysplit.app.ui.screens.HelpScreen
import com.moneysplit.app.ui.screens.InviteScreen
import com.moneysplit.app.ui.screens.SyncScreen
import com.moneysplit.app.ui.screens.WhoScreen
import com.moneysplit.app.ui.screens.SettingsScreen

/**
 * Navigazione a stati: "events", "new", "edit:<id>", "event:<id>", "invite:<id>", "sync:<id>", "guest:<id>", "who:<id>", "settings", "help".
 * Salvata con rememberSaveable (sopravvive a rotazione e cambio configurazione).
 */
@Composable
fun AppRoot(vm: AppViewModel) {
    val vault by vm.vault.collectAsState()
    val ratesStatus by vm.ratesStatus.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var route by rememberSaveable { mutableStateOf("events") }
    var backStack by rememberSaveable { mutableStateOf(listOf<String>()) }

    fun go(next: String) {
        backStack = backStack + route
        route = next
    }

    fun back() {
        route = backStack.lastOrNull() ?: "events"
        backStack = backStack.dropLast(1)
    }

    fun replaceWith(next: String) {
        route = next
    }

    LaunchedEffect(Unit) {
        vm.messages.collect { snackbar.showSnackbar(it) }
    }
    // Ingresso da invito: si riparte dall'elenco eventi, poi "Chi sei?" o l'evento.
    LaunchedEffect(Unit) {
        vm.navigation.collect { next ->
            backStack = listOf("events")
            route = next
        }
    }

    BackHandler(enabled = route != "events") { back() }

    val v = vault
    if (v == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    when {
        route == "new" -> EventFormScreen(
            vault = v, eventId = null, vm = vm, snackbar = snackbar,
            onBack = ::back,
            onSaved = { id -> backStack = listOf("events"); replaceWith("event:$id") }
        )
        route.startsWith("edit:") -> EventFormScreen(
            vault = v, eventId = route.removePrefix("edit:"), vm = vm, snackbar = snackbar,
            onBack = ::back, onSaved = { back() }
        )
        route.startsWith("event:") -> {
            val id = route.removePrefix("event:")
            if (v.event(id) == null) {
                LaunchedEffect(id) { backStack = emptyList(); route = "events" }
            } else {
                EventDetailScreen(
                    vault = v, eventId = id, vm = vm, snackbar = snackbar,
                    onBack = ::back,
                    onEdit = { go("edit:$id") },
                    onInvite = { go("invite:$id") },
                    onSync = { go("sync:$id") },
                    onGuest = { go("guest:$id") },
                    onRemoved = { backStack = emptyList(); route = "events" }
                )
            }
        }
        route.startsWith("invite:") -> InviteScreen(
            vault = v, eventId = route.removePrefix("invite:"), vm = vm, snackbar = snackbar, onBack = ::back
        )
        route.startsWith("sync:") -> SyncScreen(
            vault = v, eventId = route.removePrefix("sync:"), vm = vm, snackbar = snackbar, onBack = ::back
        )
        route.startsWith("guest:") -> GuestScreen(
            vault = v, eventId = route.removePrefix("guest:"), vm = vm, snackbar = snackbar, onBack = ::back
        )
        route.startsWith("who:") -> {
            val id = route.removePrefix("who:")
            WhoScreen(vault = v, eventId = id, vm = vm, snackbar = snackbar, onDone = {
                backStack = listOf("events")
                route = "event:$id"
            })
        }
        route == "settings" -> SettingsScreen(
            vault = v, vm = vm, ratesStatus = ratesStatus, snackbar = snackbar, onBack = ::back, onHelp = { go("help") }
        )
        route == "help" -> HelpScreen(onBack = ::back)
        else -> EventsScreen(
            vault = v, snackbar = snackbar,
            vm = vm,
            onOpen = { go("event:$it") },
            onNew = { go("new") },
            onSettings = { go("settings") }
        )
    }
}
