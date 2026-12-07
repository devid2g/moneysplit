package com.moneysplit.app.ui.components

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue

/**
 * Campo quota (Cifra € o %): toccandolo il valore proposto viene selezionato tutto, così basta
 * digitare il nuovo importo senza cancellare. Se il valore cambia da fuori (l'altra quota che si
 * adegua) il campo si aggiorna.
 */
@Composable
fun ShareField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    keyboardType: KeyboardType,
    modifier: Modifier = Modifier,
    /** Filtro applicato a ogni battuta (es. massimo 2 decimali): il campo mostra solo il testo filtrato. */
    filter: (String) -> String = { it }
) {
    var fieldValue by remember { mutableStateOf(TextFieldValue(value)) }
    var focused by remember { mutableStateOf(false) }
    var selectOnFocus by remember { mutableStateOf(false) }

    // Aggiornamento dall'esterno (ricalcolo automatico): testo nuovo, cursore in fondo.
    LaunchedEffect(value) {
        if (value != fieldValue.text) fieldValue = TextFieldValue(value, TextRange(value.length))
    }

    OutlinedTextField(
        value = fieldValue,
        onValueChange = { raw ->
            val filtered = filter(raw.text)
            val next = if (filtered == raw.text) raw else TextFieldValue(filtered, TextRange(filtered.length))
            if (selectOnFocus) {
                // Il primo evento dopo il tocco sposta il cursore: si tiene tutto selezionato.
                selectOnFocus = false
                if (next.text == fieldValue.text) {
                    fieldValue = next.copy(selection = TextRange(0, next.text.length))
                    return@OutlinedTextField
                }
            }
            fieldValue = next
            if (next.text != value) onValueChange(next.text)
        },
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        singleLine = true,
        modifier = modifier.onFocusChanged { state ->
            if (state.isFocused && !focused) {
                fieldValue = fieldValue.copy(selection = TextRange(0, fieldValue.text.length))
                selectOnFocus = true
            }
            focused = state.isFocused
        }
    )
}
