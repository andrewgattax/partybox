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
sensor `--warmup <s>` (default 5) e `--duration <s>` (default 3). `NO_COLOR=1` per log senza colori.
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
| Nessuna connessione al broker | 🔴 ROSSO veloce | — |
| Connesso, status non ancora ricevuto | 🟡 GIALLO lento | — |
| `IDLE` — pronto per il login | 🟢 VERDE fisso | `S-IDLE` |
| `SIGNUP` — avvicina la card da registrare | 🔵 BLU lento | `S-SIGNUP`: nome e countdown |
| `BUSY` — misura in corso | 🟡 GIALLO fisso | `S-MEASURING`: nome |
| Feedback `OK` (login) | 🟢 VERDE veloce, 1.5 s | `S-MEASURING`: nome |
| Feedback `REGISTERED` | 🟢 VERDE veloce, 1.5 s | `S-REGISTERED`: nome |
| Feedback `CANCELLED` | nessun esito | `S-CANCELLED`: nome |
| Feedback `MEASURED` | 🟢 VERDE veloce, 1.5 s | `S-RESULT`: nome e mg/l |
| Feedback `ERROR` (`card_unknown`, `already_registered`, `expired`, `measure_failed`, `error`) | 🔴 ROSSO fisso, 1.5 s | schermata dell'errore |
| Feedback `BUSY` | 🟠 ARANCIONE veloce, 1.5 s | `S-BUSY` |

## A2 — etilometro (`ethanol-sensor.js`)

Come il firmware di `partybox-ard/ethsensor`: su `alcolbox/measure/request` misura per 3 s (campione
ogni 100 ms, media mobile su 8, massimo), poi pubblica `alcolbox/measure/result`. Una richiesta
durante una misura o durante il riscaldamento viene ignorata; uno status `IDLE` durante il
campionamento lo interrompe senza risultato ([`ETH_SPECS.md`](../partybox-ard/ethsensor/ETH_SPECS.md)). Il picco è casuale, oppure fissato con `value`.

Comandi: `value <mV>` · `random` · `mode normal|noreply|invalid|slow` · `status` · `help` · `quit`.

| Modalità | Effetto, per testare il backend |
|----------|-----------------------------------|
| `normal` | risultato dopo la misura |
| `noreply` | misura ma non risponde → timeout del BE (15 s), `measure_failed` |
| `invalid` | invia 5000 mV → il BE scarta (`invalid_value`) |
| `slow` | misura di 20 s → il risultato arriva dopo il timeout ed è scartato |

| Situazione | LED |
|------------|-----|
| Nessuna connessione al broker | 🔴 ROSSO veloce |
| Riscaldamento del sensore | 🟣 VIOLA lento |
| Connesso, status non ancora ricevuto | 🟡 GIALLO lento |
| `IDLE` | 🟢 VERDE fisso |
| `MEASURING` — "Nome Cognome: soffia!" | 🔵 BLU fisso |
| Campionamento in corso | 🔵 BLU veloce |
| Risultato inviato | 🟢 VERDE veloce, 1.5 s |
| Pubblicazione fallita | 🔴 ROSSO fisso, 1.5 s |

Segnali e pattern (lento 1 Hz, veloce 4 Hz) come in [`PROJECT_SPECS.md`](../PROJECT_SPECS.md) §4.5.
