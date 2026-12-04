# NFC_SPECS — Arduino 1, lettore NFC

Specifiche del firmware di A1 (`partybox-ard/nfcscanner/`). Stati, segnali LED e contratto
MQTT vengono da [`PROJECT_SPECS.md`](../../PROJECT_SPECS.md) (sezioni 3, 4 e 5): questo file
dice **come A1 reagisce** a ogni evento, LED e display compresi. Se cambia il contratto si
aggiorna prima PROJECT_SPECS, poi questo file.

Legenda:
- **🆕**: dato o messaggio aggiunto al contratto per il display, non ancora implementato
  nel BE (PROJECT_SPECS 5, "Modifiche da implementare"); vedi 9 per il comportamento finché manca.
- **[proposal]**: proposta, da confermare.
- **DA COMPILARE**: dipende dall'hardware, ancora sconosciuto.

## 1. Ruolo

- Legge l'UID delle card NFC e lo pubblica su MQTT: `nfc/scan` per il login (che avvia una
  misura), `nfc/signup` durante una registrazione.
- Mostra lo stato del sistema con un LED, secondo gli status del BE.
- Mostra su un piccolo display OLED cosa sta succedendo (debug per l'operatore e per chi usa
  il lettore): registrazioni, login, misure, errori.
- Non decide niente: il BE è l'unica fonte di verità. A1 riflette status e feedback.

## 2. Hardware

| Componente | Modello | Interfaccia e pin | Libreria | Note |
|------------|---------|-------------------|----------|------|
| MCU | Arduino **Portenta H7**, core M7 | — | framework Arduino (mbed), PlatformIO `portenta_h7_m7` | WiFi integrato |
| Lettore NFC | DA COMPILARE | DA COMPILARE (SPI / I²C / UART?) | DA COMPILARE | Tipi di card supportati: DA COMPILARE |
| Display OLED | DA COMPILARE | DA COMPILARE (I²C / SPI?), indirizzo DA COMPILARE | DA COMPILARE | Risoluzione DA COMPILARE: le schermate di 7 sono pensate per poche righe brevi |
| LED di stato | DA COMPILARE | DA COMPILARE | — | Vedi la mappatura dei colori qui sotto |

**Mappatura dei segnali LED** (DA COMPILARE). PROJECT_SPECS 4.5 usa segnali logici (colore e
pattern). Qui si dirà come ottenerli con il LED reale:

| Segnale logico | Come si ottiene sull'hardware |
|----------------|-------------------------------|
| ⚪ BIANCO | DA COMPILARE (es. R+G+B accesi) |
| 🔴 ROSSO | DA COMPILARE |
| 🟠 ARANCIONE | DA COMPILARE (es. R pieno + G basso, serve PWM) |
| 🟡 GIALLO | DA COMPILARE |
| 🟢 VERDE | DA COMPILARE |
| 🔵 BLU | DA COMPILARE |

Se il LED non è RGB, i segnali vanno ridotti ai colori disponibili tenendo distinti almeno:
pronto, registrazione, occupato, errore e problema di connessione.

## 3. Configurazione (`include/config.h`)

Si parte da `include/config.example.h` (versionato) e lo si copia in `include/config.h`
(ignorato da git, contiene le credenziali WiFi). Tutti i parametri stanno lì:

| Gruppo | Costanti |
|--------|----------|
| WiFi | `WIFI_SSID`, `WIFI_PASSWORD` |
| MQTT | `MQTT_BROKER`, `MQTT_PORT`, `MQTT_CLIENT_ID` (unico sul broker), `MQTT_KEEPALIVE_S`, `MQTT_BUFFER_SIZE` |
| Topic | `TOPIC_NFC_SCAN`, `TOPIC_NFC_SIGNUP`, `TOPIC_NFC_STATUS`, `TOPIC_NFC_FEEDBACK`, `TOPIC_NFC_ONLINE` (già compilati, PROJECT_SPECS 5) |
| Tempi | `RETRY_DELAY_MS`, `BLINK_SLOW_MS`, `BLINK_FAST_MS`, `FEEDBACK_MS` (esito LED), `DISPLAY_FEEDBACK_MS`, `DISPLAY_RESULT_MS`, `SCAN_DEBOUNCE_MS`, `FEEDBACK_TIMEOUT_MS` |
| Debug | `SERIAL_BAUD`, `DEBUG_DISPLAY` |
| Hardware | pin di NFC, display e LED: DA COMPILARE (commentati nel file) |

## 4. Struttura del firmware

Come `ethsensor` (CLAUDE.md, "Convenzioni"): niente `delay()` lunghi nel `loop()`, tutto
non bloccante con `millis()`. Moduli proposti:

| Modulo | Cosa fa |
|--------|---------|
| `src/net/` | WiFi e MQTT: connessione e riconnessione non bloccanti, Last Will, iscrizioni, publish |
| `src/nfc/` | Lettore: polling della card, UID in esadecimale, debounce |
| `src/ui/led` | Segnali logici (colore e pattern) → pin; esiti temporanei |
| `src/ui/display` | Schermate di 7; animazione di attesa; troncamento dei nomi |
| `src/app/` | Macchina a stati: tiene lo stato locale e lo status del BE, decide topic, LED e schermata |
| `src/main.cpp` | `setup()` e `loop()` che chiama gli `update()` dei moduli |

Dati che la macchina a stati tiene in memoria:

- `localState`: `BOOT` · `WIFI_CONNECTING` · `MQTT_CONNECTING` · `WAITING_STATUS` · `IDLE` ·
  `SIGNUP` · `BUSY` (PROJECT_SPECS 4.4).
- Ultimo status ricevuto: `state`; per `SIGNUP` `request_id`, `expires_in_s` (con il `millis()`
  di ricezione, per il countdown) e `name` 🆕; per `BUSY` `user_id` 🆕 e `name` 🆕.
- Esito in corso, se c'è: tipo, dati (nome, mg/l…) e scadenza di LED e schermata.
- Ultimo UID letto e quando (debounce); se uno scan è in attesa di feedback e da quando.

## 5. MQTT

- **Connessione**: client id `MQTT_CLIENT_ID`, keep-alive `MQTT_KEEPALIVE_S`, Last Will
  `{"online": false}` retained QoS 1 su `TOPIC_NFC_ONLINE` (PROJECT_SPECS 4.3).
- **Appena connesso**, in quest'ordine:
  1. si iscrive a `TOPIC_NFC_STATUS` e `TOPIC_NFC_FEEDBACK`;
  2. pubblica `{"online": true}` retained su `TOPIC_NFC_ONLINE`;
  3. passa a `WAITING_STATUS` finché non arriva lo status retained.
- **Pubblica**:
  - `{"uid": "<UID>"}` su `TOPIC_NFC_SCAN`;
  - `{"uid": "<UID>", "request_id": "<id dello status SIGNUP>"}` su `TOPIC_NFC_SIGNUP`.
- **Buffer**: almeno `MQTT_BUFFER_SIZE` (512 byte). I nomi arrivano fino a 100 + 100 caratteri.
- **Parsing**: JSON. Libreria DA COMPILARE ([proposal] ArduinoJson). Un messaggio non valido,
  o con `state` / `result` sconosciuto, si ignora: si scrive sul seriale e lo stato resta com'è.

## 6. Eventi e reazioni

LED: i segnali di PROJECT_SPECS 4.5. Schermate: i codici di 7 (`S…`).
"Esito" = LED per `FEEDBACK_MS`, schermata per `DISPLAY_FEEDBACK_MS`, poi si torna a
quelli dello stato corrente (regole in 7.1).

### 6.1 Connessione

| Evento | Reazione | LED | Schermata |
|--------|----------|-----|-----------|
| Accensione | Init di LED, display e lettore NFC; poi connessione WiFi | ⚪ fisso | `S-BOOT` |
| Init del lettore NFC fallita | Riprova ogni `RETRY_DELAY_MS`; il resto continua (MQTT, status) | come lo stato | `S-NFC-ERR` finché non riesce |
| Init del display fallita | Continua senza display, solo LED e seriale | come lo stato | — |
| WiFi assente o caduto | `WIFI_CONNECTING`, riprova ogni `RETRY_DELAY_MS` | 🔴 lento | `S-WIFI` |
| WiFi ok, broker non raggiungibile o connessione persa | `MQTT_CONNECTING`, riprova ogni `RETRY_DELAY_MS` | 🔴 veloce | `S-MQTT` |
| Connesso al broker | Iscrizioni, `online: true`, `WAITING_STATUS` | 🟡 lento | `S-WAIT` |
| Riconnessione dopo una caduta | Come sopra; lo status retained riallinea A1 (anche a metà di un signup o di una misura) | — | — |
| Spegnimento ordinato ([proposal] tasto o comando seriale) | `{"online": false}` retained, poi disconnessione | — | — |

### 6.2 Status dal BE (`nfc/status`)

| Status ricevuto | Reazione | LED | Schermata |
|-----------------|----------|-----|-----------|
| `IDLE` | `localState = IDLE` | 🟢 fisso | `S-IDLE` |
| `SIGNUP` | `localState = SIGNUP`; salva `request_id`, `name` 🆕 e la scadenza (`expires_in_s` dal momento della ricezione) | 🔵 lento | `S-SIGNUP` (interrompe un esito in corso) |
| `BUSY` | `localState = BUSY`; salva `user_id` e `name` 🆕 | 🟡 fisso | `S-MEASURING` (interrompe un esito in corso) |
| Uguale a quello attuale | Nessun cambiamento (gli status sono idempotenti) | — | — |
| Non valido o `state` sconosciuto | Ignorato, log sul seriale | — | — |

### 6.3 Card avvicinata

| Stato locale | Reazione | LED | Schermata |
|--------------|----------|-----|-----------|
| `IDLE` | Pubblica su `nfc/scan`; aspetta il feedback | invariato | `S-READING` (breve, fino al feedback) |
| `SIGNUP` | Pubblica su `nfc/signup` con il `request_id`; aspetta il feedback. Pubblica anche se il countdown locale è a 0: decide il BE | invariato | `S-READING` |
| `BUSY` | Pubblica su `nfc/scan`: il BE risponde `BUSY` | invariato | — |
| `WAITING_STATUS`, `MQTT_CONNECTING`, `WIFI_CONNECTING` | Non pubblica nulla, log sul seriale | esito 🔴 fisso | [proposal] `S-OFFLINE` per `DISPLAY_FEEDBACK_MS` |
| Stessa card entro `SCAN_DEBOUNCE_MS`, o card mai tolta dal lettore | Ignorata: una card appoggiata non genera scan ripetuti | — | — |
| Card illeggibile o tipo non supportato | Ignorata, log sul seriale | — | — |

**UID**: byte della card in esadecimale **maiuscolo**, senza separatori, 4, 7 o 10 byte
(8, 14 o 20 caratteri; es. `04A1B2C3D4E5F6`). Il BE rifiuta altri formati.

### 6.4 Feedback dal BE (`nfc/feedback`)

| `result` | Significato | LED | Schermata |
|----------|-------------|-----|-----------|
| `OK` | Login accettato: il BE avvia la misura | esito 🟢 veloce | `S-MEASURING` con il nome: resta finché arriva `MEASURED`, `ERROR measure_failed` o lo status `IDLE` |
| `REGISTERED` 🆕 | Card registrata | esito 🟢 veloce | `S-REGISTERED` |
| `CANCELLED` 🆕 | Signup annullato dalla dashboard | nessun esito: segnale di `IDLE` | `S-CANCELLED` |
| `MEASURED` 🆕 | Misura salvata | esito 🟢 veloce | `S-RESULT` per `DISPLAY_RESULT_MS` |
| `ERROR` `card_unknown` | Card non registrata | esito 🔴 fisso | `S-UNKNOWN` |
| `ERROR` `already_registered` | Signup con una card già usata | esito 🔴 fisso | `S-ALREADY` |
| `ERROR` `expired` | Signup scaduto (30 s senza card) | esito 🔴 fisso | `S-EXPIRED` |
| `ERROR` `measure_failed` 🆕 | Nessun risultato valido dal sensore | esito 🔴 fisso | `S-MEASURE-FAIL` |
| `ERROR` `error` o altro `reason` | Errore lato server | esito 🔴 fisso | `S-SERVER-ERR` |
| `BUSY` | Scan mentre il sistema è occupato | esito 🟠 veloce | `S-BUSY` |
| Sconosciuto o non valido | Ignorato, log sul seriale | — | — |

Un feedback ricevuto **chiude l'attesa** dello scan pubblicato (6.5).

### 6.5 Timeout e casi limite

| Situazione | Reazione |
|------------|----------|
| Scan pubblicato e nessun feedback entro `FEEDBACK_TIMEOUT_MS` (BE spento o lento) | [proposal] esito 🔴 fisso e `S-NO-REPLY`; poi torna allo stato |
| Countdown di `SIGNUP` arrivato a 0 senza status nuovo | Mostra `0 s` e resta in `SIGNUP`: lo chiude il BE (con `ERROR expired`). Se dopo `RETRY_DELAY_MS` non è arrivato niente, log sul seriale |
| Riconnessione durante un `SIGNUP` | Lo status retained ha l'`expires_in_s` di **quando è stato pubblicato**, quindi il countdown riparte troppo alto. È solo indicativo: la scadenza vera la decide il BE. [proposal] il BE ripubblica lo status `SIGNUP` ogni 5 s con i secondi rimasti |
| Riconnessione durante una misura | Lo status retained `BUSY` (con nome 🆕) riporta `S-MEASURING` |
| Feedback persi durante una disconnessione | Non retained: persi. A1 si riallinea con lo status |
| Il BE si riavvia | Ripubblica gli status (`IDLE`): A1 torna a `S-IDLE` |
| Nuovo esito mentre ne è mostrato un altro | Il nuovo sostituisce il vecchio e riparte il suo tempo |
| Status che cambia durante un esito | `SIGNUP` e `BUSY` interrompono l'esito (inizia una nuova azione); `IDLE` no: l'esito finisce il suo tempo, poi si mostra `S-IDLE` |
| Nome con caratteri non ASCII (à, é, ß…) | Traslitterati se il font del display non li ha (à → a); DA COMPILARE in base al font |
| Nome più lungo dello schermo | Troncato con `…`, oppure [proposal] scorre orizzontalmente |
| `millis()` che riparte da zero (~49 giorni) | Confronti sempre con `now - start >= durata` (aritmetica unsigned), mai con `now >= scadenza` |

## 7. Display OLED

### 7.1 Regole

- La schermata dipende, in ordine di priorità, da:
  1. problemi di connessione (`S-WIFI`, `S-MQTT`, `S-WAIT`);
  2. esito in corso (feedback, per il suo tempo);
  3. stato locale (`S-IDLE`, `S-SIGNUP`, `S-MEASURING`).
- Ridisegnare solo quando la schermata cambia, più il countdown (1 volta al secondo) e
  l'animazione di attesa (~4 frame al secondo): i display I²C sono lenti, e un ridisegno a
  ogni `loop()` rallenterebbe NFC e MQTT.
- Testi brevi, in italiano, nomi in maiuscolo se il font è piccolo.
- **Animazione di attesa** (pending): ciclica, non bloccante, aggiornata dal `loop()`, per
  esempio puntini `.` `..` `...`, uno spinner `| / - \` o una barra che scorre. La scelta
  dipende dal display (DA COMPILARE).
- [proposal] **Anti burn-in** (OLED): dopo qualche minuto di `S-IDLE` senza eventi, abbassare la
  luminosità o spostare il testo di qualche pixel ogni minuto.

### 7.2 Schermate

Bozze indicative: il layout vero dipende dalla risoluzione (DA COMPILARE). `‹nome›` = nome e
cognome.

**Richieste** (registrazione, annullamento, login, misura completata):

| Codice | Quando | Contenuto |
|--------|--------|-----------|
| `S-SIGNUP` | Status `SIGNUP` | `REGISTRAZIONE` · `‹nome›` 🆕 · `Avvicina la card` · countdown `27 s` |
| `S-REGISTERED` | Feedback `REGISTERED` 🆕 | `REGISTRATO!` · `‹nome›` |
| `S-CANCELLED` | Feedback `CANCELLED` 🆕 | `Registrazione annullata` · `‹nome›` (dallo status `SIGNUP`, se c'era) |
| `S-MEASURING` | Feedback `OK` o status `BUSY` | `‹nome›` · `Misura in corso` + animazione di attesa · [proposal] `Soffia nel sensore` |
| `S-RESULT` | Feedback `MEASURED` 🆕 | `‹nome›` · `0.69 mg/l` (grande) · [proposal] `#3 in classifica` (`rank`) |

```
┌────────────────────┐   ┌────────────────────┐   ┌────────────────────┐
│ REGISTRAZIONE  27s │   │ MARIO ROSSI        │   │ MARIO ROSSI        │
│ MARIO ROSSI        │   │ Misura in corso    │   │    0.69 mg/l       │
│ Avvicina la card   │   │ ▓▓▓▓░░░░░░  ...    │   │  #3 in classifica  │
└────────────────────┘   └────────────────────┘   └────────────────────┘
      S-SIGNUP                 S-MEASURING                S-RESULT
```

**Altre** ([proposal]: tutte quelle non chieste esplicitamente, utili per il debug):

| Codice | Quando | Contenuto |
|--------|--------|-----------|
| `S-BOOT` | Accensione | `PARTYBOX NFC` · versione firmware · [proposal] MAC del WiFi |
| `S-WIFI` | `WIFI_CONNECTING` | `WiFi…` · SSID · numero di tentativi |
| `S-MQTT` | `MQTT_CONNECTING` | `Broker…` · `MQTT_BROKER:MQTT_PORT` · [proposal] IP di A1 |
| `S-WAIT` | `WAITING_STATUS` | `Attendo il server` + animazione |
| `S-IDLE` | Status `IDLE` | `Avvicina la card` · [proposal] icone di WiFi e broker, ultimo risultato in piccolo |
| `S-READING` | Card letta, in attesa del feedback | `Card letta` + animazione · [proposal] UID se `DEBUG_DISPLAY` |
| `S-UNKNOWN` | `ERROR card_unknown` | `Card non registrata` · `Registrati in cassa` · [proposal] UID per l'operatore |
| `S-ALREADY` | `ERROR already_registered` | `Card già registrata` |
| `S-EXPIRED` | `ERROR expired` | `Tempo scaduto` · `Registrazione annullata` |
| `S-MEASURE-FAIL` | `ERROR measure_failed` 🆕 | `‹nome›` · `Misura non riuscita` · `Riprova` |
| `S-SERVER-ERR` | `ERROR error` | `Errore del server` |
| `S-BUSY` | Feedback `BUSY` | `Attendi` · `Misura in corso` · `‹nome›` di chi sta soffiando (dallo status `BUSY` 🆕) |
| `S-NO-REPLY` | Nessun feedback entro `FEEDBACK_TIMEOUT_MS` | `Nessuna risposta` · `dal server` |
| `S-OFFLINE` | Card avvicinata senza connessione | `Non connesso` · `Card ignorata` |
| `S-NFC-ERR` | Init del lettore fallita | `Lettore NFC` · `non trovato` |

Se `DEBUG_DISPLAY` è attivo, [proposal] una riga di stato in fondo a ogni schermata: stato
locale, RSSI del WiFi, ultimo UID.

## 8. Seriale

Log a `SERIAL_BAUD`, una riga per evento con prefisso del modulo, come in `ethsensor`:
`[WIFI]`, `[MQTT]`, `[NFC]`, `[APP]` (cambi di stato: `IDLE -> SIGNUP`), `[UI]`. Ogni messaggio
MQTT ricevuto o pubblicato va loggato con topic e payload. Mai le credenziali WiFi.

## 9. Compatibilità con il BE attuale

Finché le modifiche 🆕 non sono nel BE (PROJECT_SPECS 5):

| Manca | Comportamento di A1 |
|-------|---------------------|
| `name` nello status `SIGNUP` | `S-SIGNUP` senza nome |
| `user_id` e `name` nello status `BUSY` | `S-MEASURING` usa il nome dell'ultimo `OK`; `S-BUSY` senza nome |
| `REGISTERED` | Un `OK` ricevuto mentre lo stato locale è `SIGNUP` vale come `REGISTERED` |
| `CANCELLED` | Un `SIGNUP` → `IDLE` senza feedback mostra solo `S-IDLE` |
| `MEASURED` | `S-MEASURING` resta fino allo status `IDLE`, poi `S-IDLE` (senza valore) |
| `ERROR measure_failed` | Come sopra |

## 10. Prove

Con il broker di `compose.yaml` si possono simulare i messaggi del BE, senza backend:

```bash
docker exec partybox-mosquitto mosquitto_pub -r -t alcolbox/nfc/status -m '{"state":"SIGNUP","request_id":"r1","expires_in_s":30,"name":"Mario Rossi"}'
docker exec partybox-mosquitto mosquitto_pub -t alcolbox/nfc/feedback -m '{"result":"MEASURED","name":"Mario Rossi","mg_l":0.69}'
docker exec partybox-mosquitto mosquitto_sub -v -t 'alcolbox/nfc/#'
```

Con il backend avviato, il flusso vero: signup dalla dashboard, card sul lettore, poi login
con la stessa card (serve anche A2 o il simulatore `npm --prefix partybox-sim run sensor`).

Checklist:
- [ ] Ogni riga di 6 prodotta almeno una volta, con LED e schermata attesi.
- [ ] Router spento e riacceso: `S-WIFI`, poi riconnessione da sola.
- [ ] Broker fermato (`docker compose stop mosquitto`): `S-MQTT`; la dashboard mostra A1 offline (Last Will).
- [ ] Card tenuta appoggiata: un solo scan.
- [ ] Nome lungo e con accenti: leggibile.
- [ ] 30 minuti acceso senza eventi: nessun blocco, il display non resta "bruciato" su una schermata ([proposal]).

## 11. Proposte riassunte

- [proposal] `rank` nel feedback `MEASURED` e sul display.
- [proposal] Timeout del feedback (`S-NO-REPLY`) se il BE non risponde.
- [proposal] Il BE ripubblica lo status `SIGNUP` con i secondi rimasti, per un countdown giusto dopo una riconnessione.
- [proposal] Schermate di debug: boot con versione e MAC, IP e broker, UID letto, riga di stato con `DEBUG_DISPLAY`.
- [proposal] Anti burn-in dell'OLED.
- [proposal] Buzzer: un bip alla lettura, due all'errore (se c'è l'hardware).
- [proposal] Watchdog hardware: riavvio automatico se il `loop()` si blocca.
- [proposal] ArduinoJson per il parsing dei messaggi.
