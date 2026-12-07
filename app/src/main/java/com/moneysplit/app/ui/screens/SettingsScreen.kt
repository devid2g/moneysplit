package com.moneysplit.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moneysplit.app.BuildConfig
import com.moneysplit.app.ui.AppViewModel
import com.moneysplit.app.ui.RatesStatus
import com.moneysplit.app.ui.components.LabelValue
import com.moneysplit.app.ui.components.Panel
import com.moneysplit.app.ui.components.SectionTitle
import com.moneysplit.app.ui.theme.BrandColors
import com.moneysplit.core.BackupCrypto
import com.moneysplit.core.EventVault
import com.moneysplit.core.VaultBackup
import com.moneysplit.core.Format

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vault: EventVault,
    vm: AppViewModel,
    ratesStatus: RatesStatus,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onHelp: () -> Unit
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

            SectionTitle("Backup")
            BackupPanel(vm)

            SectionTitle("Informazioni")
            Panel {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LabelValue("Versione", BuildConfig.VERSION_NAME)
                    LabelValue("Eventi su questo telefono", vault.events.size.toString())
                    Text(
                        "Nessun server: i dati restano sui telefoni dei partecipanti e si scambiano cifrati.",
                        fontSize = 13.sp, color = BrandColors.TextSecondary
                    )
                    OutlinedButton(onClick = onHelp, shape = RoundedCornerShape(12.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.HelpOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("  Guida")
                    }
                }
            }
        }
    }
}

/** Backup cifrato manuale: crea (password due volte) e ripristina per unione. */
@Composable
private fun BackupPanel(vm: AppViewModel) {
    // La password resta solo in memoria per il tempo della scelta del file.
    var dialog by remember { mutableStateOf<String?>(null) } // "export" | "restore"
    var pendingPassword by remember { mutableStateOf("") }
    var restoreUri by remember { mutableStateOf<android.net.Uri?>(null) }

    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.exportBackup(uri, pendingPassword)
        pendingPassword = ""
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { restoreUri = uri; dialog = "restore" }
    }

    Panel {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Un file .msbak con tutti gli eventi e le loro chiavi, protetto da password. Salvalo su Drive, " +
                    "sul PC o dove preferisci: serve per cambiare telefono o reinstallare l'app.",
                fontSize = 13.sp, color = BrandColors.TextSecondary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { dialog = "export" }, shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("  Crea backup")
                }
                OutlinedButton(onClick = { open.launch(arrayOf("*/*")) }, shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("  Ripristina")
                }
            }
            Text(
                "Il ripristino unisce il backup ai dati del telefono: non cancella nulla e riporta gli eventi mancanti.",
                fontSize = 12.sp, color = BrandColors.TextMuted
            )
        }
    }

    when (dialog) {
        "export" -> PasswordDialog(
            title = "Password del backup",
            confirmTwice = true,
            confirmLabel = "Scegli dove salvare",
            onDismiss = { dialog = null },
            onConfirm = { pw ->
                dialog = null
                pendingPassword = pw
                val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ITALY).format(java.util.Date())
                create.launch("moneysplit-$day.${VaultBackup.FILE_EXTENSION}")
            }
        )
        "restore" -> PasswordDialog(
            title = "Password del backup",
            confirmTwice = false,
            confirmLabel = "Ripristina",
            onDismiss = { dialog = null; restoreUri = null },
            onConfirm = { pw ->
                dialog = null
                restoreUri?.let { vm.restoreBackup(it, pw) }
                restoreUri = null
            }
        )
    }
}

@Composable
private fun PasswordDialog(
    title: String,
    confirmTwice: Boolean,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    val min = BackupCrypto.MIN_PASSPHRASE_LENGTH
    val error = when {
        confirmTwice && pw.isNotEmpty() && pw.length < min -> "Almeno $min caratteri."
        confirmTwice && pw2.isNotEmpty() && pw != pw2 -> "Le password non coincidono."
        else -> null
    }
    val ok = if (confirmTwice) pw.length >= min && pw == pw2 else pw.isNotEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = pw, onValueChange = { pw = it }, label = { Text("Password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
                if (confirmTwice) {
                    OutlinedTextField(
                        value = pw2, onValueChange = { pw2 = it }, label = { Text("Ripeti password") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                    Text(
                        "Senza questa password il backup non si può aprire: non c'è modo di recuperarla.",
                        fontSize = 12.sp, color = BrandColors.WarningText
                    )
                }
                if (error != null) Text(error, fontSize = 12.sp, color = BrandColors.Expense)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(pw) }, enabled = ok) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } }
    )
}
