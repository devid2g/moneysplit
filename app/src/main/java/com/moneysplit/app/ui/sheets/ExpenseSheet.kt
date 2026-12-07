package com.moneysplit.app.ui.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moneysplit.app.ui.AppViewModel
import com.moneysplit.app.ui.components.ConfirmDeleteDialog
import com.moneysplit.app.ui.components.CurrencyPickerDialog
import com.moneysplit.app.ui.components.DateField
import com.moneysplit.app.ui.theme.BrandColors
import com.moneysplit.core.CurrencyCatalog
import com.moneysplit.core.EventOps
import com.moneysplit.core.EventVault
import com.moneysplit.core.Expense
import com.moneysplit.core.ExpenseInput
import com.moneysplit.core.ExpenseKind
import com.moneysplit.core.Format
import com.moneysplit.core.Money
import com.moneysplit.core.RATE_SCALE

/** Nuova spesa ([expense] null) o modifica di una spesa / rimborso esistente. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExpenseSheet(
    vault: EventVault,
    eventId: String,
    expense: Expense?,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val event = vault.event(eventId) ?: return
    val people = vault.participantsOf(eventId)
    val base = event.baseCurrency
    val isTransfer = expense?.kind == ExpenseKind.TRANSFER
    val me = vault.myParticipant[eventId]?.takeIf { id -> people.any { it.id == id } }
    val today = Format.toIsoDate()
    val defaultDate = if (EventOps.isOutsideEvent(event, today)) event.startDate else today
    val readOnly = event.archived

    fun suggestedRate(cur: String): String =
        if (cur == base) "" else Money.rateNanos(vault.rateCache, cur, base)?.let { Money.formatRate(it) }.orEmpty()

    var amountText by rememberSaveable { mutableStateOf(expense?.let { Format.centsToInputString(it.originalAmountCents) }.orEmpty()) }
    var currency by rememberSaveable { mutableStateOf(expense?.originalCurrency ?: vault.recentCurrencies.firstOrNull() ?: base) }
    var rateText by rememberSaveable {
        mutableStateOf(
            if (expense != null && expense.originalCurrency != base) Money.formatRate(expense.rateNanos)
            else suggestedRate(currency)
        )
    }
    var description by rememberSaveable { mutableStateOf(expense?.description.orEmpty()) }
    var date by rememberSaveable { mutableStateOf(expense?.date ?: defaultDate) }
    var paidBy by rememberSaveable { mutableStateOf(expense?.paidBy ?: me ?: people.firstOrNull()?.id.orEmpty()) }
    var beneficiaries by rememberSaveable { mutableStateOf(expense?.beneficiaries ?: people.map { it.id }) }
    var pickCurrency by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    val amountCents = Format.parseAmountToCents(amountText)
    val rateNanos = if (currency == base) RATE_SCALE else Money.parseRate(rateText)
    val converted = if (amountCents != null && rateNanos != null) Money.convert(amountCents, rateNanos) else null

    fun save() {
        if (amountCents == null) { vm.say("Importo non valido."); return }
        if (rateNanos == null) { vm.say("Inserisci il cambio: 1 $currency = ? $base."); return }
        val input = ExpenseInput(
            description = description,
            date = date,
            paidBy = paidBy,
            beneficiaries = beneficiaries,
            originalAmountCents = amountCents,
            originalCurrency = currency,
            rateNanos = rateNanos,
            kind = expense?.kind ?: ExpenseKind.EXPENSE
        )
        vm.saveExpense(eventId, expense?.id, input, onDismiss)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = BrandColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        isTransfer -> "Rimborso"
                        expense != null -> "Modifica spesa"
                        else -> "Nuova spesa"
                    },
                    modifier = Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold
                )
                if (expense != null && !readOnly) {
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Elimina", tint = BrandColors.Expense)
                    }
                }
            }
            if (readOnly) {
                Text("Evento archiviato: riaprilo per modificare.", color = BrandColors.WarningText, fontSize = 13.sp)
            }

            // Importo + valuta
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = Format.sanitizeAmountInput(it) },
                    label = { Text("Importo") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                OutlinedButton(
                    onClick = { if (!isTransfer) pickCurrency = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.width(96.dp)
                ) { Text(currency, fontWeight = FontWeight.Bold) }
            }

            if (currency != base) {
                val cache = vault.rateCache
                val hasEcb = Money.rateNanos(cache, currency, base) != null
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("1 $currency =", fontSize = 14.sp)
                    OutlinedTextField(
                        value = rateText,
                        onValueChange = { rateText = it.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(16) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        suffix = { Text(base) }
                    )
                }
                val note = when {
                    hasEcb && cache != null ->
                        "Cambio BCE del ${Format.isoDateToDisplay(cache.date)}, modificabile."
                    else -> "Nessun cambio BCE disponibile: inseriscilo a mano."
                }
                Text(note, fontSize = 12.sp, color = BrandColors.TextSecondary)
                if (converted != null) {
                    Text("= ${Money.format(converted, base)}", fontWeight = FontWeight.Bold, color = BrandColors.PrimaryDark)
                }
            }

            if (!isTransfer) {
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.take(80) },
                    label = { Text("Descrizione") },
                    placeholder = { Text("Cena, spesa, benzina…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
                )
            }

            DateField(dateIso = date, onDateChange = { date = it })
            if (EventOps.isOutsideEvent(event, date)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = BrandColors.Warning)
                    Text("Data fuori dalle date dell'evento.", fontSize = 13.sp, color = BrandColors.WarningText)
                }
            }

            Text(if (isTransfer) "Da" else "Pagato da", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                people.forEach { p ->
                    FilterChip(selected = paidBy == p.id, onClick = { paidBy = p.id }, label = { Text(p.name) })
                }
            }

            if (isTransfer) {
                Text("A", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    people.forEach { p ->
                        FilterChip(selected = p.id in beneficiaries, onClick = { beneficiaries = listOf(p.id) }, label = { Text(p.name) })
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Diviso tra", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    val all = beneficiaries.size == people.size
                    TextButton(onClick = { beneficiaries = if (all) emptyList() else people.map { it.id } }) {
                        Text(if (all) "Nessuno" else "Tutti")
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    people.forEach { p ->
                        val selected = p.id in beneficiaries
                        FilterChip(
                            selected = selected,
                            onClick = { beneficiaries = if (selected) beneficiaries - p.id else beneficiaries + p.id },
                            label = { Text(p.name) }
                        )
                    }
                }
                val total = converted ?: if (currency == base) amountCents else null
                if (total != null && beneficiaries.isNotEmpty()) {
                    Text(
                        "${Money.format(total / beneficiaries.size, base)} a testa (${beneficiaries.size} ${if (beneficiaries.size == 1) "persona" else "persone"})",
                        fontSize = 13.sp, color = BrandColors.TextSecondary
                    )
                }
            }

            if (!readOnly) {
                Button(
                    onClick = { save() },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary)
                ) { Text("Salva", modifier = Modifier.padding(vertical = 6.dp), fontSize = 16.sp) }
            }
        }
    }

    if (pickCurrency) {
        val list = CurrencyCatalog.ordered(vault.recentCurrencies, base = base)
        CurrencyPickerDialog(
            currencies = list,
            selected = currency,
            recentCount = (listOf(base) + vault.recentCurrencies).distinct().size,
            onPick = {
                if (it != currency) {
                    currency = it
                    rateText = suggestedRate(it)
                }
                pickCurrency = false
            },
            onDismiss = { pickCurrency = false }
        )
    }

    if (confirmDelete && expense != null) {
        ConfirmDeleteDialog(
            title = if (isTransfer) "Eliminare il rimborso?" else "Eliminare la spesa?",
            message = "Verrà tolta anche dagli altri telefoni alla prossima sincronizzazione.",
            onConfirm = {
                confirmDelete = false
                vm.deleteExpense(eventId, expense.id, onDismiss)
            },
            onDismiss = { confirmDelete = false }
        )
    }
}
