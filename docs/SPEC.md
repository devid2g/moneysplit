# Moneysplit — Specifica v1.0 (approvata)

App Android per dividere le spese di cene, gite ed eventi anche di più giorni tra amici.
Derivata da BilancioFamiglia `2.2.6-local` (`native-android/`), di cui riusa infrastruttura
e filosofia **local-first**: nessun server dati, tutto resta sui telefoni dei partecipanti.

---

## 1. Decisioni prese

| # | Tema | Decisione |
|---|------|-----------|
| 1 | Scopo | Solo spese condivise e conguaglio (niente programma, menu, inviti/RSVP) |
| 2 | Utenti | Tutti i partecipanti possono avere l'app; sync tra **N telefoni** |
| 3 | Divisione | Semplice: **parti uguali** tra i partecipanti scelti per ogni spesa |
| 4 | Forma | App separata, nuovo repo `devid2g/moneysplit` |
| 5 | Sync | **A1** peer-to-peer locale (LAN/hotspot + Nearby), nessun backend |
| 6 | Chi non ha Android | **B1** modulo web servito dal telefono (Wi-Fi/hotspot) **+ link via WhatsApp** (pagina statica GitHub Pages), entrambi in 1.0 |
| 7 | Valute | Multi-valuta convertita subito nella valuta base dell'evento (default €); cambio BCE scaricato quando c'è rete, modificabile a mano |
| 8 | Ruoli | Tutti alla pari, nessun amministratore |
| 9 | Identità | Nome **Moneysplit**, `applicationId = com.moneysplit.app`, stile grafico come BilancioFamiglia (tema chiaro), icona definitiva da `tools/icon/` |
| 10 | Repo | `devid2g/moneysplit` pubblico; pagina web su GitHub Pages dallo stesso repo |
| 11 | Valuta base | Scelta alla creazione dell'evento, poi non modificabile |
| 12 | Quando si sincronizza | Con app aperta (qualunque schermata), automatico per tutti gli eventi in comune; nessun servizio in background in 1.0 |
| 13 | Nearby Connections | Rimandato alla **1.1** (l'hotspot copre il caso senza Wi-Fi) |
| 14 | Struttura | Modulo `:core` Kotlin/JVM puro (logica + test) e modulo `:app` Android; build Android verificata da GitHub Actions |
| 15 | Spese fuori date | Accettate, con avviso (es. spesa del giorno prima per la cena) |
| 16 | Scelta valuta | Tutte le valute BCE, con base e ultime usate in cima |
| 17 | Partecipanti | Eliminabili solo se non compaiono in nessuna spesa, altrimenti solo rinominabili |
| 18 | Aggiornamento a distanza | Link `#s=` / file `.msync` nel passo 6, insieme alla sync LAN |
| 19 | Fusione | Automatica, con avviso di cosa è cambiato; modifiche concorrenti alla stessa spesa: vince l'ultima |
| 20 | Ripiego | "Sincronizza con QR" (IP e porta) se la ricerca automatica non trova i vicini |

---

## 2. Riuso da BilancioFamiglia

| Origine | Uso in Moneysplit |
|---------|-------------------|
| `domain/Settlement.kt` | `splitEqualCents` (resto deterministico per seed = id spesa), calcolo saldi e trasferimenti minimi, generalizzato da "membri del nucleo" a "partecipanti dell'evento" |
| `data/VaultFileStore`, `VaultRepository.withVaultLock` | Salvataggio atomico `+ .bak`, lock unico sulle mutazioni |
| `domain/CoupleCrypto` | Schema `HKDF` + `AES-256-GCM` versionato, base32, ora **per evento** (`EventCrypto`) |
| `domain/LocalSyncEngine` | Merge LWW per record (versione → orario → tie-break) + tombstone, generalizzato a N dispositivi |
| `platform/LanSyncManager` | NSD + socket TCP per la sync in LAN; base per il server HTTP del modulo ospite |
| `BackupCrypto` / `BackupManager` | Backup cifrato con passphrase (estensione `.msbak`) |
| `LocalReceiptOcr`, `ReceiptParser` | Lettura importo dallo scontrino (facoltativa) |
| `Format`, `Timestamps`, `ui/theme`, `ui/components` (DateField, BrandSwitch, …) | Così come sono |

**Rimosso**: tasse/ENPAV, budget, ricorrenze, analisi/grafici, Google Drive, abbinamento di coppia,
Bluetooth classico + foreground service, allarmi finestra di sync, Wi-Fi di casa.

---

## 3. Modello dati

Importi **sempre in centesimi `Long`**; orari ISO-8601 UTC confrontati con `Timestamps`.
Ogni record sincronizzato ha `version: Long`, `updatedAt`, `updatedBy` (deviceId).

```kotlin
Event(
  id: String,               // UUID
  name: String,
  startDate: String,        // yyyy-MM-dd
  endDate: String?,         // null = evento di un giorno
  baseCurrency: String = "EUR",   // scelta alla creazione, poi non modificabile
  archived: Boolean = false,      // chiunque può archiviare/riaprire (sincronizzato)
  createdAt, updatedAt, updatedBy, version
)
// Segreto dell'evento (128 bit, base32): salvato a parte in EventKey(eventId, secret),
// mai dentro i payload di sync.

Participant(
  id, eventId,
  name: String,
  color: String,
  createdAt, updatedAt, updatedBy, version
)
// Nessun legame forte persona↔telefono: ogni telefono memorizza localmente
// "io sono il partecipante X" per l'evento (preferenza non sincronizzata).

Expense(
  id, eventId,
  kind: EXPENSE | TRANSFER,        // TRANSFER = rimborso registrato (da paidBy a un solo beneficiario)
  description: String,
  date: String,                    // yyyy-MM-dd
  paidBy: String,                  // participantId
  beneficiaries: List<String>,     // participantId tra cui dividere in parti uguali
  originalAmountCents: Long,
  originalCurrency: String,        // ISO 4217
  rateNanos: Long,                 // 1 unità originale = rateNanos/1e9 unità base (1_000_000_000 se stessa valuta)
  amountCents: Long,               // importo in valuta base, calcolato e congelato all'inserimento
  source: APP | WEB_LOCAL | WEB_LINK,
  createdAt, updatedAt, updatedBy, version
)
// Le foto scontrino restano solo sul telefono che le ha scattate (non sincronizzate).

Tombstone(id, kind, deletedAt)     // come BilancioFamiglia, conservati 365 giorni

EventVault(                        // un file per telefono con tutti gli eventi
  schemaVersion, deviceId, deviceName,
  events, participants, expenses, tombstones,
  eventKeys,                       // locale, mai sincronizzato
  myParticipant: Map<eventId, participantId>,
  rateCache: RateCache
)
```

**Regole**
- La quota di ogni beneficiario = `splitEqualCents(amountCents, beneficiaries, seed = expense.id)`:
  stesso risultato su tutti i telefoni.
- Saldo partecipante = pagato − quota dovuta (le `TRANSFER` contano come pagamento/incasso).
- Conguaglio suggerito: algoritmo greedy di `Settlement` (minimo numero di trasferimenti).
  "Segna come pagato" crea una `TRANSFER`.
- Un partecipante con spese/quote non può essere eliminato (solo rinominato).

---

## 4. Valute

- Valuta base per evento, default **EUR**.
- Cambi da BCE (`eurofxref-daily.xml`, base EUR; cambi incrociati se la base non è EUR),
  scaricati quando c'è rete e cache locale con data. Offline si usa l'ultimo cambio noto,
  con l'avviso "cambio del gg/MM".
- All'inserimento: importo + valuta → l'app propone il cambio, modificabile, e calcola subito
  `amountCents` (arrotondamento half-even al centesimo). Il cambio resta congelato sulla spesa;
  se si modifica l'importo originale si ricalcola con lo stesso cambio.
- Unica chiamata di rete dell'app oltre alla sync locale; non invia dati personali.

---

## 5. Ingresso in un evento (invito)

Il **QR / link d'invito** è uno solo per tutti:

```
https://devid2g.github.io/moneysplit/#j=<base64url(payload)>
payload = { v:1, id: eventId, k: secret, n: nome evento, b: valuta base,
            p: [ {id, n, c}… ] }      // istantanea dei partecipanti (versione 0: perde sempre al primo merge)
```

- Il frammento `#…` **non arriva mai al server** GitHub Pages.
- **Android con app**: la pagina mostra "Apri in Moneysplit" (link `intent://join?j=…` che apre
  `moneysplit://join?j=…` nell'app); in alternativa scansione del QR dall'app ("Unisciti").
  Nessuna verifica del dominio (App Links): richiederebbe un repo `devid2g.github.io`. L'app crea l'evento vuoto con la chiave e
  scarica i dati alla prima sync.
- **iPhone / senza app**: la pagina diventa il modulo web (§7.2) e salva la chiave nel browser.
- Chi ha il QR ha accesso all'evento (come un link di gruppo). Nessuna revoca in 1.0.

---

## 6. Sincronizzazione tra telefoni (A1)

### 6.1 Formato
- Chiave per evento: `HKDF-SHA256(secret, salt = eventId, info = "ms-sync-v1")`.
- Messaggio: `[versione=1][IV 12 byte][AES-256-GCM(JSON compresso)]`.
- Payload = stato completo dell'evento (evento, partecipanti, spese, tombstone).
  Un evento tipico (< 500 spese) sta sotto 100 KB: non servono delta in 1.0.
- Tag pubblico dell'evento = `HMAC(chiave, "tag")` troncato: si annuncia senza rivelare id/nome.

### 6.2 Merge (N dispositivi) — `SyncMerge`
- Per record: vince `version` più alta; a parità `updatedAt` più recente; a parità `updatedBy`
  maggiore (ordine lessicografico); a parità completa (es. due istantanee d'invito) il contenuto
  → **risultato identico su tutti i telefoni** indipendentemente dall'ordine degli scambi
  (fusione commutativa, associativa, idempotente: verificato con 5 telefoni e scambi casuali).
- Tombstone: uno per (tipo, id), con `deletedAt` più recente. Un record con tombstone sparisce se
  `deletedAt` ≥ `updatedAt`: una modifica fatta altrove *dopo* la cancellazione lo fa sopravvivere.
- Partecipante cancellato ma usato da una spesa che è sopravvissuta (aggiunta altrove nel frattempo): resta.
- "Io sono" (locale) decade se quel partecipante viene eliminato.
- Modifiche concorrenti alla **stessa** spesa: vince l'ultima, l'altra si perde (accettato in 1.0).
  Spese diverse non si perdono mai.
- Eventi archiviati: si sincronizzano come gli altri.

### 6.3 Trasporti
1. **LAN / hotspot** (`SyncProtocol`, `SyncServer` in `:core`; `LanSync` nell'app):
   - server TCP sulla porta 47321 (o una libera), annunciato con NSD `_moneysplit._tcp`
     (attributi: id e nome del telefono); ricerca degli altri con NSD;
   - scambio: Hello (id, nome, tag degli eventi) in entrambe le direzioni → il client invia gli
     eventi in comune cifrati → il server fonde e risponde con il suo stato già fuso → il client fonde.
     Alla fine i due telefoni hanno lo stesso stato. Eventi non in comune non escono mai;
   - si collega per primo il telefono con id minore (l'altro dopo 4 s se nessuno è arrivato);
   - dopo ogni modifica locale (pausa 1,5 s) nuovo scambio con tutti i vicini: passaparola.
2. **QR di ripiego** (reti che bloccano il multicast): `moneysplit://lan?d=<id>&h=<ip,…>&p=<porta>`;
   l'altro telefono lo inquadra e si collega direttamente. Nessun dato dell'evento nel QR.
3. **Nearby Connections** — *versione 1.1* (Play Services, strategia `P2P_CLUSTER`): Bluetooth/Wi-Fi
   diretto senza alcuna rete. Stesso protocollo sopra un canale diverso.
4. **Link / file** (a distanza): "Condividi aggiornamento" → link `#s=<tag>.<dati cifrati>` se
   ≤ 8000 caratteri, altrimenti file `.msync` con lo stesso testo, inviato via WhatsApp/altro.
   La pagina web mostra "Apri in Moneysplit" (`moneysplit://sync?s=…`); il file si apre con
   Moneysplit (o "Importa file .msync"). Chi non ha l'evento riceve "fatti mandare prima l'invito".

**Quando**: con l'app in primo piano (qualunque schermata), per tutti gli eventi in comune;
si ferma quando l'app va in background. Schermata "Sincronizza" (icona nel dettaglio evento):
telefoni vicini e ultimo scambio, "Sincronizza ora", QR di ripiego, aggiornamento a distanza.
Nessun servizio in background in 1.0.

---

## 7. Partecipanti senza app

### 7.1 Modulo locale (B1) — vicini
- Nell'app: "Fai inserire a un ospite" → avvia un server HTTP sul telefono e mostra il QR
  `http://<ip-locale>:<porta>/?t=<token>`.
- Funziona sulla stessa Wi-Fi o con l'iPhone collegato all'**hotspot** del telefono con l'app
  (nessun Wi-Fi esterno necessario, l'hotspot usa la rete mobile solo per internet).
- Pagina: scegli chi sei → inserisci spesa (importo, valuta, descrizione, diviso tra) → invia;
  vedi elenco spese e saldi. La spesa entra subito nel telefono con l'app (`source = WEB_LOCAL`).
- Token casuale valido finché la schermata è aperta (max 30 min); server fermato all'uscita.
- Nota: la pagina è HTTP in rete locale (niente certificati possibili su IP locale): la protezione
  è data da token + password della Wi-Fi/hotspot.
- **Via rete mobile diretta non è possibile** (CGNAT degli operatori): per la distanza c'è §7.2.

### 7.2 Pagina web statica (link via WhatsApp) — a distanza
- Pagina su GitHub Pages, solo HTML/JS, nessun dato sul server; funziona offline dopo la prima
  apertura.
- Aperto l'invito, l'iPhone tiene in `localStorage` chiave evento, partecipanti e ultimo riepilogo.
- **Inserire una spesa**: compila → la pagina genera `…/#e=<spesa cifrata>` → condividi (WhatsApp)
  a qualcuno con l'app → lui tocca il link → "Apri in Moneysplit" → importata (deduplicata per id,
  `source = WEB_LINK`).
- **Vedere i saldi**: dall'app "Invia riepilogo" → link `#r=<riepilogo cifrato>` (saldi,
  trasferimenti suggeriti, ultime spese) → la pagina lo mostra e lo memorizza.
- Stesso codice HTML/JS per §7.1 e §7.2 (cartella `web/`): in 7.1 il telefono lo serve dagli asset,
  in 7.2 lo serve GitHub Pages; la pagina capisce la modalità da come è stata aperta.

---

## 8. Schermate

Navigazione senza tab in basso (l'app ha un solo flusso):

1. **Eventi** — lista eventi attivi/archiviati (nome, date, totale, il mio saldo); FAB "Nuovo evento";
   azione "Unisciti con QR".
2. **Nuovo evento** — nome, date (inizio/fine facoltativa), valuta base, partecipanti, "io sono…".
3. **Dettaglio evento** — intestazione con totale e mio saldo; sezioni a schede:
   - **Spese**: elenco per giorno (utile negli eventi di più giorni), filtro per chi ha pagato.
   - **Saldi**: saldo per persona, trasferimenti suggeriti, "Segna come pagato".
   - **Persone**: partecipanti, aggiungi/rinomina, "io sono…".
   - Barra azioni: Sincronizza · Invita (QR/link) · Ospite locale · Condividi (riepilogo testo, link, file).
4. **Spesa (bottom sheet)** — importo, valuta + cambio, descrizione, data, pagato da, diviso tra
   (tutti selezionati di default), foto scontrino con OCR.
5. **Impostazioni** — nome del telefono, backup/ripristino cifrato, aggiorna cambi, guida, info versione.

---

## 9. Fuori scopo in 1.0

Nearby Connections (→ 1.1), programma/menu/RSVP, divisione a percentuale/importo/giorni, categorie e grafici, export CSV,
server/cloud, app iOS nativa, revoca dell'accesso a un evento, sync in background, foto
scontrino sincronizzate.

---

## 10. Test

- Unit: divisione e resto deterministico, saldi e conguaglio, conversione valuta e arrotondamenti,
  cifratura/decifratura e versioni, merge LWW con tombstone, **convergenza con 3–4 telefoni
  simulati e ordini di scambio casuali**, (de)codifica link invito/spesa/riepilogo.
- Web: test JS della codifica link compatibile con Kotlin (vettori di prova condivisi).
- Manuali: 2 Android + 1 iPhone su hotspot; link WhatsApp in entrambe le direzioni.

---

## 11. Scaletta di sviluppo

1. ~~Specifica~~ (questo documento) — approvata. Passi 2–5 completati.
2. Scheletro progetto: moduli `:core` + `:app`, package `com.moneysplit.*`, riuso dei pezzi di
   BilancioFamiglia (§2), icona, CI GitHub Actions, build debug + test verdi.
3. Dominio + persistenza (modello §3, valute §4) con unit test.
4. UI di base (§8) — app già usabile da un solo telefono.
5. Invito QR/link + cifratura per evento (§5, §6.1).
6. Sync LAN/hotspot + merge N dispositivi con test di convergenza, QR di ripiego,
   aggiornamento a distanza con link `#s=` / file `.msync` (§6.2, §6.3).
7. Modulo web: server locale (§7.1), spesa/riepilogo via link `#e=`/`#r=` (§7.2).
8. Backup, README/GUIDA, keystore dedicato, APK `1.0.0`.

---

## 12. Versione 1.1 (pianificata)

- Nearby Connections (§6.3.2).
