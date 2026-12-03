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
| FE | **Frontend** | Leaderboard live via WebSocket + form di signup (esito via SSE) | `partybox-fe/` |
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

Note:
- A1 decide su quale topic pubblicare in base all'ultimo `nfc/status` ricevuto:
  `SIGNUP` → `nfc/signup`, `IDLE` → `nfc/scan`, `BUSY` → non pubblica (o
  pubblica comunque su `scan` e il BE risponde `BUSY`).
- A2 accetta una sola misura alla volta. Un `request` ricevuto mentre misura
  viene ignorato.
- `request_id` permette al BE di scartare risultati e scan duplicati o scaduti.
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
{"type": "leaderboard", "generated_at": "...", "entries": [{"rank": 1, "user_id": 42, "first_name": "Mario", "last_name": "Rossi", "best_value_mv": 1234, "measurements_count": 3, "last_measured_at": "..."}]}
{"type": "status", "state": "IDLE" | "SIGNUP" | "MEASURING", "user_id": 42, "expires_at": "..."}
{"type": "measure_started", "user_id": 42, "first_name": "Mario", "last_name": "Rossi"}
{"type": "measure_result", "user_id": 42, "value_mv": 1234}
{"type": "measure_failed", "user_id": 42, "reason": "timeout"}
{"type": "card_unknown", "uid": "04A1B2C3D4"}
```

Alla connessione il BE invia subito lo snapshot `leaderboard` e lo `status`
corrente.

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

Leaderboard = per utente il **valore massimo** di `value_mv`, ordinato
decrescente; a pari valore stesso rank (1, 1, 3). Sono inclusi solo gli utenti
con almeno una misura.

## 7. Decisioni aperte

- Modello e libreria del lettore NFC su A1.
- Criterio di classifica: implementato il max assoluto; alternative (ultima misura,
  per serata) da valutare.
- Unità mostrata: mV grezzi o conversione in ppm / stima (non calibrata).
- Deploy: `compose.yaml` alla radice avvia tutto (broker, DB, BE, FE); manca un deploy fuori dalla rete locale.
- Sicurezza MQTT (utente/password, TLS) — per ora rete locale senza auth.

## 8. Note operative

- Configurazione rete/broker degli Arduino in `<progetto>/include/config.h`
  (SSID, password WiFi, IP broker). È ignorato da git: si parte da
  `config.example.h` e lo si copia in `config.h` con i valori reali.
- Il broker deve essere raggiungibile dagli Arduino via IP sulla stessa rete
  (attualmente hotspot, broker `172.20.10.3:1883`).
