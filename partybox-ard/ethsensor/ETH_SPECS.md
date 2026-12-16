# ETH_SPECS — Arduino 2, sensore etanolo

Specifiche del firmware di A2 (`partybox-ard/ethsensor/`). Stati, segnali LED e contratto
MQTT vengono da [`PROJECT_SPECS.md`](../../PROJECT_SPECS.md) (sezioni 3, 4 e 5): questo file
dice **come A2 reagisce** a ogni evento, LED e display compresi. Se cambia il contratto si
aggiorna prima PROJECT_SPECS, poi questo file.

Legenda: **DA CONFERMARE** = valore provvisorio, da verificare sull'hardware.

**Stato**: firmware implementato secondo queste specifiche, caricato sulla scheda; il BE e il simulatore
(`partybox-sim/`) seguono lo stesso contratto (`name`, `expires_in_s`, `sensor/feedback`, timeout 30 s).

> **Variante override (branch `variante/override`)**: la misura di 6.4 è sostituita da una sequenza
> fissa. Al comando: conto alla rovescia `3, 2, 1` (`COUNTDOWN_MS`, LED 🔵 blu, display con la cifra
> grande e `Preparati...`), poi `SOFFIA!` per `BLOW_TIME_MS` (4 s, LED 🟠 arancione, barra che si
> riempie). Alla fine A2 pubblica **sempre** il massimo della media mobile nella finestra, qualunque
> sia: niente soglia né soffio continuo, il valore lo decide l'override del BE. Il resto (status,
> feedback, timeout, `S-SENT`, esiti) resta come sotto; `BLOW_THRESHOLD_MV` non è usato.

## 1. Ruolo

- Su comando del BE (`measure/request`) aspetta che l'utente soffi **di fila** per `BLOW_TIME_MS`,
  ne misura l'etanolo e pubblica il valore massimo in mV (`measure/result`), con la linea di base
  in aria pulita. Se l'utente non soffia abbastanza entro il timeout **non pubblica nulla**.
- Dichiara al BE se il sensore è pronto (fine del riscaldamento), così i login non partono a vuoto.
- Mostra con un LED il proprio stato (connessione, riscaldamento, pronto, misura) e l'esito della misura.
- Mostra su un display OLED l'avvio, lo stato, chi si sta misurando con il timeout che scorre e
  l'esito (debug per l'operatore e guida per chi soffia).
- Non conosce utenti né classifica: riceve `user_id`, `request_id` e nome e restituisce i primi
  due. Conversione in mg/l, salvataggio, classifica e **timeout della misura** li gestisce il BE.

## 2. Hardware

| Componente | Modello | Interfaccia e pin | Libreria |
|------------|---------|-------------------|----------|
| MCU | Arduino **Portenta H7**, core M7 | — | framework Arduino (mbed), PlatformIO `portenta_h7_m7`; WiFi integrato |
| Sensore etanolo | **DFRobot SEN0569** (Fermion MEMS EtOH) | Analogico su `A0`; `VCC`→`3V3`, `GND`→`GND` | — (Alimentare a **3.3 V**, non 5 V. Warm-up > 5 min) |
| LED di stato | LED RGB (come A1) | PWM 8 bit: `R`→`D5`, `G`→`D4`, `B`→`D3` come A1, DA CONFERMARE | `StatusLed`, condivisa in `../lib/` (2.1) |
| Display OLED | Modulo OLED **SSD1306** monocromatico, 128×64 (0,96") | **I²C**: `SDA`→`D11`, `SCL`→`D12`, `VCC`→`3V3`, `GND`→`GND`; indirizzo `0x3C` (2.2) | `olikraus/U8g2` in `lib_deps` |

Tutti i pin e gli indirizzi stanno in `include/config.h` (3), mai nel codice.

### 2.1 LED di stato (`StatusLed`)

Come A1: un LED RGB in PWM pilotato dalla libreria condivisa `StatusLed` (`../lib/StatusLed/`),
colori dall'enum `LedColor`, esiti come 3 lampi (`setColor(coloreStato, coloreEsito)`). Colori e
valori RGB in PROJECT_SPECS 4.5 e in NFC_SPECS 2.2.

Il LED respira sempre, anche in `MEASURING`. Lì cambia colore **subito** quando il soffio passa
sopra o sotto la soglia (6.4): basta `setColor(BLUE)` / `setColor(ORANGE)` a ogni cambio di fase,
la libreria cambia colore senza dissolvenza e fa ripartire il respiro dal massimo, così il cambio si
vede subito. Nessuna modifica a `StatusLed`.

### 2.2 Display OLED (SSD1306, I²C)

Il modulo SSD1306 più comune è 128×64 con indirizzo I²C `0x3C` (alcuni `0x3D`, scelto con un
ponticello sul retro). Se il display non risponde all'avvio, A2 lo scrive sul seriale e continua senza.

- **Bus**: `Wire` del Portenta (`D11` SDA, `D12` SCL, gli stessi del PN532 di A1). Il bus è solo
  del display. Velocità `OLED_I2C_HZ` (400 kHz).
- **Costo di un ridisegno**: il buffer intero è 1 KB (128×64 / 8) → a 400 kHz circa **25 ms**, con il
  `loop()` fermo. Accettabile, ma si ridisegna solo quando serve (7.1): mai a ogni `loop()`.
  Durante `MEASURING` il campionamento (un campione ogni `SAMPLE_INTERVAL_MS`, 100 ms) è guidato da
  `millis()`, quindi un ridisegno ritarda al massimo un campione di 25 ms, senza perderlo.
- **Libreria**: U8g2 con buffer intero, incapsulata in `lib/EthDisplay/` (4). Prima di `begin()` si
  controlla l'ACK all'indirizzo, perché U8g2 non lo fa:

```cpp
U8G2_SSD1306_128X64_NONAME_F_HW_I2C oled(U8G2_R0, U8X8_PIN_NONE);
oled.setI2CAddress(OLED_I2C_ADDR << 1);  // U8g2 vuole l'indirizzo a 8 bit
oled.setBusClock(OLED_I2C_HZ);
oled.begin();             // false → init fallita (6.1: si continua senza display)
oled.clearBuffer();
oled.setFont(u8g2_font_6x10_tf);
oled.drawStr(0, 10, "PARTYBOX ETH");
oled.sendBuffer();
oled.setContrast(...);    // luminosità 0–255, per l'anti burn-in (7.1)
```

- **Font**: `u8g2_font_6x10_tf` per il testo (21 caratteri × 6 righe), un font grande per i secondi
  del timeout e per i mg/l (es. `u8g2_font_logisoso16_tn` / `logisoso24_tn`). I font `_tf` hanno le
  lettere accentate.

## 3. Configurazione (`include/config.h`)

Si parte da `include/config.example.h` (versionato) e lo si copia in `include/config.h`
(ignorato da git, contiene le credenziali WiFi).

| Gruppo | Costanti |
|--------|----------|
| WiFi | `WIFI_SSID`, `WIFI_PASSWORD` |
| MQTT | `MQTT_BROKER`, `MQTT_PORT`, `MQTT_CLIENT_ID` (unico sul broker), `MQTT_KEEPALIVE_S`, `MQTT_BUFFER_SIZE` |
| Topic | `TOPIC_MEASURE_REQUEST`, `TOPIC_MEASURE_RESULT`, `TOPIC_SENSOR_STATUS`, `TOPIC_SENSOR_FEEDBACK`, `TOPIC_SENSOR_ONLINE` (già compilati, PROJECT_SPECS 5) |
| Tempi | `RETRY_DELAY_MS`, `WIFI_CONNECT_TIMEOUT_MS`, `MQTT_CONNECT_TIMEOUT_MS` (un tentativo, bloccante), `BLINK_FAST_MS` (lampi di un esito), `BREATH_PERIOD_MS`, `BREATH_MIN_PERCENT`, `WARMUP_MS`, `MEASURE_TIMEOUT_FALLBACK_S` (6.3), `FEEDBACK_TIMEOUT_MS` (6.5), `WATCHDOG_TIMEOUT_MS` (20 s, come A1: più di un tentativo di WiFi con la scansione delle reti) |
| Soffio | `SAMPLE_INTERVAL_MS`, `N_AVG_VALUE_SMOOTHING`, `BLOW_THRESHOLD_MV`, `BLOW_TIME_MS` (6.4) |
| Linea di base | `BASELINE_INTERVAL_MS`, `BASELINE_SAMPLES` (6.6) |
| Display | `DISPLAY_FEEDBACK_MS`, `DISPLAY_RESULT_MS`, `SCROLL_STEP_MS`, `OLED_FRAME_MS` (animazione di attesa), `OLED_MIN_REDRAW_MS` (al massimo un ridisegno ogni 200 ms, tranne i cambi di schermata), `OLED_DIM_AFTER_MS`, `OLED_SHIFT_EVERY_MS` (7) |
| Debug | `SERIAL_BAUD`, `DEBUG_DISPLAY`, `FIRMWARE_VERSION` |
| Hardware | `LED_PIN_R`, `LED_PIN_G`, `LED_PIN_B`, `LED_COMMON_ANODE` (DA CONFERMARE, 2); `OLED_I2C_ADDR`, `OLED_I2C_HZ` (2.2). Il pin del sensore (`A0`) sta in `src/sensors/ethanol.cpp` |

## 4. Struttura del firmware

Come A1 (CLAUDE.md, "Convenzioni"): niente `delay()` lunghi nel `loop()`, tutto non bloccante con
`millis()`. Le uniche chiamate bloccanti sono i tentativi di connessione (6.1, LED e display aggiornati
subito prima) e i ridisegni del display (~25 ms).

| File | Cosa fa |
|------|---------|
| `../lib/NetLink/` | Libreria condivisa con A1. `WifiLink`: un tentativo di connessione WiFi (bloccante, con timeout), RSSI, IP. `MqttLink`: Last Will, connessione, iscrizioni, presenza, publish, `poll()` |
| `../lib/StatusLed/` | Libreria condivisa con A1: LED (2.1) |
| `../lib/HwWatchdog/` | Libreria condivisa con A1: watchdog hardware di mbed |
| `lib/EthDisplay/` | Libreria di A2: display (2.2). Disegna le schermate di 7.2 da una `ScreenData`; ridisegna solo se cambia (al massimo ogni `OLED_MIN_REDRAW_MS`, tranne i cambi di schermata); animazione di attesa, scorrimento dei nomi, anti burn-in, riga di debug |
| `src/sensors/ethanol` | Campionamento non bloccante su `A0`, solo durante un'attività: linea di base (6.6) oppure soffio con media mobile, soglia, soffio continuo e massimo (6.4) |
| `src/app/` | Macchina a stati (`app.cpp`): stato locale, ultimo status del BE, riscaldamento, misura in corso e attesa dell'esito; decide quando riprovare la connessione, cosa pubblicare, LED e schermata (priorità di 7.1) |
| `src/main.cpp` | `setup()`, watchdog, comandi da seriale (9), `loop()` → `app::loop()` |

Le librerie non leggono `config.h`: pin e tempi li passa `src/` con le loro `Config`.

Dati in memoria: `localState` (`BOOT` · `WIFI_CONNECTING` · `MQTT_CONNECTING` · `WAITING_STATUS`
· `WARMUP` · `IDLE` · `MEASURING`, PROJECT_SPECS 4.4); ultimo status del BE (`state`, `user_id`,
`name`); misura in corso (`user_id`, `request_id`, nome, scadenza locale, fase di 6.4, inizio del
soffio in corso e suo massimo); istante di accensione (per il warm-up); ultima linea di base;
ultimo risultato (nome, mg/l); esito in corso con la sua scadenza.

### Campionamento

- Un campione ogni `SAMPLE_INTERVAL_MS` (100 ms) da `A0`, ADC a 12 bit (`analogReadResolution(12)`),
  convertito in mV con riferimento 3300 mV.
- **Media mobile** sugli ultimi `N_AVG_VALUE_SMOOTHING` campioni (8): il sensore MEMS è rumoroso,
  così né la soglia né il massimo dipendono da un picco di rumore (massimo 32 campioni). A inizio
  misura la media riparte: finché i campioni sono meno di N, si fa la media di quelli che ci sono.
- Risultato: il **massimo** della media mobile durante il soffio valido (6.4), intero in mV,
  limitato a 0–3300 (il BE scarta valori fuori range).

## 5. MQTT

- **Connessione**: client id `MQTT_CLIENT_ID`, keep-alive `MQTT_KEEPALIVE_S` (6 s: Last Will entro ~9 s), Last Will
  `{"online": false}` retained QoS 1 su `TOPIC_SENSOR_ONLINE` (PROJECT_SPECS 4.3).
- **Appena connesso**, in quest'ordine:
  1. si iscrive a `TOPIC_SENSOR_STATUS`, `TOPIC_SENSOR_FEEDBACK` e `TOPIC_MEASURE_REQUEST`;
  2. pubblica la presenza retained su `TOPIC_SENSOR_ONLINE`: `{"online": true, "ready": false}`
     durante il warm-up, `{"online": true, "ready": true}` dopo;
  3. passa a `WAITING_STATUS`, o resta in `WARMUP` se il riscaldamento non è finito.
- **A fine warm-up** ripubblica la presenza con `"ready": true` (retained).
- **Riceve** su `TOPIC_MEASURE_REQUEST` `{"user_id": 42, "request_id": "uuid", "name": "Mario Rossi", "expires_in_s": 30}`
  e su `TOPIC_SENSOR_FEEDBACK` `{"result": "MEASURED", "name": "Mario Rossi", "mg_l": 0.69}` oppure
  `{"result": "ERROR", "reason": "measure_failed"}`.
- **Pubblica** `{"user_id": 42, "request_id": "uuid", "value_mv": 1234, "baseline_mv": 210}` su
  `TOPIC_MEASURE_RESULT`, con `user_id` e `request_id` copiati dalla richiesta (`baseline_mv`
  omesso se non c'è ancora una linea di base). **Solo** a soffio completato (6.4).
- **Parsing**: JSON con **ArduinoJson** (da aggiungere a `lib_deps` in `platformio.ini`). Un
  messaggio non valido si ignora, con log sul seriale.

## 6. Eventi e reazioni

LED: i colori di PROJECT_SPECS 4.5 (il LED respira sempre). Schermate:
i codici di 7 (`S…`). "Esito" = 3 lampi del colore indicato (750 ms) e schermata per
`DISPLAY_FEEDBACK_MS` (o `DISPLAY_RESULT_MS`), poi il colore e la schermata dello stato corrente.

### 6.1 Connessione e avvio

| Evento | Reazione | LED | Schermata |
|--------|----------|-----|-----------|
| Accensione | Init di LED, display e ADC, parte il conto del warm-up, connessione WiFi | ⚪ bianco | `S-BOOT` |
| Display assente (nessun ACK all'indirizzo) o init fallita | Continua senza display, solo LED e seriale | come lo stato | — |
| WiFi assente o caduto | `WIFI_CONNECTING`, riprova ogni `RETRY_DELAY_MS` | 🔴 rosso | `S-WIFI` |
| Broker non raggiungibile o connessione persa | `MQTT_CONNECTING`, riprova ogni `RETRY_DELAY_MS` | 🟠 arancione | `S-MQTT` |
| Connesso, warm-up non finito | `WARMUP` (iscrizioni e presenza `ready: false` già fatte) | 🟣 viola | `S-WARMUP` |
| Connesso, nessuno status ancora ricevuto | `WAITING_STATUS` | 🩵 ciano | `S-WAIT` |
| `WARMUP_MS` passati | Prima linea di base (6.6, ~1,6 s); `S-WARMUP` mostra `Linea di base...` | 🟣 viola | `S-WARMUP` |
| Prima linea di base letta | Sensore pronto: presenza `ready: true` (se connesso; altrimenti alla connessione); passa allo stato dell'ultimo status ricevuto (o `WAITING_STATUS`) | come lo stato | come lo stato |
| `loop()` bloccato oltre `WATCHDOG_TIMEOUT_MS` | Il watchdog hardware riavvia la scheda (log al riavvio: causa reset); il warm-up riparte | ⚪ bianco | `S-BOOT` |
| Connessione persa durante una misura | Misura annullata senza esito (il risultato non si potrebbe pubblicare; il BE va in timeout); LED e schermata della connessione | 🔴 / 🟠 | `S-WIFI` / `S-MQTT` |
| Riconnessione | Come sopra; lo status retained riallinea A2 | — | — |

Il warm-up vale dall'accensione, anche se nel frattempo WiFi o broker cadono. Durante una
disconnessione LED e display mostrano la connessione (ha la precedenza sul warm-up).

### 6.2 Status dal BE (`sensor/status`)

| Status | Reazione | LED | Schermata |
|--------|----------|-----|-----------|
| `IDLE`, nessuna misura in corso | `localState = IDLE` | 🟢 verde | `S-IDLE` |
| `IDLE` durante `MEASURING` | Salvato. Se stava ancora campionando **interrompe** la misura senza pubblicare. Resta in attesa dell'esito (6.5): passa a `IDLE` con il feedback o dopo `FEEDBACK_TIMEOUT_MS` | invariato | `S-TIMEOUT` se ha interrotto, altrimenti invariata |
| `MEASURING` (`user_id`, `name`) | Salva il nome; **nessun cambio di stato**: la misura parte solo con il comando (6.3), che porta anche `request_id` e timeout | invariato | invariata |
| Ricevuto durante `WARMUP` | Salvato; applicato a fine warm-up | 🟣 viola (invariato) | `S-WARMUP` |
| Uguale a quello attuale, o non valido | Nessun cambiamento (non valido: log) | — | — |

### 6.3 Comando di misura (`measure/request`)

| Situazione | Reazione | LED | Schermata |
|------------|----------|-----|-----------|
| `IDLE` o `WAITING_STATUS`, nessuna misura in corso | `localState = MEASURING`: salva `user_id`, `request_id` e nome; **scadenza locale** = ora + `expires_in_s`; azzera la media mobile e inizia a campionare (6.4). Non serve aver già ricevuto lo status `MEASURING`: il comando basta | 🔵 blu | `S-MEASURING` |
| `expires_in_s` assente o ≤ 0 | Come sopra, con `MEASURE_TIMEOUT_FALLBACK_S` (30 s); log sul seriale | 🔵 blu | `S-MEASURING` |
| Misura già in corso (qualsiasi `request_id`), anche in attesa dell'esito | Ignorata, log sul seriale (PROJECT_SPECS 5) | — | — |
| Durante `WARMUP` | Ignorata, log sul seriale. Non dovrebbe succedere: con `ready: false` il BE rifiuta i login | — | — |
| Payload non valido (manca `user_id` o `request_id`) | Ignorata, log sul seriale. Manca solo `name`: misura lo stesso, sul display `Utente #42` | — | — |

Il timeout arriva dal BE (`expires_in_s` = `partybox.measurement.timeout`, 30 s): il BE resta
l'unica fonte di verità e A2 non ha un suo valore da tenere allineato. Il timeout locale serve
solo al display e a smettere di campionare; la misura la chiude il BE (6.5).

### 6.4 Soffio (`MEASURING`)

Il soffio c'è quando la **media mobile** (ultimi `N_AVG_VALUE_SMOOTHING` campioni) supera
**soglia = linea di base + `BLOW_THRESHOLD_MV`**. L'utente deve restare sopra soglia **di fila**
per `BLOW_TIME_MS`. A ogni campione:

| Fase | Condizione | Reazione | LED |
|------|------------|----------|-----|
| **Sotto soglia** | media ≤ soglia | Nessun soffio in corso: inizio e massimo del soffio azzerati. Display: `Soffia!` | 🔵 blu |
| **Sopra soglia** | media > soglia | Se il soffio è appena iniziato ne salva l'istante; aggiorna il massimo della media. Display: barra del soffio (tempo sopra soglia / `BLOW_TIME_MS`) | 🟠 arancione |
| **Soffio completato** | sopra soglia da almeno `BLOW_TIME_MS` | Smette di campionare; pubblica il **massimo della media durante questo soffio** con la linea di base; passa all'attesa dell'esito (6.5) | invariato (🟠) |
| **Tempo scaduto** | scadenza locale passata senza soffio completato | Smette di campionare; **non pubblica nulla** (il BE va in timeout e manda `ERROR`); passa all'attesa dell'esito (6.5) | invariato (🔵 o 🟠) |

- Il passaggio blu ↔ arancione è **istantaneo**: si decide a ogni campione, senza isteresi e senza
  lampi. Se con il sensore vero il colore sfarfalla attorno alla soglia, si valuterà un'isteresi.
- Se il soffio si interrompe (media sotto soglia anche per un solo campione) si riparte da zero:
  conta solo un soffio continuo lungo `BLOW_TIME_MS`.
- La soglia usa l'ultima linea di base (6.6). Dopo il warm-up ce n'è sempre una (la prima si legge a
  fine warm-up); se mancasse si usa `BLOW_THRESHOLD_MV` da solo (log sul seriale).
- **Nessun soffio, o mai abbastanza lungo: non si pubblica nulla.** È voluto: la misura deve
  fallire (timeout del BE → `ERROR measure_failed`, 3 lampi rossi). Un valore "di aria pulita" in
  classifica sarebbe sbagliato.

### 6.5 Fine della misura ed esito (`sensor/feedback`)

Dopo soffio completato, tempo scaduto o interruzione (status `IDLE` durante il campionamento) A2
resta in `MEASURING`, **in attesa dell'esito**: non campiona, il LED resta com'era, il
display mostra `S-SENT` (risultato pubblicato) o `S-TIMEOUT` (tempo scaduto). È il BE a dire come
è andata, sempre con un feedback (regola di PROJECT_SPECS 4.2: l'ordine tra status e feedback non
conta).

| Evento | Reazione | LED | Schermata |
|--------|----------|-----|-----------|
| Feedback `MEASURED` (`name`, `mg_l`) | Misura chiusa; `localState` = stato dell'ultimo status (normalmente `IDLE`); salva l'ultimo risultato | esito 🟢 verde (3 lampi), poi 🟢 verde che respira | `S-RESULT` per `DISPLAY_RESULT_MS` |
| Feedback `ERROR` (`measure_failed`) | Misura chiusa come sopra | esito 🔴 rosso, poi 🟢 verde | `S-FAIL` per `DISPLAY_FEEDBACK_MS` |
| Feedback arrivato mentre A2 campiona ancora (il timeout del BE è scattato un attimo prima di quello locale) | Interrompe il campionamento senza pubblicare, poi come sopra | come sopra | come sopra |
| Nessun feedback entro `FEEDBACK_TIMEOUT_MS` dalla fine della misura (BE caduto, broker giù) | Misura chiusa in locale; `localState` = stato dell'ultimo status (o `IDLE`) | esito 🔴 rosso, poi colore dello stato | `S-NO-REPLY` per `DISPLAY_FEEDBACK_MS` |
| Feedback ricevuto senza misura in corso (es. A2 riavviato durante una misura) | Mostra l'esito comunque | esito come sopra | come sopra |
| Publish del risultato fallito (broker caduto durante la misura) | Nessun nuovo tentativo, log sul seriale: il BE va in timeout e manda `ERROR` (o scatta `FEEDBACK_TIMEOUT_MS`) | — | — |

Così il sistema non resta bloccato in nessun caso:

- **A2 bloccato o spento** durante una misura: il BE va in timeout dopo 30 s e torna `IDLE` da solo
  (A2 offline: Last Will entro ~9 s; al riavvio A2 riceve lo status retained `IDLE`).
- **BE caduto** durante una misura: A2 smette alla scadenza locale e dopo `FEEDBACK_TIMEOUT_MS`
  torna da solo al colore dello stato. Al riavvio il BE ripubblica gli status `IDLE`.

### 6.6 Linea di base

In `IDLE`, ogni `BASELINE_INTERVAL_MS` (default 60 s), A2 legge `BASELINE_SAMPLES` campioni in
aria pulita e ne tiene la media come linea di base. Serve a:

- rilevare il soffio (6.4);
- tarare la conversione in mg/l (PROJECT_SPECS 6b): il BE la riceve con ogni risultato
  (`baseline_mv`) e la salva accanto alla misura.

Non si legge durante `WARMUP` (valori non affidabili) né durante una misura.

### 6.7 Casi limite

| Situazione | Reazione |
|------------|----------|
| Il BE si riavvia | Ripubblica `sensor/status` `IDLE`: A2 interrompe un'eventuale misura e aspetta l'esito; senza feedback, dopo `FEEDBACK_TIMEOUT_MS` 3 lampi rossi e `IDLE` |
| Risultato pubblicato a ridosso della scadenza | Se arriva al BE dopo il suo timeout viene scartato (`request_id` scaduto) e il BE ha già mandato `ERROR` |
| Nome più lungo dello schermo | Scorre orizzontalmente (un passo ogni `SCROLL_STEP_MS`, pausa all'inizio e alla fine) |
| `millis()` che riparte da zero (~49 giorni) | Confronti con `now - start >= durata` (aritmetica unsigned), anche per la scadenza locale |

## 7. Display OLED

### 7.1 Regole

- La schermata dipende, in ordine di priorità, da:
  1. problemi di connessione (`S-WIFI`, `S-MQTT`, `S-WAIT`);
  2. esito in corso (feedback, per il suo tempo);
  3. stato locale (`S-WARMUP`, `S-IDLE`, `S-MEASURING`, `S-SENT`, `S-TIMEOUT`).
- Ridisegnare solo quando cambia qualcosa di visibile: la schermata, i secondi del timeout (1 volta
  al secondo), la barra del timeout e quella del soffio (al massimo ~5 volte al secondo, una ogni
  ~200 ms), l'animazione di attesa (~4 frame al secondo). Ogni ridisegno costa ~25 ms (2.2).
- Testi brevi, in italiano, nomi in maiuscolo se il font è piccolo.
- **Anti burn-in**: dopo `OLED_DIM_AFTER_MS` (default 5 min) di `S-IDLE` senza eventi abbassa la
  luminosità (`setContrast`) e sposta il contenuto di qualche pixel ogni `OLED_SHIFT_EVERY_MS`
  (default 1 min). Qualsiasi evento riporta la luminosità piena.

### 7.2 Schermate

Bozze indicative per lo schermo 128×64 (21 caratteri × 6 righe con il font 6×10). `‹nome›` = nome e
cognome (dal comando di misura o dal feedback).

**Misura**:

| Codice | Quando | Contenuto |
|--------|--------|-----------|
| `S-MEASURING` | `MEASURING`, durante il campionamento | `‹nome›` · secondi rimasti grandi (`27`) · barra del timeout che si svuota · `Soffia!` sotto soglia, barra del soffio (tempo sopra soglia / `BLOW_TIME_MS`) sopra soglia |
| `S-SENT` | Risultato pubblicato, in attesa dell'esito | `‹nome›` · `Misura inviata` + animazione |
| `S-TIMEOUT` | Tempo scaduto, in attesa dell'esito | `‹nome›` · `Tempo scaduto` |
| `S-RESULT` | Feedback `MEASURED` | `‹nome›` · `0.69 mg/l` (grande) |
| `S-FAIL` | Feedback `ERROR measure_failed` | `‹nome›` · `Misura non riuscita` · `Riprova` |

```
┌─────────────────────┐   ┌─────────────────────┐   ┌─────────────────────┐
│ MARIO ROSSI         │   │ MARIO ROSSI         │   │ MARIO ROSSI         │
│        27 s         │   │        19 s         │   │                     │
│ ▓▓▓▓▓▓▓▓▓▓▓▓▓░░░░░░ │   │ ▓▓▓▓▓▓▓▓░░░░░░░░░░░ │   │     0.69 mg/l       │
│      Soffia!        │   │ Soffio ▓▓▓▓▓░░░ 1.8s│   │                     │
└─────────────────────┘   └─────────────────────┘   └─────────────────────┘
 S-MEASURING sotto soglia  S-MEASURING sopra soglia        S-RESULT
```

**Avvio e stato**:

| Codice | Quando | Contenuto |
|--------|--------|-----------|
| `S-BOOT` | Accensione (2 s, poi il primo tentativo di WiFi) | `PARTYBOX ETH` · `FIRMWARE_VERSION` |
| `S-WIFI` | `WIFI_CONNECTING` | `WiFi…` · SSID · numero di tentativi |
| `S-MQTT` | `MQTT_CONNECTING` | `Broker…` · `MQTT_BROKER:MQTT_PORT` · IP di A2 |
| `S-WARMUP` | `WARMUP` | `Riscaldamento` · tempo rimasto `mm:ss` · barra di avanzamento |
| `S-WAIT` | `WAITING_STATUS` | `Attendo il server` + animazione |
| `S-IDLE` | `IDLE` | `Pronto` · linea di base (`base 210 mV`) · ultimo risultato in piccolo (`‹nome› 0.69`) |
| `S-NO-REPLY` | Nessun feedback entro `FEEDBACK_TIMEOUT_MS` | `Nessuna risposta` · `dal server` |

Se `DEBUG_DISPLAY` è attivo, una riga di stato in fondo a ogni schermata: stato locale, RSSI del
WiFi; in `MEASURING` media corrente e soglia in mV (`812/360 mV`), utili per tarare
`BLOW_THRESHOLD_MV`.

## 8. Decisioni confermate

- **Sensore pronto**: presenza con `ready` (false durante il warm-up). Il BE rifiuta i login
  finché il sensore non è pronto, con il feedback `ERROR sensor_not_ready` ad A1. Con A2 online e
  `ready: false` tutto il sistema è nella fase `WARMUP` (PROJECT_SPECS §4.1): la dashboard mostra
  "Riscaldamento" e accetta solo nuove registrazioni. Gli status MQTT non cambiano (A2 riceve `IDLE`).
- **Soffio continuo** di `BLOW_TIME_MS` sopra linea di base + `BLOW_THRESHOLD_MV` (media mobile su
  `N_AVG_VALUE_SMOOTHING` campioni), al posto di conto alla rovescia + finestra di campionamento.
- **Nessun soffio → nessuna pubblicazione**: la misura fallisce per timeout.
- **Timeout centralizzato** nel BE (30 s), mandato ad A2 in `expires_in_s`; esito ad A2 su
  `sensor/feedback`.
- **LED** in `MEASURING` (respiro come sempre): 🔵 blu sotto soglia, 🟠 arancione sopra, cambio istantaneo; esito 3 lampi 🟢 o 🔴.
- **Display OLED** SSD1306 in I²C.
- **Linea di base** in aria pulita, inviata con ogni risultato (`baseline_mv`).
- **Watchdog** hardware.
- **ArduinoJson** per il parsing, **U8g2** per il display.

## 9. Seriale

Log a `SERIAL_BAUD`, una riga per evento con prefisso del modulo: `[WIFI]`, `[MQTT]`, `[ETH]`
(sensore: linea di base, soglia, sopra/sotto soglia, risultato), `[APP]` (cambi di stato:
`IDLE -> MEASURING`), `[UI]`.

Durante il campionamento di `MEASURING`, una riga `[ETH]` a ogni campione (ogni `SAMPLE_INTERVAL_MS`)
per tarare `BLOW_THRESHOLD_MV`: valore grezzo, media mobile, linea di base, soglia totale (linea di
base + `BLOW_THRESHOLD_MV`), quanto manca per superarla (o di quanto la si supera), avanzamento del
soffio e secondi rimasti:

```
[ETH] raw  298 mV | media  281 mV | base  172 mV | soglia  322 mV (+150) | mancano 42 mV | soffio 0.0/3.0 s | 27 s
[ETH] raw  415 mV | media  398 mV | base  172 mV | soglia  322 mV (+150) | sopra di 76 mV | soffio 1.2/3.0 s | 25 s
``` Ogni messaggio MQTT ricevuto o pubblicato va loggato con topic e payload
(`[MQTT] <- …`, `[MQTT] -> …`). Mai le credenziali WiFi.

Comandi (una parola per riga, invio): `status` (stato, schermata, WiFi con IP e RSSI, broker, colore del
LED e giri del suo thread; riscaldamento, linea di base e misura in corso con media, soglia e secondi
rimasti) · `restart` (riavvio software) · `help`.

Il firmware vecchio (topic `ethsensor`, testo `MEASURE`, risposta `Max Value: <mV>`) è stato sostituito:
nel `config.h` locale `MQTT_TOPIC`, `MEASURE_DURATION_MS`, `COUNTDOWN_MS`, `MEASURE_MAX_MS` e `BLOW_*`
vecchi non servono più.

## 10. Prove

```bash
docker exec partybox-mosquitto mosquitto_sub -v -t 'alcolbox/#'
docker exec partybox-mosquitto mosquitto_pub -r -t alcolbox/sensor/status -m '{"state":"MEASURING","user_id":42,"name":"Mario Rossi"}'
docker exec partybox-mosquitto mosquitto_pub -t alcolbox/measure/request -m '{"user_id":42,"request_id":"r1","name":"Mario Rossi","expires_in_s":30}'
docker exec partybox-mosquitto mosquitto_pub -t alcolbox/sensor/feedback -m '{"result":"MEASURED","name":"Mario Rossi","mg_l":0.69}'
docker exec partybox-mosquitto mosquitto_pub -t alcolbox/sensor/feedback -m '{"result":"ERROR","reason":"measure_failed"}'
docker exec partybox-mosquitto mosquitto_pub -r -t alcolbox/sensor/status -m '{"state":"IDLE"}'
```

Checklist:
- [ ] Ogni riga di 6 prodotta almeno una volta, con LED e schermata attesi.
- [ ] Avvio: `S-BOOT`, `S-WIFI`, `S-MQTT`, `S-WARMUP` con il tempo che scende, poi `S-IDLE`.
- [ ] Presenza `ready: false` all'accensione, `ready: true` dopo `WARMUP_MS` e la prima linea di base.
- [ ] `MEASURING`: LED blu, arancione appena si soffia, di nuovo blu appena si smette.
- [ ] Soffio interrotto prima di `BLOW_TIME_MS`: nessun risultato, la barra del soffio riparte.
- [ ] Soffio continuo di `BLOW_TIME_MS`: risultato pubblicato, `S-SENT`; con `MEASURED` 3 lampi verdi e `IDLE` verde.
- [ ] Nessun soffio: nessun risultato; con il backend, 3 lampi rossi e `IDLE` verde allo scadere del timeout.
- [ ] Senza backend (solo broker): a scadenza, dopo `FEEDBACK_TIMEOUT_MS`, 3 lampi rossi e `S-NO-REPLY`.
- [ ] Display: nome e secondi rimasti che scendono durante `MEASURING`.
- [ ] Una richiesta durante una misura: ignorata.
- [ ] Status `IDLE` durante una misura: interrotta, nessun risultato.
- [ ] Broker fermato: LED e schermata di connessione, Last Will visibile nella dashboard.
- [ ] Misura vera con il backend: valore in classifica.
