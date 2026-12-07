package com.moneysplit.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moneysplit.core.Format
import com.moneysplit.app.ui.theme.BrandColors
import java.util.Calendar

/**
 * Data del movimento: pulsante che apre il DatePicker Material 3, più scorciatoie Oggi/Ieri.
 * Il valore resta sempre una data ISO valida (`AAAA-MM-GG`): niente testo libero.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(
    dateIso: String,
    onDateChange: (String) -> Unit,
    label: String = "Data"
) {
    var showPicker by remember { mutableStateOf(false) }
    val today = Format.toIsoDate()
    val yesterday = Format.toIsoDate(Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -1) })

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(
            onClick = { showPicker = true },
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, BrandColors.BorderStrong),
            modifier = Modifier.weight(1f)
        ) {
            Icon(Icons.Outlined.CalendarMonth, contentDescription = "$label: scegli dal calendario", modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(Format.isoDateToDisplay(dateIso), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = BrandColors.Text)
        }
        FilterChip(selected = dateIso == today, onClick = { onDateChange(today) }, label = { Text("Oggi", fontSize = 14.sp) })
        FilterChip(selected = dateIso == yesterday, onClick = { onDateChange(yesterday) }, label = { Text("Ieri", fontSize = 14.sp) })
    }

    if (showPicker) {
        val state = rememberDatePickerState(initialSelectedDateMillis = Format.isoDateToUtcMillis(dateIso))
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                Button(
                    onClick = {
                        state.selectedDateMillis?.let { onDateChange(Format.utcMillisToIsoDate(it)) }
                        showPicker = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary)
                ) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text("Annulla") } }
        ) {
            DatePicker(state = state)
        }
    }
}
