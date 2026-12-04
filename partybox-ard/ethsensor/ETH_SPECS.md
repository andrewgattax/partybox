# ETH_SPECS — Arduino 2, sensore etanolo

Specifiche del firmware di A2 (`partybox-ard/ethsensor/`). Stati, segnali LED e contratto
MQTT vengono da [`PROJECT_SPECS.md`](../../PROJECT_SPECS.md) (sezioni 3, 4 e 5): questo file
dice **come A2 reagisce** a ogni evento. Se cambia il contratto si aggiorna prima
PROJECT_SPECS, poi questo file.

Legenda: **DA COMPILARE** = dipende dall'hardware, ancora sconosciuto.

## 1. Ruolo

- Su comando del BE (`measure/request`) fa un conto alla rovescia, rileva il soffio, ne misura
  l'etanolo e pubblica il valore massimo in mV (`measure/result`), con la linea di base in aria pulita.
- Dichiara al BE se il sensore è pronto (fine del riscaldamento), così i login non partono a vuoto.
- Mostra con un LED il proprio stato: connessione, riscaldamento, pronto, misura.
- Non conosce utenti né classifica: riceve `user_id` e `request_id` e li restituisce.
  Conversione in mg/l, salvataggio e classifica li fa il BE.

## 2. Hardware

| Componente | Modello | Interfaccia e pin | Note |
|------------|---------|-------------------|------|
| MCU | Arduino **Portenta H7**, core M7 | — | Framework Arduino (mbed), PlatformIO `portenta_h7_m7`, WiFi integrato |
| Sensore etanolo | **DFRobot SEN0569** (Fermion MEMS EtOH) | Analogico su `A0`; VCC → +3V3, GND → GND | Alimentare a **3.3 V** (non 5 V). Warm-up > 5 min |
| LED di stato | LED RGB (come A1) | PWM 8 bit, tre pin PWM DA COMPILARE (in `config.h`) | Libreria `StatusLed`, vedi sotto |
| Indicatore del conto alla rovescia | DA COMPILARE (se presente: piccolo display o barra di LED) | DA COMPILARE | Mostra "3, 2, 1, soffia!" (6.3). Senza, basta il LED di stato |

**LED**: come A1, un LED RGB in PWM pilotato dalla libreria condivisa `StatusLed`
(`../lib/StatusLed/`): respira sempre, colori dall'enum `LedColor`, esiti come 3 lampi
(`setColor(coloreStato, coloreEsito)`). Colori e valori RGB in PROJECT_SPECS 4.5 e in NFC_SPECS 2.
Pin (in `config.h`): DA COMPILARE, servono tre pin PWM.

## 3. Configurazione (`include/config.h`)

Si parte da `include/config.example.h` (versionato) e lo si copia in `include/config.h`
(ignorato da git, contiene le credenziali WiFi).

| Gruppo | Costanti |
|--------|----------|
| WiFi | `WIFI_SSID`, `WIFI_PASSWORD` |
| MQTT | `MQTT_BROKER`, `MQTT_PORT`, `MQTT_CLIENT_ID` (unico sul broker), `MQTT_KEEPALIVE_S`, `MQTT_BUFFER_SIZE` |
| Topic | `TOPIC_MEASURE_REQUEST`, `TOPIC_MEASURE_RESULT`, `TOPIC_SENSOR_STATUS`, `TOPIC_SENSOR_ONLINE` (già compilati, PROJECT_SPECS 5); `MQTT_TOPIC` è quello del protocollo vecchio, da togliere con la migrazione (8) |
| Tempi | `RETRY_DELAY_MS`, `BLINK_FAST_MS` (lampi di un esito), `BREATH_PERIOD_MS`, `BREATH_MIN_PERCENT`, `WARMUP_MS`, `COUNTDOWN_MS`, `MEASURE_MAX_MS`, `WATCHDOG_TIMEOUT_MS`; `MEASURE_DURATION_MS` solo per il firmware attuale (finestra fissa, da togliere con la migrazione) |
| Soffio | `BLOW_THRESHOLD_MV`, `BLOW_WAIT_MS`, `BLOW_END_DROP_PCT`, `BLOW_END_MS` (6.4) |
| Linea di base | `BASELINE_INTERVAL_MS`, `BASELINE_SAMPLES` (6.5) |
| Debug | `SERIAL_BAUD` |
| Hardware | pin del LED: DA COMPILARE (commentati nel file). Il pin del sensore (`A0`) e i parametri di campionamento stanno in `src/sensors/ethanol.cpp` |

## 4. Struttura del firmware

Esistente, da estendere (CLAUDE.md, "Convenzioni": niente `delay()` lunghi nel `loop()`):

| Modulo | Cosa fa |
|--------|---------|
| `src/net/` | WiFi e MQTT. Da rendere **non bloccanti** (oggi `connect()` cicla con `delay(RETRY_DELAY_MS)`) e da estendere con Last Will, presenza, più topic |
| `src/sensors/ethanol` | Misura non bloccante (c'è già): `startMeasurement()`, `update()`, `maxValueMv()`. Da aggiungere `abort()`, il rilevamento del soffio (6.4) e la lettura della linea di base (6.5) |
| `src/ui/led` | Nuovo: segnali logici → pin, esiti temporanei |
| `src/app/` | Nuovo: macchina a stati (stato locale, status del BE, misura in corso) |
| `src/main.cpp` | `setup()` (watchdog compreso) e `loop()` che chiama gli `update()` e rinfresca il watchdog |

Dati in memoria: `localState` (`BOOT` · `WIFI_CONNECTING` · `MQTT_CONNECTING` · `WAITING_STATUS`
· `WARMUP` · `IDLE` · `MEASURING` · `COUNTDOWN` · `SAMPLING`, PROJECT_SPECS 4.4); ultimo status del
BE (`state`, `user_id`, `name`); misura in corso (`user_id`, `request_id`); istante di accensione
(per il warm-up); ultima linea di base; esito in corso con la sua scadenza.

### Campionamento

- Un campione ogni 100 ms da `A0`, ADC a 12 bit (`analogReadResolution(12)`), convertito in mV
  con riferimento 3300 mV (già implementato).
- Media mobile su 8 campioni: il sensore MEMS è rumoroso, così il massimo non è un picco di
  rumore (già implementato).
- Risultato: il **massimo** della media mobile durante il soffio (6.4), intero in mV, limitato
  a 0–3300 (il BE scarta valori fuori range).

## 5. MQTT

- **Connessione**: client id `MQTT_CLIENT_ID`, keep-alive `MQTT_KEEPALIVE_S` (6 s: Last Will entro ~9 s), Last Will
  `{"online": false}` retained QoS 1 su `TOPIC_SENSOR_ONLINE` (PROJECT_SPECS 4.3).
- **Appena connesso**, in quest'ordine:
  1. si iscrive a `TOPIC_SENSOR_STATUS` e `TOPIC_MEASURE_REQUEST`;
  2. pubblica la presenza retained su `TOPIC_SENSOR_ONLINE`: `{"online": true, "ready": false}`
     durante il warm-up, `{"online": true, "ready": true}` dopo;
  3. passa a `WAITING_STATUS`, o resta in `WARMUP` se il riscaldamento non è finito.
- **A fine warm-up** ripubblica la presenza con `"ready": true` (retained).
- **Pubblica** `{"user_id": 42, "request_id": "uuid", "value_mv": 1234, "baseline_mv": 210}` su
  `TOPIC_MEASURE_RESULT`, con `user_id` e `request_id` copiati dalla richiesta (`baseline_mv`
  omesso se non c'è ancora una linea di base).
- **Parsing**: JSON con **ArduinoJson** (da aggiungere a `lib_deps` in `platformio.ini`). Un
  messaggio non valido si ignora, con log sul seriale.

## 6. Eventi e reazioni

LED: colori di PROJECT_SPECS 4.5 (il LED respira sempre). "Esito" = 3 lampi del colore indicato
(750 ms), poi il colore dello stato corrente.

### 6.1 Connessione e avvio

| Evento | Reazione | LED |
|--------|----------|-----|
| Accensione | Init di LED e ADC, parte il conto del warm-up, connessione WiFi | ⚪ bianco |
| WiFi assente o caduto | `WIFI_CONNECTING`, riprova ogni `RETRY_DELAY_MS` | 🔴 rosso |
| Broker non raggiungibile o connessione persa | `MQTT_CONNECTING`, riprova ogni `RETRY_DELAY_MS` | 🟠 arancione |
| Connesso, warm-up non finito | `WARMUP` (iscrizioni e presenza `ready: false` già fatte) | 🟣 viola |
| Connesso, nessuno status ancora ricevuto | `WAITING_STATUS` | 🩵 ciano |
| Warm-up finito | Presenza `ready: true`; prima linea di base (6.5); passa allo stato dell'ultimo status ricevuto (o `WAITING_STATUS`) | come lo stato |
| `loop()` bloccato oltre `WATCHDOG_TIMEOUT_MS` | Il watchdog hardware riavvia la scheda (log al riavvio: causa reset); il warm-up riparte | ⚪ bianco |
| Riconnessione | Come sopra; lo status retained riallinea A2 | — |

Il warm-up vale dall'accensione, anche se nel frattempo WiFi o broker cadono. Durante una
disconnessione il LED mostra la connessione (ha la precedenza sul warm-up).

### 6.2 Status dal BE (`sensor/status`)

| Status | Reazione | LED |
|--------|----------|-----|
| `IDLE` | `localState = IDLE`. Se era in `COUNTDOWN` o `SAMPLING`: **interrompe** la misura senza pubblicare (il BE è già andato in timeout o ha annullato) | 🟢 verde |
| `MEASURING` (`user_id`, `name`) | `localState = MEASURING`: l'utente si prepara, il comando arriva subito dopo | 🟡 giallo |
| Ricevuto durante `WARMUP` | Salvato; applicato a fine warm-up | 🟣 viola (invariato) |
| Uguale a quello attuale, o non valido | Nessun cambiamento (non valido: log) | — |

### 6.3 Comando di misura (`measure/request`)

| Situazione | Reazione | LED |
|------------|----------|-----|
| Nessuna misura in corso | `COUNTDOWN`: salva `user_id` e `request_id`; conto alla rovescia di `COUNTDOWN_MS` (3 s: "3, 2, 1, soffia!" sull'indicatore, se c'è); poi `SAMPLING` (6.4). Non serve aver già ricevuto lo status `MEASURING`: il comando basta | 🟡 giallo con 3 lampi ⚪ bianchi a ogni secondo (`setColor(YELLOW, WHITE)` a ogni tick), poi 🔵 blu |
| Misura già in corso (qualsiasi `request_id`) | Ignorata, log sul seriale (PROJECT_SPECS 5) | — |
| Durante `WARMUP` | Ignorata, log sul seriale. Non dovrebbe succedere: con `ready: false` il BE rifiuta i login | — |
| Payload non valido (manca `user_id` o `request_id`) | Ignorata, log sul seriale | — |

### 6.4 Soffio e fine della misura

In `SAMPLING` la misura segue il soffio invece di una finestra fissa:

1. **Attesa del soffio**: si aspetta che la media superi `linea di base + BLOW_THRESHOLD_MV`, al
   massimo per `BLOW_WAIT_MS`.
2. **Soffio**: si tiene il massimo della media mobile.
3. **Fine**: quando la media scende sotto il massimo di `BLOW_END_DROP_PCT` per `BLOW_END_MS`
   (il soffio è finito), oppure dopo `MEASURE_MAX_MS` dall'inizio di `SAMPLING`.

Tempi: `COUNTDOWN_MS` + `MEASURE_MAX_MS` (3 + 8 s) devono restare ben sotto il timeout misura
del BE (15 s).

| Situazione | Reazione | LED |
|------------|----------|-----|
| Nessun soffio entro `BLOW_WAIT_MS` | Pubblica comunque il massimo letto (circa la linea di base): l'utente non ha soffiato e il valore è basso | esito 🟢 verde |
| Fine del soffio o `MEASURE_MAX_MS` trascorsi | Pubblica il risultato; torna allo stato dell'ultimo status (normalmente `MEASURING` finché il BE non manda `IDLE`) | esito 🟢 verde |
| Publish fallito (broker caduto durante la misura) | Nessun nuovo tentativo: il BE va in timeout. Log sul seriale | esito 🔴 rosso |
| `analogRead()` fallita | Campione saltato, log; se fallisce tutta la misura, non pubblica nulla | esito 🔴 rosso |
| Status `IDLE` durante `COUNTDOWN` o `SAMPLING` | Interrotta senza pubblicare (6.2) | 🟢 verde |

### 6.5 Linea di base

In `IDLE`, ogni `BASELINE_INTERVAL_MS` (default 60 s), A2 legge `BASELINE_SAMPLES` campioni in
aria pulita e ne tiene la media come linea di base. Serve a:

- rilevare l'inizio del soffio (6.4);
- tarare la conversione in mg/l (PROJECT_SPECS 6b): il BE la riceve con ogni risultato
  (`baseline_mv`) e la salva accanto alla misura.

Non si legge durante `WARMUP` (valori non affidabili) né durante una misura.

### 6.6 Casi limite


| Situazione | Reazione |
|------------|----------|
| Il BE si riavvia | Ripubblica `sensor/status` `IDLE`: A2 torna a `IDLE` (interrompendo un'eventuale misura) |
| Risultato in ritardo (misura più lunga del timeout del BE, 15 s) | Il BE lo scarta: `COUNTDOWN_MS + MEASURE_MAX_MS` deve restare ben sotto i 15 s |
| `millis()` che riparte da zero (~49 giorni) | Confronti con `now - start >= durata` (aritmetica unsigned) |

## 7. Decisioni confermate

Le proposte iniziali, tutte confermate:

- **Sensore pronto**: presenza con `ready` (false durante il warm-up). Il BE rifiuta i login
  finché il sensore non è pronto, con il feedback `ERROR sensor_not_ready` ad A1, e la dashboard
  lo mostra.
- **Conto alla rovescia** di 3 s prima del campionamento (`COUNTDOWN`), sul LED e sull'indicatore se c'è.
- **Rilevamento del soffio** al posto della finestra fissa (6.4).
- **Linea di base** in aria pulita, inviata con ogni risultato (`baseline_mv`).
- **Watchdog** hardware.
- **ArduinoJson** per il parsing.

## 8. Migrazione dal firmware attuale

Oggi A2 ascolta il topic `ethsensor`, accetta il testo `MEASURE` e risponde `Max Value: <mV>`
sullo stesso topic. Da fare:

1. Topic e payload JSON del contratto (5), con `user_id` e `request_id`.
2. Presenza con Last Will (`TOPIC_SENSOR_ONLINE`).
3. Iscrizione a `sensor/status` e macchina a stati (6).
4. Warm-up (`WARMUP_MS`) con presenza `ready`, e modulo LED.
5. Conto alla rovescia, rilevamento del soffio e linea di base (6.3–6.5).
6. Connessioni WiFi e MQTT non bloccanti; watchdog.
7. Togliere `MQTT_TOPIC` e `MEASURE_DURATION_MS` da `config.h` e `config.example.h`.

## 9. Prove

```bash
docker exec partybox-mosquitto mosquitto_sub -v -t 'alcolbox/#'
docker exec partybox-mosquitto mosquitto_pub -r -t alcolbox/sensor/status -m '{"state":"MEASURING","user_id":42,"name":"Mario Rossi"}'
docker exec partybox-mosquitto mosquitto_pub -t alcolbox/measure/request -m '{"user_id":42,"request_id":"r1"}'
```

Checklist:
- [ ] Ogni riga di 6 prodotta almeno una volta, con il LED atteso.
- [ ] Una richiesta durante una misura: ignorata.
- [ ] Nessun soffio: risultato vicino alla linea di base dopo `BLOW_WAIT_MS`.
- [ ] Soffio breve: la misura si chiude prima di `MEASURE_MAX_MS`.
- [ ] Presenza `ready: false` all'accensione, `ready: true` dopo `WARMUP_MS`.
- [ ] Status `IDLE` durante una misura: interrotta, nessun risultato.
- [ ] Broker fermato: LED di connessione, Last Will visibile nella dashboard.
- [ ] Misura vera con il backend: valore in classifica.
