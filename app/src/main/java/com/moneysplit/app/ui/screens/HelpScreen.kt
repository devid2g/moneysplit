package com.moneysplit.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moneysplit.app.BuildConfig
import com.moneysplit.app.ui.components.Panel
import com.moneysplit.app.ui.components.SectionTitle
import com.moneysplit.app.ui.theme.BrandColors

private data class HelpItem(val title: String, val body: String)
private data class HelpSection(val title: String, val items: List<HelpItem>)

/** Testi allineati a docs/GUIDA.md: aggiornare insieme. */
private val HELP = listOf(
    HelpSection(
        "Primi passi",
        listOf(
            HelpItem(
                "Creare un evento",
                "Dalla schermata Eventi tocca “Nuovo evento”: nome, date (la fine serve solo per gli eventi di più giorni), " +
                    "valuta base e partecipanti. Indica chi sei tu: servirà per mostrarti il tuo saldo. " +
                    "La valuta base non si può cambiare dopo."
            ),
            HelpItem(
                "Aggiungere una spesa",
                "Nel dettaglio evento tocca “Spesa”: importo, valuta, chi ha pagato e tra chi dividere (tutti, di default). " +
                    "La divisione è in parti uguali; i centesimi di resto ruotano tra i partecipanti. " +
                    "Una data fuori dall'evento è accettata con un avviso."
            ),
            HelpItem(
                "Valute estere",
                "L'importo in valuta viene convertito subito nella valuta base con il cambio BCE del giorno (scaricato " +
                    "quando c'è internet) e resta fisso. Puoi correggere il cambio a mano prima di salvare."
            ),
            HelpItem(
                "Saldi e rimborsi",
                "La scheda Saldi mostra quanto ognuno deve dare o ricevere e i trasferimenti minimi per pareggiare. " +
                    "Quando qualcuno paga, tocca “Segna come pagato”: diventa un rimborso e i saldi si aggiornano."
            ),
            HelpItem(
                "Partecipanti",
                "Nella scheda Persone puoi aggiungere o rinominare. Un partecipante si può eliminare solo se non compare in nessuna spesa."
            )
        )
    ),
    HelpSection(
        "Invitare gli altri",
        listOf(
            HelpItem(
                "Invito con QR o link",
                "Nel dettaglio evento tocca l'icona QR. Chi ha Moneysplit inquadra il QR (“Unisciti” nella schermata Eventi) " +
                    "oppure apre il link mandato su WhatsApp e tocca “Apri in Moneysplit”. Poi sceglie chi è nell'elenco."
            ),
            HelpItem(
                "Chi riceve l'invito",
                "Chi ha l'invito ha accesso completo all'evento, come in un gruppo: mandalo solo ai partecipanti. " +
                    "Se aggiungi persone, rigenera l'invito: contiene l'elenco aggiornato."
            )
        )
    ),
    HelpSection(
        "Sincronizzare i telefoni",
        listOf(
            HelpItem(
                "Automatica sulla stessa rete",
                "Con l'app aperta, i telefoni sulla stessa Wi-Fi o sull'hotspot di uno di voi si trovano da soli e si " +
                    "scambiano gli eventi in comune, subito e dopo ogni modifica. Non serve internet. " +
                    "L'icona Sincronizza nel dettaglio evento mostra quanti telefoni vicini ci sono."
            ),
            HelpItem(
                "Se non vi trovate",
                "Alcune reti (hotel, uffici, certi hotspot) bloccano la ricerca. In Sincronizza: uno tocca “Mostra il mio QR”, " +
                    "l'altro “Inquadra”. Dovete comunque essere sulla stessa rete."
            ),
            HelpItem(
                "A distanza",
                "In Sincronizza tocca “Condividi aggiornamento” e mandalo su WhatsApp: chi lo apre unisce le tue spese " +
                    "alle sue. Se l'evento è grande diventa un file .msync, da aprire con Moneysplit."
            ),
            HelpItem(
                "Modifiche contemporanee",
                "Spese diverse non si perdono mai. Se due persone modificano la stessa spesa prima di sincronizzarsi, " +
                    "resta l'ultima modifica. Una spesa cancellata non ricompare."
            )
        )
    ),
    HelpSection(
        "Chi non ha l'app",
        listOf(
            HelpItem(
                "Vicino a te: ospite",
                "Menu ⋮ del dettaglio evento → “Fai inserire a un ospite”. L'ospite si collega alla tua Wi-Fi o al tuo hotspot, " +
                    "inquadra il QR con la fotocamera e inserisce le spese dal browser: entrano subito. " +
                    "Tieni aperta la schermata (massimo 30 minuti)."
            ),
            HelpItem(
                "A distanza: pagina web",
                "Mandagli l'invito: lo apre nel browser (anche iPhone), sceglie chi è e inserisce le spese. La pagina crea un " +
                    "link da mandarti su WhatsApp: toccalo e la spesa entra nell'evento. Per fargli vedere i saldi " +
                    "mandagli “Condividi aggiornamento”."
            ),
            HelpItem(
                "Valute dal web",
                "Se l'ospite inserisce una spesa in valuta estera, la converte il tuo telefono quando la importi, con il " +
                    "cambio del giorno. Se manca il cambio, aggiornalo in Impostazioni e riapri il link."
            )
        )
    ),
    HelpSection(
        "Dati e backup",
        listOf(
            HelpItem(
                "Dove sono i dati",
                "Nessun server: ogni telefono ha la sua copia degli eventi. Tra telefoni e nei link i dati viaggiano cifrati " +
                    "con la chiave dell'evento, che hanno solo gli invitati. L'unica connessione a internet dell'app " +
                    "scarica i cambi BCE."
            ),
            HelpItem(
                "Backup e cambio telefono",
                "Impostazioni → Backup → “Crea backup”: un file .msbak protetto da password con tutti gli eventi. " +
                    "Sul nuovo telefono: “Ripristina”. Il ripristino unisce il backup ai dati presenti, senza cancellare nulla. " +
                    "Senza la password il backup non si apre."
            ),
            HelpItem(
                "Togliere un evento",
                "Menu ⋮ → “Togli dal telefono” lo rimuove solo da questo telefono; gli altri lo tengono. " +
                    "Per rientrare serve di nuovo l'invito (o un backup)."
            )
        )
    )
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpScreen(onBack: () -> Unit) {
    var open by rememberSaveable { mutableStateOf("") }
    Scaffold(
        containerColor = BrandColors.Bg,
        topBar = {
            TopAppBar(
                title = { Text("Guida", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BrandColors.Bg)
            )
        }
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(HELP) { section ->
                SectionTitle(section.title)
                Panel {
                    Column {
                        section.items.forEachIndexed { i, item ->
                            val key = section.title + "/" + item.title
                            val expanded = open == key
                            if (i > 0) HorizontalDivider(color = BrandColors.Border)
                            Column(
                                Modifier.fillMaxWidth().clickable { open = if (expanded) "" else key }
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(item.title, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                    Icon(
                                        if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                        contentDescription = null, tint = BrandColors.TextMuted, modifier = Modifier.size(20.dp)
                                    )
                                }
                                if (expanded) {
                                    Text(
                                        item.body, fontSize = 14.sp, color = BrandColors.TextSecondary,
                                        modifier = Modifier.padding(top = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            item {
                Text(
                    "Moneysplit ${BuildConfig.VERSION_NAME} · guida completa e codice: github.com/devid2g/moneysplit",
                    fontSize = 12.sp, color = BrandColors.TextMuted, modifier = Modifier.padding(top = 12.dp)
                )
            }
        }
    }
}
