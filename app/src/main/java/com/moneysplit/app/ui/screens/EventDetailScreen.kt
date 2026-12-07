package com.moneysplit.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moneysplit.app.ui.AppViewModel
import com.moneysplit.app.ui.components.Avatar
import com.moneysplit.app.ui.components.ConfirmDeleteDialog
import com.moneysplit.app.ui.components.Panel
import com.moneysplit.app.ui.components.SectionTitle
import com.moneysplit.app.ui.components.balanceColor
import com.moneysplit.app.ui.sheets.ExpenseSheet
import com.moneysplit.app.ui.theme.BrandColors
import com.moneysplit.app.ui.theme.tabular
import com.moneysplit.core.Balances
import com.moneysplit.core.Event
import com.moneysplit.core.EventOps
import com.moneysplit.core.EventSummary
import com.moneysplit.core.EventVault
import com.moneysplit.core.Expense
import com.moneysplit.core.ExpenseKind
import com.moneysplit.core.Format
import com.moneysplit.core.Money
import com.moneysplit.core.Participant
import com.moneysplit.core.Transfer

private val TABS = listOf("Spese", "Saldi", "Persone")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventDetailScreen(
    vault: EventVault,
    eventId: String,
    vm: AppViewModel,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onInvite: () -> Unit,
    onSync: () -> Unit,
    onGuest: () -> Unit,
    onRemoved: () -> Unit
) {
    val event = vault.event(eventId) ?: return
    val people = vault.participantsOf(eventId)
    val expenses = vault.expensesOf(eventId)
    val summary = Balances.summary(people, expenses)
    val me = vault.myParticipant[eventId]
    val context = LocalContext.current
    val nearby by vm.nearby.collectAsState()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    var editingExpenseId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }

    fun share() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, Balances.textSummary(vault, eventId))
        }
        context.startActivity(Intent.createChooser(send, "Condividi riepilogo"))
    }

    Scaffold(
        containerColor = BrandColors.Bg,
        topBar = {
            TopAppBar(
                title = { Text(event.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro") }
                },
                actions = {
                    IconButton(onClick = onSync) {
                        BadgedBox(badge = { if (nearby.isNotEmpty()) Badge(containerColor = BrandColors.Primary) { Text("${nearby.size}") } }) {
                            Icon(Icons.Outlined.Sync, contentDescription = "Sincronizza")
                        }
                    }
                    IconButton(onClick = onInvite) { Icon(Icons.Outlined.QrCode2, contentDescription = "Invita") }
                    IconButton(onClick = { share() }) { Icon(Icons.Outlined.Share, contentDescription = "Condividi riepilogo") }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "Altro") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            if (!event.archived) {
                                DropdownMenuItem(text = { Text("Fai inserire a un ospite") }, onClick = { menuOpen = false; onGuest() })
                                DropdownMenuItem(text = { Text("Modifica nome e date") }, onClick = { menuOpen = false; onEdit() })
                            }
                            DropdownMenuItem(
                                text = { Text(if (event.archived) "Riapri evento" else "Archivia evento") },
                                onClick = { menuOpen = false; vm.setArchived(eventId, !event.archived) }
                            )
                            DropdownMenuItem(
                                text = { Text("Togli dal telefono", color = BrandColors.Expense) },
                                onClick = { menuOpen = false; confirmRemove = true }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BrandColors.Bg)
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (tab == 0 && !event.archived) {
                ExtendedFloatingActionButton(
                    onClick = { editingExpenseId = null; sheetOpen = true },
                    containerColor = BrandColors.Primary,
                    contentColor = BrandColors.Surface,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Spesa") }
                )
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Header(event, summary, me)
            TabRow(selectedTabIndex = tab, containerColor = BrandColors.Bg, contentColor = BrandColors.Primary) {
                TABS.forEachIndexed { i, title ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title) })
                }
            }
            when (tab) {
                0 -> ExpensesTab(event, people, expenses) { editingExpenseId = it; sheetOpen = true }
                1 -> BalancesTab(event, people, summary, vm)
                else -> PeopleTab(vault, event, people, me, vm)
            }
        }
    }

    if (sheetOpen) {
        ExpenseSheet(
            vault = vault,
            eventId = eventId,
            expense = editingExpenseId?.let { id -> expenses.firstOrNull { it.id == id } },
            vm = vm,
            onDismiss = { sheetOpen = false; editingExpenseId = null }
        )
    }

    if (confirmRemove) {
        ConfirmDeleteDialog(
            title = "Togliere l'evento dal telefono?",
            message = "Spese e partecipanti vengono cancellati da questo telefono. " +
                "Gli altri partecipanti conservano i loro dati.",
            confirmLabel = "Togli",
            onConfirm = { confirmRemove = false; vm.removeEventLocally(eventId, onRemoved) },
            onDismiss = { confirmRemove = false }
        )
    }
}

@Composable
private fun Header(event: Event, summary: EventSummary, me: String?) {
    val cur = event.baseCurrency
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            eventDatesLabel(event) + if (event.archived) " · archiviato" else "",
            fontSize = 13.sp, color = BrandColors.TextSecondary
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                Money.format(summary.totalSpentCents, cur),
                style = MaterialTheme.typography.headlineMedium.tabular(), fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            val myNet = me?.let { summary.balanceOf(it)?.netCents }
            if (myNet != null) {
                Text(
                    when {
                        myNet > 0 -> "ricevi ${Money.format(myNet, cur)}"
                        myNet < 0 -> "devi ${Money.format(-myNet, cur)}"
                        else -> "sei in pari"
                    },
                    fontWeight = FontWeight.SemiBold, color = balanceColor(myNet), modifier = Modifier.padding(bottom = 4.dp)
                )
            }
        }
    }
}

// ---------- Spese ----------

@Composable
private fun ExpensesTab(event: Event, people: List<Participant>, expenses: List<Expense>, onOpen: (String) -> Unit) {
    if (expenses.isEmpty()) {
        EmptyHint(Icons.AutoMirrored.Outlined.ReceiptLong, "Nessuna spesa", "Tocca “Spesa” per aggiungere la prima.")
        return
    }
    val nameOf = { id: String -> people.firstOrNull { it.id == id }?.name ?: "?" }
    val byDay = expenses.sortedWith(compareByDescending<Expense> { it.date }.thenByDescending { it.createdAt }).groupBy { it.date }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        byDay.forEach { (day, list) ->
            item(key = "day-$day") {
                val outside = if (EventOps.isOutsideEvent(event, day)) " · fuori evento" else ""
                SectionTitle(Format.formatDayGroupLabel(day) + outside)
            }
            items(list, key = { it.id }) { e -> ExpenseRow(e, event.baseCurrency, nameOf, people.size) { onOpen(e.id) } }
        }
    }
}

@Composable
private fun ExpenseRow(e: Expense, base: String, nameOf: (String) -> String, peopleCount: Int, onClick: () -> Unit) {
    Panel(Modifier.clickable(onClick = onClick)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (e.kind == ExpenseKind.TRANSFER) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(nameOf(e.paidBy), fontWeight = FontWeight.SemiBold)
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = "a", modifier = Modifier.padding(horizontal = 4.dp).size(16.dp))
                        Text(nameOf(e.beneficiaries.firstOrNull().orEmpty()), fontWeight = FontWeight.SemiBold)
                    }
                    Text("Rimborso", fontSize = 13.sp, color = BrandColors.TextSecondary)
                } else {
                    Text(e.description.ifBlank { "Spesa" }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val split = if (e.beneficiaries.size == peopleCount) "tutti" else "${e.beneficiaries.size}"
                    Text("Pagato da ${nameOf(e.paidBy)} · diviso tra $split", fontSize = 13.sp, color = BrandColors.TextSecondary)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    Money.format(e.amountCents, base),
                    style = MaterialTheme.typography.bodyLarge.tabular(), fontWeight = FontWeight.SemiBold,
                    color = if (e.kind == ExpenseKind.TRANSFER) BrandColors.TextSecondary else BrandColors.Text
                )
                if (e.originalCurrency != base) {
                    Text(Money.format(e.originalAmountCents, e.originalCurrency), fontSize = 12.sp, color = BrandColors.TextMuted)
                }
            }
        }
    }
}

// ---------- Saldi ----------

@Composable
private fun BalancesTab(event: Event, people: List<Participant>, summary: EventSummary, vm: AppViewModel) {
    val cur = event.baseCurrency
    val byId = people.associateBy { it.id }
    var toConfirm by rememberSaveable { mutableStateOf<List<String>?>(null) } // [from, to, cents]

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { SectionTitle("Saldo per persona") }
        items(summary.balances, key = { it.participantId }) { b ->
            val p = byId[b.participantId]
            Panel {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(p?.name ?: "?", p?.color ?: "#5B5B64")
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p?.name ?: "Partecipante rimosso", fontWeight = FontWeight.SemiBold)
                        Text(
                            "ha pagato ${Money.format(b.paidCents, cur)} · quota ${Money.format(b.shareCents, cur)}",
                            fontSize = 12.sp, color = BrandColors.TextSecondary
                        )
                    }
                    Text(
                        Money.format(b.netCents, cur, showSign = true),
                        fontWeight = FontWeight.Bold, color = balanceColor(b.netCents),
                        style = MaterialTheme.typography.bodyLarge.tabular()
                    )
                }
            }
        }
        item { SectionTitle("Per pareggiare", Modifier.padding(top = 8.dp)) }
        if (summary.isSettled) {
            item {
                Panel {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = BrandColors.Income)
                        Spacer(Modifier.width(10.dp))
                        Text("Conti in pari", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        } else {
            items(summary.transfers, key = { "${it.fromId}-${it.toId}" }) { t ->
                TransferRow(t, byId, cur, enabled = !event.archived) {
                    toConfirm = listOf(t.fromId, t.toId, t.amountCents.toString())
                }
            }
        }
    }

    toConfirm?.let { (from, to, cents) ->
        val amount = cents.toLong()
        AlertDialog(
            onDismissRequest = { toConfirm = null },
            title = { Text("Segnare come pagato?") },
            text = {
                Text("${byId[from]?.name} ha dato ${Money.format(amount, cur)} a ${byId[to]?.name}. Viene registrato un rimborso.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        toConfirm = null
                        vm.recordSettlement(event.id, from, to, amount, Format.toIsoDate())
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary)
                ) { Text("Pagato") }
            },
            dismissButton = { TextButton(onClick = { toConfirm = null }) { Text("Annulla") } }
        )
    }
}

@Composable
private fun TransferRow(t: Transfer, byId: Map<String, Participant>, cur: String, enabled: Boolean, onPaid: () -> Unit) {
    Panel {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(byId[t.fromId]?.name ?: "?", fontWeight = FontWeight.SemiBold)
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = "deve a", modifier = Modifier.padding(horizontal = 6.dp).size(18.dp))
                Text(byId[t.toId]?.name ?: "?", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(Money.format(t.amountCents, cur), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge.tabular())
            }
            if (enabled) {
                OutlinedButton(onClick = onPaid, shape = RoundedCornerShape(10.dp)) { Text("Segna come pagato") }
            }
        }
    }
}

// ---------- Persone ----------

@Composable
private fun PeopleTab(vault: EventVault, event: Event, people: List<Participant>, me: String?, vm: AppViewModel) {
    val ops = EventOps()
    var adding by rememberSaveable { mutableStateOf(false) }
    var renamingId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(
                "Tocca il cerchio per indicare chi sei su questo telefono.",
                fontSize = 13.sp, color = BrandColors.TextSecondary
            )
        }
        items(people, key = { it.id }) { p ->
            val inUse = ops.isParticipantInUse(vault, event.id, p.id)
            Panel {
                Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = me == p.id, onClick = { vm.setMyParticipant(event.id, p.id) })
                    Avatar(p.name, p.color)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name, fontWeight = FontWeight.SemiBold)
                        if (me == p.id) Text("Tu", fontSize = 12.sp, color = BrandColors.Primary, fontWeight = FontWeight.Bold)
                    }
                    if (!event.archived) {
                        TextButton(onClick = { renamingId = p.id }) { Text("Rinomina") }
                        if (!inUse) TextButton(onClick = { deletingId = p.id }) { Text("Elimina", color = BrandColors.Expense) }
                    }
                }
            }
        }
        if (!event.archived) {
            item {
                OutlinedButton(onClick = { adding = true }, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("  Aggiungi partecipante")
                }
            }
        }
    }

    if (adding) {
        NameDialog(title = "Nuovo partecipante", initial = "", onDismiss = { adding = false }) { name ->
            vm.addParticipant(event.id, name) { adding = false }
        }
    }
    renamingId?.let { id ->
        val p = people.firstOrNull { it.id == id }
        if (p == null) { renamingId = null } else {
            NameDialog(title = "Rinomina", initial = p.name, onDismiss = { renamingId = null }) { name ->
                vm.renameParticipant(event.id, id, name) { renamingId = null }
            }
        }
    }
    deletingId?.let { id ->
        val p = people.firstOrNull { it.id == id }
        ConfirmDeleteDialog(
            title = "Eliminare ${p?.name ?: "il partecipante"}?",
            message = "Non compare in nessuna spesa, quindi i conti non cambiano.",
            onConfirm = { deletingId = null; vm.deleteParticipant(event.id, id) },
            onDismiss = { deletingId = null }
        )
    }
}

@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, singleLine = true, label = { Text("Nome") })
        },
        confirmButton = {
            Button(onClick = { onConfirm(name) }, colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary)) {
                Text("OK")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } }
    )
}

@Composable
private fun EmptyHint(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
    ) {
        Box(Modifier.clip(RoundedCornerShape(50)).background(BrandColors.PrimarySoft).padding(14.dp)) {
            Icon(icon, contentDescription = null, tint = BrandColors.Primary, modifier = Modifier.size(32.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(text, color = BrandColors.TextSecondary, fontSize = 14.sp)
        HorizontalDivider(Modifier.padding(top = 8.dp).width(40.dp), color = BrandColors.Border)
    }
}
