package com.moneysplit.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moneysplit.app.data.GuestSession
import com.moneysplit.app.ui.AppViewModel
import com.moneysplit.app.ui.components.Panel
import com.moneysplit.app.ui.components.QrCodeImage
import com.moneysplit.app.ui.components.SectionTitle
import com.moneysplit.app.ui.theme.BrandColors
import com.moneysplit.core.EventVault
import kotlinx.coroutines.delay

/**
 * "Fai inserire a un ospite" (docs/SPEC.md §7.1): il telefono serve la pagina web in rete locale.
 * L'ospite inquadra il QR con la fotocamera, sceglie chi è e inserisce le spese, che entrano subito.
 * Il server si ferma uscendo dalla schermata o dopo 30 minuti; lo schermo resta acceso.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuestScreen(
    vault: EventVault,
    eventId: String,
    vm: AppViewModel,
    snackbar: SnackbarHostState,
    onBack: () -> Unit
) {
    val event = vault.event(eventId) ?: return
    val session by vm.guest.collectAsState()
    val received by vm.guestReceived.collectAsState()
    val view = LocalView.current

    DisposableEffect(eventId) {
        vm.startGuest(eventId)
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            vm.stopGuest()
        }
    }

    Scaffold(
        containerColor = BrandColors.Bg,
        topBar = {
            TopAppBar(
                title = { Text("Ospite senza app", fontWeight = FontWeight.SemiBold) },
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
            val s = session
            if (s == null || s.eventId != eventId) {
                Text("Avvio…", color = BrandColors.TextSecondary)
                return@Column
            }
            GuestQr(s, event.name)

            Text(
                "L'ospite deve essere sulla stessa rete Wi-Fi oppure collegato all'hotspot di questo telefono " +
                    "(Impostazioni → Hotspot). Inquadra il QR con la fotocamera e inserisce le spese dal browser.",
                fontSize = 13.sp, color = BrandColors.TextSecondary
            )
            Text(
                "Tieni aperta questa schermata. Uscendo, l'accesso dell'ospite si chiude.",
                fontSize = 13.sp, color = BrandColors.WarningText
            )

            if (received.isNotEmpty()) {
                SectionTitle("Ricevute", Modifier.fillMaxWidth())
                Panel {
                    Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        received.forEach { r ->
                            Text(
                                "Spesa di ${r.payerName}" + (r.newParticipant?.let { " (nuovo: $it)" } ?: ""),
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GuestQr(session: GuestSession, eventName: String) {
    var urls by remember(session) { mutableStateOf(session.urls()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(session) {
        while (true) {
            delay(5_000)
            urls = session.urls()
            now = System.currentTimeMillis()
        }
    }
    val leftMin = ((GuestSession.MAX_MILLIS - (now - session.startedAt)) / 60_000L).coerceAtLeast(0) + 1

    Panel {
        Column(Modifier.padding(20.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(eventName, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            if (urls.isEmpty()) {
                Text(
                    "Nessuna rete locale: collegati al Wi-Fi o attiva l'hotspot.",
                    fontSize = 14.sp, color = BrandColors.Expense, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 16.dp)
                )
                return@Column
            }
            Box(Modifier.padding(top = 16.dp)) { QrCodeImage(urls.first(), description = "QR per l'ospite") }
            Text(
                urls.first().substringBefore("/?"),
                fontSize = 13.sp, color = BrandColors.TextMuted, modifier = Modifier.padding(top = 8.dp)
            )
            Text("Valido ancora per circa $leftMin min", fontSize = 12.sp, color = BrandColors.TextMuted)
        }
    }
}
