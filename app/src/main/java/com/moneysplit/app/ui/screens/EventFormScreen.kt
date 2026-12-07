package com.moneysplit.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moneysplit.app.ui.AppViewModel
import com.moneysplit.app.ui.components.BrandSwitch
import com.moneysplit.app.ui.components.CurrencyPickerDialog
import com.moneysplit.app.ui.components.DateField
import com.moneysplit.app.ui.components.Panel
import com.moneysplit.app.ui.components.SectionTitle
import com.moneysplit.app.ui.theme.BrandColors
import com.moneysplit.core.CurrencyCatalog
import com.moneysplit.core.EventVault
import com.moneysplit.core.Format

/** Il nome usato come "io" nell'evento più recente: proposto nei nuovi eventi. */
private fun lastMyName(vault: EventVault): String {
    val latest = vault.events.sortedByDescending { it.createdAt }.firstOrNull { vault.myParticipant.containsKey(it.id) }
        ?: return ""
    val myId = vault.myParticipant[latest.id]
    return vault.participants.firstOrNull { it.id == myId }?.name.orEmpty()
}

/** Nuovo evento ([eventId] null) oppure modifica di nome e date di uno esistente. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EventFormScreen(
    vault: EventVault,
    eventId: String?,
    vm: AppViewModel,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onSaved: (String) -> Unit
) {
    val editing = eventId?.let { vault.event(it) }
    val today = Format.toIsoDate()
    var name by rememberSaveable { mutableStateOf(editing?.name.orEmpty()) }
    var startDate by rememberSaveable { mutableStateOf(editing?.startDate ?: today) }
    var multiDay by rememberSaveable { mutableStateOf(editing?.isMultiDay ?: false) }
    var endDate by rememberSaveable { mutableStateOf(editing?.endDate ?: today) }
    var currency by rememberSaveable { mutableStateOf(editing?.baseCurrency ?: "EUR") }
    var myName by rememberSaveable { mutableStateOf(lastMyName(vault)) }
    var others by rememberSaveable { mutableStateOf(listOf<String>()) }
    var newOther by rememberSaveable { mutableStateOf("") }
    var pickCurrency by rememberSaveable { mutableStateOf(false) }

    fun addOther() {
        val n = newOther.trim()
        if (n.isNotEmpty()) {
            others = others + n
            newOther = ""
        }
    }

    fun save() {
        val end = if (multiDay) endDate else null
        if (editing != null) {
            vm.updateEvent(editing.id, name, startDate, end) { onSaved(editing.id) }
        } else {
            if (myName.isBlank()) {
                vm.say("Scrivi il tuo nome.")
                return
            }
            addOther() // un nome scritto ma non ancora aggiunto conta comunque
            vm.createEvent(name, startDate, end, currency, listOf(myName) + others, myIndex = 0, onCreated = onSaved)
        }
    }

    Scaffold(
        containerColor = BrandColors.Bg,
        topBar = {
            TopAppBar(
                title = { Text(if (editing != null) "Modifica evento" else "Nuovo evento", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BrandColors.Bg)
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Panel {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it.take(60) },
                        label = { Text("Nome dell'evento") },
                        placeholder = { Text("Cena da Marco, Weekend a Bormio…") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
                    )
                    DateField(dateIso = startDate, onDateChange = { startDate = it }, label = if (multiDay) "Dal" else "Data")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Più giorni", modifier = Modifier.weight(1f), fontSize = 15.sp)
                        BrandSwitch(checked = multiDay, onCheckedChange = {
                            multiDay = it
                            if (it && endDate < startDate) endDate = startDate
                        })
                    }
                    if (multiDay) DateField(dateIso = endDate, onDateChange = { endDate = it }, label = "Al")
                }
            }

            if (editing == null) {
                SectionTitle("Valuta dell'evento")
                Panel {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { pickCurrency = true }, shape = RoundedCornerShape(12.dp)) {
                            Text("${currency} · ${CurrencyCatalog.info(currency).name}")
                        }
                        Text(
                            "Tutte le spese vengono convertite in questa valuta. Non si può cambiare dopo.",
                            fontSize = 13.sp, color = BrandColors.TextSecondary
                        )
                    }
                }

                SectionTitle("Partecipanti")
                Panel {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = myName, onValueChange = { myName = it.take(60) },
                            label = { Text("Il tuo nome") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = newOther, onValueChange = { newOther = it.take(60) },
                                label = { Text("Aggiungi un partecipante") }, singleLine = true,
                                modifier = Modifier.weight(1f),
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(onDone = { addOther() })
                            )
                            IconButton(onClick = { addOther() }) {
                                Icon(Icons.Filled.Add, contentDescription = "Aggiungi", tint = BrandColors.Primary)
                            }
                        }
                        if (others.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                others.forEachIndexed { i, n ->
                                    InputChip(
                                        selected = false,
                                        onClick = { others = others.filterIndexed { j, _ -> j != i } },
                                        label = { Text(n) },
                                        trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Togli $n", modifier = Modifier.size(16.dp)) }
                                    )
                                }
                            }
                        }
                        Text(
                            "Puoi aggiungere altre persone anche dopo.",
                            fontSize = 13.sp, color = BrandColors.TextSecondary
                        )
                    }
                }
            }

            Button(
                onClick = { save() },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary)
            ) {
                Text(if (editing != null) "Salva" else "Crea evento", modifier = Modifier.padding(vertical = 6.dp), fontSize = 16.sp)
            }
        }
    }

    if (pickCurrency) {
        val list = CurrencyCatalog.ordered(vault.recentCurrencies, base = "EUR")
        val recentCount = (listOf("EUR") + vault.recentCurrencies).distinct().size
        CurrencyPickerDialog(
            currencies = list, selected = currency, recentCount = recentCount,
            onPick = { currency = it; pickCurrency = false },
            onDismiss = { pickCurrency = false }
        )
    }
}
