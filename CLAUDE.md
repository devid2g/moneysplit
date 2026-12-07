# CLAUDE.md — Moneysplit

Istruzioni di progetto per Claude Code. Rispondi in italiano.

## Progetto

App Android per dividere le spese di cene, gite ed eventi (anche di più giorni) tra amici.
**Local-first**: nessun server dati, tutto resta sui telefoni dei partecipanti.
Derivata da BilancioFamiglia (`devid2g/bilancio-famiglia`, cartella `native-android/`).
Versione attuale `1.0.0-beta` (`versionCode = 1`, applicationId `com.moneysplit.app`).
APK personale firmato, non su Play Store.

Specifica approvata: `docs/SPEC.md` (decisioni, modello dati, sync, flussi QR/link, scaletta).
Manuale utente: `docs/GUIDA.md`, riassunto nell'app in `HelpScreen.kt` (aggiornarli insieme).
Aggiornali quando cambiano funzionalità o decisioni.

## Struttura

- `core/` — modulo **Kotlin/JVM puro** (package `com.moneysplit.core`): divisione spese,
  conguaglio, valute, cifratura, merge della sync, codifica link. Nessuna dipendenza Android.
- `app/` — modulo Android (package `com.moneysplit.app`): Kotlin + Jetpack Compose Material 3,
  dipende da `:core`. `ui/theme`, `ui/components`, `ui/screens`.
- `web/` — pagina HTML/JS per chi non ha l'app (servita dal telefono e da GitHub Pages), moduli ES
  senza dipendenze; cifratura e saldi identici a `:core`, verificati con `web/test/crypto-vectors.json`.
- `tools/icon/` — generatore dell'icona (`make_icon.py` + `render_png.js`): l'icona si cambia
  lì, mai modificando a mano le risorse generate.
- `.github/workflows/android.yml` — CI: test `:core` + test `:app` + `assembleDebug`, APK come artifact.

## Stack

Kotlin 2.2.10, AGP 9.2.1, Gradle 9.4.1, Compose BOM 2025.05.00, Material 3, Coroutines,
Kotlinx Serialization, ML Kit Text Recognition, Play Services Code Scanner, ZXing, Coil.
`minSdk 24`, `targetSdk 36`, `compileSdk 37`. JDK 17.

## Build e test

Windows PowerShell:
```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat :core:test testDebugUnitTest assembleRelease --no-daemon
```
Senza Android SDK (es. sessione cloud): `./gradlew -p tools/core-only :core:test` compila e testa solo `:core`;
la build Android la verifica la GitHub Action. Pagina web: `node --test web/test/*.test.mjs`.
Esegui i test prima di dichiarare un task concluso.
La release fallisce se manca `keystore.properties` (niente fallback sulla firma debug).

## Regole architetturali (non cambiarle senza chiedere)

- **Niente backend**: dati in un file vault locale (scrittura atomica + `.bak`). Unica chiamata di
  rete esterna: cambi valuta BCE.
- **Logica in `:core`**: tutto ciò che non richiede Android va in `:core`, con unit test.
- **Importi**: sempre centesimi `Long`; cambi come `rateNanos: Long` (scala 1e9, precisione sufficiente anche per IDR/KRW); arrotondamento half-even.
- **Determinismo**: divisioni, conguaglio e merge devono dare lo stesso risultato su ogni
  telefono (seed = id spesa, tie-break per id). Orari confrontati con `Timestamps`, mai come stringhe.
- **Cifratura**: segreto per evento a 128 bit, chiavi `HKDF` per uso, payload `AES-256-GCM` versionati;
  il segreto non entra mai nei payload di sync. Backup `.msbak` con passphrase (`BackupCrypto`, magic `MSENC1`).
- **Sync**: peer-to-peer tra N telefoni, merge LWW per record (versione → orario → deviceId) + tombstone;
  solo con app aperta (niente servizi in background in 1.0). Nearby Connections rimandato a 1.1.
- **Partecipanti tutti alla pari**: nessun amministratore.
- **UI**: solo tema chiaro, stringhe italiane direttamente in Kotlin, orari nel fuso locale
  (`dd/MM HH:mm`), switch con `BrandSwitch`.

## File sensibili — mai committare né leggere in output

`release.keystore`, `keystore.properties`, `local.properties`, backup `*.msbak`, file `*.msync`.
Unica chiave nel repo: `app/debug.keystore` (debug, password pubblica `android`).

## Git

- `main`: ultima versione stabile. Un branch per passo della scaletta (`feat/...`), unito a `main` con CI verde.
- Commit in stile conventional con versione: `feat(v1.0.0): ...`, `fix(v1.0.0): ...`.

## Modo di lavorare

L'utente è un ingegnere dell'automazione con basi di programmazione: niente spiegazioni elementari,
le chiede lui se servono. Prima di procedere su un compito: analizza la richiesta, fai le domande
sui punti da decidere e proponi una scaletta dei passi.
