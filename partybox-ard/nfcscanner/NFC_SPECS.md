# NFC_SPECS — Arduino 1, lettore NFC

Specifiche del firmware di A1 (`partybox-ard/nfcscanner/`). Stati, segnali LED e contratto
MQTT vengono da [`PROJECT_SPECS.md`](../../PROJECT_SPECS.md) (sezioni 3, 4 e 5): questo file
dice **come A1 reagisce** a ogni evento, LED e display compresi. Se cambia il contratto si
aggiorna prima PROJECT_SPECS, poi questo file.

**Stato**: firmware implementato secondo questo documento (struttura in 4). Provato sulla scheda
senza rete (avvio, lettore, display, LED, tentativi WiFi, watchdog, comandi da seriale); il flusso
MQTT con il backend è da provare (checklist in 9).

## 1. Ruolo

- Legge l'UID delle card NFC e lo pubblica su MQTT: `nfc/scan` per il login (che avvia una
  misura), `nfc/signup` durante una registrazione.
- Mostra lo stato del sistema con un LED, secondo gli status del BE.
- Mostra su un piccolo display OLED cosa sta succedendo (debug per l'operatore e per chi usa
  il lettore): registrazioni, login, misure, errori.
- Non decide niente: il BE è l'unica fonte di verità. A1 riflette status e feedback.

## 2. Hardware

| Componente | Modello | Interfaccia e pin | Libreria |
|------------|---------|-------------------|----------|
| MCU | Arduino **Portenta H7**, core M7 | — | framework Arduino (mbed), PlatformIO `portenta_h7_m7`; WiFi integrato |
| Lettore NFC | **Elechouse PN532 NFC RFID Module V3** (chip NXP PN532) | **I²C**: `SDA`→`D11`, `SCL`→`D12`, `VCC`→`3V3`, `GND`→`GND`; indirizzo `0x24` (2.1) | `adafruit/Adafruit PN532` in `lib_deps` |
| LED di stato | LED RGB (catodo comune da confermare) | **PWM 8 bit**: `R`→`D5`, `G`→`D4`, `B`→`D3`, con resistenze in serie (2.2) | `StatusLed`, condivisa in `../lib/` |
| Display OLED | **Waveshare 1.5inch OLED Module**: 128×128, controller SSD1327, 16 livelli di grigio | **SPI hardware** (default di fabbrica): `DIN`→`D8`, `CLK`→`D9`, `CS`→`D2`, `DC`→`D1`, `RST`→`D0`, `VCC`→`3V3`, `GND`→`GND` (2.3) | `olikraus/U8g2` in `lib_deps` |

Tutti i pin stanno in `include/config.h` (3), mai nel codice. Lettore e LED sono già stati
provati insieme nel progetto [`../nfctest/`](../nfctest/README.md), che fa da riferimento per il
codice qui sotto.

### 2.1 Lettore NFC (PN532)

Dal manuale Elechouse V3. Il modulo ha due connettori: 4 pin (`GND VCC SCL SDA`, **I²C**) e 8 pin
(`VCC GND SCK MISO MOSI SS IRQ RSTO`, **SPI**). Si usa l'I²C: due soli fili; il bus è solo
del lettore (il display è in SPI, 2.3).

- **Switch di modalità** (interruttore SMD sulla scheda): HSU = canali 1 e 2 OFF (**default di
  fabbrica**), **I²C = 1 ON / 2 OFF**, SPI = 1 OFF / 2 ON. Con lo switch su HSU il modulo non risponde
  sull'I²C.
- **Alimentazione**: `VCC` 3,3–5 V, si usa il `3V3` del Portenta; così i livelli dell'I²C sono quelli
  del Portenta.
- **IRQ e RESET non servono** in I²C (la prontezza si legge dal bus). Il costruttore I²C della
  libreria vuole comunque due pin e li configura come I/O: due pin liberi e **scollegati**
  (`NFC_PIN_IRQ_UNUSED` = `D6`, `NFC_PIN_RESET_UNUSED` = `D7`). Mai `0xFF` (fuori dalla tabella dei
  pin del Portenta) e mai i pin del LED (il reset viene portato a LOW e poi HIGH).
- **Card supportate**: Mifare 1k/4k/Ultralight, DesFire, ISO 14443-4, FeliCa, Jewel. Portata 5–7 cm.
  Se si saldano cavi al posto dei pin, devono incrociare le linee dell'antenna a 90°.

Nel firmware il lettore è incapsulato nella libreria di A1 **`lib/NfcReader/`**, che non sa nulla
di MQTT né di display e restituisce un evento a ogni `update()`; la chiama in ciclo il thread di
`src/sensors/nfc` (4), e il `loop()` ne prende gli eventi:

```cpp
nfc::begin();                   // config.h → NfcReader::Config, init del lettore, avvio del thread

switch (nfc::poll()) {          // a ogni loop(): NONE se il thread non ha messo niente in coda
  case NfcReader::Event::CARD:  onCard(nfc::uid()); break;   // card nuova
  case NfcReader::Event::READY: /* lettore trovato (anche dopo un errore) */ break;
  case NfcReader::Event::LOST:  /* non risponde: S-NFC-ERR, si riprova */ break;
  case NfcReader::Event::NONE:  break;
}
```

- **Init con nuovi tentativi**: se il PN532 non risponde si riprova ogni `RETRY_DELAY_MS`.
- **Tentativi di attivazione limitati** (`setPassiveActivationRetries(5)` dopo `SAMConfig()`): di
  default il PN532 cerca una card **all'infinito**, quindi un poll scaduto dopo `NFC_POLL_TIMEOUT_MS`
  lascia il comando in corso nel lettore. Il poll successivo (o il controllo periodico) ne manda un
  altro, e quando arriva la card la risposta del comando vecchio si mescola con l'ACK di quello nuovo:
  la card viene letta solo ogni tanto, "a caso". Con 5 tentativi ogni comando finisce da solo, con o
  senza card, prima del timeout. `status` sul seriale mostra quanti poll sono scaduti: devono restare 0.
- **Controllo periodico**: senza card, ogni 10 s `getFirmwareVersion()`: se il lettore non risponde
  più (cavo staccato) → `LOST` e nuovi tentativi.

- **Polling**: `readPassiveTargetID` blocca chi lo chiama fino a `NFC_POLL_TIMEOUT_MS` (100 ms) quando
  non c'è nessuna card (in pratica ~110 ms a giro). Lo chiama un thread dedicato, non il `loop()`:
  MQTT, display e seriale non ne risentono (4).
- **UID**: 4, 7 o 10 byte, formato in 6.3; altre lunghezze sono scartate. Attenzione: Adafruit PN532
  copia **tanti byte quanti ne dichiara la card**, senza limiti, quindi il buffer passato a
  `readPassiveTargetID` deve essere abbondante (`NfcReader` usa 16 byte).
- **Card appoggiata**: il PN532 continua a vederla a ogni poll. Si tiene l'ultimo UID e l'istante
  dell'ultima lettura, **aggiornato a ogni poll in cui la card è ancora lì**: lo stesso UID conta come
  scan nuovo solo dopo `SCAN_DEBOUNCE_MS` senza vederlo (6.3).

### 2.2 LED di stato (`StatusLed`)

Libreria condivisa `../lib/StatusLed/` (`lib_extra_dirs = ../lib` in `platformio.ini`), modello di
PROJECT_SPECS 4.5:

- il LED **respira sempre**: oscilla dolcemente tra il 100% del colore e `BREATH_MIN_PERCENT` (60%),
  con periodo `BREATH_PERIOD_MS` (2 s);
- `setColor(colore)`: passa a quel colore (se è già quello non succede nulla);
- `setColor(colore, coloreLampi)`: 3 lampi di `coloreLampi` a `BLINK_FAST_MS` (750 ms in tutto),
  poi `colore`;
- `setColor(colore)` durante i lampi **non li interrompe**: cambia il colore a cui si arriva dopo.

Le animazioni girano su un `rtos::Thread` a priorità **sopra Normal** (`osPriorityAboveNormal`): il LED
si muove anche mentre il `loop()` è bloccato (`WiFi.begin()`, connessione al broker, polling del PN532).
Solo quel thread scrive sui pin. La priorità alta è obbligatoria: con un socket TCP aperto il thread
`readSocket` del core del Portenta (priorità Normal) gira senza mai dormire e cede la CPU solo ai
thread di pari priorità. Con un thread del LED a priorità più bassa, dalla connessione al broker in poi
il LED resterebbe fermo sull'ultimo colore (l'arancione di `MQTT_CONNECTING`). Il thread del LED dorme
quasi sempre, quindi non toglie tempo al resto.

Colori (enum `LedColor`; RGB nella libreria, da ritoccare a occhio: il verde dei LED RGB domina):

| Colore | RGB | Uso su A1 |
|--------|-----|-----------|
| `WHITE` | 255, 255, 255 | `BOOT`, spegnimento |
| `RED` | 255, 0, 0 | `WIFI_CONNECTING`; lampi di errore |
| `ORANGE` | 255, 40, 0 | `MQTT_CONNECTING`; lampi di `BUSY` |
| `YELLOW` | 255, 150, 0 | `BUSY` (misura in corso) |
| `GREEN` | 0, 255, 0 | `IDLE`; lampi di esito positivo |
| `CYAN` | 0, 255, 255 | `WAITING_STATUS` |
| `BLUE` | 0, 0, 255 | `SIGNUP` |
| `VIOLET` | 150, 0, 255 | — (usato da A2 per il warm-up) |

Uso nel firmware: il modulo `src/ui/led` traduce stato locale ed esiti in chiamate.

```cpp
StatusLed::Config cfg{LED_PIN_R, LED_PIN_G, LED_PIN_B};
cfg.commonAnode      = LED_COMMON_ANODE;
cfg.blinkHalfMs      = BLINK_FAST_MS;
cfg.breathPeriodMs   = BREATH_PERIOD_MS;
cfg.breathMinPercent = BREATH_MIN_PERCENT;
led.begin(cfg);

led.setColor(colorOf(localState));                       // a ogni cambio di stato locale
led.setColor(colorOf(localState), LedColor::RED);        // a ogni esito (qui: ERROR)
```

Visto che i lampi non vengono interrotti, l'ordine in cui arrivano status e feedback dal BE non conta.
Se il LED è ad anodo comune: `LED_COMMON_ANODE = true` (con il valore sbagliato i colori escono
invertiti e "spento" diventa bianco).

**Prove manuali**: la libreria `../lib/LedConsole/` accetta comandi da seriale (lettera minuscola =
colore, maiuscola = 3 lampi, `d` giro dei colori, `h` aiuto). Solo per test: non va inclusa nel firmware.

### 2.3 Display OLED (Waveshare 1.5", SSD1327)

Modulo da 128×128 pixel, 16 livelli di grigio (4 bit per pixel), alimentato a 3,3 V. Connettore a
7 pin. Si usa in **SPI a 4 fili**, la modalità di fabbrica: non va toccato niente sulla scheda.
L'I²C (solo 4 fili) richiederebbe di spostare due resistenze da 0 Ω sul retro (`BS1`/`BS2`) ed è
scartato: una schermata intera è 8 KB e a 400 kHz ci vogliono ~190 ms, con il `loop()` fermo.

| Pin del modulo | Funzione | Portenta H7 | Costante in `config.h` |
|----------------|----------|-------------|------------------------|
| `VCC` | alimentazione | `3V3` | — |
| `GND` | massa | `GND` | — |
| `DIN` | dati (MOSI) | `D8` (SPI MOSI) | — (SPI hardware) |
| `CLK` | clock (SCK) | `D9` (SPI SCK) | — (SPI hardware) |
| `CS` | chip select | `D2` | `OLED_PIN_CS` |
| `DC` | dato / comando | `D1` | `OLED_PIN_DC` |
| `RST` | reset | `D0` | `OLED_PIN_RST` |

- **CS non su `D7`**: è il pin SS di default dell'SPI del Portenta, ma è già usato come pin "finto"
  del PN532 (2.1). Lo sceglie il costruttore di U8g2, quindi va bene qualsiasi pin libero.
- `MISO` (`D10`) non serve: il display riceve soltanto.
- **Velocità**: bus a `OLED_SPI_HZ` (8 MHz) → una schermata intera in meno di 10 ms. Il `loop()` resta
  libero per NFC e MQTT anche ridisegnando tutto lo schermo.
- **Libreria**: U8g2, con il costruttore apposta per questo modulo (`WS` = Waveshare) e il buffer
  intero in RAM (`_F_`, 8 KB: il Portenta ne ha in abbondanza).

```cpp
U8G2_SSD1327_WS_128X128_F_4W_HW_SPI oled(U8G2_R0, OLED_PIN_CS, OLED_PIN_DC, OLED_PIN_RST);

oled.setBusClock(OLED_SPI_HZ);
oled.begin();             // false → init fallita (6.1: si continua senza display)
oled.clearBuffer();
oled.setFont(u8g2_font_6x12_tf);
oled.drawStr(0, 12, "PARTYBOX NFC");
oled.sendBuffer();        // invia tutto il buffer (~8 KB)
oled.setContrast(...);    // luminosità 0–255, per l'anti burn-in (7.1)
```

- **Grigi**: U8g2 disegna in bianco/nero (un livello acceso). Basta per le schermate di 7; i 16
  livelli di grigio servirebbero solo per immagini.
- **Font e testo**: con 128 px di larghezza, un font 6×12 dà ~21 caratteri × 10 righe; per il valore
  in mg/l di `S-RESULT` un font grande (es. `u8g2_font_logisoso24_tn`). I font `_tf` di U8g2 hanno
  anche le lettere accentate (Latin-1).

## 3. Configurazione (`include/config.h`)

Si parte da `include/config.example.h` (versionato) e lo si copia in `include/config.h`
(ignorato da git, contiene le credenziali WiFi). Tutti i parametri stanno lì:

| Gruppo | Costanti |
|--------|----------|
| WiFi | `WIFI_SSID`, `WIFI_PASSWORD` |
| MQTT | `MQTT_BROKER`, `MQTT_PORT`, `MQTT_CLIENT_ID` (unico sul broker), `MQTT_KEEPALIVE_S`, `MQTT_BUFFER_SIZE` |
| Topic | `TOPIC_NFC_SCAN`, `TOPIC_NFC_SIGNUP`, `TOPIC_NFC_STATUS`, `TOPIC_NFC_FEEDBACK`, `TOPIC_NFC_ONLINE` (già compilati, PROJECT_SPECS 5) |
| Tempi | `RETRY_DELAY_MS`, `WIFI_CONNECT_TIMEOUT_MS`, `MQTT_CONNECT_TIMEOUT_MS`, `NFC_POLL_TIMEOUT_MS`, `BLINK_FAST_MS` (lampi di un esito), `BREATH_PERIOD_MS`, `BREATH_MIN_PERCENT`, `DISPLAY_FEEDBACK_MS`, `DISPLAY_RESULT_MS`, `SCAN_DEBOUNCE_MS`, `FEEDBACK_TIMEOUT_MS`, `WATCHDOG_TIMEOUT_MS` |
| Display | `OLED_DIM_AFTER_MS` (anti burn-in), `OLED_SHIFT_EVERY_MS`, `SCROLL_STEP_MS` (scorrimento dei nomi lunghi), `OLED_FRAME_MS` (animazione di attesa) |
| Debug | `SERIAL_BAUD`, `FIRMWARE_VERSION` |
| Hardware | `NFC_PIN_IRQ_UNUSED`, `NFC_PIN_RESET_UNUSED` (2.1); `LED_PIN_R`, `LED_PIN_G`, `LED_PIN_B`, `LED_COMMON_ANODE` (2.2); `OLED_PIN_CS`, `OLED_PIN_DC`, `OLED_PIN_RST`, `OLED_SPI_HZ` (2.3) |

## 4. Struttura del firmware

Come `ethsensor` (CLAUDE.md, "Convenzioni"): niente `delay()` lunghi nel `loop()`, tutto
non bloccante con `millis()`. L'unica chiamata bloccante che resta nel `loop()` è il tentativo di
connessione (6.1); il poll del lettore (`NFC_POLL_TIMEOUT_MS`) blocca solo il suo thread (sotto).

| File | Cosa fa |
|------|---------|
| `lib/NfcReader/` | Libreria di A1: lettore PN532 (2.1). Init con nuovi tentativi, polling, UID in esadecimale, card appoggiata e debounce, controllo periodico |
| `lib/OledDisplay/` | Libreria di A1: display (2.3). Disegna le schermate di 7.2 da una `ScreenData`; ridisegna solo se cambia; animazione di attesa, scorrimento dei nomi, anti burn-in, riga di debug |
| `../lib/StatusLed/` | Libreria condivisa con A2: LED (2.2) |
| `../lib/NetLink/` | Libreria condivisa con A2. `WifiLink`: un tentativo di connessione WiFi (bloccante, con timeout), RSSI, IP, MAC. `MqttLink`: Last Will, connessione, iscrizioni, presenza `online: true`, publish, `poll()`, spegnimento ordinato |
| `../lib/HwWatchdog/` | Libreria condivisa con A2: watchdog hardware di mbed |
| `src/ui/led` | Stato locale → colore, esiti → `setColor(colore, coloreEsito)` (PROJECT_SPECS 4.5) |
| `src/sensors/nfc` | Il lettore in un thread dedicato (4.1): chiama `NfcReader::update()` in ciclo e mette gli eventi (con l'UID) in una coda; il `loop()` li svuota con `nfc::poll()`. Con `pause()` il thread smette di leggere (spegnimento ordinato); con `idleMs()` dice da quanto non finisce un giro, per accorgersi se è bloccato |
| `src/app/` | Macchina a stati (`app.cpp`): stato locale, ultimo status del BE, esiti, attesa dei feedback; decide quando riprovare la connessione, cosa pubblicare, LED e schermata (priorità di 7.1) |
| `src/main.cpp` | `setup()`, watchdog, comandi da seriale (8), `loop()` → `app::loop()` |

Le librerie non leggono `config.h`: pin e tempi li passa `src/` con le loro `Config`.

Dati che la macchina a stati tiene in memoria:

- `localState`: `BOOT` · `WIFI_CONNECTING` · `MQTT_CONNECTING` · `WAITING_STATUS` · `IDLE` ·
  `SIGNUP` · `BUSY` (PROJECT_SPECS 4.4), ricalcolato a ogni giro da connessione e status.
- Ultimo status ricevuto: `state`; per `SIGNUP` `request_id`, `expires_in_s` (con il `millis()`
  di ricezione, per il countdown) e `name`; per `BUSY` `user_id` e `name`.
- Esito in corso, se c'è: schermata, dati (nome, mg/l…), inizio e durata.
- Se uno scan è in attesa di feedback e da quando.
- `S-MEASURING` "appiccicoso" dopo `OK`, nome dell'ultimo `SIGNUP`
  per `S-CANCELLED`.

### 4.1 Processi: thread e core

Tutto gira sul core **M7** dell'Arduino, in tre `rtos::Thread`, ognuno con un solo compito:

| Thread | Cosa fa | Perché non nel `loop()` |
|--------|---------|-------------------------|
| `loop()` (principale) | Seriale, WiFi e MQTT (`updateConnection()`, `mqtt.poll()` e quindi le callback con status e feedback), macchina a stati, `setColor` del LED, display | — |
| `StatusLed` (`../lib/StatusLed`) | Respiro e lampi del LED | Il LED deve muoversi anche mentre il `loop()` è bloccato in un tentativo di WiFi o di broker (2.2) |
| `NfcReader` (`src/sensors/nfc`) | `NfcReader::update()` in ciclo, eventi in coda | Ogni poll blocca ~110 ms: nel `loop()` lo teneva fermo l'83% del tempo (≈8 giri/s) e di altrettanto ritardava MQTT, display e seriale; con il thread il `loop()` fa ~140 µs a giro |

Nessuno stato condiviso tra i thread: il thread del LED riceve il colore sotto mutex, quello del
lettore passa gli eventi (con l'UID copiato) con una `rtos::Mail`. I log di `NfcReader` sono scritti
con una sola chiamata a `Serial` per riga, per non mischiarsi con quelli del `loop()`.

WiFi e MQTT restano nel `loop()`, di proposito:

- i tentativi di connessione bloccano solo quando manca la rete (5–8 s ogni `RETRY_DELAY_MS`, 6.1),
  quando comunque non c'è niente da fare se non mostrare la schermata del tentativo;
- le callback MQTT scrivono lo stato della macchina a stati: in un thread andrebbero sincronizzate
  (mutex o coda di eventi) e il watchdog dovrebbe controllare anche quel thread, per un guadagno nullo.

Il thread del lettore, invece, esce dal controllo del watchdog (il `loop()` continua a rinfrescarlo
anche se il thread è fermo): per questo `app::loop()` controlla `nfc::idleMs()` e riavvia la scheda se
il thread non finisce un giro da `WATCHDOG_TIMEOUT_MS` (6.1). Senza, un thread bloccato (I²C)
significherebbe card ignorate con `S-IDLE` "PRONTO" sul display. `idleMs()` legge il timbro dell'ultimo
giro **prima** di `millis()`: nell'ordine inverso il thread può aggiornare il timbro tra le due letture
e la differenza, unsigned, diventa enorme — un falso blocco, cioè un riavvio, circa una volta al minuto.

**Secondo core (M4)**: non usato, e conviene lasciarlo così.

- Ciò che blocca davvero sono due cose: il poll del lettore (~110 ms a giro), per cui basta un thread, e
  i tentativi di connessione WiFi e broker (5–8 s), che **non possono** passare al M4: nel core Arduino
  mbed il WiFi esiste solo sul M7 (e anche USB e QSPI flash).
- Il M7 resta quasi sempre libero: il `loop()` senza il poll lavora ~140 µs per giro, il thread del LED
  e quello del lettore dormono quasi sempre. Non c'è lavoro da spostare.
- Il M4 costerebbe: un firmware separato da compilare e caricare a parte (`portenta_h7_m4`, finisce
  all'indirizzo `0x08100000` e resta lì anche agli upload successivi del solo M7), l'avvio con
  `bootM4()` in `setup()`, una libreria per parlarsi (`RPC`, con il proprio sovraccarico) al posto di
  una coda, nessuna seriale USB (i log passano da `SerialRPC`), e l'hardware (I²C, SPI, pin) condiviso
  da due core senza protezioni. Lo stesso risultato con molto più filo da torcere.

## 5. MQTT

- **Connessione**: client id `MQTT_CLIENT_ID`, keep-alive `MQTT_KEEPALIVE_S` (6 s: Last Will entro ~9 s), Last Will
  `{"online": false}` retained QoS 1 su `TOPIC_NFC_ONLINE` (PROJECT_SPECS 4.3).
- **Appena connesso**, in quest'ordine:
  1. si iscrive a `TOPIC_NFC_STATUS` e `TOPIC_NFC_FEEDBACK`;
  2. pubblica `{"online": true}` retained su `TOPIC_NFC_ONLINE`;
  3. passa a `WAITING_STATUS` finché non arriva lo status retained.
- **Pubblica**:
  - `{"uid": "<UID>"}` su `TOPIC_NFC_SCAN`;
  - `{"uid": "<UID>", "request_id": "<id dello status SIGNUP>"}` su `TOPIC_NFC_SIGNUP`.
- **Buffer**: almeno `MQTT_BUFFER_SIZE` (512 byte). I nomi arrivano fino a 100 + 100 caratteri.
- **Parsing**: JSON con **ArduinoJson** (da aggiungere a `lib_deps` in `platformio.ini`). Un messaggio non valido,
  o con `state` / `result` sconosciuto, si ignora: si scrive sul seriale e lo stato resta com'è.

## 6. Eventi e reazioni

LED: i colori di PROJECT_SPECS 4.5 (il LED respira sempre). Schermate: i codici di 7 (`S…`).
"Esito" = 3 lampi del colore indicato sul LED (750 ms) e schermata per `DISPLAY_FEEDBACK_MS`, poi si
torna al colore e alla schermata dello stato corrente (regole in 7.1).

### 6.1 Connessione

| Evento | Reazione | LED | Schermata |
|--------|----------|-----|-----------|
| Accensione | Init di LED, display e lettore NFC; poi connessione WiFi | ⚪ bianco | `S-BOOT` |
| Init del lettore NFC fallita | Riprova ogni `RETRY_DELAY_MS`; il resto continua (MQTT, status) | come lo stato | `S-NFC-ERR` finché non riesce |
| Init del display fallita (`oled.begin()` falso) | Continua senza display, solo LED e seriale | come lo stato | — |
| WiFi assente o caduto | `WIFI_CONNECTING`, riprova ogni `RETRY_DELAY_MS` | 🔴 rosso | `S-WIFI` |
| WiFi ok, broker non raggiungibile o connessione persa | `MQTT_CONNECTING`, riprova ogni `RETRY_DELAY_MS` | 🟠 arancione | `S-MQTT` |
| Connesso al broker | Iscrizioni, `online: true`, `WAITING_STATUS` | 🩵 ciano | `S-WAIT` |
| Riconnessione dopo una caduta | Come sopra; lo status retained riallinea A1 (anche a metà di un signup o di una misura) | — | — |
| Spegnimento ordinato: comando seriale `shutdown` | `{"online": false}` retained, poi disconnessione | ⚪ bianco | `S-OFF` |
| `loop()` bloccato oltre `WATCHDOG_TIMEOUT_MS` | Il watchdog hardware riavvia la scheda (log al riavvio: causa reset) | — | `S-BOOT` |
| Thread del lettore bloccato oltre `WATCHDOG_TIMEOUT_MS` (es. I²C) | Il `loop()` se ne accorge da `nfc::idleMs()` e riavvia la scheda (4.1): altrimenti le card non si leggerebbero più e lo schermo mostrerebbe comunque PRONTO | — | `S-BOOT` |

**Tentativi di connessione bloccanti**: `WiFi.begin()` del Portenta scansiona le reti e poi aspetta
fino a `WIFI_CONNECT_TIMEOUT_MS` (8 s); la connessione al broker fino a `MQTT_CONNECT_TIMEOUT_MS` (5 s).
Durante un tentativo il `loop()` è fermo: il LED si muove lo stesso (thread), il display mostra la
schermata del tentativo (aggiornata subito prima). Per questo `WATCHDOG_TIMEOUT_MS` è 20 s, non 8: con
8 s una scansione più un tentativo WiFi farebbero riavviare la scheda in loop. Il watchdog viene
rinfrescato prima e dopo ogni tentativo.

### 6.2 Status dal BE (`nfc/status`)

| Status ricevuto | Reazione | LED | Schermata |
|-----------------|----------|-----|-----------|
| `IDLE` | `localState = IDLE` | 🟢 verde | `S-IDLE` |
| `SIGNUP` | `localState = SIGNUP`; salva `request_id`, `name` e la scadenza (`expires_in_s` dal momento della ricezione) | 🔵 blu | `S-SIGNUP` (interrompe un esito in corso) |
| `SIGNUP` con lo stesso `request_id` (ripubblicato ogni 5 s) | Aggiorna solo il countdown con il nuovo `expires_in_s` | — | — |
| `BUSY` | `localState = BUSY`; salva `user_id` e `name` | 🟡 giallo | `S-MEASURING` (interrompe un esito in corso) |
| Uguale a quello attuale | Nessun cambiamento (gli status sono idempotenti) | — | — |
| Non valido o `state` sconosciuto | Ignorato, log sul seriale | — | — |

### 6.3 Card avvicinata

| Stato locale | Reazione | LED | Schermata |
|--------------|----------|-----|-----------|
| `IDLE` | Pubblica su `nfc/scan`; aspetta il feedback | invariato | `S-READING` (breve, fino al feedback) |
| `SIGNUP` | Pubblica su `nfc/signup` con il `request_id`; aspetta il feedback. Pubblica anche se il countdown locale è a 0: decide il BE | invariato | `S-READING` |
| `BUSY` | Pubblica su `nfc/scan`: il BE risponde `BUSY` | invariato | — |
| `WAITING_STATUS`, `MQTT_CONNECTING`, `WIFI_CONNECTING` | Non pubblica nulla, log sul seriale | esito 🔴 rosso | `S-OFFLINE` per `DISPLAY_FEEDBACK_MS` |
| Stessa card entro `SCAN_DEBOUNCE_MS`, o card mai tolta dal lettore | Ignorata: una card appoggiata non genera scan ripetuti | — | — |
| Card illeggibile o tipo non supportato | Ignorata, log sul seriale | — | — |

**UID**: byte della card in esadecimale **maiuscolo**, senza separatori, 4, 7 o 10 byte
(8, 14 o 20 caratteri; es. `04A1B2C3D4E5F6`). Il BE rifiuta altri formati.

### 6.4 Feedback dal BE (`nfc/feedback`)

| `result` | Significato | LED | Schermata |
|----------|-------------|-----|-----------|
| `OK` | Login accettato: il BE avvia la misura | esito 🟢 verde | `S-MEASURING` con il nome: resta finché arriva `MEASURED`, `ERROR measure_failed` o lo status `IDLE` |
| `REGISTERED` | Card registrata | esito 🟢 verde | `S-REGISTERED` |
| `CANCELLED` | Signup annullato dalla dashboard | nessun esito: colore di `IDLE` | `S-CANCELLED` |
| `MEASURED` | Misura salvata (con `rank`) | esito 🟢 verde | `S-RESULT` per `DISPLAY_RESULT_MS` |
| `ERROR` `card_unknown` | Card non registrata | esito 🔴 rosso | `S-UNKNOWN` |
| `ERROR` `already_registered` | Signup con una card già usata | esito 🔴 rosso | `S-ALREADY` |
| `ERROR` `expired` | Signup scaduto (30 s senza card) | esito 🔴 rosso | `S-EXPIRED` |
| `ERROR` `measure_failed` | Nessun risultato valido dal sensore | esito 🔴 rosso | `S-MEASURE-FAIL` |
| `ERROR` `sensor_not_ready` | Login rifiutato: il sensore si sta ancora scaldando | esito 🔴 rosso | `S-NOT-READY` |
| `ERROR` `error` o altro `reason` | Errore lato server | esito 🔴 rosso | `S-SERVER-ERR` |
| `BUSY` | Scan mentre il sistema è occupato | esito 🟠 arancione | `S-BUSY` |
| Sconosciuto o non valido | Ignorato, log sul seriale | — | — |

Un feedback ricevuto **chiude l'attesa** dello scan pubblicato (6.5).

### 6.5 Timeout e casi limite

| Situazione | Reazione |
|------------|----------|
| Scan pubblicato e nessun feedback entro `FEEDBACK_TIMEOUT_MS` (BE spento o lento) | Esito 🔴 rosso e `S-NO-REPLY`; poi torna allo stato. Un feedback che arriva dopo viene mostrato comunque |
| Countdown di `SIGNUP` arrivato a 0 senza status nuovo | Mostra `0 s` e resta in `SIGNUP`: lo chiude il BE (con `ERROR expired`). Se dopo `RETRY_DELAY_MS` non è arrivato niente, log sul seriale |
| Riconnessione durante un `SIGNUP` | Lo status retained ha l'`expires_in_s` di **quando è stato pubblicato**, quindi il countdown riparte troppo alto. Per questo il BE ripubblica lo status `SIGNUP` ogni 5 s con i secondi rimasti: il countdown si corregge entro 5 s. La scadenza vera la decide comunque il BE |
| Riconnessione durante una misura | Lo status retained `BUSY` (con nome) riporta `S-MEASURING` |
| Feedback persi durante una disconnessione | Non retained: persi. A1 si riallinea con lo status |
| Il BE si riavvia | Ripubblica gli status (`IDLE`): A1 torna a `S-IDLE` |
| Nuovo esito mentre ne è mostrato un altro | Il nuovo sostituisce il vecchio e riparte il suo tempo (LED: ripartono i 3 lampi) |
| Status che cambia durante un esito | LED: i lampi finiscono, poi c'è il colore del nuovo stato. Display: `SIGNUP` e `BUSY` interrompono l'esito (inizia una nuova azione); `IDLE` no: l'esito finisce il suo tempo, poi si mostra `S-IDLE` |
| Nome con caratteri non ASCII (à, é, ß…) | Il BE manda UTF-8: si disegna con `drawUTF8()` e un font `_tf` (Latin-1, à é ß ci sono). Caratteri fuori dal font: traslitterati o sostituiti con `?` |
| Nome più lungo dello schermo | Scorre orizzontalmente (un passo ogni `SCROLL_STEP_MS`, pausa all'inizio e alla fine); se il display non lo permette, troncato con `…` |
| `millis()` che riparte da zero (~49 giorni) | Confronti sempre con `now - start >= durata` (aritmetica unsigned), mai con `now >= scadenza` |

## 7. Display OLED

### 7.1 Regole

- La schermata dipende, in ordine di priorità, da:
  1. problemi di connessione (`S-WIFI`, `S-MQTT`, `S-WAIT`);
  2. esito in corso (feedback, per il suo tempo);
  3. stato locale (`S-IDLE`, `S-SIGNUP`, `S-MEASURING`).
- Ridisegnare solo quando la schermata cambia, più il countdown (1 volta al secondo) e
  l'animazione di attesa (~4 frame al secondo). In SPI un ridisegno costa meno di 10 ms, ma farlo a
  ogni `loop()` sarebbe comunque tempo tolto a NFC e MQTT.
- Testi brevi, in italiano, nomi in maiuscolo se il font è piccolo.
- **Animazione di attesa** (pending): ciclica, non bloccante, aggiornata dal `loop()`, per
  esempio puntini `.` `..` `...`, uno spinner `| / - \` o una barra che scorre (128 px di
  larghezza bastano per una barra).
- **Anti burn-in** (OLED): dopo `OLED_DIM_AFTER_MS` (default 5 min) di `S-IDLE` senza eventi
  abbassa la luminosità (`setContrast`); finché resta così, sposta il contenuto di qualche pixel ogni
  `OLED_SHIFT_EVERY_MS` (default 1 min). Qualsiasi evento riporta la luminosità piena.

### 7.2 Schermate

Bozze indicative per lo schermo 128×128 (~21 caratteri × 10 righe con il font 6×12). `‹nome›` = nome e
cognome.

**Richieste** (registrazione, annullamento, login, misura completata):

| Codice | Quando | Contenuto |
|--------|--------|-----------|
| `S-SIGNUP` | Status `SIGNUP` | `REGISTRAZIONE` · `‹nome›` · `Avvicina la card` · countdown `27 s` |
| `S-REGISTERED` | Feedback `REGISTERED` | `REGISTRATO!` · `‹nome›` |
| `S-CANCELLED` | Feedback `CANCELLED` | `Registrazione annullata` · `‹nome›` (dallo status `SIGNUP`, se c'era) |
| `S-MEASURING` | Feedback `OK` o status `BUSY` | `‹nome›` · `Misura in corso` + animazione di attesa · `Soffia nel sensore` |
| `S-RESULT` | Feedback `MEASURED` | `‹nome›` · `0.69 mg/l` (grande) · `#3 in classifica` (`rank`; riga omessa se manca) |

```
┌────────────────────┐   ┌────────────────────┐   ┌────────────────────┐
│ REGISTRAZIONE  27s │   │ MARIO ROSSI        │   │ MARIO ROSSI        │
│ MARIO ROSSI        │   │ Misura in corso    │   │    0.69 mg/l       │
│ Avvicina la card   │   │ ▓▓▓▓░░░░░░  ...    │   │  #3 in classifica  │
└────────────────────┘   └────────────────────┘   └────────────────────┘
      S-SIGNUP                 S-MEASURING                S-RESULT
```

**Altre** (debug ed errori):

| Codice | Quando | Contenuto |
|--------|--------|-----------|
| `S-BOOT` | Accensione (2 s, poi il primo tentativo di WiFi) | `PARTYBOX NFC` · `FIRMWARE_VERSION` |
| `S-WIFI` | `WIFI_CONNECTING` | `WiFi…` · SSID · numero di tentativi |
| `S-MQTT` | `MQTT_CONNECTING` | `Broker…` · `MQTT_BROKER` |
| `S-WAIT` | `WAITING_STATUS` | `Attendo il server` + animazione |
| `S-IDLE` | Status `IDLE` | `Avvicina la card` |
| `S-READING` | Card letta, in attesa del feedback | `Card letta` + animazione |
| `S-UNKNOWN` | `ERROR card_unknown` | `Card non registrata` · `Registrati in cassa` (l'UID è nel log seriale e in dashboard) |
| `S-ALREADY` | `ERROR already_registered` | `Card già registrata` |
| `S-EXPIRED` | `ERROR expired` | `Tempo scaduto` · `Registrazione annullata` |
| `S-MEASURE-FAIL` | `ERROR measure_failed` | `‹nome›` · `Misura non riuscita` · `Riprova` |
| `S-SERVER-ERR` | `ERROR error` | `Errore del server` |
| `S-BUSY` | Feedback `BUSY` | `Attendi` · `Misura in corso` · `‹nome›` di chi sta soffiando (dallo status `BUSY`) |
| `S-NO-REPLY` | Nessun feedback entro `FEEDBACK_TIMEOUT_MS` | `Nessuna risposta` · `dal server` |
| `S-OFFLINE` | Card avvicinata senza connessione | `Non connesso` · `Card ignorata` |
| `S-NFC-ERR` | Init del lettore fallita | `Lettore NFC` · `non trovato` (cablaggio e switch nel log seriale) |
| `S-NOT-READY` | `ERROR sensor_not_ready` | `Sensore in riscaldamento` · `Riprova tra poco` |
| `S-OFF` | Spegnimento ordinato | `Spento` |

Unica riga fissa, in fondo a **ogni** schermata: l'uptime in piccolo (`up 1h 23m`, cambia una volta al minuto, serve a notare i riavvii). Niente altra riga di debug: lo stato si legge dal seriale (`status`), l'UID dal log `[NFC]`.
Il display non mostra dati che cambiano di continuo, per non ridisegnare lo schermo senza motivo.

## 8. Seriale

Log a `SERIAL_BAUD`, una riga per evento con prefisso del modulo, come in `ethsensor`:
`[WIFI]`, `[MQTT]`, `[NFC]`, `[APP]` (cambi di stato: `IDLE -> SIGNUP`), `[UI]`. Ogni messaggio
MQTT pubblicato va loggato con topic e payload (`[MQTT] -> …`), quelli ricevuti con topic e dimensione
(`[MQTT] <- … (N B)`; status e feedback li riassume `[APP] Status …` / `[APP] Feedback …`). Mai le
credenziali WiFi.

Comandi (una parola per riga, invio): `status` (stato, schermata, NFC con i giri del thread del
lettore, WiFi con IP e RSSI, MAC, giri del thread del LED, broker, ultimo UID, uptime): le
informazioni tolte dal display si chiedono qui, a costo zero finché nessuno le chiede) ·
`shutdown` (spegnimento ordinato, 6.1) · `restart` (riavvio software) · `help`. I giri dei due thread
devono aumentare tra un comando e l'altro: se sono fermi, il thread è congelato (per il lettore, da
`shutdown` in poi è normale: è in pausa).

## 9. Prove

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
- [ ] `status` due volte: i giri del thread del LED e di quello del lettore aumentano entrambi.
- [ ] 30 minuti acceso senza eventi: nessun blocco; dopo 5 min il display si abbassa e si sposta.
- [ ] Watchdog: un `while (true) {}` di prova nel `loop()` provoca il riavvio.

## 10. Decisioni confermate

Le proposte iniziali, tutte confermate:

- `rank` nel feedback `MEASURED`, mostrato in `S-RESULT`.
- Timeout del feedback (`FEEDBACK_TIMEOUT_MS`, `S-NO-REPLY`).
- Il BE ripubblica lo status `SIGNUP` ogni 5 s con i secondi rimasti.
- Schermate di debug: boot con versione, broker, tentativi WiFi. (Tolti in seguito: riga di debug, MAC, IP, UID e ultimo risultato sul display.)
- `S-OFFLINE` per una card avvicinata senza connessione.
- Nomi lunghi che scorrono; anti burn-in dell'OLED.
- Spegnimento ordinato con il comando seriale `shutdown`.
- Watchdog hardware.
- ArduinoJson per il parsing.
- Login rifiutato con sensore in riscaldamento (`S-NOT-READY`, da ETH_SPECS).
