# partybox-sim — simulatori degli Arduino

Due CLI Node che si comportano come le schede reali secondo il contratto MQTT di
[`../PROJECT_SPECS.md`](../PROJECT_SPECS.md) §4–§5. Servono finché gli Arduino non ci sono
(o finché il firmware non è migrato al contratto). Ogni cambio di stato viene loggato
insieme al **colore teorico del LED** della scheda.

```bash
npm install
npm run reader            # A1, lettore NFC
npm run sensor            # A2, etilometro
```

Entrambi dichiarano la propria presenza (PROJECT_SPECS §4.3): `{"online": true}` retained alla
connessione, Last Will `{"online": false}` se il processo muore, `false` esplicito con `quit`.

Opzioni: `--url mqtt://host:1883` (o `MQTT_URL`), reader `--card <uid>` (card di default),
sensor `--warmup <s>` (default 5) e `--duration <s>` (durata del soffio simulato, default 4: deve
superare i 3 s richiesti). `NO_COLOR=1` per log senza colori.
Serve il broker di `../compose.yaml` e, per avere risposte, il backend avviato.

## A1 — lettore NFC (`nfc-reader.js`)

Segue lo status retained `alcolbox/nfc/status`. Allo scan pubblica su `nfc/scan` (IDLE o BUSY:
il BE risponde `BUSY`) oppure su `nfc/signup` con il `request_id` (SIGNUP); senza connessione o
senza status la card è ignorata. Il display OLED è loggato come `OLED <schermata> │ …`, con i
codici di [`NFC_SPECS.md`](../partybox-ard/nfcscanner/NFC_SPECS.md) §7.

Comandi: `scan [uid]` · `<uid>` (una riga qualsiasi è uno scan) · `random` (card sconosciuta) ·
`cards` · `status` · `help` · `quit`.

| Situazione | LED | Display |
|------------|-----|---------|
| Nessuna connessione al broker | 🟠 ARANCIONE | — |
| Connesso, status non ancora ricevuto | 🩵 CIANO | — |
| `IDLE` — pronto per il login | 🟢 VERDE | `S-IDLE` |
| `SIGNUP` — avvicina la card da registrare | 🔵 BLU | `S-SIGNUP`: nome e countdown |
| `BUSY` — misura in corso | 🟡 GIALLO | `S-MEASURING`: nome |
| Feedback `OK` (login) | 3 lampi 🟢 VERDI | `S-MEASURING`: nome |
| Feedback `REGISTERED` | 3 lampi 🟢 VERDI | `S-REGISTERED`: nome |
| Feedback `CANCELLED` | nessun esito | `S-CANCELLED`: nome |
| Feedback `MEASURED` | 3 lampi 🟢 VERDI | `S-RESULT`: nome, mg/l e posizione in classifica |
| Feedback `ERROR` (`card_unknown`, `already_registered`, `expired`, `measure_failed`, `sensor_not_ready`, `error`) | 3 lampi 🔴 ROSSI | schermata dell'errore |
| Feedback `BUSY` | 3 lampi 🟠 ARANCIONI | `S-BUSY` |
| Card avvicinata senza connessione o senza status | 3 lampi 🔴 ROSSI | `S-OFFLINE` |

## A2 — etilometro (`ethanol-sensor.js`)

Come il firmware descritto in [`ETH_SPECS.md`](../partybox-ard/ethsensor/ETH_SPECS.md): su
`alcolbox/measure/request` (con `name` ed `expires_in_s`) parte subito il campionamento (campione ogni
100 ms, media mobile su 8) con il timeout deciso dal backend. Il soffio è valido quando la media resta
sopra linea di base + 150 mV per 3 s di fila: allora pubblica il massimo su `alcolbox/measure/result`
con la linea di base (`baseline_mv`, letta in aria pulita ogni minuto). **Senza soffio completo entro il
timeout non pubblica nulla.** L'esito arriva su `alcolbox/sensor/feedback`; senza esito entro 5 s dalla
fine chiude da solo con i lampi rossi. La presenza dichiara `ready: false` durante il riscaldamento e
`ready: true` dopo: nel frattempo il backend rifiuta i login. Una richiesta durante una misura viene
ignorata; uno status `IDLE` durante il campionamento lo interrompe senza risultato. Il picco è casuale,
oppure fissato con `value`.

Comandi: `value <mV>` · `random` · `mode normal|noreply|invalid|noblow|short` · `status` · `help` · `quit`.

| Modalità | Effetto, per testare il backend |
|----------|-----------------------------------|
| `normal` | soffio valido, risultato dopo 3 s sopra soglia → `MEASURED` |
| `noreply` | soffio valido ma risultato non inviato → timeout del BE (30 s), `ERROR measure_failed` |
| `invalid` | invia 5000 mV → il BE scarta (`invalid_value`), `ERROR measure_failed` |
| `noblow` | l'utente non soffia → nessun risultato, timeout del BE, `ERROR measure_failed` |
| `short` | soffi da 1,5 s, mai abbastanza lunghi → timeout del BE, `ERROR measure_failed` |

| Situazione | LED |
|------------|-----|
| Nessuna connessione al broker | 🟠 ARANCIONE |
| Riscaldamento del sensore | 🟣 VIOLA |
| Connesso, status non ancora ricevuto | 🩵 CIANO |
| `IDLE` | 🟢 VERDE |
| Misura, sotto soglia ("soffia!") | 🔵 BLU |
| Misura, sopra soglia (soffio in corso) | 🟠 ARANCIONE |
| Esito `MEASURED` | 3 lampi 🟢 VERDI, poi 🟢 VERDE |
| Esito `ERROR`, o nessun esito entro 5 s | 3 lampi 🔴 ROSSI, poi 🟢 VERDE |

Colori come in [`PROJECT_SPECS.md`](../PROJECT_SPECS.md) §4.5: il LED vero respira sempre nel colore
dello stato, un esito sono 3 lampi veloci (750 ms). Il simulatore non è collegato al WiFi, quindi
"disconnesso" vuol dire broker non raggiungibile (`MQTT_CONNECTING`, arancione).
