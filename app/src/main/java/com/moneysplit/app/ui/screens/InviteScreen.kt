package com.moneysplit.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moneysplit.app.ui.AppViewModel
import com.moneysplit.app.ui.components.Panel
import com.moneysplit.app.ui.components.QrCodeImage
import com.moneysplit.app.ui.theme.BrandColors
import com.moneysplit.core.EventOps
import com.moneysplit.core.EventVault
import com.moneysplit.core.InviteLink

/** QR e link d'invito con l'istantanea attuale di evento e partecipanti. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InviteScreen(
    vault: EventVault,
    eventId: String,
    vm: AppViewModel,
    snackbar: SnackbarHostState,
    onBack: () -> Unit
) {
    val event = vault.event(eventId) ?: return
    val context = LocalContext.current
    val url = runCatching { InviteLink.url(EventOps().inviteFor(vault, eventId)) }.getOrNull()
    val message = "Unisciti a «${event.name}» su Moneysplit per dividere le spese:\n$url"

    Scaffold(
        containerColor = BrandColors.Bg,
        topBar = {
            TopAppBar(
                title = { Text("Invita", fontWeight = FontWeight.SemiBold) },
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (url == null) {
                Text("Impossibile creare l'invito: chiave dell'evento mancante.", color = BrandColors.Expense)
                return@Column
            }
            Panel {
                Column(Modifier.padding(20.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(event.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text(eventDatesLabel(event), fontSize = 13.sp, color = BrandColors.TextSecondary)
                    Box(Modifier.padding(top = 16.dp)) { QrCodeImage(url) }
                    Text(
                        "Inquadralo con Moneysplit (“Unisciti” nella schermata degli eventi) oppure con la fotocamera.",
                        fontSize = 13.sp, color = BrandColors.TextSecondary, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
            }
            Button(
                onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, message)
                    }
                    context.startActivity(Intent.createChooser(send, "Invia l'invito"))
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary)
            ) {
                Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  Condividi link", modifier = Modifier.padding(vertical = 6.dp))
            }
            OutlinedButton(
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Invito Moneysplit", url))
                    vm.say("Link copiato.")
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  Copia link", modifier = Modifier.padding(vertical = 6.dp))
            }
            Row(Modifier.padding(top = 4.dp)) {
                Text(
                    "Chi riceve l'invito vede l'evento e può aggiungere e modificare spese, come in un gruppo. " +
                        "Mandalo solo ai partecipanti. Se aggiungi persone, rigenera l'invito: contiene l'elenco aggiornato.",
                    fontSize = 13.sp, color = BrandColors.WarningText
                )
            }
        }
    }
}
