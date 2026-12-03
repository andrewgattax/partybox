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
  - `partybox-ard/ethsensor/` — Arduino 2, sensore etanolo (implementato).
  - `partybox-ard/nfcscanner/` — Arduino 1, lettore NFC (solo scheletro).
  - `include/config.h` (WiFi, broker) è ignorato da git: dopo un clone copiare `include/config.example.h`
    in `include/config.h` e inserire i valori reali.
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
    leaderboard, health). Endpoint: `POST /api/signup` (SSE), `GET /api/leaderboard`, `GET /api/status`,
    `ws://…/ws`, `GET /actuator/health`.
  - **DB**: schema generato da Hibernate (`ddl-auto: update`) dalle entity in `model/` (`User` → `users`,
    `Measurement` → `measurements`). Repository in `repository/`.
  - **MQTT**: Spring Integration + Paho v3 in `mqtt/`. Ingresso: `inbound/MqttInboundDispatcher` → un
    handler per topic → service. Uscita: solo `outbound/DevicePublisher`, chiamato dai listener di eventi.
  - Build/test: `./mvnw test` (test di integrazione: **richiedono compose avviato**) · avvio: `./mvnw spring-boot:run`
  - Le classi `@SpringBootTest` usano `@DirtiesContext` (un solo backend connesso a MQTT alla volta):
    mantenerlo nelle nuove classi di test a contesto completo.
- `partybox-fe/` — frontend **React 19 + Vite + TypeScript**, nessuna libreria oltre a React.
  Dettagli e struttura in `partybox-fe/README.md`.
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
  moduli separati per rete (`src/net/`) e sensori (`src/sensors/`), config centralizzata in `<progetto>/include/config.h`.
- I messaggi MQTT/WebSocket devono seguire il contratto in PROJECT_SPECS.md; se serve cambiarlo,
  aggiornare prima il documento.
- `config.h` contiene credenziali WiFi: è ignorato da git, non copiarle altrove né in output pubblici.
  Se aggiungi una costante a `config.h`, aggiungila anche (con un valore finto) a `config.example.h`.
