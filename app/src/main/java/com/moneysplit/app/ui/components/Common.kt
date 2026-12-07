package com.moneysplit.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moneysplit.app.ui.theme.BrandColors
import com.moneysplit.app.ui.theme.parseHexColor
import com.moneysplit.core.CurrencyInfo
import com.moneysplit.core.Format

/** Cerchio colorato con le iniziali del partecipante. */
@Composable
fun Avatar(name: String, color: String, size: Dp = 36.dp) {
    Box(
        modifier = Modifier.size(size).clip(CircleShape).background(parseHexColor(color, BrandColors.Primary)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            Format.getInitials(name),
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.38f).sp
        )
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier.padding(top = 8.dp, bottom = 4.dp),
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        color = BrandColors.TextMuted
    )
}

/** Riquadro bianco con bordo, base di card e righe di elenco. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BrandColors.Surface)
    ) { content() }
}

/** Colore del saldo: verde se riceve, rosso se deve, neutro se in pari. */
fun balanceColor(netCents: Long): Color = when {
    netCents > 0 -> BrandColors.Income
    netCents < 0 -> BrandColors.Expense
    else -> BrandColors.TextMuted
}

/** Elenco valute (recenti in cima) in una finestra di dialogo. */
@Composable
fun CurrencyPickerDialog(
    currencies: List<CurrencyInfo>,
    selected: String,
    recentCount: Int,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Valuta") },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                itemsIndexed(currencies, key = { _, c -> c.code }) { i, c ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (c.code == selected) BrandColors.PrimarySoft else Color.Transparent)
                            .clickable { onPick(c.code) }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(c.code, fontWeight = FontWeight.Bold, modifier = Modifier.width(48.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(c.name, fontSize = 14.sp)
                        }
                        Text(c.symbol, color = BrandColors.TextMuted)
                    }
                    if (i == recentCount - 1 && recentCount < currencies.size) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Chiudi") } }
    )
}

/** Riga etichetta / valore allineata ai lati. */
@Composable
fun LabelValue(label: String, value: String, valueColor: Color = BrandColors.Text, bold: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = BrandColors.TextSecondary, fontSize = 14.sp)
        Text(value, color = valueColor, fontSize = 14.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
    }
}
