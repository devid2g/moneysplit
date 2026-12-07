package com.moneysplit.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moneysplit.app.ui.AppViewModel
import com.moneysplit.app.ui.components.Avatar
import com.moneysplit.app.ui.components.Panel
import com.moneysplit.app.ui.components.SectionTitle
import com.moneysplit.app.ui.theme.BrandColors
import com.moneysplit.core.EventVault

private const val NEW = "__new__"

/** Dopo l'ingresso da invito: chi sei tra i partecipanti, oppure "non sono in elenco". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhoScreen(
    vault: EventVault,
    eventId: String,
    vm: AppViewModel,
    snackbar: SnackbarHostState,
    onDone: () -> Unit
) {
    val event = vault.event(eventId) ?: return
    val people = vault.participantsOf(eventId)
    var choice by rememberSaveable { mutableStateOf(vault.myParticipant[eventId] ?: "") }
    var newName by rememberSaveable { mutableStateOf("") }

    fun confirm() {
        when {
            choice == NEW -> vm.addMe(eventId, newName, onDone)
            choice.isNotEmpty() -> { vm.setMyParticipant(eventId, choice); onDone() }
            else -> vm.say("Scegli chi sei.")
        }
    }

    Scaffold(
        containerColor = BrandColors.Bg,
        topBar = {
            TopAppBar(
                title = { Text(event.name, fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BrandColors.Bg)
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Chi sei?", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(
                "Serve per mostrarti quanto devi o ricevi. Puoi cambiarlo dopo nella scheda Persone.",
                fontSize = 14.sp, color = BrandColors.TextSecondary
            )
            SectionTitle("Partecipanti")
            people.forEach { p ->
                Panel(Modifier.clickable { choice = p.id }) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = choice == p.id, onClick = { choice = p.id })
                        Avatar(p.name, p.color)
                        Spacer(Modifier.width(12.dp))
                        Text(p.name, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Panel(Modifier.clickable { choice = NEW }) {
                Column(Modifier.padding(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = choice == NEW, onClick = { choice = NEW })
                        Text("Non sono in elenco", fontWeight = FontWeight.SemiBold)
                    }
                    if (choice == NEW) {
                        OutlinedTextField(
                            value = newName, onValueChange = { newName = it.take(60) },
                            label = { Text("Il tuo nome") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
                        )
                    }
                }
            }
            Button(
                onClick = { confirm() },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary)
            ) { Text("Continua", modifier = Modifier.padding(vertical = 6.dp), fontSize = 16.sp) }
        }
    }
}
