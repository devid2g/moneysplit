package com.moneysplit.app.ui.screens

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.moneysplit.app.data.NearbyPhone
import com.moneysplit.app.ui.AppViewModel
import com.moneysplit.app.ui.components.Panel
import com.moneysplit.app.ui.components.QrCodeImage
import com.moneysplit.app.ui.components.SectionTitle
import com.moneysplit.app.ui.components.rememberQrScanner
import com.moneysplit.app.ui.theme.BrandColors
import com.moneysplit.core.EventVault
import com.moneysplit.core.LanLink
import com.moneysplit.core.LanTarget
import com.moneysplit.core.SyncCodec
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Sincronizzazione dell'evento (docs/SPEC.md §6.3):
 * telefoni vicini in rete locale, QR di ripiego, aggiornamento a distanza via link o file.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncScreen(
    vault: EventVault,
    eventId: String,
    vm: AppViewModel,
    snackbar: SnackbarHostState,
    onBack: () -> Unit
) {
    val event = vault.event(eventId) ?: return
    val context = LocalContext.current
    val phones by vm.nearby.collectAsState()
    val syncing by vm.syncing.collectAsState()
    val running by vm.lan.running.collectAsState()
    var showQr by remember { mutableStateOf(false) }

    val scan = rememberQrScanner(onScanned = { vm.handleLink(it) }, onError = { vm.say(it) })
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFile(uri)
    }

    Scaffold(
        containerColor = BrandColors.Bg,
        topBar = {
            TopAppBar(
                title = { Text("Sincronizza", fontWeight = FontWeight.SemiBold) },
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ---------- Vicini ----------
            SectionTitle("Telefoni vicini")
            Panel {
                Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (phones.isEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (running) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                if (running) "  Ricerca sulla rete Wi-Fi o hotspot…" else "  Ricerca non attiva.",
                                fontSize = 14.sp, color = BrandColors.TextSecondary
                            )
                        }
                        Text(
                            "Gli altri devono avere Moneysplit aperto ed essere connessi alla stessa rete Wi-Fi " +
                                "o all'hotspot di uno di voi. Non serve internet.",
                            fontSize = 13.sp, color = BrandColors.TextMuted
                        )
                    } else {
                        phones.values.sortedBy { it.name.lowercase() }.forEach { PhoneRow(it) }
                    }
                    Button(
                        onClick = { vm.syncNow() },
                        enabled = !syncing,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary)
                    ) {
                        if (syncing) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = BrandColors.Surface)
                        } else {
                            Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Text("  Sincronizza ora", modifier = Modifier.padding(vertical = 6.dp))
                    }
                    Text(
                        "Con l'app aperta lo scambio è automatico: appena un telefono è vicino e dopo ogni modifica.",
                        fontSize = 12.sp, color = BrandColors.TextMuted
                    )
                }
            }

            // ---------- QR di ripiego ----------
            SectionTitle("Non vi trovate?")
            Panel {
                Column(
                    Modifier.padding(16.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "Su alcune reti (hotel, uffici, alcuni hotspot) i telefoni non si vedono: collegatevi con il QR. " +
                            "Uno mostra il suo, l'altro lo inquadra. Restate sulla stessa rete.",
                        fontSize = 13.sp, color = BrandColors.TextSecondary
                    )
                    if (showQr) {
                        LanQr(vm, vault.deviceId)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { showQr = !showQr }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                            Text(if (showQr) "Nascondi QR" else "Mostra il mio QR", textAlign = TextAlign.Center)
                        }
                        OutlinedButton(onClick = scan, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                            Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(" Inquadra")
                        }
                    }
                }
            }

            // ---------- A distanza ----------
            SectionTitle("A distanza")
            Panel {
                Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Manda le spese di «${event.name}» via WhatsApp o email: chi partecipa apre il link (o il file) " +
                            "e Moneysplit le unisce alle sue. Il contenuto è cifrato.",
                        fontSize = 13.sp, color = BrandColors.TextSecondary
                    )
                    Button(
                        onClick = { shareUpdate(context, vm, vault, eventId) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary)
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("  Condividi aggiornamento", modifier = Modifier.padding(vertical = 6.dp))
                    }
                    OutlinedButton(
                        onClick = { pickFile.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Outlined.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("  Importa file .msync", modifier = Modifier.padding(vertical = 6.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PhoneRow(p: NearbyPhone) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.PhoneAndroid, contentDescription = null, tint = BrandColors.Primary, modifier = Modifier.size(22.dp))
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Text(p.name, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            val status = when {
                p.failing -> "non raggiungibile"
                p.lastSyncMillis > 0 -> "sincronizzato alle " + SimpleDateFormat("HH:mm", Locale.ITALY).format(Date(p.lastSyncMillis))
                else -> "trovato"
            }
            Text(status, fontSize = 12.sp, color = if (p.failing) BrandColors.Expense else BrandColors.TextMuted)
        }
    }
}

/** QR con indirizzo e porta di questo telefono; si aggiorna se cambia rete. */
@Composable
private fun LanQr(vm: AppViewModel, deviceId: String) {
    var endpoint by remember { mutableStateOf(vm.lan.endpoint()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            endpoint = vm.lan.endpoint()
        }
    }
    val e = endpoint
    if (e == null || e.first.isEmpty()) {
        Text(
            "Nessuna rete locale: collegati al Wi-Fi o attiva l'hotspot.",
            fontSize = 13.sp, color = BrandColors.Expense, textAlign = TextAlign.Center
        )
        return
    }
    Box(Modifier.padding(top = 4.dp)) {
        QrCodeImage(LanLink.url(LanTarget(deviceId, e.first, e.second)), size = 220.dp, description = "QR di collegamento")
    }
    Text(e.first.joinToString("  ") + " · porta " + e.second, fontSize = 12.sp, color = BrandColors.TextMuted)
}

/** Link `#s=` se abbastanza corto, altrimenti file `.msync` condiviso con FileProvider. */
private fun shareUpdate(context: Context, vm: AppViewModel, vault: EventVault, eventId: String) {
    val event = vault.event(eventId) ?: return
    val sealed = try {
        SyncCodec.seal(vault, eventId)
    } catch (e: Exception) {
        vm.say(e.message ?: "Impossibile preparare l'aggiornamento.")
        return
    }
    val link = SyncCodec.linkOrNull(sealed)
    val send = if (link != null) {
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "Aggiornamento spese di «${event.name}» (Moneysplit):\n$link")
        }
    } else {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        dir.listFiles { f -> f.name.endsWith("." + SyncCodec.FILE_EXTENSION) }?.forEach { it.delete() }
        val safe = event.name.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').take(30).ifEmpty { "evento" }
        val file = File(dir, "$safe.${SyncCodec.FILE_EXTENSION}")
        file.writeText(SyncCodec.toText(sealed))
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "Aggiornamento spese di «${event.name}»: aprilo con Moneysplit.")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
    context.startActivity(Intent.createChooser(send, "Invia l'aggiornamento"))
}
