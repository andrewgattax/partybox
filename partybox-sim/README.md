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
il BE risponde `BUSY`) oppure su `nfc/signup` con il `request_id` (SIGNUP).

Comandi: `scan [uid]` · `<uid>` (una riga qualsiasi è uno scan) · `random` (card sconosciuta) ·
`cards` · `status` · `help` · `quit`.

| Situazione | LED |
|------------|-----|
| Nessuna connessione al broker | 🔴 ROSSO lampeggiante |
| Connesso, status non ancora ricevuto | 🟡 GIALLO lampeggiante |
| `IDLE` — pronto per il login | 🟢 VERDE fisso |
| `SIGNUP` — avvicina la card da registrare (countdown sul display) | 🔵 BLU lampeggiante |
| `BUSY` — misura in corso | 🟡 GIALLO fisso |
| Feedback `OK` (nome sul display) | 🟢 VERDE lampeggio veloce, 1.5 s |
| Feedback `ERROR` (`card_unknown`, `already_registered`, `expired`, `error`) | 🔴 ROSSO fisso, 1.5 s |
| Feedback `BUSY` | 🟠 ARANCIONE lampeggio veloce, 1.5 s |

## A2 — etilometro (`ethanol-sensor.js`)

Come il firmware di `partybox-ard/ethsensor`: su `alcolbox/measure/request` misura per 3 s (campione
ogni 100 ms, media mobile su 8, massimo), poi pubblica `alcolbox/measure/result`. Una richiesta
durante una misura viene ignorata. Il picco è casuale, oppure fissato con `value`.

Comandi: `value <mV>` · `random` · `mode normal|noreply|invalid|slow` · `status` · `help` · `quit`.

| Modalità | Effetto, per testare il backend |
|----------|-----------------------------------|
| `normal` | risultato dopo la misura |
| `noreply` | misura ma non risponde → timeout del BE (15 s), `measure_failed` |
| `invalid` | invia 5000 mV → il BE scarta (`invalid_value`) |
| `slow` | misura di 20 s → il risultato arriva dopo il timeout ed è scartato |

| Situazione | LED |
|------------|-----|
| Nessuna connessione al broker | 🔴 ROSSO lampeggiante |
| Riscaldamento del sensore | 🟡 GIALLO lampeggiante |
| Connesso, status non ancora ricevuto | 🟡 GIALLO fisso |
| `IDLE` | 🟢 VERDE fisso |
| `MEASURING` — "Nome Cognome: soffia!" sul display | 🔵 BLU fisso |
| Campionamento in corso | 🔵 BLU lampeggiante |
| Risultato inviato | 🟢 VERDE lampeggio veloce, 1.5 s |

I colori sono una proposta per il firmware reale (un LED RGB per scheda).
