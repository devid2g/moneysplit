# Moneysplit

App Android per dividere le spese di cene, gite ed eventi anche di più giorni tra amici.
Local-first: nessun server, i dati restano sui telefoni dei partecipanti e si sincronizzano
quando i telefoni sono vicini (Wi-Fi o hotspot) o tramite link.

> Stato: **1.0.0-dev** — in sviluppo. Specifica in [`docs/SPEC.md`](docs/SPEC.md).

## Funzioni previste (1.0)

- Eventi di uno o più giorni con partecipanti tutti alla pari
- Spese divise in parti uguali tra i partecipanti scelti, conguaglio con trasferimenti minimi
- Più valute, convertite subito nella valuta dell'evento (cambi BCE)
- Invito con QR/link; sync peer-to-peer cifrata tra i telefoni
- Chi non ha Android inserisce spese da una pagina web (dal telefono vicino o via link WhatsApp)
- Backup cifrato, OCR degli scontrini

## Struttura

| Cartella | Contenuto |
|----------|-----------|
| `core/` | Logica pura Kotlin/JVM (divisione, conguaglio, valute, cifratura, sync) con unit test |
| `app/` | App Android (Jetpack Compose, Material 3) |
| `web/` | Pagina per chi non ha l'app |
| `tools/icon/` | Generatore dell'icona |
| `docs/` | Specifica e documentazione |

## Build

```bash
./gradlew :core:test testDebugUnitTest assembleDebug
```
Requisiti: JDK 17, Android SDK (platform 37, build-tools 37.0.0). Ogni push compila su GitHub
Actions e allega l'APK debug (`moneysplit-debug-apk`).

La build **release** richiede `keystore.properties` (vedi `keystore.properties.example`) e il
relativo keystore, che non sono nel repo.

## Icona

```bash
python3 tools/icon/make_icon.py      # icona ufficiale AB: risorse vettoriali adattive
node tools/icon/render_png.js       # PNG per Android 7.x (richiede Playwright)
```

## Licenza

MIT, vedi [`LICENSE`](LICENSE).
