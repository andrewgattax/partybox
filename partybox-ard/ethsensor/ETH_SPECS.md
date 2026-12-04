# ETH_SPECS — Arduino 2, sensore etanolo

Specifiche del firmware di A2 (`partybox-ard/ethsensor/`). Stati, segnali LED e contratto
MQTT vengono da [`PROJECT_SPECS.md`](../../PROJECT_SPECS.md) (sezioni 3, 4 e 5): questo file
dice **come A2 reagisce** a ogni evento. Se cambia il contratto si aggiorna prima
PROJECT_SPECS, poi questo file.

Legenda: **[proposal]** = proposta da confermare · **DA COMPILARE** = dipende
dall'hardware, ancora sconosciuto.

## 1. Ruolo

- Su comando del BE (`measure/request`) misura l'etanolo nel respiro per
  `MEASURE_DURATION_MS` e pubblica il valore massimo in mV (`measure/result`).
- Mostra con un LED il proprio stato: connessione, riscaldamento, pronto, misura.
- Non conosce utenti né classifica: riceve `user_id` e `request_id` e li restituisce.
  Conversione in mg/l, salvataggio e classifica li fa il BE.

## 2. Hardware

| Componente | Modello | Interfaccia e pin | Note |
|------------|---------|-------------------|------|
| MCU | Arduino **Portenta H7**, core M7 | — | Framework Arduino (mbed), PlatformIO `portenta_h7_m7`, WiFi integrato |
| Sensore etanolo | **DFRobot SEN0569** (Fermion MEMS EtOH) | Analogico su `A0`; VCC → +3V3, GND → GND | Alimentare a **3.3 V** (non 5 V). Warm-up > 5 min |
| LED di stato | DA COMPILARE | DA COMPILARE | Mappatura dei colori qui sotto |
| Display | nessuno (solo A1 ha l'OLED) | — | [proposal] un piccolo display o una barra di LED per il conto alla rovescia "soffia!" |

**Mappatura dei segnali LED** (DA COMPILARE), come in NFC_SPECS:

| Segnale logico | Come si ottiene sull'hardware |
|----------------|-------------------------------|
| ⚪ BIANCO | DA COMPILARE |
| 🔴 ROSSO | DA COMPILARE |
| 🟡 GIALLO | DA COMPILARE |
| 🟢 VERDE | DA COMPILARE |
| 🔵 BLU | DA COMPILARE |
| 🟣 VIOLA | DA COMPILARE (es. R+B) |

## 3. Configurazione (`include/config.h`)

Si parte da `include/config.example.h` (versionato) e lo si copia in `include/config.h`
(ignorato da git, contiene le credenziali WiFi).

| Gruppo | Costanti |
|--------|----------|
| WiFi | `WIFI_SSID`, `WIFI_PASSWORD` |
| MQTT | `MQTT_BROKER`, `MQTT_PORT`, `MQTT_CLIENT_ID` (unico sul broker), `MQTT_KEEPALIVE_S`, `MQTT_BUFFER_SIZE` |
| Topic | `TOPIC_MEASURE_REQUEST`, `TOPIC_MEASURE_RESULT`, `TOPIC_SENSOR_STATUS`, `TOPIC_SENSOR_ONLINE` (già compilati, PROJECT_SPECS 5); `MQTT_TOPIC` è quello del protocollo vecchio, da togliere con la migrazione (8) |
| Tempi | `RETRY_DELAY_MS`, `BLINK_SLOW_MS`, `BLINK_FAST_MS`, `FEEDBACK_MS`, `WARMUP_MS`, `MEASURE_DURATION_MS` |
| Debug | `SERIAL_BAUD` |
| Hardware | pin del LED: DA COMPILARE (commentati nel file). Il pin del sensore (`A0`) e i parametri di campionamento stanno in `src/sensors/ethanol.cpp` |

## 4. Struttura del firmware

Esistente, da estendere (CLAUDE.md, "Convenzioni": niente `delay()` lunghi nel `loop()`):

| Modulo | Cosa fa |
|--------|---------|
| `src/net/` | WiFi e MQTT. Da rendere **non bloccanti** (oggi `connect()` cicla con `delay(RETRY_DELAY_MS)`) e da estendere con Last Will, presenza, più topic |
| `src/sensors/ethanol` | Misura non bloccante (c'è già): `startMeasurement()`, `update()`, `maxValueMv()`. Da aggiungere `abort()` |
| `src/ui/led` | Nuovo: segnali logici → pin, esiti temporanei |
| `src/app/` | Nuovo: macchina a stati (stato locale, status del BE, misura in corso) |

Dati in memoria: `localState` (`BOOT` · `WIFI_CONNECTING` · `MQTT_CONNECTING` · `WAITING_STATUS`
· `WARMUP` · `IDLE` · `MEASURING` · `SAMPLING`, PROJECT_SPECS 4.4); ultimo status del BE
(`state`, `user_id`, `name`); misura in corso (`user_id`, `request_id`); istante di accensione
(per il warm-up); esito in corso con la sua scadenza.

### Campionamento (già implementato)

- Un campione ogni 100 ms da `A0`, ADC a 12 bit (`analogReadResolution(12)`), convertito in mV
  con riferimento 3300 mV.
- Media mobile su 8 campioni: il sensore MEMS è rumoroso, così il massimo non è un picco di rumore.
- Risultato: il **massimo** della media mobile durante `MEASURE_DURATION_MS`, intero in mV,
  limitato a 0–3300 (il BE scarta valori fuori range).

## 5. MQTT

- **Connessione**: client id `MQTT_CLIENT_ID`, keep-alive `MQTT_KEEPALIVE_S`, Last Will
  `{"online": false}` retained QoS 1 su `TOPIC_SENSOR_ONLINE` (PROJECT_SPECS 4.3).
- **Appena connesso**, in quest'ordine:
  1. si iscrive a `TOPIC_SENSOR_STATUS` e `TOPIC_MEASURE_REQUEST`;
  2. pubblica `{"online": true}` retained su `TOPIC_SENSOR_ONLINE`;
  3. passa a `WAITING_STATUS`, o resta in `WARMUP` se il riscaldamento non è finito.
- **Pubblica** `{"user_id": 42, "request_id": "uuid", "value_mv": 1234}` su
  `TOPIC_MEASURE_RESULT`, con `user_id` e `request_id` copiati dalla richiesta.
- **Parsing**: JSON ([proposal] ArduinoJson). Un messaggio non valido si ignora, con log sul seriale.

## 6. Eventi e reazioni

LED: segnali di PROJECT_SPECS 4.5. "Esito" = segnale temporaneo per `FEEDBACK_MS`, poi quello
dello stato corrente.

### 6.1 Connessione e avvio

| Evento | Reazione | LED |
|--------|----------|-----|
| Accensione | Init di LED e ADC, parte il conto del warm-up, connessione WiFi | ⚪ fisso |
| WiFi assente o caduto | `WIFI_CONNECTING`, riprova ogni `RETRY_DELAY_MS` | 🔴 lento |
| Broker non raggiungibile o connessione persa | `MQTT_CONNECTING`, riprova ogni `RETRY_DELAY_MS` | 🔴 veloce |
| Connesso, warm-up non finito | `WARMUP` (iscrizioni e presenza già fatte) | 🟣 lento |
| Connesso, nessuno status ancora ricevuto | `WAITING_STATUS` | 🟡 lento |
| Warm-up finito | Passa allo stato dell'ultimo status ricevuto (o `WAITING_STATUS`) | come lo stato |
| Riconnessione | Come sopra; lo status retained riallinea A2 | — |

Il warm-up vale dall'accensione, anche se nel frattempo WiFi o broker cadono. Durante una
disconnessione il LED mostra la connessione (ha la precedenza sul warm-up).

### 6.2 Status dal BE (`sensor/status`)

| Status | Reazione | LED |
|--------|----------|-----|
| `IDLE` | `localState = IDLE`. Se stava campionando: **interrompe** la misura senza pubblicare (il BE è già andato in timeout o ha annullato) | 🟢 fisso |
| `MEASURING` (`user_id`, `name`) | `localState = MEASURING`: l'utente si prepara, il comando arriva subito dopo | 🔵 fisso |
| Ricevuto durante `WARMUP` | Salvato; applicato a fine warm-up | 🟣 lento (invariato) |
| Uguale a quello attuale, o non valido | Nessun cambiamento (non valido: log) | — |

### 6.3 Comando di misura (`measure/request`)

| Situazione | Reazione | LED |
|------------|----------|-----|
| Nessuna misura in corso | `SAMPLING`: salva `user_id` e `request_id`, `ethanol::startMeasurement(MEASURE_DURATION_MS)`. Non serve aver già ricevuto lo status `MEASURING`: il comando basta | 🔵 veloce |
| Misura già in corso (qualsiasi `request_id`) | Ignorata, log sul seriale (PROJECT_SPECS 5) | — |
| Durante `WARMUP` | Ignorata, log sul seriale: il BE va in timeout (15 s) e la dashboard mostra la misura fallita. [proposal] vedi 7 | — |
| Payload non valido (manca `user_id` o `request_id`) | Ignorata, log sul seriale | — |

### 6.4 Fine della misura

| Situazione | Reazione | LED |
|------------|----------|-----|
| `MEASURE_DURATION_MS` trascorsi | Pubblica il risultato; torna allo stato dell'ultimo status (normalmente `MEASURING` finché il BE non manda `IDLE`) | esito 🟢 veloce |
| Publish fallito (broker caduto durante la misura) | Nessun nuovo tentativo: il BE va in timeout. Log sul seriale | esito 🔴 fisso |
| `analogRead()` fallita | Campione saltato, log; se fallisce tutta la misura, non pubblica nulla | esito 🔴 fisso |
| Status `IDLE` durante la misura | Interrotta senza pubblicare (6.2) | 🟢 fisso |

### 6.5 Casi limite

| Situazione | Reazione |
|------------|----------|
| Il BE si riavvia | Ripubblica `sensor/status` `IDLE`: A2 torna a `IDLE` (interrompendo un'eventuale misura) |
| Risultato in ritardo (misura più lunga del timeout del BE, 15 s) | Il BE lo scarta: `MEASURE_DURATION_MS` deve restare ben sotto i 15 s |
| `millis()` che riparte da zero (~49 giorni) | Confronti con `now - start >= durata` (aritmetica unsigned) |

## 7. Proposte

- [proposal] **Stato del sensore per il BE**: presenza `{"online": true, "ready": false}` durante il
  warm-up e `ready: true` dopo. Il BE rifiuterebbe i login finché il sensore non è pronto
  (feedback `BUSY` o un nuovo `ERROR sensor_warming_up` ad A1), invece di far fallire la misura.
- [proposal] **Conto alla rovescia** prima del campionamento: 3 s di LED o display "3, 2, 1, soffia!"
  dopo `MEASURING`, così il picco cade nella finestra di misura.
- [proposal] **Rilevamento del soffio**: campionare finché il valore sale e chiudere dopo un
  calo, invece di una finestra fissa.
- [proposal] **Linea di base**: leggere il valore in aria pulita durante `IDLE` e mandarlo insieme
  al risultato (`baseline_mv`), utile per tarare la conversione in mg/l (PROJECT_SPECS 6b).
- [proposal] Watchdog hardware per riavviarsi se il `loop()` si blocca.

## 8. Migrazione dal firmware attuale

Oggi A2 ascolta il topic `ethsensor`, accetta il testo `MEASURE` e risponde `Max Value: <mV>`
sullo stesso topic. Da fare:

1. Topic e payload JSON del contratto (5), con `user_id` e `request_id`.
2. Presenza con Last Will (`TOPIC_SENSOR_ONLINE`).
3. Iscrizione a `sensor/status` e macchina a stati (6).
4. Warm-up (`WARMUP_MS`) e modulo LED.
5. Connessioni WiFi e MQTT non bloccanti.
6. Togliere `MQTT_TOPIC` da `config.h` e `config.example.h`.

## 9. Prove

```bash
docker exec partybox-mosquitto mosquitto_sub -v -t 'alcolbox/#'
docker exec partybox-mosquitto mosquitto_pub -r -t alcolbox/sensor/status -m '{"state":"MEASURING","user_id":42,"name":"Mario Rossi"}'
docker exec partybox-mosquitto mosquitto_pub -t alcolbox/measure/request -m '{"user_id":42,"request_id":"r1"}'
```

Checklist:
- [ ] Ogni riga di 6 prodotta almeno una volta, con il LED atteso.
- [ ] Una richiesta durante una misura: ignorata.
- [ ] Status `IDLE` durante una misura: interrotta, nessun risultato.
- [ ] Broker fermato: LED di connessione, Last Will visibile nella dashboard.
- [ ] Misura vera con il backend: valore in classifica.
