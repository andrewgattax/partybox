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
| A1 | **Arduino 1 — NFC Reader** | Legge l'UID della card NFC e lo pubblica su MQTT (login o signup); LED di stato pilotati dal BE | `partybox-ard/nfcscanner/` *(scheletro, da implementare)* |
| A2 | **Arduino 2 — Ethanol sensor** | Su comando MQTT esegue una misura di etanolo e pubblica il risultato; LED/display di stato | `partybox-ard/ethsensor/` |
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
4. BE passa a `MEASURING`: status `BUSY` ad A1, status `MEASURING` ad A2,
   feedback `OK` (con nome) ad A1. Poi pubblica il comando di misura con l'`user_id`.
5. **A2** riceve il comando ed esegue la misura (non bloccante, ~3 s, valore max).
6. A2 pubblica la misura completata con `user_id`.
7. BE salva la misura su DB, ricalcola la leaderboard e riporta A1 e A2 a `IDLE`.
   Se il risultato non arriva entro il timeout misura, il BE torna comunque a
   `IDLE` e manda `measure_failed` al FE.
8. BE invia la leaderboard aggiornata via WebSocket.
9. **FE** aggiorna la leaderboard.

### 3.2 Registrazione (signup)

1. Il FE chiama `POST /api/signup` con nome e cognome e legge la risposta come
   stream SSE (`fetch` + `ReadableStream`, non `EventSource`, che supporta solo GET).
2. Il BE verifica di essere `IDLE`. Se non lo è risponde subito `409 Conflict`
   (risposta JSON normale, senza stream).
   Altrimenti crea una richiesta di signup pendente (`request_id`, scadenza),
   risponde `200` con `Content-Type: text/event-stream` e manda subito l'evento
   `waiting`.
3. Il BE pubblica lo status `SIGNUP` ad A1 (con il `request_id`).
   A1 accende il LED di registrazione.
4. L'utente scansiona la card. Essendo in `SIGNUP`, A1 pubblica l'UID sul topic
   **dedicato** `alcolbox/nfc/signup` (non su `scan`), includendo il `request_id`.
5. Il BE controlla che il `request_id` corrisponda alla richiesta pendente e non
   scaduta, e che l'UID non sia già registrato. Poi crea l'utente.
6. Il BE manda un feedback ad A1 (`OK` o `ERROR`) e riporta lo status a `IDLE`.
   Sullo stream SSE manda `done` oppure `failed`, poi chiude lo stream.
7. **Timeout** (default 30 s, configurabile): se non arriva nessuno scan, il BE
   annulla la richiesta, riporta A1 a `IDLE`, manda `expired` e chiude lo stream.
   Uno scan che arriva dopo la scadenza viene ignorato.
8. **Annullamento**: il FE chiama `POST /api/signup/{request_id}/cancel` (bottone
   Annulla; alla chiusura della pagina con `navigator.sendBeacon`). Il BE annulla
   subito il signup, riporta tutto il sistema a `IDLE` (status ad A1, `status` sul
   WebSocket) e manda `cancelled` sullo stream, se ancora aperto, poi lo chiude.
   Come rete di sicurezza, se il client chiude lo stream senza chiamare cancel il
   BE se ne accorge al primo heartbeat fallito (può volerci di più dietro un proxy).

Esiste una sola richiesta di signup alla volta. Durante il signup non partono
misurazioni.

## 4. Stati e status LED

Il BE è l'unica fonte di verità sullo stato del sistema. Lo comunica agli
Arduino, che lo mostrano con LED e display.

### 4.1 Stato globale del BE

| Stato | Significato | Transizioni |
|-------|-------------|-------------|
| `IDLE` | Pronto: uno scan su `nfc/scan` avvia una misura | → `SIGNUP` (POST signup), → `MEASURING` (login ok) |
| `SIGNUP` | In attesa dello scan di una card da registrare | → `IDLE` (scan ricevuto, errore o timeout) |
| `MEASURING` | Misura in corso su A2 per un utente | → `IDLE` (risultato ricevuto o timeout misura, es. 15 s) |

Uno scan su `nfc/scan` ricevuto mentre il BE non è `IDLE` viene ignorato, e il
BE manda un feedback `BUSY` ad A1.

### 4.2 Status per dispositivo

- **A1 (NFC)**: `IDLE` (LED pronto), `SIGNUP` (LED registrazione), `BUSY`
  (misura in corso, scan non accettati).
- **A2 (etanolo)**: `IDLE`, `MEASURING` (con nome utente per il display).
  A2 può comunque mostrare in autonomia il proprio stato locale, per esempio il
  warm-up del sensore.

Gli status sono pubblicati **retained**: un Arduino che si riavvia riceve subito
lo stato corrente. I feedback sono eventi **non retained** e brevi, per esempio
un lampeggio verde o rosso.

### 4.3 Presenza (online/offline)

Ogni Arduino dichiara se è connesso, così la dashboard sa se è acceso:
1. Alla connessione MQTT imposta come **Last Will** `{"online": false}` (retained, QoS 1)
   sul proprio topic di presenza: se cade la connessione, è il broker a pubblicarlo.
2. Appena connesso pubblica `{"online": true}` (retained).
3. Prima di uno spegnimento ordinato pubblica `{"online": false}` (retained).

Il BE tiene lo stato di presenza (con l'istante dell'ultimo cambio) e lo inoltra al FE.
Essendo retained, il BE lo riceve anche se si avvia dopo gli Arduino.

## 5. Contratto MQTT

Payload in JSON. Prefisso topic `alcolbox/`.

| Topic | Direzione | Retained | Payload |
|-------|-----------|----------|---------|
| `alcolbox/nfc/scan` | A1 → BE | no | `{"uid": "04A1B2C3D4"}` |
| `alcolbox/nfc/signup` | A1 → BE | no | `{"uid": "04A1B2C3D4", "request_id": "uuid"}` |
| `alcolbox/nfc/status` | BE → A1 | **sì** | `{"state": "IDLE"}` · `{"state": "SIGNUP", "request_id": "uuid", "expires_in_s": 30}` · `{"state": "BUSY"}` |
| `alcolbox/nfc/feedback` | BE → A1 | no | `{"result": "OK" \| "ERROR" \| "BUSY", "reason": "card_unknown" \| "already_registered" \| "expired" \| ..., "name": "Mario Rossi"}` |
| `alcolbox/measure/request` | BE → A2 | no | `{"user_id": 42, "request_id": "uuid"}` |
| `alcolbox/measure/result` | A2 → BE | no | `{"user_id": 42, "request_id": "uuid", "value_mv": 1234}` |
| `alcolbox/sensor/status` | BE → A2 | **sì** | `{"state": "IDLE"}` · `{"state": "MEASURING", "user_id": 42, "name": "Mario Rossi"}` |
| `alcolbox/nfc/online` | A1 → BE | **sì** | `{"online": true}` · Last Will `{"online": false}` (vedi 4.3) |
| `alcolbox/sensor/online` | A2 → BE | **sì** | `{"online": true}` · Last Will `{"online": false}` (vedi 4.3) |

Note:
- A1 decide su quale topic pubblicare in base all'ultimo `nfc/status` ricevuto:
  `SIGNUP` → `nfc/signup`, `IDLE` → `nfc/scan`, `BUSY` → non pubblica (o
  pubblica comunque su `scan` e il BE risponde `BUSY`).
- A2 accetta una sola misura alla volta. Un `request` ricevuto mentre misura
  viene ignorato.
- `request_id` permette al BE di scartare risultati e scan duplicati o scaduti.
- Presenza (`*/online`): implementata nei simulatori (`partybox-sim/`), da aggiungere ai firmware.
- **Stato attuale del firmware A2** (`partybox-ard/ethsensor/`): ascolta il topic
  `ethsensor`, accetta il payload testuale `MEASURE` e pubblica
  `Max Value: <mV>` sullo stesso topic. Va migrato al contratto sopra.

## 5b. API REST BE

Tutti i JSON (REST, SSE, MQTT, WS) sono in `snake_case`. Gli errori REST sono
`application/problem+json` (RFC 9457) con un campo `code` (vedi `partybox-be/BACKEND_SPECS.md`, A.3).

| Metodo | Path | Body | Risposte |
|--------|------|------|----------|
| `POST` | `/api/signup` | `{"first_name": "Mario", "last_name": "Rossi"}` | `200` stream SSE (vedi 5c) · `409` BE non `IDLE` · `400` dati non validi |
| `POST` | `/api/signup/{request_id}/cancel` | — | `204` sempre, anche se il signup era già concluso (idempotente) · `400` `request_id` non UUID |
| `GET` | `/api/leaderboard` | — | `200` stesso formato del messaggio WS `leaderboard` |
| `GET` | `/api/status` | — | `200` `{"state": "IDLE" \| "SIGNUP" \| "MEASURING", "user_id"?, "expires_at"?}` |
| `GET` | `/api/devices` | — | `200` stesso formato del messaggio WS `devices` (senza `type`) |
| `GET` | `/api/users` | — | `200` `[{"user_id", "first_name", "last_name", "registered_at", "measurements_count", "best_mg_l"?, "best_percent"?}]`, più recenti prima (best assenti se nessuna misura) |
| `PATCH` | `/api/users/{id}` | `{"first_name", "last_name"}` | `200` utente aggiornato · `400` dati non validi · `404` |
| `DELETE` | `/api/users/{id}` | — | `204` utente e sue misure eliminati · `404` · `409` sistema non `IDLE` |
| `DELETE` | `/api/users` | — | `204` **tutti** gli utenti e tutte le misure eliminati · `409` sistema non `IDLE` |
| `DELETE` | `/api/measurements` | — | `204` **tutte** le misure eliminate (gli utenti restano) · `409` sistema non `IDLE` |

Gli endpoint di gestione (`/api/users`, `DELETE /api/measurements`) servono alla dashboard
dell'operatore. Le eliminazioni sono rifiutate con `409` (`system_busy`) durante una misura o un
signup. Dopo ogni modifica il BE manda via WebSocket la `leaderboard` aggiornata e `data_changed`.
| `GET` | `/api/activity?limit=20` | — | `200` `{"registrations": [{"user_id", "first_name", "last_name", "registered_at"}], "measurements": [{"measurement_id", "user_id", "first_name", "last_name", "value_mv", "mg_l", "percent", "measured_at"}]}`, più recenti prima; `limit` 1–100 (default 20) |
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
{"type": "status", "state": "IDLE" | "SIGNUP" | "MEASURING", "user_id": 42, "expires_at": "..."}
{"type": "measure_started", "user_id": 42, "first_name": "Mario", "last_name": "Rossi"}
{"type": "measure_result", "user_id": 42, "first_name": "Mario", "last_name": "Rossi", "value_mv": 1234, "mg_l": 0.69, "percent": 32, "measured_at": "..."}
{"type": "measure_failed", "user_id": 42, "reason": "timeout"}
{"type": "card_unknown", "uid": "04A1B2C3D4"}
{"type": "user_registered", "user_id": 43, "first_name": "Luigi", "last_name": "Verdi", "registered_at": "..."}
{"type": "devices", "nfc": {"online": true, "since": "..."}, "sensor": {"online": false, "since": "..."}}
{"type": "data_changed", "scope": "users" | "measurements"}
```

`user_registered` annuncia a tutti i client che un utente si è registrato (per i log
della dashboard); l'esito del singolo signup resta sullo stream SSE di chi l'ha avviato.

`data_changed` arriva dopo una modifica fatta dalla dashboard (utente rinominato o eliminato, reset):
i client ricaricano liste e log (`GET /api/users`, `GET /api/activity`). Subito prima arriva la
`leaderboard` aggiornata. Un cambio del primo dovuto a una modifica **non** è un "nuovo primo" (niente
annuncio sul TV): l'annuncio parte solo se il nuovo primo è chi ha appena fatto una misura.

`devices` arriva a ogni cambio di presenza (4.3); `since` è null finché il BE non ha
ricevuto nulla da quel dispositivo.

Alla connessione il BE invia subito lo snapshot `leaderboard`, lo `status` e i
`devices` correnti.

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
  measured_at DATETIME(6) NOT NULL,           -- UTC
  KEY idx_measurements_user (user_id),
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

- Modello e libreria del lettore NFC su A1.
- Criterio di classifica: implementata l'ultima misura per utente (prima era il max
  assoluto); classifica per serata da valutare.
- Calibrazione: la conversione mV → mg/l (6b) è inventata; va tarata sul sensore reale.
- Deploy: `compose.yaml` alla radice avvia tutto (broker, DB, BE, FE); manca un deploy fuori dalla rete locale.
- Sicurezza MQTT (utente/password, TLS) — per ora rete locale senza auth.
- Autenticazione degli endpoint di gestione (`/api/users`, reset): per ora chiunque sulla rete può
  modificare o cancellare i dati.

## 8. Note operative

- Configurazione rete/broker degli Arduino in `<progetto>/include/config.h`
  (SSID, password WiFi, IP broker). È ignorato da git: si parte da
  `config.example.h` e lo si copia in `config.h` con i valori reali.
- Il broker deve essere raggiungibile dagli Arduino via IP sulla stessa rete
  (attualmente hotspot, broker `172.20.10.3:1883`).
