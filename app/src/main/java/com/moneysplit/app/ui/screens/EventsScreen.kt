package com.moneysplit.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moneysplit.app.ui.AppViewModel
import com.moneysplit.app.ui.components.Panel
import com.moneysplit.app.ui.components.rememberQrScanner
import com.moneysplit.app.ui.components.SectionTitle
import com.moneysplit.app.ui.components.balanceColor
import com.moneysplit.app.ui.theme.BrandColors
import com.moneysplit.app.ui.theme.tabular
import com.moneysplit.core.Balances
import com.moneysplit.core.Event
import com.moneysplit.core.EventVault
import com.moneysplit.core.Format
import com.moneysplit.core.Money

/** Date dell'evento per le schede: "05/12/2026" oppure "05/12 – 07/12/2026". */
fun eventDatesLabel(event: Event): String {
    if (!event.isMultiDay) return Format.isoDateToDisplay(event.startDate)
    val start = Format.isoDateToDisplay(event.startDate)
    val end = Format.isoDateToDisplay(event.lastDate)
    return if (start.takeLast(4) == end.takeLast(4)) "${start.dropLast(5)} – $end" else "$start – $end"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventsScreen(
    vault: EventVault,
    snackbar: SnackbarHostState,
    vm: AppViewModel,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onSettings: () -> Unit
) {
    var showArchived by rememberSaveable { mutableStateOf(false) }
    val scan = rememberQrScanner(onScanned = { vm.handleLink(it) }, onError = { vm.say(it) })
    // Prima i più recenti (data di inizio), a parità quelli creati per ultimi
    val sorted = vault.events.sortedWith(compareByDescending<Event> { it.startDate }.thenByDescending { it.createdAt })
    val active = sorted.filterNot { it.archived }
    val archived = sorted.filter { it.archived }

    Scaffold(
        containerColor = BrandColors.Bg,
        topBar = {
            TopAppBar(
                title = { Text("Moneysplit", fontWeight = FontWeight.SemiBold) },
                actions = {
                    TextButton(onClick = scan) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(" Unisciti")
                    }
                    IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, contentDescription = "Impostazioni") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BrandColors.Bg)
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNew,
                containerColor = BrandColors.Primary,
                contentColor = BrandColors.Surface,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Nuovo evento") }
            )
        }
    ) { padding ->
        if (vault.events.isEmpty()) {
            EmptyEvents(Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (active.isEmpty()) {
                item { Text("Nessun evento in corso.", color = BrandColors.TextSecondary, modifier = Modifier.padding(8.dp)) }
            }
            items(active, key = { it.id }) { EventCard(vault, it) { onOpen(it.id) } }
            if (archived.isNotEmpty()) {
                item {
                    TextButton(onClick = { showArchived = !showArchived }) {
                        Icon(Icons.Outlined.Archive, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("  Archiviati (${archived.size})")
                        Icon(if (showArchived) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                    }
                }
                if (showArchived) items(archived, key = { it.id }) { EventCard(vault, it) { onOpen(it.id) } }
            }
        }
    }
}

@Composable
private fun EventCard(vault: EventVault, event: Event, onClick: () -> Unit) {
    val summary = Balances.summary(vault, event.id)
    val me = vault.myParticipant[event.id]
    val myNet = me?.let { summary.balanceOf(it)?.netCents }
    val people = vault.participantsOf(event.id).size
    Panel(Modifier.clickable(onClick = onClick)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    event.name, modifier = Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (event.archived) BrandColors.TextSecondary else BrandColors.Text
                )
                Text(
                    Money.format(summary.totalSpentCents, event.baseCurrency),
                    style = MaterialTheme.typography.bodyLarge.tabular(), fontWeight = FontWeight.SemiBold
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${eventDatesLabel(event)} · $people ${if (people == 1) "persona" else "persone"}",
                    modifier = Modifier.weight(1f), fontSize = 13.sp, color = BrandColors.TextSecondary
                )
                if (myNet != null) {
                    val label = when {
                        myNet > 0 -> "ricevi ${Money.format(myNet, event.baseCurrency)}"
                        myNet < 0 -> "devi ${Money.format(-myNet, event.baseCurrency)}"
                        else -> "in pari"
                    }
                    Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = balanceColor(myNet))
                }
            }
        }
    }
}

@Composable
private fun EmptyEvents(modifier: Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Outlined.Celebration, contentDescription = null, tint = BrandColors.Primary, modifier = Modifier.size(56.dp))
        Text("Nessun evento", style = MaterialTheme.typography.titleLarge, color = BrandColors.Text)
        Text(
            "Crea una cena, una gita o un weekend e dividi le spese con gli amici.",
            style = MaterialTheme.typography.bodyMedium,
            color = BrandColors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        SectionTitle("Tocca “Nuovo evento” per iniziare")
    }
}
