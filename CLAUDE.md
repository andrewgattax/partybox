# CLAUDE.md — progetto IoT etilometro

Specifiche complete (componenti, workflow, contratti MQTT/WebSocket, schema DB,
decisioni aperte): **@PROJECT_SPECS.md**. Leggerle prima di modificare qualsiasi
componente e tenerle aggiornate quando un contratto cambia.

## Struttura

Monorepo git (questa cartella, branch `main`, remote `origin` = `git@github.com:andrewgattax/partybox.git`): un commit può toccare insieme
firmware, backend, frontend e simulatori, ed è il modo giusto quando cambia un contratto.
La storia dei vecchi repo separati è conservata sotto ogni sottocartella (`git log -- partybox-be/`).

- `partybox-ard/` — firmware. Due progetti PlatformIO separati, entrambi per Portenta H7 (M7); i comandi
  `pio` vanno lanciati dentro il progetto (o con `-d`):
  - `partybox-ard/ethsensor/` — Arduino 2, sensore etanolo con LED RGB e display OLED SSD1306 128×64 in I²C:
    firmware implementato secondo il contratto (presenza con `ready`, warm-up, linea di base, macchina a
    stati, schermate in `ethsensor/lib/EthDisplay`, watchdog, comandi seriali `status`, `restart`). Misura =
    soffio continuo di `BLOW_TIME_MS` sopra linea di base + soglia; senza soffio non pubblica nulla. Timeout
    deciso dal BE (30 s, `expires_in_s` nel comando), esito su `sensor/feedback` (BE e simulatore già
    allineati). **Specifiche: `ethsensor/ETH_SPECS.md`**.
  - `partybox-ard/nfcscanner/` — Arduino 1, lettore NFC con LED e display OLED: firmware implementato secondo il
    contratto (MQTT con Last Will e presenza, macchina a stati, schermate, watchdog, comandi seriali `status`,
    `shutdown`, `restart`). Tre thread sul M7: `loop()` (seriale, WiFi, MQTT, stato, display), LED (`StatusLed`)
    e lettore NFC (`src/sensors/nfc`: il poll del PN532 blocca ~110 ms a giro, nel `loop()` lo teneva fermo
    l'83% del tempo); il M4 non serve (NFC_SPECS §4.1). Librerie solo di A1 in `nfcscanner/lib/` (`NfcReader`,
    `OledDisplay`). Provato sulla scheda senza rete; flusso MQTT con il backend da provare.
    **Specifiche: `nfcscanner/NFC_SPECS.md`**.
  - `partybox-ard/nfctest/` — prova isolata (niente WiFi/MQTT) di lettore NFC PN532 in I2C, LED RGB in PWM e
    display OLED in SPI.
  - `partybox-ard/lib/` — librerie condivise dai progetti (`lib_extra_dirs = ../lib`, vedi `lib/README.md`):
    `NetLink` (`WifiLink` e `MqttLink`: tentativi singoli, Last Will, presenza, iscrizioni passate dal
    progetto), `HwWatchdog`, `StatusLed` (LED RGB in PWM 8 bit, sempre in respiro; colori dall'enum `LedColor`; unica API
    `setColor(colore[, coloreLampi])`, con 3 lampi veloci prima di cambiare; animazioni su un `rtos::Thread`)
    e `LedConsole` (comandi da seriale per provarlo). Le librerie non
    contengono pin né tempi: li passa il progetto dal suo `config.h`.
  - Stati, colori del LED ed esiti (3 lampi) e contratto comuni: PROJECT_SPECS §4–5. Hardware di A1 noto
    (NFC_SPECS §2): lettore PN532 in I2C e LED RGB in PWM (provati in `nfctest/`), OLED Waveshare 1.5" SSD1327
    in SPI con U8g2 (in `nfctest/`, da provare sull'hardware). I pin del LED di A2 sono provvisori come A1 (`D5`/`D4`/`D3`, da confermare). Niente buzzer né tasto di spegnimento (solo il comando seriale `shutdown`). Le proposte iniziali
    sono tutte confermate (sezione "Decisioni confermate" di ogni `*_SPECS.md`); la parte di contratto
    che richiedono (`rank`, `SIGNUP` ripubblicato ogni 5 s, `ready` del sensore con login rifiutato,
    `baseline_mv`) è già implementata in BE, simulatori e dashboard.
  - `include/config.h` (WiFi, broker, client id, topic, tempi, pin) è ignorato da git: dopo un clone
    copiare `include/config.example.h` in `include/config.h` e inserire i valori reali.
- `partybox-be/` — backend. **Prima di lavorarci leggere `partybox-be/BACKEND_SPECS.md`**: architettura,
  regole di layering controller/service/repository, exception handling e piano a capitoli. Si implementa
  un capitolo alla volta; aggiornare la tabella "Stato dei capitoli" quando un capitolo è chiuso.
  **Spring Boot 4.2**, Java 25, Maven (`./mvnw`). Package base `ch.usi.partyboxbe`,
  config in `src/main/resources/application.yaml`.
  - **Java**: il JDK di default sul PATH è 17. Lanciare Maven con `JAVA_HOME=$(/usr/libexec/java_home -v 25)`.
  - **Maven wrapper fissato a 3.9.11**: con la 3.10.x l'import Maven di IntelliJ 2026.1 fallisce
    (`No implementation for ArtifactHandlerManager`) e tutti gli import risultano rossi. Non aggiornarlo.
  - **Infrastruttura**: vedi `compose.yaml` alla radice (sezione sotto). Il `Dockerfile` del backend
    (immagine `partybox-be:latest`, profilo `docker`) non esegue i test, che servono MySQL e Mosquitto:
    lanciarli prima con `./mvnw test`.
  - **Mai il backend in Docker insieme a `./mvnw spring-boot:run` o `./mvnw test`**: riceverebbero gli
    stessi messaggi MQTT e la 8080 sarebbe occupata. Prima: `docker compose stop backend` (dalla radice).
  - **Stato**: tutti i capitoli di BACKEND_SPECS.md implementati (misura, signup SSE, WebSocket,
    leaderboard, health, gestione utenti, fasi `WARMUP` e `OFFLINE`). Endpoint: `POST /api/signup` (SSE), `GET /api/leaderboard`,
    `GET /api/status`, `GET /api/devices`, `GET /api/activity`, `GET|PATCH|DELETE /api/users[/{id}]`, `PUT|DELETE /api/users/{id}/override`, `GET|PATCH /api/settings`,
    `DELETE /api/measurements`, `ws://…/ws`, `GET /actuator/health`. Gli endpoint di gestione non hanno
    autenticazione (rete locale) e rifiutano le eliminazioni con 409 durante signup o misura.
  - **Fasi**: `IDLE`, `WARMUP`, `OFFLINE`, `SIGNUP`, `MEASURING` (`model/Phase`). A riposo decide la presenza
    degli Arduino: `OFFLINE` se A1 o A2 è offline o mai sentito (il BE parte così), poi `WARMUP` se A2 ha
    `ready: false`, altrimenti `IDLE`. In `WARMUP` e con il solo A2 offline: solo registrazioni, login rifiutati con
    `sensor_not_ready`; con A1 offline il signup è rifiutato (409 `reader_offline`). `IDLE`, `WARMUP` e `OFFLINE`
    sono "a riposo" (`SystemState.isResting()`); un Arduino che cade durante un'operazione non la interrompe, a fine
    operazione si torna alla fase che vale. Verso gli Arduino `WARMUP` e `OFFLINE` sono `IDLE`. Gli integration
    test mettono online i dispositivi con `DevicePresenceService.update` prima di ogni test.
  - **DB**: schema generato da Hibernate (`ddl-auto: update`) dalle entity in `model/` (`User` → `users`,
    `Measurement` → `measurements`, `MeasurementOverride` → `measurement_overrides`). Repository in `repository/`.
  - **Override delle misure** (mock): dal tab Utenti si impone a un utente un valore in mg/l (salvato in mV in
    `measurement_overrides`); `MeasurementService` salva quello al posto del valore di A2 (PROJECT_SPECS §5b).
  - **Classifica**: per utente conta l'**ultima** misura, non la migliore (chi ha smaltito scende); campi
    `last_value_mv`/`last_mg_l`/`last_percent`. Il best resta solo in `GET /api/users` (tab Utenti).
  - **Valori**: su DB solo i mV grezzi; `model/AlcoholScale` li converte in uscita in mg/l e scala 0–100
    (PROJECT_SPECS §6b; la parte mV → mg/l è inventata, da tarare). I DTO espongono `*_mg_l` e `*_percent`.
  - **MQTT**: Spring Integration + Paho v3 in `mqtt/`. Ingresso: `inbound/MqttInboundDispatcher` → un
    handler per topic → service. Uscita: solo `outbound/DevicePublisher`, chiamato dai listener di eventi.
  - Build/test: `./mvnw test` (test di integrazione: **richiedono compose avviato**) · avvio: `./mvnw spring-boot:run`
  - Le classi `@SpringBootTest` usano `@DirtiesContext` (un solo backend connesso a MQTT alla volta):
    mantenerlo nelle nuove classi di test a contesto completo.
- `partybox-fe/` — frontend **React 19 + Vite + TypeScript**, nessuna libreria runtime oltre a React (font via
  `@fontsource`, inclusi nel bundle: funzionano offline). Dettagli e struttura in `partybox-fe/README.md`.
  - Due pagine sullo stesso feed WebSocket (router minimale in `src/router.ts`, niente libreria):
    - `/leaderboard` — TV sopra il DJ: tabellone viola a celle inclinate (`styles/leaderboard.css`), titolo
      centrale con medaglie, font Poppins. Top 10 sempre visibile in due tabelle affiancate (1–5, 6–10), colonne
      posizione ("01") | giocatore | mg/l (unità solo nell'intestazione); posti senza misura con "—". Solo lo score in mg/l (niente
      percentuale). `FitText` rimpicciolisce un nome solo se altrimenti verrebbe tagliato. Primi tre con casella
      della posizione in oro/argento/bronzo, banda metallica sul nome, score in metallo e shimmer periodico. La
      barra 0–100 per ora non è mostrata (`components/leaderboard/Meter.tsx` e stili `.lb__meter*` pronti). Animazioni FLIP sui cambi di posizione. Quando qualcuno spodesta il primo (non per il primo ingresso in classifica vuota) e l'annuncio è attivato
      dalla dashboard (`takeover_enabled`, `GET|PATCH /api/settings` + WS `settings`, spento all'avvio del BE) parte l'annuncio a tutto
      schermo "TOP DESIGNATED DRIVER" (`components/leaderboard/TopTakeover.tsx`, ~11 s), nello stesso stile del
      tabellone (viola, Poppins, celle inclinate, oro), con l'audio `public/designateddriver.mp3`
      (`components/leaderboard/takeoverSound.ts`: finché il browser blocca l'autoplay la pagina chiede un click o
      un tasto, una volta sola); il tabellone mostra il nuovo primo solo 2 s dopo,
      quando l'annuncio copre già lo schermo (`HOLD_MS` in `LeaderboardPage.tsx`); tasto `T` per provarlo.
    - `/dashboard` (tab Monitor) e `/dashboard/users` (tab Utenti: UID della card, ricerca anche per card, modifica ed eliminazione utenti, override delle misure in mg/l, reset di
      misure e registrazioni con conferma a doppio click) — portatile dell'operatore, stesso stile del tabellone in versione contenuta (viola, Poppins,
      celle inclinate con gradino, oro; `styles/dashboard.css`, sfondi inclinati via `::before`): pannello grande "Stato del sistema"
      colorato come il LED (verde pronto, blu registrazione, giallo misura), interruttore "Annuncio TV" (`TakeoverPanel`), registrazione utenti, monitor
      degli Arduino (presenza, stato comandato, LED teorico, ultimo evento; "Riscaldamento" viola quando il BE è in `WARMUP`, "Offline" rosso in `OFFLINE`, con il tasto di registrazione disabilitato se è spento il lettore), log registrazioni (con UID della card) e misure
      (storico da `GET /api/activity` + eventi live, `hooks/useActivity.ts`), classifica compatta come mini tabellone.
  - `/presentation` — sfondo statico per presentare il progetto (`pages/PresentationPage.tsx`, `styles/presentation.css`):
    titolo PARTYBOX in oro nello stile del tabellone, nomi degli autori, animazioni in loop (fasce, bollicine,
    riflesso). Non usa il feed. Tasti `D` e `L`: passano subito a dashboard e classifica (navigazione interna, lo schermo intero resta).
  - Tasto `F` su tutte le pagine: schermo intero (`hooks/useFullscreen.ts`, registrato una volta in `App.tsx`;
    ignorato mentre si scrive in un campo e con Ctrl/Cmd/Alt).
  - In Docker: `Dockerfile` (build Vite + nginx, `VITE_API_URL` come build arg) e `nginx.conf` (fallback SPA).
    Il container `partybox-frontend` usa la porta 5173 come il dev server: non avviarli insieme.
  - Comandi: `npm run dev` (http://localhost:5173: il CORS del BE accetta qualsiasi host sulla 5173) · `npm run build`
    (tsc + vite) · `npm run lint` (oxlint). Richiede il backend avviato.
  - `VITE_API_URL` (override in `.env.local` o build arg) per REST/SSE; il WebSocket usa lo stesso host su
    `/ws`. Se vuoto (default): stesso host da cui il browser ha caricato la pagina, porta 8080 (`src/config.ts`).
  - Leaderboard e stato via WebSocket nativo (`hooks/useLiveFeed.ts`, riconnessione con backoff 1s→30s).
    Signup via `fetch` + `ReadableStream` (non `EventSource`, che fa solo GET) in `api/sse.ts` e
    `hooks/useSignup.ts`; annullare chiama `POST /api/signup/{id}/cancel` (anche con `sendBeacon` alla
    chiusura della pagina) e il BE torna subito `IDLE`. Il heartbeat SSE resta solo come rete di sicurezza:
    dietro la porta pubblicata da Docker può metterci ~20 s ad accorgersi che il client è sparito.
  - Test manuale: simulatori di `partybox-sim/` al posto degli Arduino (vedi README del FE).
- `partybox-sim/` — simulatori CLI Node degli Arduino (`npm run reader` = A1 NFC, `npm run sensor` = A2
  etilometro), secondo il contratto MQTT. Loggano ogni cambio di stato con il colore teorico del LED
  (tabelle colori nel README). Il sensore ha modalità `noreply`/`invalid`/`slow` per testare i timeout
  del backend. Se il contratto MQTT cambia, aggiornare anche i simulatori.
- `compose.yaml` (radice) — stack completo: MySQL 8.4 (`3306`, db/user/password `partybox`), Mosquitto 2
  (`1883`, `9001` WebSocket, anonimo), backend (`8080`) e frontend (`5173`, nginx). Le immagini di backend e
  frontend si buildano dai Dockerfile delle rispettive cartelle. Dati in `docker/` (config di Mosquitto
  versionata, dati di MySQL/Mosquitto ignorati da git). Il backend accetta CORS e WebSocket da qualsiasi
  host sulla porta 5173 (`partybox.cors.allowed-origin-patterns: http://*:5173`), così il frontend può
  girare su un altro PC della rete. Il FE cerca il backend sullo stesso host della pagina (porta 8080):
  `VITE_API_URL=http://<ip-backend>:8080` serve solo se FE e BE sono su macchine diverse.
  - Tutto: `docker compose up -d --build --wait`.
  - Sviluppo di backend o frontend in locale: `docker compose up -d --wait mysql mosquitto`.
- `README.md` (radice) — panoramica breve e avvio; tenerlo corto.
- Comandi PlatformIO: vedi `partybox-ard/PIO.md` (`pio` sta in `~/.platformio/penv/bin`).

## Convenzioni

- Lingua: commenti e log nel codice esistente sono in italiano; mantenere lo stesso stile.
- Firmware: niente `delay()` lunghi nel `loop()` — logica non bloccante (vedi `sensors/ethanol.cpp`),
  rete nella libreria condivisa `lib/NetLink`, sensori in `src/sensors/`, config centralizzata in `<progetto>/include/config.h`.
- I messaggi MQTT/WebSocket devono seguire il contratto in PROJECT_SPECS.md; se serve cambiarlo,
  aggiornare prima il documento.
- `config.h` contiene credenziali WiFi: è ignorato da git, non copiarle altrove né in output pubblici.
  Se aggiungi una costante a `config.h`, aggiungila anche (con un valore finto) a `config.example.h`.
