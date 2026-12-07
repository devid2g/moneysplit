# Guida di Moneysplit

Moneysplit divide le spese di cene, gite e weekend tra amici. Non ci sono account né server:
ogni telefono ha la sua copia dell'evento e i telefoni si allineano tra loro.
La stessa guida, in breve, è nell'app: **Impostazioni → Guida**.

## 1. Installazione

Moneysplit non è sul Play Store: si installa l'APK (in beta: l'APK di prova della GitHub Action).
Android chiede di consentire l'installazione da quella fonte (browser o app File).

## 2. Creare un evento

1. **Eventi → Nuovo evento**: nome, data di inizio e, per gli eventi di più giorni, di fine.
2. **Valuta base**: quella in cui si fanno i conti. Non si cambia dopo.
3. **Partecipanti**, indicando chi sei tu (per vedere il tuo saldo).

## 3. Spese e saldi

- **Spesa**: importo, valuta, descrizione, data, chi ha pagato, tra chi dividere (tutti di default).
  Divisione in parti uguali; il centesimo di resto ruota tra i partecipanti.
- **Valute estere**: convertite subito con il cambio BCE del giorno (scaricato quando c'è
  internet, modificabile). L'importo convertito resta fisso.
- **Data fuori dall'evento**: accettata con un avviso (es. la spesa del giorno prima).
- **Saldi**: quanto ognuno deve dare o ricevere e i trasferimenti minimi. **Segna come pagato**
  registra il rimborso.
- **Persone**: aggiungi o rinomina; si elimina solo chi non compare in nessuna spesa.

## 4. Invitare

Icona **QR** nel dettaglio evento:
- chi è vicino inquadra il QR con Moneysplit (**Unisciti** nella schermata Eventi) o con la fotocamera;
- a distanza: **Condividi link** su WhatsApp → chi lo apre tocca **Apri in Moneysplit**.

Poi sceglie chi è. L'invito dà accesso completo all'evento: mandalo solo ai partecipanti.
Se aggiungi persone, rimanda l'invito (contiene l'elenco aggiornato).

## 5. Sincronizzare

| Situazione | Cosa fare |
|------------|-----------|
| Stessa Wi-Fi o hotspot di uno di voi | Niente: con l'app aperta lo scambio è automatico, anche dopo ogni modifica. Non serve internet. |
| Non vi trovate (hotel, uffici, certi hotspot) | **Sincronizza → Mostra il mio QR** su un telefono, **Inquadra** sull'altro. |
| Siete lontani | **Sincronizza → Condividi aggiornamento** su WhatsApp. Chi lo apre unisce le spese. Evento grande: arriva un file `.msync`, da aprire con Moneysplit o con **Importa file .msync**. |

- Le spese passano di telefono in telefono: se A si allinea con B e poi B con C, C ha anche le spese di A.
- Spese diverse non si perdono mai; se due persone modificano **la stessa** spesa prima di
  allinearsi, resta l'ultima modifica. Una spesa cancellata non ricompare.
- La sincronizzazione funziona solo con l'app aperta (nessun servizio in background).

## 6. Chi non ha l'app (anche iPhone)

### Vicino a te
1. Collegalo alla tua Wi-Fi o al tuo hotspot.
2. Menu **⋮ → Fai inserire a un ospite**: appare un QR.
3. Lo inquadra con la fotocamera, sceglie chi è (o **Non sono in elenco**) e inserisce le spese:
   entrano subito nel tuo telefono. La schermata va tenuta aperta (massimo 30 minuti).

### A distanza
1. Mandagli l'invito: lo apre nel browser, sceglie chi è.
2. Inserisce una spesa → **Invia con WhatsApp** a chi ha l'app → chi la riceve tocca il link e
   **Apri in Moneysplit**: la spesa entra nell'evento (una volta sola, anche se il link viene aperto due volte).
3. Per mostrargli spese e saldi mandagli **Condividi aggiornamento**: la pagina li calcola come l'app.
   Le sue spese restano "in attesa" finché non compaiono in un aggiornamento.

Note:
- spese in valuta estera dal web: le converte il telefono che le importa, con il cambio del giorno;
  se manca, **Impostazioni → Aggiorna ora** e riapri il link;
- dal web si possono solo aggiungere spese: modifiche e cancellazioni le fa chi ha l'app;
- la pagina funziona anche offline dopo la prima apertura; su iPhone Safari può cancellarne i dati
  se non la apri per 7 giorni: basta riaprire l'invito.

## 7. Backup e cambio telefono

- **Impostazioni → Backup → Crea backup**: password (almeno 6 caratteri, due volte) e scegli dove
  salvare il file `.msbak` (Drive, Download, PC…). Contiene tutti gli eventi con le loro chiavi.
- **Ripristina**: scegli il file e inserisci la password. Il ripristino **unisce** il backup ai dati
  del telefono: non cancella nulla e riporta gli eventi mancanti.
- Senza password il backup non si apre e non c'è modo di recuperarla.
- In alternativa, su un telefono nuovo basta farsi rimandare l'invito e sincronizzarsi con gli altri.

## 8. Privacy

- Nessun account, nessun server con i tuoi dati. L'unica connessione a internet dell'app scarica i cambi BCE.
- Tra telefoni, nei link e nei file i dati sono cifrati con la chiave dell'evento, che hanno solo gli invitati.
- La pagina web non manda a nessun server il contenuto dei link (resta nel browser).
- Il modulo per l'ospite usa la rete locale senza cifratura HTTPS: è protetto da un codice casuale
  nel QR e dalla password della Wi-Fi/hotspot, e si chiude uscendo dalla schermata.

## 9. Problemi frequenti

| Problema | Soluzione |
|----------|-----------|
| I telefoni non si vedono | Stessa rete? App aperta su entrambi? Prova **Mostra il mio QR / Inquadra**. |
| "Evento che non hai su questo telefono" | Serve prima l'invito di quell'evento. |
| "Manca il cambio" importando una spesa dal web | **Impostazioni → Aggiorna ora** con internet, poi riapri il link. |
| L'ospite non apre la pagina del QR | Deve essere sulla tua stessa Wi-Fi o sul tuo hotspot, non sulla rete mobile. |
| "Accesso scaduto" sulla pagina dell'ospite | Riapri **Fai inserire a un ospite** e fai inquadrare il nuovo QR. |
| Backup: "Password errata" | Serve la password usata per crearlo; non è recuperabile. |
