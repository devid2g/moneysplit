# Moneysplit

App Android per dividere le spese di cene, gite ed eventi anche di più giorni tra amici.
Local-first: nessun server, i dati restano sui telefoni dei partecipanti e si sincronizzano
quando i telefoni sono vicini (Wi-Fi o hotspot) o tramite link. Chi non ha l'app usa una pagina web.

> Stato: **1.0.0-beta** — in prova. Manuale utente: [`docs/GUIDA.md`](docs/GUIDA.md).
> Specifica e decisioni: [`docs/SPEC.md`](docs/SPEC.md).

## Funzioni

- Eventi di uno o più giorni, partecipanti tutti alla pari
- Spese divise in parti uguali, saldi e trasferimenti minimi, "Segna come pagato"
- Più valute, convertite subito nella valuta dell'evento (cambi BCE, modificabili)
- Invito con QR o link (pagina su GitHub Pages con "Apri in Moneysplit")
- Sync peer-to-peer cifrata tra N telefoni: automatica in Wi-Fi/hotspot con l'app aperta,
  QR di ripiego, aggiornamento a distanza con link `#s=` o file `.msync`
- Chi non ha l'app: modulo locale servito dal telefono (QR, 30 minuti) oppure pagina web a distanza
  (spese mandate con link `#e=`, saldi letti dagli aggiornamenti), anche offline
- Backup completo cifrato `.msbak` con password; il ripristino unisce senza cancellare

## Struttura

| Cartella | Contenuto |
|----------|-----------|
| `core/` | Logica Kotlin/JVM pura con unit test: divisione, saldi, valute, cifratura, fusione della sync, protocollo LAN, server per l'ospite, backup |
| `app/` | App Android (Jetpack Compose, Material 3): UI, NSD, server, importazioni |
| `web/` | Pagina per chi non ha l'app (moduli ES senza dipendenze, test con Node) |
| `tools/icon/` | Generatore dell'icona |
| `tools/core-only/` | Build ridotta per testare `:core` senza Android SDK |
| `docs/` | Specifica e guida utente |

## Build e test

```bash
./gradlew :core:test testDebugUnitTest assembleDebug   # tutto (serve Android SDK)
./gradlew -p tools/core-only :core:test                 # solo :core, senza SDK
node --test web/test/*.test.mjs                         # pagina web
```
Requisiti: JDK 17, Android SDK (platform 37, build-tools 37.0.0), Node 18+ per i test web.

Ogni push compila su GitHub Actions (test `:core` + web + app) e allega l'APK debug
(`moneysplit-debug-apk`). Il push su `main` pubblica anche la pagina su GitHub Pages
(`https://devid2g.github.io/moneysplit/`).

La build **release** richiede `keystore.properties` (vedi `keystore.properties.example`) e il
relativo keystore, che non sono nel repo: senza, la build si ferma.

### Vettori condivisi Kotlin ↔ JS

`web/test/crypto-vectors.json` garantisce che pagina e app usino le stesse chiavi, la stessa
cifratura e gli stessi saldi. Se cambia il formato:

```bash
MS_WRITE_VECTORS=1 ./gradlew -p tools/core-only :core:test --tests '*WebTests*' --rerun --no-daemon
```
poi rigenera `js_expense_url` con la pagina (vedi `core/.../WebTests.kt`) e riesegui i test.

## Sicurezza in breve

- Segreto per evento (128 bit) condiviso solo con l'invito; chiavi HKDF separate per sync, link e tag.
- Sync, link `#s=`/`#e=` e file `.msync`: AES-256-GCM con AAD = id evento. In rete si annuncia solo un tag.
- Modulo locale per l'ospite: HTTP in rete locale con token casuale, attivo solo con la schermata aperta.
- Backup `.msbak`: PBKDF2 (100.000 iterazioni) + AES-256-GCM.

## Icona

```bash
python3 tools/icon/make_icon.py      # icona ufficiale AB: risorse vettoriali adattive
node tools/icon/render_png.js       # PNG per Android 7.x (richiede Playwright)
```

## Licenza

MIT, vedi [`LICENSE`](LICENSE).
