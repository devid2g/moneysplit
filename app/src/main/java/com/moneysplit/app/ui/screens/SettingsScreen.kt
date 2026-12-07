package com.moneysplit.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moneysplit.app.BuildConfig
import com.moneysplit.app.ui.AppViewModel
import com.moneysplit.app.ui.RatesStatus
import com.moneysplit.app.ui.components.LabelValue
import com.moneysplit.app.ui.components.Panel
import com.moneysplit.app.ui.components.SectionTitle
import com.moneysplit.app.ui.theme.BrandColors
import com.moneysplit.core.EventVault
import com.moneysplit.core.Format

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vault: EventVault,
    vm: AppViewModel,
    ratesStatus: RatesStatus,
    snackbar: SnackbarHostState,
    onBack: () -> Unit
) {
    var deviceName by rememberSaveable { mutableStateOf(vault.deviceName) }

    Scaffold(
        containerColor = BrandColors.Bg,
        topBar = {
            TopAppBar(
                title = { Text("Impostazioni", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BrandColors.Bg)
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SectionTitle("Questo telefono")
            Panel {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = deviceName, onValueChange = { deviceName = it.take(40) },
                        label = { Text("Nome del telefono") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Lo vedranno gli altri quando sincronizzate i telefoni.",
                        fontSize = 13.sp, color = BrandColors.TextSecondary
                    )
                    if (deviceName.trim() != vault.deviceName) {
                        TextButton(onClick = { vm.setDeviceName(deviceName); vm.say("Nome salvato.") }) { Text("Salva") }
                    }
                }
            }

            SectionTitle("Cambi valuta")
            Panel {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val cache = vault.rateCache
                    LabelValue(
                        "Cambi BCE",
                        if (cache != null) "del ${Format.isoDateToDisplay(cache.date)}" else "mai scaricati"
                    )
                    if (cache != null) {
                        LabelValue("Aggiornati", Format.formatIsoToLocalDateTime(cache.fetchedAt))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { vm.refreshRates(force = true) },
                            enabled = ratesStatus != RatesStatus.LOADING,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            if (ratesStatus == RatesStatus.LOADING) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Text("  Aggiorna ora")
                        }
                    }
                    Text(
                        "Unica connessione a internet dell'app: scarica i cambi pubblicati dalla Banca Centrale Europea, " +
                            "senza inviare dati. Offline si usa l'ultimo cambio salvato.",
                        fontSize = 13.sp, color = BrandColors.TextSecondary
                    )
                }
            }

            SectionTitle("Informazioni")
            Panel {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LabelValue("Versione", BuildConfig.VERSION_NAME)
                    LabelValue("Eventi su questo telefono", vault.events.size.toString())
                    Text(
                        "I dati restano solo sul telefono. In arrivo: inviti con QR, sincronizzazione tra telefoni, " +
                            "modulo web per chi non ha l'app, backup cifrato.",
                        fontSize = 13.sp, color = BrandColors.TextSecondary
                    )
                }
            }
        }
    }
}
