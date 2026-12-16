# PROJECT_SPECS — Etilometro IoT con leaderboard

Sistema IoT in cui un utente si identifica con una card NFC, soffia in un
etilometro collegato a un Arduino e il risultato compare in tempo reale su una
leaderboard web.

> I contratti delle sezioni 4–6 sono implementati nel backend (`partybox-be/`,
> vedi `partybox-be/BACKEND_SPECS.md`) e sono quindi vincolanti per firmware e FE.
> Per cambiarli: aggiornare prima questo documento, poi il codice.

## 1. Componenti

| # | Componente | Ruolo | Cartella |
|---|------------|-------|----------|
| A1 | **Arduino 1 — NFC Reader** | Legge l'UID della card NFC e lo pubblica su MQTT (login o signup); LED di stato pilotati dal BE; display OLED di debug | `partybox-ard/nfcscanner/` |
| A2 | **Arduino 2 — Ethanol sensor** | Su comando MQTT esegue una misura di etanolo e pubblica il risultato; LED di stato | `partybox-ard/ethsensor/` |
| BE | **Backend** | Login/registrazione card, orchestrazione misure, macchina a stati + eventi di status agli Arduino, classifica, WebSocket verso FE | `partybox-be/` |
| FE | **Frontend** | `/leaderboard` (TV, classifica live) e `/dashboard` (operatore: signup via SSE, stato Arduino, log) | `partybox-fe/` |
| MQ | **Broker MQTT** | Bus di messaggi tra Arduino e BE (Mosquitto 2, porta 1883) | `compose.yaml` |
| DB | **MySQL** | Persistenza utenti, card e misurazioni (MySQL 8.4, schema da JPA) | `compose.yaml` |

Stack software:
- **BE**: Spring Boot (Java). Moduli previsti: client MQTT (es. Spring Integration
  MQTT / Eclipse Paho), Spring Data JPA + MySQL, WebSocket (`spring-boot-starter-websocket`).
- **FE**: React + Vite. Si connette al BE via WebSocket per la leaderboard.

Hardware Arduino: **Portenta H7 (core M7)**, framework Arduino via PlatformIO
(vedi `partybox-ard/PIO.md`). Sensore etanolo: **DFRobot SEN0569** (MEMS EtOH) su `A0`,
alimentato a 3.3V, warm-up > 5 min.

## 2. Architettura

```
 [Card NFC]                                      [Browser]
     │                                               ▲
     ▼                                               │ WebSocket
 ┌────────┐   MQTT   ┌────────┐   MQTT   ┌────────┐  │
 │   A1   │ ───────► │ Broker │ ◄──────► │   BE   │──┘
 │  NFC   │          │  MQTT  │          │        │
 └────────┘          └────────┘          └───┬────┘
                         ▲  │                │ SQL
                    MQTT │  ▼ MQTT           ▼
                     ┌────────┐          ┌────────┐
                     │   A2   │          │ MySQL  │
                     │ EtOH   │          └────────┘
                     └────────┘
```

Gli Arduino parlano **solo MQTT**. Il FE parla **solo con il BE** (WebSocket, SSE per il signup,
eventualmente REST). Solo il BE accede al DB.

## 3. Workflow

### 3.1 Misurazione (flusso principale)

1. L'utente scansiona la card NFC su **A1**.
2. A1 pubblica l'UID della card su MQTT.
3. **BE** riceve l'UID, cerca l'utente associato (login).
   - card non registrata → nessuna misura, BE notifica il FE (es. "card sconosciuta").
   - sensore non pronto (A2 offline o mai sentito, cioè sistema in `OFFLINE`, o presenza con
     `ready: false`, cioè sistema in `WARMUP`) → nessuna misura, feedback `ERROR` `sensor_not_ready`
     ad A1 e `measure_failed` (`sensor_not_ready`) al FE.
   - A2 pronto ma A1 risulta offline (scan da un lettore di cui il BE ha perso la presenza) → nessuna
     misura, feedback `BUSY` ad A1: il sistema non è pronto.
4. BE passa a `MEASURING`: status `BUSY` ad A1, status `MEASURING` ad A2,
   feedback `OK` (con nome) ad A1. Poi pubblica il comando di misura con `user_id`, nome e
   secondi a disposizione (`expires_in_s`, pari al timeout misura del BE, 30 s).
5. **A2** riceve il comando e fa partire lo stesso timeout anche in locale (il valore arriva dal BE,
   che resta l'unica fonte di verità). L'utente deve soffiare **di fila** per `BLOW_TIME_MS`: il
   soffio c'è quando la media mobile del sensore supera linea di base + `BLOW_THRESHOLD_MV` (ETH_SPECS).
6. Soffio completato: A2 pubblica il valore massimo con `user_id` (e `baseline_mv`).
   **Nessun soffio completo entro il timeout: A2 non pubblica nulla** e la misura fallisce per timeout.
7. BE salva la misura su DB, ricalcola la leaderboard, riporta A1 e A2 a `IDLE` e manda
   ad A1 il feedback `MEASURED` con nome, mg/l e posizione in classifica (`rank`) per il display,
   e ad A2 il feedback `MEASURED` (3 lampi verdi).
   Se il risultato non arriva entro il timeout misura, il BE torna comunque a
   `IDLE`, manda `measure_failed` al FE e il feedback `ERROR` `measure_failed` ad A1 e ad A2
   (3 lampi rossi su entrambi).
8. BE invia la leaderboard aggiornata via WebSocket.
9. **FE** aggiorna la leaderboard.

### 3.2 Registrazione (signup)

1. Il FE chiama `POST /api/signup` con nome e cognome e legge la risposta come
   stream SSE (`fetch` + `ReadableStream`, non `EventSource`, che supporta solo GET).
2. Il BE verifica di essere a riposo (`IDLE`, `WARMUP` o `OFFLINE`: per registrare non serve il sensore).
   Se non lo è risponde subito `409 Conflict` `system_busy` (risposta JSON normale, senza stream).
   Se il lettore NFC (A1) è offline risponde `409 Conflict` `reader_offline`: nessuna card potrebbe
   essere scansionata (la dashboard disabilita già il tasto).
   Altrimenti crea una richiesta di signup pendente (`request_id`, scadenza),
   risponde `200` con `Content-Type: text/event-stream` e manda subito l'evento
   `waiting`.
3. Il BE pubblica lo status `SIGNUP` ad A1 (con il `request_id` e il nome).
   A1 accende il LED di registrazione e mostra il nome sul display.
4. L'utente scansiona la card. Essendo in `SIGNUP`, A1 pubblica l'UID sul topic
   **dedicato** `alcolbox/nfc/signup` (non su `scan`), includendo il `request_id`.
5. Il BE controlla che il `request_id` corrisponda alla richiesta pendente e non
   scaduta, e che l'UID non sia già registrato. Poi crea l'utente.
6. Il BE manda un feedback ad A1 (`REGISTERED` oppure `ERROR`) e riporta lo status a `IDLE`.
   Sullo stream SSE manda `done` oppure `failed`, poi chiude lo stream.
7. **Timeout** (default 30 s, configurabile): se non arriva nessuno scan, il BE
   annulla la richiesta, manda ad A1 il feedback `ERROR` `expired`, lo riporta a `IDLE`,
   manda `expired` sullo stream e lo chiude.
   Uno scan che arriva dopo la scadenza viene ignorato.
8. **Annullamento**: il FE chiama `POST /api/signup/{request_id}/cancel` (bottone
   Annulla; alla chiusura della pagina con `navigator.sendBeacon`). Il BE annulla
   subito il signup, manda ad A1 il feedback `CANCELLED`, riporta tutto il sistema a
   `IDLE` (status ad A1, `status` sul WebSocket) e manda `cancelled` sullo stream, se
   ancora aperto, poi lo chiude.
   Come rete di sicurezza, se il client chiude lo stream senza chiamare cancel il
   BE se ne accorge al primo heartbeat fallito (può volerci di più dietro un proxy).

Esiste una sola richiesta di signup alla volta. Durante il signup non partono
misurazioni.

## 4. Stati, status e segnali LED

Il BE è l'unica fonte di verità sullo stato del **sistema** e lo comunica agli Arduino con
gli status retained. Ogni Arduino ha in più degli stati **locali** (connessione, warm-up,
campionamento) che il BE non conosce. Questa sezione elenca **tutti** gli stati possibili e
il segnale LED di ognuno: è il riferimento comune per firmware, simulatori e dashboard.
Il dettaglio di ogni scheda (eventi, casi limite, display) è in
[`partybox-ard/nfcscanner/NFC_SPECS.md`](partybox-ard/nfcscanner/NFC_SPECS.md) e
[`partybox-ard/ethsensor/ETH_SPECS.md`](partybox-ard/ethsensor/ETH_SPECS.md).


### 4.1 Stato globale del BE

| Stato | Significato | Transizioni |
|-------|-------------|-------------|
| `IDLE` | Pronto (A1 e A2 online, sensore caldo): uno scan su `nfc/scan` avvia una misura | → `SIGNUP` (POST signup), → `MEASURING` (login ok), → `WARMUP`/`OFFLINE` (cambio di presenza) |
| `WARMUP` | Riscaldamento: A1 e A2 online, ma il sensore si sta ancora scaldando. Si accettano **solo nuove registrazioni**; un login riceve `ERROR` `sensor_not_ready` | → `SIGNUP` (POST signup), → `IDLE` (A2 dichiara `ready: true`), → `OFFLINE` |
| `OFFLINE` | Almeno un Arduino è offline o mai sentito. Con il solo A2 offline si accettano **solo nuove registrazioni** (login → `ERROR` `sensor_not_ready`); con A1 offline nemmeno quelle (`POST /api/signup` → `409` `reader_offline`) | → `SIGNUP` (POST signup, solo con A1 online), → `IDLE`/`WARMUP` (tornano online) |
| `SIGNUP` | In attesa dello scan di una card da registrare | → fase a riposo (card registrata, errore, timeout o annullamento) |
| `MEASURING` | Misura in corso su A2 per un utente | → fase a riposo (risultato ricevuto o timeout misura, `partybox.measurement.timeout`, 30 s) |

`IDLE`, `WARMUP` e `OFFLINE` sono gli stati **a riposo** (nessuna operazione in corso). Quale dei tre
vale lo decide la presenza degli Arduino (4.3), in ordine di priorità: `OFFLINE` se A1 o A2 è offline
(o il BE non l'ha mai sentito), poi `WARMUP` se A2 dichiara `ready: false`, altrimenti `IDLE`. All'avvio
del BE il sistema è `OFFLINE` finché non arrivano le presenze retained (pochi ms se gli Arduino sono
accesi). Un cambio di presenza durante un signup o una misura **non** li interrompe: conta solo alla fine,
quando il BE torna alla fase a riposo che vale in quel momento (un riavvio breve di un Arduino può ancora
concludere l'operazione, altrimenti scade il timeout).

Uno scan su `nfc/scan` ricevuto mentre il BE è in `SIGNUP` o `MEASURING` viene ignorato, e il
BE manda un feedback `BUSY` ad A1.

### 4.2 Status per dispositivo (dal BE, retained)

| Stato del BE | `nfc/status` (A1) | `sensor/status` (A2) |
|--------------|-------------------|----------------------|
| `IDLE` | `IDLE` | `IDLE` |
| `WARMUP` | `IDLE` (A1 non distingue il riscaldamento: un login riceve `ERROR` `sensor_not_ready`) | `IDLE` (A2 è già nel suo stato locale `WARMUP`, 4.4) |
| `OFFLINE` | `IDLE` (con A2 offline un login riceve `ERROR` `sensor_not_ready`; se è A1 a essere offline troverà il retained quando torna) | `IDLE` |
| `SIGNUP` | `SIGNUP` (`request_id`, `expires_in_s`, `name` di chi si registra) | `IDLE` |
| `MEASURING` | `BUSY` (`user_id`, `name` di chi sta soffiando) | `MEASURING` (`user_id`, `name`) |

Gli status sono pubblicati **retained**: un Arduino che si riavvia (o si riconnette) riceve
subito lo stato corrente. Il BE li ripubblica anche al proprio avvio, sovrascrivendo quelli
vecchi. I **feedback** (`nfc/feedback`) sono invece eventi **non retained**: segnalano un
esito (scan accettato, card sconosciuta, misura completata…) e il dispositivo li mostra per
un tempo breve, poi torna a mostrare lo status corrente.

Regola per A1: **ogni esito ha il suo feedback**. A1 non deve dedurre un esito dall'ordine
in cui arrivano status e feedback (non è garantito): per esempio un signup annullato non è
"`SIGNUP` → `IDLE` senza feedback", ma il feedback `CANCELLED`.

### 4.3 Presenza (online/offline)

Ogni Arduino dichiara se è connesso, così la dashboard sa se è acceso:
1. Alla connessione MQTT imposta come **Last Will** `{"online": false}` (retained, QoS 1)
   sul proprio topic di presenza: se cade la connessione, è il broker a pubblicarlo.
2. Appena connesso pubblica `{"online": true}` (retained).
3. Prima di uno spegnimento ordinato pubblica `{"online": false}` (retained).

A2 aggiunge `ready`: `{"online": true, "ready": false}` durante il riscaldamento del sensore,
`{"online": true, "ready": true}` quando è pronto. Il BE non avvia misure con A2 offline, mai sentito
o non pronto (3.1), e inoltra `ready` alla dashboard. La presenza dei due Arduino decide anche la fase
a riposo del sistema (`IDLE`, `WARMUP`, `OFFLINE`, 4.1).

Il Last Will parte quando il broker non sente il dispositivo per 1,5 × il suo keep-alive: Arduino
e simulatori usano un keep-alive di **6 s** (`MQTT_KEEPALIVE_S`), quindi un dispositivo spento o
scollegato risulta offline entro **~9 s**. Il keep-alive si sceglie lato client (non in Mosquitto).

Il BE tiene lo stato di presenza (con l'istante dell'ultimo cambio) e lo inoltra al FE.
Essendo retained, il BE lo riceve anche se si avvia dopo gli Arduino.

### 4.4 Stati locali degli Arduino

Ogni scheda è in **uno** di questi stati. Quelli di connessione hanno la precedenza sugli
status del BE: senza broker lo status ricevuto può essere vecchio.

| Stato locale | A1 | A2 | Quando |
|--------------|:--:|:--:|--------|
| `BOOT` | ✓ | ✓ | Accensione: init di periferiche, display, LED |
| `WIFI_CONNECTING` | ✓ | ✓ | WiFi assente o caduto; riprova ogni `RETRY_DELAY_MS` |
| `MQTT_CONNECTING` | ✓ | ✓ | WiFi ok, broker non raggiungibile; riprova ogni `RETRY_DELAY_MS` |
| `WAITING_STATUS` | ✓ | ✓ | Connesso e iscritto, nessuno status retained ancora ricevuto |
| `WARMUP` | | ✓ | Sensore in riscaldamento (`WARMUP_MS`); vedi ETH_SPECS |
| `IDLE` | ✓ | ✓ | Status `IDLE` |
| `SIGNUP` | ✓ | | Status `SIGNUP` (countdown da `expires_in_s`) |
| `BUSY` | ✓ | | Status `BUSY`: misura in corso su A2 |
| `MEASURING` | | ✓ | `measure/request` ricevuto: in attesa del soffio, con il timeout che scorre (`expires_in_s`). Due fasi: sotto soglia e sopra soglia (soffio in corso) |

Sopra lo stato locale possono comparire per poco tempo i **segnali di esito** (feedback
del BE, su `nfc/feedback` per A1 e su `sensor/feedback` per A2), poi si torna al segnale dello stato.

### 4.5 Segnali LED (tabella unica)

Ogni Arduino ha un LED RGB, pilotato in PWM dalla libreria condivisa `partybox-ard/lib/StatusLed`
(pin e hardware nella sezione "Hardware" di ogni `*_SPECS.md`). Il modello è volutamente semplice:

- il LED **respira sempre**: oscilla dolcemente tra il 100% e il 60% della luminosità del colore
  (`BREATH_PERIOD_MS`, 2 s). Non esistono pattern fisso/lento/veloce;
- uno **stato** ha un **colore**, e ogni stato della stessa scheda ha un colore diverso;
- un **esito** è fatto di **3 lampi** veloci del suo colore (`BLINK_FAST_MS` = 125 ms acceso / 125 ms
  spento, 750 ms in tutto), poi il LED torna al colore dello stato. Nel firmware:
  `setColor(coloreStato, coloreEsito)`;
- un cambio di stato durante i lampi non li interrompe: cambia solo il colore a cui si arriva dopo.
  Così l'ordine in cui arrivano status e feedback non conta (4.2).

Colori disponibili (enum `LedColor`): ⚪ bianco, 🔴 rosso, 🟠 arancione, 🟡 giallo, 🟢 verde,
🩵 ciano, 🔵 blu, 🟣 viola.

**Stati** (colore finché si resta nello stato):

| Stato | A1 — NFC | A2 — etanolo |
|-------|----------|--------------|
| `BOOT` | ⚪ bianco | ⚪ bianco |
| `WIFI_CONNECTING` | 🔴 rosso | 🔴 rosso |
| `MQTT_CONNECTING` | 🟠 arancione | 🟠 arancione |
| `WAITING_STATUS` | 🩵 ciano | 🩵 ciano |
| `WARMUP` | — | 🟣 viola |
| `IDLE` | 🟢 verde | 🟢 verde |
| `SIGNUP` | 🔵 blu | — |
| `BUSY` | 🟡 giallo | — |
| `MEASURING`, sotto soglia | — | 🔵 blu ("soffia") |
| `MEASURING`, sopra soglia | — | 🟠 arancione (soffio in corso) |

Su A2 il passaggio blu ↔ arancione è istantaneo, appena la media mobile passa sopra o sotto
linea di base + `BLOW_THRESHOLD_MV` (`setColor` cambia colore subito e il respiro riparte dal massimo). È
l'unico caso in cui due stati della stessa scheda condividono un colore: l'arancione di `MEASURING`
sopra soglia e quello di `MQTT_CONNECTING`; non si confondono perché il primo compare solo mentre
qualcuno sta soffiando (e il display dice quale dei due è). Il blu ha un significato diverso sulle
due schede (registrazione su A1, "soffia" su A2), ma le due schede sono in punti diversi e non si confondono.

**Esiti** (3 lampi, poi il colore dello stato):

| Esito | A1 — NFC | A2 — etanolo |
|-------|----------|--------------|
| Login accettato (`OK`) | 🟢 verde | — |
| Card registrata (`REGISTERED`) | 🟢 verde | — |
| Misura completata (`MEASURED`) | 🟢 verde | 🟢 verde |
| Errore (`ERROR`: card sconosciuta, già registrata, scaduto, misura fallita, sensore non pronto, server) | 🔴 rosso | 🔴 rosso (`measure_failed`) |
| Nessuna risposta dal BE, card avvicinata senza connessione | 🔴 rosso | — |
| Misura finita senza esito dal BE entro `FEEDBACK_TIMEOUT_MS` (ETH_SPECS) | — | 🔴 rosso |
| Sistema occupato (`BUSY`) | 🟠 arancione | — |
| Signup annullato (`CANCELLED`) | nessun esito: torna al colore di `IDLE` | — |

Visto da fuori, nelle fasi del sistema:

| Fase del BE | A1 | A2 |
|-------------|----|----|
| `IDLE` | 🟢 verde | 🟢 verde |
| `WARMUP` | 🟢 verde (un login dà 3 lampi 🔴) | 🟣 viola |
| `OFFLINE` | spento, o 🟢 verde se è spento solo A2 (un login dà 3 lampi 🔴) | spento, o 🟢 verde se è spento solo A1 |
| `SIGNUP` | 🔵 blu | 🟢 verde |
| `MEASURING` | 🟡 giallo | 🔵 blu, 🟠 arancione mentre si soffia; alla fine 3 lampi 🟢 (o 🔴) e torna 🟢 |

### 4.6 Display di A1

A1 ha un display OLED (Waveshare 1.5", 128×128, SSD1327, in SPI) per il debug di quello che succede:
registrazione in corso (con nome), signup annullato o scaduto, login con misura in corso,
misura completata con il valore, errori. Schermate e regole in NFC_SPECS. Per mostrarle A1
riceve dal BE i nomi negli status (4.2) e gli esiti nei feedback (5).

### 4.7 Display di A2

A2 ha un display OLED SSD1306 (monocromatico, in I²C) che mostra l'avvio (connessione,
riscaldamento), lo stato, chi si sta misurando con il timeout che scorre e l'esito della misura.
Schermate e regole in ETH_SPECS. Nome e secondi a disposizione arrivano nel comando
`measure/request`, l'esito nel feedback `sensor/feedback` (5).

## 5. Contratto MQTT

Payload in JSON. Prefisso topic `alcolbox/`.

| Topic | Direzione | Retained | Payload |
|-------|-----------|----------|---------|
| `alcolbox/nfc/scan` | A1 → BE | no | `{"uid": "04A1B2C3D4"}` |
| `alcolbox/nfc/signup` | A1 → BE | no | `{"uid": "04A1B2C3D4", "request_id": "uuid"}` |
| `alcolbox/nfc/status` | BE → A1 | **sì** | `{"state": "IDLE"}` · `{"state": "SIGNUP", "request_id": "uuid", "expires_in_s": 30, "name": "Mario Rossi"}` (ripubblicato ogni 5 s con i secondi rimasti) · `{"state": "BUSY", "user_id": 42, "name": "Mario Rossi"}` |
| `alcolbox/nfc/feedback` | BE → A1 | no | Un esito, vedi la tabella sotto |
| `alcolbox/measure/request` | BE → A2 | no | `{"user_id": 42, "request_id": "uuid", "name": "Mario Rossi", "expires_in_s": 30}` (`expires_in_s` = `partybox.measurement.timeout`) |
| `alcolbox/measure/result` | A2 → BE | no | `{"user_id": 42, "request_id": "uuid", "value_mv": 1234, "baseline_mv": 210}` (`baseline_mv` facoltativo) |
| `alcolbox/sensor/status` | BE → A2 | **sì** | `{"state": "IDLE"}` · `{"state": "MEASURING", "user_id": 42, "name": "Mario Rossi"}` |
| `alcolbox/sensor/feedback` | BE → A2 | no | `{"result": "MEASURED", "name": "Mario Rossi", "mg_l": 0.69}` · `{"result": "ERROR", "reason": "measure_failed"}` |
| `alcolbox/nfc/online` | A1 → BE | **sì** | `{"online": true}` · Last Will `{"online": false}` (vedi 4.3) |
| `alcolbox/sensor/online` | A2 → BE | **sì** | `{"online": true, "ready": true}` · Last Will `{"online": false}` (vedi 4.3) |

Esiti su `alcolbox/nfc/feedback` (il campo `result` dice quale; gli altri campi ci sono solo dove indicato):

| `result` | Quando | Altri campi |
|----------|--------|-------------|
| `OK` | Login accettato: parte la misura | `name` |
| `REGISTERED` | Signup completato: card associata all'utente | `name` |
| `CANCELLED` | Signup annullato (bottone Annulla della dashboard, o stream chiuso) | — |
| `MEASURED` | Misura salvata | `name`, `mg_l` (2 decimali), `rank` (posizione in classifica) |
| `ERROR` | Esito negativo | `reason`: `card_unknown` (login con card non registrata) · `already_registered` (signup con card già usata) · `expired` (signup scaduto) · `measure_failed` (nessun risultato valido entro il timeout) · `sensor_not_ready` (login con A2 offline o in riscaldamento) · `error` (errore lato server) |
| `BUSY` | Scan su `nfc/scan` mentre il sistema non è `IDLE` | — |

Esiti su `alcolbox/sensor/feedback` (stesse regole: eventi non retained, uno per esito):

| `result` | Quando | Altri campi |
|----------|--------|-------------|
| `MEASURED` | Misura salvata | `name`, `mg_l` (2 decimali) |
| `ERROR` | Misura fallita: nessun risultato entro il timeout (anche perché l'utente non ha soffiato) o valore non valido | `reason`: `measure_failed` |

Note:
- A1 decide su quale topic pubblicare in base all'ultimo `nfc/status` ricevuto:
  `SIGNUP` → `nfc/signup`, `IDLE` e `BUSY` → `nfc/scan` (in `BUSY` il BE risponde
  con il feedback `BUSY`). Senza status ricevuto non pubblica nulla.
- A2 accetta una sola misura alla volta. Un `request` ricevuto mentre misura
  viene ignorato.
- Timeout della misura: lo decide il BE (`partybox.measurement.timeout`) e lo manda ad A2 in
  `expires_in_s`. A2 lo usa per il display e per smettere di misurare, ma **non** chiude la misura
  da solo: a timeout scaduto non pubblica nulla e aspetta lo status `IDLE` e il feedback `ERROR`
  del BE. Così un A2 bloccato o spento non lascia il sistema in `MEASURING` (ci pensa il timeout del
  BE) e un BE caduto non lascia A2 in `MEASURING` (A2 torna da solo a `IDLE` dopo il timeout più
  `FEEDBACK_TIMEOUT_MS`, ETH_SPECS).
- `name`, `expires_in_s`, `sensor/feedback` e il timeout misura a 30 s sono implementati in BE,
  simulatori e firmware di A2.
- `request_id` permette al BE di scartare risultati e scan duplicati o scaduti.
- Presenza (`*/online`): implementata nei simulatori (`partybox-sim/`) e nel firmware di A1 e A2.
- Topic e parametri di connessione dei firmware stanno in `<progetto>/include/config.h` (vedi 8).
- Firmware di A2 (`partybox-ard/ethsensor/`): implementato secondo il contratto sopra (ETH_SPECS).

I nomi negli status e i feedback `REGISTERED`, `CANCELLED`, `MEASURED` e `ERROR measure_failed`
esistono per il display di A1 (4.6); nome, `expires_in_s` e `sensor/feedback` per il LED e il
display di A2 (4.5, 4.7).

Decisi con NFC_SPECS ed ETH_SPECS: `rank` in `MEASURED`; status `SIGNUP` ripubblicato ogni
`partybox.signup.status-refresh` (5 s) con i secondi rimasti; `ready` nella presenza di A2 (anche nel
messaggio WS `devices` e in `GET /api/devices`); `baseline_mv` facoltativo in `measure/result`
(fuori da 0–3300 viene ignorato, la misura resta), salvato in `measurements.baseline_mv`.

## 5b. API REST BE

Tutti i JSON (REST, SSE, MQTT, WS) sono in `snake_case`. Gli errori REST sono
`application/problem+json` (RFC 9457) con un campo `code` (vedi `partybox-be/BACKEND_SPECS.md`, A.3).

| Metodo | Path | Body | Risposte |
|--------|------|------|----------|
| `POST` | `/api/signup` | `{"first_name": "Mario", "last_name": "Rossi"}` | `200` stream SSE (vedi 5c) · `409` `system_busy` signup o misura in corso · `409` `reader_offline` lettore NFC offline · `400` dati non validi |
| `POST` | `/api/signup/{request_id}/cancel` | — | `204` sempre, anche se il signup era già concluso (idempotente) · `400` `request_id` non UUID |
| `GET` | `/api/leaderboard` | — | `200` stesso formato del messaggio WS `leaderboard` |
| `GET` | `/api/status` | — | `200` `{"state": "IDLE" \| "WARMUP" \| "OFFLINE" \| "SIGNUP" \| "MEASURING", "user_id"?, "expires_at"?}` |
| `GET` | `/api/devices` | — | `200` stesso formato del messaggio WS `devices` (senza `type`) |
| `GET` | `/api/users` | — | `200` `[{"user_id", "first_name", "last_name", "card_uid", "registered_at", "measurements_count", "best_mg_l"?, "best_percent"?, "override_mg_l"?, "override_percent"?}]`, più recenti prima (best assenti se nessuna misura, override assenti se non impostato) |
| `PATCH` | `/api/users/{id}` | `{"first_name", "last_name"}` | `200` utente aggiornato · `400` dati non validi · `404` |
| `DELETE` | `/api/users/{id}` | — | `204` utente, sue misure e suo override eliminati · `404` · `409` signup o misura in corso |
| `PUT` | `/api/users/{id}/override` | `{"mg_l": 1.25}` (0–2.06, 2 decimali) | `200` `{"user_id", "mg_l", "percent", "updated_at"}` · `400` valore non valido · `404` |
| `DELETE` | `/api/users/{id}/override` | — | `204` override tolto (idempotente) · `404` utente inesistente |
| `DELETE` | `/api/users` | — | `204` **tutti** gli utenti e tutte le misure eliminati · `409` signup o misura in corso |
| `DELETE` | `/api/measurements` | — | `204` **tutte** le misure eliminate (gli utenti restano) · `409` signup o misura in corso |

**Override delle misure** (mock del sensore): finché un utente ha un override, ogni sua misura completata
viene salvata con quel valore al posto di quello letto da A2, anche se A2 ha mandato un valore fuori
scala; la misura resta un `measure_result` normale per FE, classifica e feedback ad A1/A2 (nessuno vede
che è imposto). `baseline_mv` resta quello di A2. Il valore reale finisce solo nel log del BE. Si può
impostare anche durante una misura (vale per il risultato che arriva dopo). Non c'è niente da imporre se
A2 non manda un risultato: senza soffio la misura fallisce per timeout come sempre.

Gli endpoint di gestione (`/api/users`, `DELETE /api/measurements`) servono alla dashboard
dell'operatore. `card_uid` (UID della card NFC, esadecimale maiuscolo) esce dal BE solo verso la
dashboard: lista utenti, log registrazioni e `user_registered`. Le eliminazioni sono rifiutate con `409` (`system_busy`) durante una misura o un
signup (in `WARMUP` e `OFFLINE` sono permesse). Dopo ogni modifica il BE manda via WebSocket la `leaderboard` aggiornata e `data_changed`.
| `GET` | `/api/activity?limit=20` | — | `200` `{"registrations": [{"user_id", "first_name", "last_name", "card_uid", "registered_at"}], "measurements": [{"measurement_id", "user_id", "first_name", "last_name", "value_mv", "mg_l", "percent", "measured_at"}]}`, più recenti prima; `limit` 1–100 (default 20) |
| `GET` | `/api/settings` | — | `200` `{"takeover_enabled": false}` |
| `PATCH` | `/api/settings` | `{"takeover_enabled": true}` | `200` impostazioni aggiornate (anche via WS `settings` a tutti) · `400` valore mancante |
| `GET` | `/actuator/health` | — | `200` / `503` `{"status": "UP" \| "DOWN", "components": {"db": ..., "mqtt": ...}}` (senza dettagli) |

CORS: `/api/**` e `/ws` accettano le origini di `partybox.cors.allowed-origin-patterns`
(default `http://*:5173`: qualsiasi host della rete sulla porta 5173, dev server o container).

## 5c. Stream SSE del signup

Risposta di `POST /api/signup` (`text/event-stream`). In Spring:
`@PostMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)` che restituisce un
`SseEmitter` con timeout pari alla scadenza del signup (più un margine).

```
event: waiting
data: {"request_id": "uuid", "expires_at": "2026-12-03T21:00:30Z"}

event: done
data: {"request_id": "uuid", "user_id": 43}

event: failed
data: {"request_id": "uuid", "reason": "already_registered" | "internal_error"}

event: expired
data: {"request_id": "uuid"}

event: cancelled
data: {"request_id": "uuid"}
```

- Il primo evento è sempre `waiting`. Poi arriva **uno solo** tra `done`,
  `failed`, `expired` e `cancelled`, e il BE chiude lo stream.
- Ogni 5 s il BE manda un commento SSE (`:ping`) come heartbeat: il client lo
  ignora. Serve al BE per accorgersi che il client ha chiuso lo stream.
- Annullare: `POST /api/signup/{request_id}/cancel` (vedi 3.2, punto 8). Il
  `request_id` arriva solo a chi ha avviato il signup, quindi fa anche da token.
  Chiudere lo stream senza cancel annulla comunque, ma solo al heartbeat fallito.
- Gli esiti del signup arrivano **solo** al client che ha fatto la richiesta.
  Non vengono trasmessi sul WebSocket.

## 5d. Contratto WebSocket BE → FE

Endpoint `ws://<host>:8080/ws`, WebSocket puro (niente STOMP): si usa l'API
`WebSocket` nativa del browser. Il canale è solo server → client. Messaggi JSON con
campo `type`:

```json
{"type": "leaderboard", "generated_at": "...", "entries": [{"rank": 1, "user_id": 42, "first_name": "Mario", "last_name": "Rossi", "last_value_mv": 1234, "last_mg_l": 0.69, "last_percent": 32, "measurements_count": 3, "last_measured_at": "..."}]}
{"type": "status", "state": "IDLE" | "WARMUP" | "OFFLINE" | "SIGNUP" | "MEASURING", "user_id": 42, "expires_at": "..."}
{"type": "measure_started", "user_id": 42, "first_name": "Mario", "last_name": "Rossi"}
{"type": "measure_result", "user_id": 42, "first_name": "Mario", "last_name": "Rossi", "value_mv": 1234, "mg_l": 0.69, "percent": 32, "measured_at": "..."}
{"type": "measure_failed", "user_id": 42, "reason": "timeout" | "invalid_value" | "sensor_not_ready"}
{"type": "card_unknown", "uid": "04A1B2C3D4"}
{"type": "user_registered", "user_id": 43, "first_name": "Luigi", "last_name": "Verdi", "card_uid": "04A1B2C3D4", "registered_at": "..."}
{"type": "devices", "nfc": {"online": true, "since": "..."}, "sensor": {"online": true, "ready": false, "since": "..."}}
{"type": "data_changed", "scope": "users" | "measurements"}
{"type": "settings", "takeover_enabled": false}
```

`user_registered` annuncia a tutti i client che un utente si è registrato (per i log
della dashboard); l'esito del singolo signup resta sullo stream SSE di chi l'ha avviato.

`data_changed` arriva dopo una modifica fatta dalla dashboard (utente rinominato o eliminato, reset):
i client ricaricano liste e log (`GET /api/users`, `GET /api/activity`). Subito prima arriva la
`leaderboard` aggiornata. Un cambio del primo dovuto a una modifica **non** è un "nuovo primo" (niente
annuncio sul TV): l'annuncio parte solo se il nuovo primo è chi ha appena fatto una misura.

`settings` porta le impostazioni della serata, cambiate dalla dashboard (`PATCH /api/settings`).
`takeover_enabled` accende l'annuncio "TOP DESIGNATED DRIVER" sul TV; spento (default all'avvio del BE,
`partybox.takeover.enabled`), il nuovo primo sale sul tabellone senza annuncio. Anche acceso, l'annuncio
parte solo se c'era un primo da spodestare: chi entra in una classifica vuota compare e basta.

Lo `status` `WARMUP` (4.1) arriva quando A2 dichiara `ready: false` a sistema fermo: la dashboard mostra
"Riscaldamento" (si accettano solo nuove registrazioni). Torna `IDLE` quando A2 è pronto.
Lo `status` `OFFLINE` arriva quando un Arduino va offline a sistema fermo: la dashboard mostra "Offline"
con il dispositivo spento (dal messaggio `devices`) e, se è spento il lettore, disabilita il tasto di
registrazione.

`devices` arriva a ogni cambio di presenza (4.3); `since` è null finché il BE non ha
ricevuto nulla da quel dispositivo. `sensor.ready` dice se il sensore ha finito il
riscaldamento; assente finché A2 non l'ha dichiarato.

Alla connessione il BE invia subito lo snapshot `leaderboard`, lo `status`, i
`devices` e i `settings` correnti.

Ordine dei messaggi per una misura riuscita: `status` (MEASURING),
`measure_started`, `status` (IDLE), `measure_result`, `leaderboard`. Il WebSocket serve per leaderboard e stato globale. Gli esiti del
signup passano dallo stream SSE (5c); il messaggio `status` mostra comunque a
tutti i client quando il sistema è in `SIGNUP`.

## 6. Database (MySQL)

Schema generato da Hibernate dalle entity JPA (`partybox-be/.../model/`), così
com'è su MySQL 8.4:

```sql
CREATE TABLE users (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  first_name  VARCHAR(100) NOT NULL,
  last_name   VARCHAR(100) NOT NULL,
  card_uid    VARCHAR(32)  NOT NULL UNIQUE,   -- esadecimale maiuscolo, 4/7/10 byte
  created_at  DATETIME(6)  NOT NULL           -- UTC
);

CREATE TABLE measurements (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id     BIGINT NOT NULL,
  value_mv    INT    NOT NULL,                -- 0..3300
  baseline_mv INT    NULL,                    -- aria pulita prima della misura
  measured_at DATETIME(6) NOT NULL,           -- UTC
  KEY idx_measurements_user (user_id),
  FOREIGN KEY (user_id) REFERENCES users(id)
);

CREATE TABLE measurement_overrides (          -- al massimo un override per utente (5b)
  user_id     BIGINT PRIMARY KEY,
  value_mv    INT    NOT NULL,                -- valore imposto, 0..3300 (in API in mg/l)
  updated_at  DATETIME(6) NOT NULL,           -- UTC
  FOREIGN KEY (user_id) REFERENCES users(id)
);
```

Leaderboard = per utente l'**ultima misura** (`measured_at` più recente; a pari
istante l'`id` più alto), ordinata per `value_mv` decrescente; a pari valore stesso
rank (1, 1, 3). Sono inclusi solo gli utenti con almeno una misura. Una nuova misura
più bassa fa quindi scendere l'utente in classifica (ha smaltito).
Il best per utente resta solo in `GET /api/users` (dashboard).

## 6b. Conversione mV → mg/l → scala 0–100

Su DB si salva il valore grezzo del sensore (`value_mv`). Il BE lo converte in uscita;
la conversione è monotona, quindi l'ordine della classifica non cambia.

1. **mV → mg/l di aria espirata** (scala **inventata, da calibrare** sul sensore reale):
   `mg_l = max(0, (value_mv − 200) / 1500)`, arrotondato a 2 decimali.
   200 mV ≈ aria pulita; 3300 mV (fondo scala) ≈ 2,07 mg/l.
2. **mg/l → percentuale 0–100** (0 sobrio, 100 coma etilico): interpolazione lineare tra
   i punti della tabella, 100 oltre i 2,00 mg/l, arrotondata all'intero.

| Scala | Aria espirata | Sangue | Stato |
|------:|--------------:|-------:|-------|
| 0 | 0,00 mg/l | 0,0 ‰ | Sobrietà completa |
| 5 | 0,10 mg/l | 0,2 ‰ | Leggero calore, rilassamento (oltre il limite per neopatentati in Svizzera) |
| 12 | 0,25 mg/l | 0,5 ‰ | Limite legale alla guida |
| 20 | 0,40 mg/l | 0,8 ‰ | Ebbrezza qualificata |
| 35 | 0,75 mg/l | 1,5 ‰ | Ubriachezza netta |
| 60 | 1,25 mg/l | 2,5 ‰ | Intossicazione grave |
| 85 | 1,75 mg/l | 3,5 ‰ | Stato stuporoso |
| 100 | 2,00+ mg/l | 4,0+ ‰ | Coma etilico |

Campi JSON: `mg_l` (numero, 2 decimali) e `percent` (intero 0–100); nella classifica
`last_mg_l` e `last_percent`, accanto a `last_value_mv` che resta; in `GET /api/users`
`best_mg_l` e `best_percent`.

## 7. Decisioni aperte

- Pin del LED di A2: provvisori come A1 (`D5`, `D4`, `D3`), da confermare. A2 ha un OLED SSD1306 128×64 in I²C (ETH_SPECS 2). L'hardware di A1 è deciso: PN532 in I²C, LED RGB in PWM, OLED Waveshare in SPI (NFC_SPECS 2).
- Criterio di classifica: implementata l'ultima misura per utente (prima era il max
  assoluto); classifica per serata da valutare.
- Calibrazione: la conversione mV → mg/l (6b) è inventata; va tarata sul sensore reale.
- Deploy: `compose.yaml` alla radice avvia tutto (broker, DB, BE, FE); manca un deploy fuori dalla rete locale.
- Sicurezza MQTT (utente/password, TLS) — per ora rete locale senza auth.
- Autenticazione degli endpoint di gestione (`/api/users`, reset): per ora chiunque sulla rete può
  modificare o cancellare i dati.

## 8. Note operative

- Configurazione degli Arduino in `<progetto>/include/config.h`: WiFi, broker, client id,
  topic MQTT (già compilati secondo la sezione 5), tempi e pin (da compilare quando
  l'hardware è noto). È ignorato da git: si parte da `config.example.h` e lo si copia in
  `config.h` con i valori reali. Se il prefisso `alcolbox/` o un topic cambia, va cambiato
  in entrambi i `config.example.h`, nel BE (`application.yaml`) e nei simulatori.
- Il broker deve essere raggiungibile dagli Arduino via IP sulla stessa rete
  (attualmente hotspot, broker `172.20.10.3:1883`).
