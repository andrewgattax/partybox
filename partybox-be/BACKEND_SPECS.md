# BACKEND_SPECS — partybox-be

Specifiche di implementazione del backend. Il **cosa** (workflow, contratti MQTT/SSE/WebSocket)
è in [`../PROJECT_SPECS.md`](../PROJECT_SPECS.md); questo documento definisce il **come**:
architettura, regole di layering, gestione errori e un piano in **capitoli** da implementare uno
alla volta. Ogni capitolo è autonomo, compila, ha i suoi test e lascia il backend funzionante.

> Regola: se un capitolo richiede di cambiare un contratto esterno (MQTT, REST, SSE, WS),
> aggiornare prima `PROJECT_SPECS.md`, poi questo documento, poi il codice.

## Stato dei capitoli

| # | Capitolo | Stato |
|---|----------|-------|
| 0 | Infrastruttura di base (compose, entity, MQTT grezzo) | ✅ fatto |
| 1 | Fondamenta: package, configurazione, JSON, exception handling | ✅ fatto |
| 2 | Utenti: dominio, validazione, repository | ✅ fatto |
| 3 | Messaggistica MQTT tipizzata (inbound + outbound) | ✅ fatto |
| 4 | Macchina a stati del sistema + status ai dispositivi | ✅ fatto |
| 5 | Leaderboard e API di lettura | ✅ fatto |
| 6 | Flusso di misurazione | ✅ fatto |
| 7 | Signup con SSE | ✅ fatto |
| 8 | WebSocket verso il FE | ✅ fatto |
| 9 | Rifiniture (CORS, health, logging) | ✅ fatto |
| 10 | Dashboard: presenza Arduino, storico, eventi per i log | ✅ fatto |
| 11 | Gestione utenti e reset dalla dashboard | ✅ fatto |
| 12 | Impostazioni della serata (annuncio TV) | ✅ fatto |
| 13 | Override delle misure per utente (mock del sensore) | ✅ fatto |
| 14 | Fase `WARMUP` (sensore in riscaldamento) | ✅ fatto |
| 15 | Fase `OFFLINE` (un Arduino spento) | ✅ fatto |

---

# Parte A — Architettura e regole

## A.1 Layering

```
        ┌─────────────────────────┐      ┌─────────────────────────┐
 HTTP → │ controller/             │      │ mqtt/inbound/           │ ← MQTT
        │ (REST, SSE)             │      │ (parsing messaggi)      │
        └───────────┬─────────────┘      └────────────┬────────────┘
                    │  DTO                            │  DTO
                    ▼                                 ▼
        ┌──────────────────────────────────────────────────────────┐
        │ service/   logica di dominio, transazioni, stato,        │
        │            eccezioni di dominio, pubblica eventi         │
        └───────────┬──────────────────────────────┬───────────────┘
                    │ entity                       │ ApplicationEvent
                    ▼                              ▼
        ┌─────────────────────────┐   ┌───────────────────────────────┐
        │ repository/ (JPA)       │   │ listener in mqtt/outbound/,   │
        └─────────────────────────┘   │ websocket/, controller/sse    │
                                      └───────────────────────────────┘
```

Responsabilità di ogni strato. Le regole sono vincolanti, non suggerimenti.

**Controller** (`controller/`): adattatori HTTP.
- Ricevono e validano i DTO di richiesta (`@Valid`), chiamano **un** metodo di service, restituiscono
  un DTO di risposta.
- Non accedono ai repository, non contengono logica di dominio, non hanno `try/catch`: le eccezioni
  salgono fino al `GlobalExceptionHandler`.
- Non vedono mai entity JPA.

**Adattatori MQTT in ingresso** (`mqtt/inbound/`): sono i "controller" del lato MQTT.
- Deserializzano il payload JSON nel DTO del topic, lo validano e chiamano il service giusto.
- Nessuna logica di dominio.
- Il dispatcher cattura **tutte** le eccezioni: un messaggio sbagliato non deve mai far cadere il
  thread del client Paho (vedi A.3).

**Service** (`service/`): l'unico posto con logica di dominio.
- Gestiscono le transazioni (`@Transactional` solo qui) e la macchina a stati.
- Lanciano eccezioni di dominio (A.3).
- Restituiscono DTO o tipi di dominio, **non entity**, a controller e adattatori.
- Non conoscono HTTP, MQTT né WebSocket. Comunicano verso l'esterno pubblicando **eventi di dominio**
  (`ApplicationEventPublisher`).
- Possono chiamare altri service e i repository.

**Repository** (`repository/`): solo Spring Data.
- Interfacce `JpaRepository`, query derivate o `@Query` JPQL, proiezioni.
- Nessuna logica, nessuna validazione.

**Adattatori in uscita** (`mqtt/outbound/`, `websocket/`, emitter SSE): ascoltano gli eventi di
dominio (`@EventListener` / `@TransactionalEventListener`) e li traducono nel protocollo.
- Un service non sa se un evento finisce su MQTT, WebSocket o entrambi.
- Ogni capitolo si testa verificando gli eventi pubblicati, senza broker né browser.

## A.2 Struttura dei package

```
ch.usi.partyboxbe
├── config/            PartyboxProperties, JacksonConfig, WebConfig, SchedulingConfig
├── controller/        REST + SSE (SignupController, LeaderboardController, StatusController)
├── dto/               record di richiesta/risposta e payload MQTT/WS
│   ├── api/           DTO REST/SSE
│   ├── mqtt/          payload MQTT (un record per topic)
│   └── ws/            messaggi WebSocket
├── event/             eventi di dominio (record)
├── exception/         ErrorCode, PartyboxException e sottoclassi, GlobalExceptionHandler
├── model/             entity JPA + tipi di dominio (SystemState, Phase)
├── repository/        Spring Data JPA
├── service/           UserService, SystemStateService, MeasurementService, SignupService, LeaderboardService
├── mqtt/
│   ├── MqttConfig, MqttGateway, MqttProperties   (esistenti)
│   ├── inbound/       MqttInboundDispatcher + handler per topic
│   └── outbound/      DevicePublisher (listener eventi → topic)
└── websocket/         WebSocketConfig, LeaderboardWebSocketHandler, sessioni e broadcast
```

Convenzioni:
- **DTO come `record`**. Le conversioni entity → DTO stanno in metodi statici `from(...)` del record
  (es. `UserDto.from(User)`). Niente librerie di mapping.
- **JSON in `snake_case`** ovunque (REST, SSE, MQTT, WS), configurato globalmente in Jackson. I nomi
  Java restano in camelCase.
- **Tempi**: `Instant` in UTC, serializzati in ISO-8601.
- **Lombok** solo su entity (`@Getter @Setter @NoArgsConstructor`) e per `@Slf4j` /
  `@RequiredArgsConstructor`. Niente `@Data` sulle entity.
- **Dependency injection solo via costruttore** (`@RequiredArgsConstructor` + campi `final`).
- Commenti e log in italiano, come nel resto del progetto.

## A.3 Gestione degli errori

### Gerarchia delle eccezioni

```java
public enum ErrorCode {
    VALIDATION_FAILED      (HttpStatus.BAD_REQUEST,    "Dati non validi"),
    MALFORMED_REQUEST      (HttpStatus.BAD_REQUEST,    "Richiesta malformata"),
    USER_NOT_FOUND         (HttpStatus.NOT_FOUND,      "Utente non trovato"),
    CARD_NOT_REGISTERED    (HttpStatus.NOT_FOUND,      "Card non registrata"),
    CARD_ALREADY_REGISTERED(HttpStatus.CONFLICT,       "Card già registrata"),
    SYSTEM_BUSY            (HttpStatus.CONFLICT,       "Sistema occupato"),
    READER_OFFLINE         (HttpStatus.CONFLICT,       "Lettore NFC offline"),
    STALE_REQUEST          (HttpStatus.CONFLICT,       "Richiesta scaduta o non più valida"),
    INVALID_DEVICE_MESSAGE (HttpStatus.BAD_REQUEST,    "Messaggio dispositivo non valido"),
    INTERNAL_ERROR         (HttpStatus.INTERNAL_SERVER_ERROR, "Errore interno");
    // + getter status(), defaultMessage(), e il codice in snake_case per il JSON
}

public abstract class PartyboxException extends RuntimeException {
    private final ErrorCode code;
    // costruttori (code, detail) e (code, detail, cause)
}
```

Sottoclassi concrete, una per caso di dominio, con un messaggio parlante:

| Eccezione | ErrorCode | Lanciata da |
|-----------|-----------|-------------|
| `UserNotFoundException` | `USER_NOT_FOUND` | `UserService` |
| `CardNotRegisteredException` | `CARD_NOT_REGISTERED` | `MeasurementService` (login) |
| `CardAlreadyRegisteredException` | `CARD_ALREADY_REGISTERED` | `UserService` (signup) |
| `SystemBusyException` | `SYSTEM_BUSY` | `SystemStateService` |
| `ReaderOfflineException` | `READER_OFFLINE` | `SystemStateService` (signup con A1 offline) |
| `StaleRequestException` | `STALE_REQUEST` | `SystemStateService` (request_id non corrente) |
| `InvalidDeviceMessageException` | `INVALID_DEVICE_MESSAGE` | `mqtt/inbound` (JSON o campi non validi) |

Regole:
- Le eccezioni si lanciano nei **service** (e nel parsing degli adattatori). Non si catturano per
  riconvertirle in altre eccezioni senza aggiungere informazione.
- Mai `catch (Exception e)` silenziosi. L'unico `catch` generico ammesso è nei confini
  (`GlobalExceptionHandler`, `MqttInboundDispatcher`, callback SSE), e deve loggare.
- `DataIntegrityViolationException` su `card_uid` (doppio signup concorrente) viene convertita in
  `CardAlreadyRegisteredException` **nel service**.

### Errori HTTP: `ProblemDetail` (RFC 9457)

`GlobalExceptionHandler` (`@RestControllerAdvice`, estende `ResponseEntityExceptionHandler`) produce
sempre `application/problem+json`. Tutte le risposte passano da `handleExceptionInternal`, che aggiunge
`code`, `timestamp` e `instance` (il path della richiesta, che Spring non imposta da solo):

```json
{
  "type": "about:blank",
  "title": "Sistema occupato",
  "status": 409,
  "detail": "Misura in corso, riprova tra qualche secondo",
  "instance": "/api/signup",
  "code": "system_busy",
  "timestamp": "2026-12-03T21:00:00Z"
}
```

Errori di validazione: stessa forma con `code: "validation_failed"` e la lista dei campi:

```json
{ "...": "...", "code": "validation_failed",
  "errors": [ { "field": "first_name", "message": "non deve essere vuoto" } ] }
```

Mappature:

| Sorgente | Status | `code` |
|----------|--------|--------|
| `PartyboxException` | `ErrorCode.status` | `ErrorCode` |
| `MethodArgumentNotValidException`, `ConstraintViolationException` | 400 | `validation_failed` (+ `errors`) |
| `HttpMessageNotReadableException` (JSON rotto) | 400 | `malformed_request` |
| Eccezioni MVC standard (404 route, 405, 415...) | quello standard | derivato dallo status |
| Qualsiasi altra `Exception` | 500 | `internal_error`; logga stacktrace a ERROR, il `detail` **non** espone il messaggio interno |

Log: `PartyboxException` a WARN senza stacktrace, errori 5xx a ERROR con stacktrace.

**Attenzione con SSE**: `POST /api/signup` produce `text/event-stream`. Gli errori che avvengono
**prima** di aprire lo stream (validazione, `SYSTEM_BUSY`) devono comunque uscire come
`application/problem+json`. Il FE manda `Accept: text/event-stream, application/problem+json`, e
l'handler imposta esplicitamente il content type della risposta. Gli errori **dopo** l'apertura
dello stream diventano l'evento SSE `failed`.

### Errori MQTT

Il dispatcher in ingresso è un confine, quindi:
- `InvalidDeviceMessageException` (JSON non valido, campi mancanti, UID malformato): log WARN con
  topic e payload, messaggio scartato.
- `PartyboxException` di dominio: log WARN. L'eventuale feedback al dispositivo (es. `card_unknown`,
  `busy`) **non** si fa nel `catch`: il service pubblica un evento di dominio prima di lanciare,
  oppure gestisce il caso senza lanciare (vedi capitolo 6).
- Qualsiasi altra eccezione: log ERROR con stacktrace, messaggio scartato. Il client Paho resta vivo.
- Gli errori di pubblicazione in uscita vanno su `mqttErrorChannel` (error channel del gateway) e
  vengono loggati da `MqttErrorLogger`; il chiamante non riceve l'eccezione.

## A.4 Test

- **Unit test** dei service con Mockito (repository e `ApplicationEventPublisher` mockati), senza
  Spring. Coprono transizioni di stato, eccezioni ed eventi pubblicati.
- **Slice test**: `@WebMvcTest` per i controller (service mockati), che verificano gli status e il
  formato `ProblemDetail`. `@DataJpaTest` per le query custom, con
  `@AutoConfigureTestDatabase(replace = NONE)`: gira sul MySQL di compose (non c'è un DB in memoria),
  così si testa lo schema reale.
- **Integration test** (`@SpringBootTest`) contro MySQL e Mosquitto di `../compose.yaml` per i flussi end-to-end
  MQTT. Gli eventi si verificano con `@RecordApplicationEvents`.
- I timeout nei test si accorciano via property (es. `partybox.signup.timeout=1s`).
- Ogni `@SpringBootTest` si connette a MQTT con lo stesso client id e agli stessi topic: le classi
  di test che caricano il contesto completo usano `@DirtiesContext`, così c'è un solo backend
  connesso alla volta e nessun messaggio viene gestito due volte.
- Ogni capitolo termina con `./mvnw test` verde.

---

# Parte B — Capitoli

## Capitolo 0 — Infrastruttura di base ✅

Già fatto: `compose.yaml` (MySQL 8.4 + Mosquitto 2), entity `User` e `Measurement`,
`UserRepository`/`MeasurementRepository`, `MqttConfig`, `MqttGateway`, `MqttInboundListener` (solo
log), test di integrazione su persistenza e round trip MQTT.

## Capitolo 1 — Fondamenta ✅

Obiettivo: lo scheletro su cui si appoggiano tutti gli altri capitoli.

1. **Package** come da A.2. I package si creano quando servono: in questo capitolo `config/` ed
   `exception/`; `controller/`, `dto/`, `event/` e `service/` arrivano con i capitoli successivi.
2. **`PartyboxProperties`** (`@ConfigurationProperties("partybox")`, record validato con
   `@Validated`):
   ```yaml
   partybox:
     signup:
       timeout: 30s
     measurement:
       timeout: 30s
     cors:
       allowed-origin-patterns: http://*:5173
   ```
   `MqttProperties` resta separato sotto `partybox.mqtt`.
3. **Jackson**: `snake_case` globale, date ISO-8601, `FAIL_ON_UNKNOWN_PROPERTIES = false` (i firmware
   potranno aggiungere campi).
4. **Exception handling**: `ErrorCode`, `PartyboxException` e le sottoclassi della tabella in A.3,
   `GlobalExceptionHandler`. Abilitare `spring.mvc.problemdetails.enabled=true`.
5. **`SchedulingConfig`**: un `ThreadPoolTaskScheduler` dedicato (pool 2, prefisso `partybox-timer-`)
   per i timeout dei capitoli 4, 6 e 7. Bean con nome `partyboxTimeoutScheduler`
   (`SchedulingConfig.TIMEOUT_SCHEDULER`), separato dal `taskScheduler` di Spring Integration: va
   iniettato con `@Qualifier`.
6. Logging: livello `ch.usi.partyboxbe=DEBUG` nel profilo `dev` (`application-dev.yaml`), attivo di
   default (`spring.profiles.default: dev`).

**Definition of done**
- `@WebMvcTest` con un controller di test che lancia ogni tipo di eccezione: verificare status,
  `content-type: application/problem+json`, `code`, `errors` per la validazione, e che un 500 non
  esponga il messaggio interno.
- Le property `partybox.*` si caricano e una durata non valida fa fallire l'avvio.

## Capitolo 2 — Utenti ✅

Obiettivo: registrazione e ricerca degli utenti, senza MQTT.

- **Normalizzazione UID**: value object `model/CardUid` (`CardUid.of(raw)`). Rimuove spazi, `:`
  e `-`, converte in maiuscolo e valida `^[0-9A-F]{8}([0-9A-F]{6}){0,2}$` (UID da 4, 7 o 10 byte).
  Un UID non valido lancia `InvalidDeviceMessageException`.
- **`UserService`**:
  - `UserDto register(String firstName, String lastName, String rawUid)`: trim dei nomi, UID
    normalizzato, `CardAlreadyRegisteredException` se esiste già. Gestisce anche la corsa via
    `DataIntegrityViolationException`.
  - `Optional<UserDto> findByCard(String rawUid)`.
  - `UserDto getById(long id)`: `UserNotFoundException` se non esiste.
- **`UserDto`** (`dto/`, condiviso da API ed eventi): `id, first_name, last_name, created_at`. Lo UID
  **non** si espone al FE.
- Validazione nomi: annotazione composta `dto/validation/@PersonName` (`@NotBlank` + `@Size(max = 100)`),
  da usare nel DTO di signup del capitolo 7. `UserService` non rivalida, ma fa il trim.

**Definition of done**
- Unit test: normalizzazione (casi validi e non validi), registrazione, duplicato, `getById` su id
  inesistente.
- `@DataJpaTest` (`repository/RepositoryTests`): vincolo di unicità su `card_uid`, ricerca per card,
  salvataggio misure. Sostituisce il vecchio `PersistenceIntegrationTests`.

## Capitolo 3 — Messaggistica MQTT tipizzata ✅

Obiettivo: niente più stringhe grezze; ogni topic ha il suo DTO, il suo handler e il suo metodo di
pubblicazione.

**Payload** (`dto/mqtt/`), uno per topic come in PROJECT_SPECS §5:
`NfcScanMessage(uid)`, `NfcSignupMessage(uid, requestId)`, `MeasureResultMessage(userId, requestId,
valueMv, baselineMv?)`, `NfcStatusMessage(state, requestId?, expiresInS?, userId?, name?)`, `NfcFeedbackMessage(result,
reason?, name?, mgL?, rank?)`, `DeviceOnlineMessage(online, ready?)`, `MeasureRequestMessage(userId, requestId)`, `SensorStatusMessage(state, userId?, name?)`.
I campi null **non** si serializzano (`@JsonInclude(NON_NULL)`), così i payload restano piccoli per
gli Arduino. Stati e risultati sono enum annidati nei record (`NfcStatusMessage.State`,
`NfcFeedbackMessage.Result`/`Reason`, `SensorStatusMessage.State`), con factory statiche (`idle()`,
`signup(...)`, `ok(name)`, `error(reason)`...). `Reason` si serializza in snake_case (`card_unknown`).
I DTO in ingresso validano solo la presenza dei campi; i controlli di dominio (UID, range) restano
nei service.

**Ingresso** (`mqtt/inbound/`):
- `MqttInboundDispatcher` sostituisce `MqttInboundListener`. Legge `RECEIVED_TOPIC`, sceglie l'handler
  dalla mappa topic → handler, deserializza, valida (Bean Validation sul record) e chiama l'handler.
  Applica le regole di A.3.
- Interfaccia `InboundMessageHandler<T>` con `String topic()`, `Class<T> payloadType()` e
  `void handle(T message)`. Un'implementazione per topic in ingresso; ognuna chiama un solo metodo
  di service. In questo capitolo gli handler possono essere stub che loggano: i service arrivano nei
  capitoli 6 e 7.

**Uscita** (`mqtt/outbound/`):
- `DevicePublisher` incapsula `MqttGateway` e la serializzazione JSON: `publishNfcStatus(...)`
  (retained), `publishSensorStatus(...)` (retained), `publishNfcFeedback(...)`,
  `publishMeasureRequest(...)`.
- È l'unica classe che conosce i nomi dei topic in uscita e il flag retained.
- Nei capitoli successivi verrà chiamato **solo** dai listener degli eventi di dominio.
- Usa il `JsonMapper` di Spring, quindi la stessa configurazione JSON di REST e WebSocket.
- `MqttGateway` ha `errorChannel = "mqttErrorChannel"`: un publish fallito viene loggato da
  `MqttErrorLogger` e **non** arriva al chiamante (le notifiche ai dispositivi sono best-effort).
  `MqttErrorLogger` logga anche `MqttConnectionFailedEvent`.

**Definition of done**
- Unit test del dispatcher: JSON valido instradato all'handler giusto; JSON rotto, campo mancante e
  topic sconosciuto scartati senza eccezioni propagate; un'eccezione dell'handler viene contenuta.
- Integration test: un client Paho pubblica su `nfc/scan` e l'handler riceve il DTO; `DevicePublisher`
  pubblica uno status retained che un client in ritardo riceve.

## Capitolo 4 — Macchina a stati del sistema ✅

Obiettivo: un'unica fonte di verità sullo stato (PROJECT_SPECS §4), thread-safe, con timeout.

**Modello** (`model/`):
```java
public enum Phase { IDLE, WARMUP, OFFLINE, SIGNUP, MEASURING }

public record SystemState(Phase phase, UUID requestId, Long userId, String userName, Instant expiresAt) {
    static SystemState idle() { ... }
    static SystemState warmup() { ... }
    static SystemState offline() { ... }
    static SystemState signup(UUID requestId, Instant expiresAt) { ... }
    static SystemState measuring(UUID requestId, long userId, String userName, Instant expiresAt) { ... }
}
```

`IDLE`, `WARMUP` e `OFFLINE` sono le fasi **a riposo** (`isResting()`): nessuna operazione in corso,
nessun `requestId`. Le decide la presenza degli Arduino, in ordine di priorità: `OFFLINE` se A1 o A2 è
offline o mai sentito (con il solo A2 offline si accettano registrazioni, con A1 offline no),
`WARMUP` se A2 dichiara `ready: false` (solo registrazioni, login rifiutati con `sensor_not_ready`),
altrimenti `IDLE`.

`userName` ("Mario Rossi") serve al display di A2 e ai messaggi WS: così i listener non devono
rileggere l'utente dal DB. Il tempo viene da un bean `Clock` (`config/TimeConfig`), fissabile nei test.

**`SystemStateService`**:
- Lo stato corrente sta in un campo protetto da un lock. Ogni transizione è atomica:
  check-and-set nello stesso blocco critico.
- Metodi:
  - `SystemState current()`
  - `SystemState beginSignup()`: da una fase a riposo a `SIGNUP` con un nuovo `requestId` e scadenza
    `now + signup.timeout`; `SystemBusyException` durante un'operazione, `ReaderOfflineException` se A1
    è offline.
  - `SystemState beginMeasurement(long userId, String userName)`: solo da `IDLE` a `MEASURING`,
    altrimenti `SystemBusyException` (anche in `WARMUP` e `OFFLINE`).
  - `void complete(UUID requestId)`: torna a riposo **solo** se `requestId` è quello corrente,
    altrimenti `StaleRequestException`.
  - `void updatePresence(Device, boolean online, Boolean ready)` (da `@EventListener onPresenceChanged`,
    per entrambi i dispositivi; `ready` conta solo per il sensore, null = pronto): a riposo passa subito
    alla fase che ne risulta; durante `SIGNUP` o `MEASURING` il cambio vale alla fine. Stato iniziale
    `OFFLINE` (nessuno sentito).
  - Fine di un'operazione (`complete`, `cancel`, timeout): si torna alla fase a riposo che vale in quel
    momento (`OFFLINE`, `WARMUP` o `IDLE`).
  - `boolean cancel(UUID requestId)`: come `complete`, ma idempotente; ritorna `false` se la
    richiesta non era più attiva.
- **Timeout**: entrando in `SIGNUP` o `MEASURING` si programma sul `TaskScheduler` un task che allo
  scadere chiama `expire(requestId)`. Il `ScheduledFuture` si cancella su `complete`/`cancel`.
  `expire` su un `requestId` non più corrente non fa nulla. Questo protegge dalla corsa
  timeout/completamento.
- Ogni transizione pubblica `SystemStateChangedEvent(previous, current, reason)`. `reason` è uno tra
  `STARTED`, `COMPLETED` (operazione conclusa, anche con esito negativo), `CANCELLED`, `EXPIRED`,
  `PRESENCE` (tra le fasi a riposo per un cambio di presenza degli Arduino).
  Helper `event.isExpiryOf(Phase)` per i capitoli 6 e 7.
- Un'eccezione di un listener durante la scadenza viene loggata nel thread del timer, non persa.
- Gli eventi si pubblicano **fuori** dal blocco critico.

**Status ai dispositivi** (`mqtt/outbound/DeviceStatusListener`):
- Su `SystemStateChangedEvent` pubblica lo status retained per A1 e A2, mappando i valori di
  `Phase`. Pubblica lo stato **corrente** (`SystemStateService.current()`), letto sotto un proprio
  lock, e non quello dell'evento: gli eventi escono dal lock della macchina a stati e due
  transizioni ravvicinate possono arrivare in ordine inverso. Così l'ultimo retained sul broker è
  sempre quello vero.

  | Phase | `nfc/status` | `sensor/status` |
  |-------|--------------|-----------------|
  | `IDLE` | `IDLE` | `IDLE` |
  | `WARMUP` | `IDLE` | `IDLE` (A2 è già viola per conto suo) |
  | `OFFLINE` | `IDLE` | `IDLE` |
  | `SIGNUP` | `SIGNUP` + `request_id` + `expires_in_s` (arrotondato per eccesso, min 0) | `IDLE` |
  | `MEASURING` | `BUSY` | `MEASURING` + `user_id` + `name` |

- All'avvio (`ApplicationReadyEvent`) pubblica `IDLE` su entrambi, così un retained rimasto da
  un'esecuzione precedente non lascia i LED in uno stato sbagliato.
- Durante un `SIGNUP`, ogni `partybox.signup.status-refresh` (5 s, task periodico sul
  `partyboxTimeoutScheduler`) ripubblica `nfc/status` con i secondi rimasti: il retained ha quelli
  iniziali, e un A1 che si riconnette mostrerebbe un countdown sbagliato.

**Definition of done**
- Unit test con scheduler finto o timeout brevi: tutte le transizioni valide e non valide,
  `complete` con request_id vecchio, timeout che scatta, timeout che **non** scatta dopo
  `complete`, `cancel` idempotente.
- Test di concorrenza: N thread che chiamano `beginMeasurement` insieme e uno solo che riesce.
- Unit test del listener: mappatura Phase → payload.

## Capitolo 5 — Leaderboard e API di lettura ✅

Obiettivo: classifica calcolata dal DB ed esposta via REST.

- **Query** `MeasurementRepository.findLeaderboard()`: constructor expression JPQL verso il record
  `repository/LeaderboardRow`, per utente l'**ultima misura** (`measuredAt` più recente, a pari istante
  l'id più alto, via `not exists`) con il suo valore, il suo istante e `count` delle misure (subquery),
  ordinata per valore decrescente e poi cognome, nome, id (ordine stabile a pari merito).
- **`LeaderboardService.getLeaderboard()`** → `LeaderboardDto(entries, generated_at)`, con
  `LeaderboardEntryDto(rank, user_id, first_name, last_name, last_value_mv, measurements_count,
  last_measured_at)`. Ranking "standard competition": a pari valore stesso rank (1, 1, 3).
  Sono inclusi solo gli utenti con almeno una misura.
- **Controller**:
  - `GET /api/leaderboard` → `LeaderboardDto`.
  - `GET /api/status` → `StatusDto(state, user_id?, expires_at?)` da `SystemStateService.current()`
    (`StatusDto.from(SystemState)`, campi null omessi). Il `request_id` del signup **non** si espone.
- DTO in `dto/api/`: `LeaderboardDto`, `LeaderboardEntryDto`, `StatusDto`.

**Definition of done**
- `@DataJpaTest` della query: utenti senza misure esclusi, ordinamento, aggregati.
- Unit test del ranking con parità.
- `@WebMvcTest` dei due endpoint.

## Capitolo 6 — Flusso di misurazione ✅

Obiettivo: PROJECT_SPECS §3.1 end-to-end.

**`MeasurementService`**:
- `void onCardScanned(String rawUid)` (chiamato dall'handler di `nfc/scan`):
  1. Normalizza l'UID (`InvalidDeviceMessageException` se malformato: scartato dal dispatcher).
  2. Se lo stato non è a riposo (`IDLE`, `WARMUP` o `OFFLINE`): pubblica `ScanRejectedEvent(currentPhase)` e termina **senza** lanciare
     eccezioni (è un caso previsto, non un errore). Il controllo avviene prima della ricerca sul DB.
  3. Se la card non è registrata: pubblica `UnknownCardScannedEvent(uid)` e termina.
  4. Se la fase è `WARMUP` o `DevicePresenceService.sensorNotReady()` (A2 offline, mai sentito o con
     `ready: false`): pubblica `MeasurementFailedEvent(null, user, SENSOR_NOT_READY)` e termina, senza
     avviare la misura. Se invece la fase non è `IDLE` per il solo A1 offline (scan da un lettore di cui
     si è persa la presenza): `ScanRejectedEvent(OFFLINE)`, cioè feedback `BUSY`.
  5. Altrimenti chiama `beginMeasurement(user.id(), user.fullName())` e pubblica
     `MeasurementStartedEvent(requestId, user)`. Se `beginMeasurement` lancia `SystemBusyException` (corsa con un altro scan), si
     comporta come al punto 2; se nel frattempo il sensore non è più pronto, come al punto 4.
- `void onMeasureResult(MeasureResultMessage msg)` (`@Transactional`, handler di
  `measure/result`):
  - Verifica che `request_id` e `user_id` corrispondano alla misura in corso; altrimenti log WARN e
    scarto (risultato tardivo o duplicato).
  - Chiama `complete(requestId)` **prima** di salvare: se il timeout è scattato nel frattempo
    (`StaleRequestException`) il risultato viene scartato e non si salva nulla.
  - Valida `value_mv` nell'intervallo 0–3300 (fondo scala dell'ADC a 3.3V). Fuori range: la misura si
    chiude subito con `MeasurementFailedEvent(INVALID_VALUE)`, senza aspettare il timeout.
  - `baseline_mv` facoltativo: salvato in `measurements.baseline_mv` se in 0–3300, altrimenti log WARN e
    null (la misura resta valida).
  - Salva la `Measurement` e pubblica `MeasurementCompletedEvent(requestId, user, valueMv)`.
- Timeout misura: su `SystemStateChangedEvent` con `reason = EXPIRED` e fase precedente `MEASURING`
  si pubblica `MeasurementFailedEvent(requestId, user, TIMEOUT)`.
- `UserDto.fullName()` ("Mario Rossi", `@JsonIgnore`) per display e feedback.

**Listener MQTT in uscita** (`mqtt/outbound/MeasurementDeviceListener`):

| Evento | Azione |
|--------|--------|
| `MeasurementStartedEvent` | `measure/request` ad A2 (con nome ed `expires_in_s`, i secondi alla scadenza arrotondati per eccesso) e feedback `OK` con nome ad A1 |
| `UnknownCardScannedEvent` | feedback `ERROR` / `card_unknown` |
| `ScanRejectedEvent` | feedback `BUSY` |
| `MeasurementCompletedEvent` | feedback `MEASURED` con nome, mg/l e `rank` (`LeaderboardService.rankOf`, after commit) ad A1; `sensor/feedback` `MEASURED` con nome e mg/l ad A2 |
| `MeasurementFailedEvent` | feedback `ERROR` / `sensor_not_ready` (reason `SENSOR_NOT_READY`: solo ad A1, la misura non è partita), altrimenti `measure_failed` ad A1 e `sensor/feedback` `ERROR` / `measure_failed` ad A2 |

Lo status dei LED lo gestisce già il capitolo 4.

`MeasurementCompletedEvent` va ascoltato con
`@TransactionalEventListener(phase = AFTER_COMMIT)`: si notifica solo dopo che la misura è sul DB.

**Definition of done**
- Unit test del service: card sconosciuta, sistema occupato, happy path, risultato con request_id
  sbagliato, valore fuori range, timeout.
- Integration test MQTT completo (`MeasurementFlowIntegrationTests`): un client finto A1 pubblica
  `nfc/scan`, un client finto A2 riceve `measure/request` e risponde con `measure/result`. Verificare
  la misura sul DB, gli status retained tornati a `IDLE` e il feedback ricevuto da A1. Più i casi
  card sconosciuta (`ERROR`/`card_unknown`) e secondo scan durante la misura (`BUSY`).

## Capitolo 7 — Signup con SSE ✅

Obiettivo: PROJECT_SPECS §3.2 e §5c.

**`SignupService`**:
- `SignupTicket start(String firstName, String lastName)`: chiama `beginSignup()` (che può lanciare
  `SystemBusyException`, poi convertita in 409 dall'handler) e salva in memoria i dati pendenti
  (`requestId → nome, cognome`). Restituisce `requestId` ed `expiresAt`. `start` e lo scan
  condividono un lock: uno scan non può arrivare prima che i dati pendenti siano salvati.
- `void onCardScanned(NfcSignupMessage msg)` (handler di `nfc/signup`):
  - Normalizza lo UID **prima** di chiudere il signup: uno UID malformato viene scartato e il
    signup resta aperto (l'utente può riprovare).
  - Se il `request_id` non è quello corrente: log e scarto (scan tardivo).
  - Altrimenti chiama `complete(requestId)` (se fallisce per timeout concorrente: scarto), poi
    `UserService.register(...)`, e pubblica `SignupCompletedEvent(requestId, user)`.
  - Su `CardAlreadyRegisteredException`: chiama `complete(requestId)` e pubblica
    `SignupFailedEvent(requestId, ALREADY_REGISTERED)`. L'eccezione si gestisce qui perché è un
    esito previsto del flusso, non un errore del sistema.
  - Su qualunque altra eccezione (es. DB giù): pubblica `SignupFailedEvent(requestId, INTERNAL_ERROR)`
    e rilancia (il dispatcher la logga). Il signup è già chiuso, il client deve comunque avere un esito.
- `void cancel(UUID requestId)`: idempotente, stesso lock dello scan. Se il signup era attivo lo annulla
  (sistema subito `IDLE`) e pubblica `SignupCancelledEvent(requestId)`. Chiamato dall'endpoint di cancel
  e, come rete di sicurezza, dalla chiusura dello stream.
- Scadenza: su `SystemStateChangedEvent` con `EXPIRED` dalla fase `SIGNUP` si pubblica
  `SignupExpiredEvent(requestId)`.
- I dati pendenti si rimuovono in ogni esito: completato, fallito, scaduto, annullato.

**`SignupController`**:
- `@PostMapping(value = "/api/signup", produces = TEXT_EVENT_STREAM_VALUE)` con body
  `@Valid SignupRequest(first_name, last_name)`.
- Chiama `start(...)` **prima** di creare l'emitter. Così validazione e `SYSTEM_BUSY` escono come
  `ProblemDetail` (vedi A.3).
- `POST /api/signup/{requestId}/cancel` → `signupService.cancel(requestId)`, sempre `204` (idempotente;
  `400` se l'id non è un UUID). Senza body, così il FE può usarlo con `navigator.sendBeacon`.
- Crea `SseEmitter(timeout = signup.timeout + 5s)`, lo registra in `SignupStreamRegistry`
  (`requestId → emitter`) e manda subito l'evento `waiting` (payload `SignupTicket`).
- **Heartbeat** (rete di sicurezza se il FE non chiama cancel): ogni `partybox.signup.heartbeat`
  (default 5s) un commento SSE `:ping`. Tomcat si accorge che il client ha chiuso la connessione solo
  scrivendo; dietro la porta pubblicata da Docker le scritture vengono bufferizzate dal proxy e possono
  servire diversi heartbeat (misurati ~20 s). Per questo il FE annulla esplicitamente.
- `onCompletion`, `onTimeout` e `onError` dell'emitter: `signupService.cancel(requestId)` e rimozione
  dal registry.

**`SignupStreamRegistry`** (adattatore in uscita, in `controller/sse/`):
- Ascolta `SignupCompletedEvent`, `SignupFailedEvent`, `SignupExpiredEvent` e `SignupCancelledEvent`,
  manda il relativo evento SSE (`done`, `failed`, `expired`, `cancelled`) e chiude l'emitter (`complete()`).
- Un errore di `send` o del heartbeat (client già andato) viene loggato a DEBUG e porta
  all'annullamento.

Feedback ad A1 (`mqtt/outbound/SignupDeviceListener`): `done` → `OK` con il nome, `failed` →
`ERROR`/`already_registered` (o `ERROR`/`error` per gli errori interni), `expired` → `ERROR`/`expired`.

**Definition of done**
- Unit test del service: happy path, card già registrata, scan con request_id sbagliato, cancel
  idempotente, scadenza.
- `@WebMvcTest`: validazione 400 in `problem+json`; 409 quando il sistema è occupato; stream aperto
  con evento `waiting` in caso di successo.
- Integration test (`SignupFlowIntegrationTests`, HTTP reale + client SSE): POST signup, client Paho
  finto che pubblica su `nfc/signup`, lo stream riceve `done` e l'utente è sul DB. Varianti card già
  registrata, `expired` (timeout corto), secondo signup → 409, cancel esplicito (`IDLE` subito e
  `cancelled` sullo stream) e chiusura del client senza cancel (`IDLE` grazie al heartbeat).

## Capitolo 8 — WebSocket verso il FE ✅

Obiettivo: PROJECT_SPECS §5d. WebSocket puro (`TextWebSocketHandler`), non STOMP. Il
contratto è già "un JSON con campo `type`", il FE React lo consuma con l'API nativa `WebSocket`
senza librerie, e non servono destinazioni multiple.

- Endpoint `/ws`, `allowedOriginPatterns` da `partybox.cors.allowed-origin-patterns`.
- **`WebSocketSessionRegistry`**: sessioni in un `ConcurrentHashMap`, ognuna avvolta in
  `ConcurrentWebSocketSessionDecorator` (gli invii arrivano da thread diversi: MQTT, timer, HTTP),
  con limiti 5s / 512 KB: un client lento viene chiuso invece di rallentare gli altri.
  `broadcast(WsMessage)` serializza una volta sola e invia a tutti. Le sessioni chiuse o in errore
  vengono chiuse e rimosse.
- Alla connessione: snapshot `leaderboard` e `status` alla sola nuova sessione.
- Il messaggio `status` va costruito da `SystemStateService.current()` e non dall'evento, per lo
  stesso motivo del `DeviceStatusListener` (capitolo 4).
- **Messaggi** (`dto/ws/WsMessage`): interfaccia sealed con un record annidato per `type`
  (`WsLeaderboard`, `WsStatus`, `WsMeasureStarted`, `WsMeasureResult`, `WsMeasureFailed`,
  `WsCardUnknown`: prefisso `Ws` per non confonderli con i DTO MQTT) e serializzazione polimorfica
  via `@JsonTypeInfo(use = NAME, property = "type")`. Si serializza con `writerFor(WsMessage.class)`,
  altrimenti il campo `type` non viene aggiunto.
- **Listener**:

  | Evento | Messaggio WS |
  |--------|--------------|
  | `SystemStateChangedEvent` | `status` |
  | `MeasurementStartedEvent` | `measure_started` |
  | `MeasurementCompletedEvent` (after commit) | `measure_result` + `leaderboard` aggiornata |
  | `MeasurementFailedEvent` | `measure_failed` |
  | `UnknownCardScannedEvent` | `card_unknown` |

  Gli esiti del signup **non** passano dal WebSocket (vanno solo sullo stream SSE).
  Classe: `websocket/WebSocketEventListener`.
- Ordine dei messaggi per una misura riuscita: `status` (MEASURING), `measure_started`,
  `status` (IDLE), `measure_result`, `leaderboard`.
- I messaggi in ingresso dal client vengono ignorati (canale solo server → client).

**Definition of done**
- Integration test (`WebSocketIntegrationTests`) con `StandardWebSocketClient`: snapshot alla
  connessione; una misura completata produce `measure_result` e `leaderboard`; due client ricevono
  entrambi il broadcast; ordine dei messaggi; `card_unknown`. Più unit test di JSON esatto
  (`WsMessageTests`), registry e listener.

## Capitolo 9 — Rifiniture ✅

- **CORS** (`config/WebConfig`) per `/api/**` da `partybox.cors.allowed-origin-patterns` (default `http://*:5173`, qualsiasi host; prima solo il Vite dev server su
  `localhost:5173`): metodi GET/POST/OPTIONS, header `Content-Type`/`Accept`. `WebConfig` abilita anche
  `PartyboxProperties`, perché i `@WebMvcTest` caricano i `WebMvcConfigurer`.
- **Actuator**: esposto solo `/actuator/health`, con lo stato dei componenti (`show-components: always`)
  ma senza dettagli (`show-details: never`). Componente `mqtt` custom (`mqtt/MqttHealthIndicator`):
  l'adapter Paho non espone lo stato della connessione, quindi lo si ricava dai suoi eventi
  (`MqttSubscribedEvent` → UP, `MqttConnectionFailedEvent` → DOWN), considerando solo l'adapter in
  ingresso (quello che riceve dagli Arduino).
- **Log**: `request_id` nel messaggio (non MDC) per ogni transizione di stato (`[STATE]`) e ogni esito
  (`[MEASURE]`, `[SIGNUP]`: avviato / completato / fallito / scaduto / annullato), così un flusso si
  ricostruisce con un `grep` sul `request_id`.
- `PROJECT_SPECS.md`: tolti i `[PROPOSTA]` dai contratti implementati, schema DB allineato a quello reale.

**Test**: CORS (`CorsTests`), indicatore MQTT (`MqttHealthIndicatorTests`), `/actuator/health` con db e
mqtt UP sul contesto completo (`PartyboxBeApplicationTests`).

## Capitolo 10 — Dashboard: presenza, storico, eventi per i log ✅

Per la dashboard dell'operatore (PROJECT_SPECS §4.3, §5b, §5d).

- **Presenza Arduino**: topic retained `alcolbox/nfc/online` e `alcolbox/sensor/online` (Last Will
  `{"online": false}`), DTO `DeviceOnlineMessage`, handler `NfcOnlineHandler` / `SensorOnlineHandler` →
  `DevicePresenceService` (stato per `Device`, con l'istante dell'ultimo cambio; evento
  `DevicePresenceChangedEvent` solo se lo stato cambia). `GET /api/devices`. A2 dichiara anche `ready`
  (false durante il riscaldamento): `DevicePresenceDto.ready`, omesso se non dichiarato, null se offline.
- **Storico**: `GET /api/activity?limit=` (1–100, default 20) → `ActivityService`: ultime registrazioni
  (`UserRepository.findByOrderByCreatedAtDescIdDesc`) e ultime misure con il loro utente in una query
  (`@EntityGraph`, `MeasurementRepository.findByOrderByMeasuredAtDescIdDesc`).
- **WebSocket**: `devices` (snapshot alla connessione e a ogni cambio, letto sotto lock come lo status),
  `user_registered` (dopo il commit della registrazione), `measure_result` con `first_name`, `last_name` e
  `measured_at` (campi aggiunti, compatibili). `MeasurementCompletedEvent` porta `measuredAt`: la misura si
  salva con `saveAndFlush` così il timestamp è valorizzato.

- **Conversione** (PROJECT_SPECS §6b): `model/AlcoholScale` (funzione pura, nessuna dipendenza) converte i mV
  in mg/l e scala 0–100. Su DB restano i mV; la conversione si applica nei DTO di uscita
  (`LeaderboardEntryDto.lastMgL/lastPercent`, `UserSummaryDto.bestMgL/bestPercent`, `MeasurementLogDto`, `WsMeasureResult`). Ordine della
  classifica invariato perché la conversione è monotona.

**Test**: `AlcoholScaleTests` (tabella, interpolazione, monotonia), `DevicePresenceServiceTests`, query dello storico in `RepositoryTests`, endpoint in
`ReadApiControllerTests`, JSON dei nuovi messaggi in `WsMessageTests`, listener, presenza MQTT end-to-end in
`MqttIntegrationTests`, snapshot a tre messaggi in `WebSocketIntegrationTests`.

## Capitolo 11 — Gestione utenti e reset ✅

Per il tab Utenti della dashboard (PROJECT_SPECS §5b, §5d).

- **`service/AdminService`**, separato dai flussi di misura e signup: `listUsers()` (query
  `UserRepository.findSummaries()`, left join con le misure, conteggio e valore migliore), `updateUser`,
  `deleteUser` (prima `MeasurementRepository.deleteByUserId`, poi l'utente), `deleteAllUsers`,
  `deleteAllMeasurements` (`deleteAllInBatch`).
- Le eliminazioni chiamano `requireIdle`: `SystemBusyException` (409) durante una misura o un signup,
  per non togliere utente o misura a un flusso in corso. In `WARMUP` e `OFFLINE` sono permesse (fasi a riposo). La modifica del nome è sempre permessa.
- Ogni modifica pubblica `DataChangedEvent(USERS | MEASUREMENTS)`; il listener WebSocket, dopo il commit,
  manda la `leaderboard` aggiornata e `data_changed`.
- Controller: `UsersController` (`GET`, `PATCH /{id}`, `DELETE /{id}`, `DELETE`), `MeasurementsController`
  (`DELETE`). CORS esteso a `PATCH` e `DELETE`. Nessuna autenticazione (decisione aperta).
- Sul TV l'annuncio del nuovo primo parte solo se il nuovo primo ha appena fatto una misura: un primo che
  cambia per un'eliminazione o una modifica non viene celebrato.

**Test**: `AdminServiceTests` (rifiuto se occupato, ordine delle eliminazioni, eventi), `AdminControllerTests`,
query in `RepositoryTests`, JSON di `data_changed` in `WsMessageTests`.

## Capitolo 12 — Impostazioni della serata ✅

Interruttore dell'annuncio "TOP DESIGNATED DRIVER" sul TV, che l'operatore accende a un certo punto della
festa (PROJECT_SPECS §5b, §5d). TV e dashboard sono su macchine diverse: lo stato vive nel BE.

- **`service/SettingsService`**: `takeover_enabled` solo in memoria, default `partybox.takeover.enabled`
  (`false`): dopo un riavvio del BE torna al default. `SettingsChangedEvent` solo se il valore cambia.
- **`controller/SettingsController`**: `GET /api/settings`, `PATCH /api/settings` (`SettingsUpdateRequest`,
  `takeover_enabled` obbligatorio) → `SettingsDto`.
- **WebSocket**: `settings` nello snapshot alla connessione (ora quattro messaggi) e a ogni cambio.
- Il FE decide se far partire l'annuncio: solo se attivo e se il nuovo primo ne ha spodestato un altro
  (chi entra in una classifica vuota compare e basta).

**Test**: `SettingsServiceTests`, `SettingsControllerTests`, JSON in `WsMessageTests`, listener, snapshot in
`WebSocketIntegrationTests`.

## Capitolo 13 — Override delle misure ✅

Dalla dashboard si impone a un utente il valore delle sue prossime misure, a prescindere da A2
(PROJECT_SPECS §5b, §6).

- **Tabella** `measurement_overrides` (entity `MeasurementOverride`, `@MapsId` su `User`: chiave = `user_id`,
  quindi al massimo un override per utente). Il valore è in mV come `measurements.value_mv`; l'API parla in
  mg/l e converte con `AlcoholScale.millivolts` (inverso esatto di `mgPerLiter` con 2 decimali).
- **`AdminService`**: `setOverride` (crea o aggiorna), `clearOverride` (idempotente), `listUsers` aggiunge
  `override_mg_l`/`override_percent`. Pubblicano `DataChangedEvent(USERS)`. Permessi anche durante una misura.
  `deleteUser` e `deleteAllUsers` eliminano anche gli override; `deleteAllMeasurements` no.
- **`UsersController`**: `PUT /api/users/{id}/override` (`OverrideRequest`: `mg_l` 0–2.06, 2 decimali →
  `OverrideDto`), `DELETE /api/users/{id}/override`. CORS esteso a `PUT`.
- **`MeasurementService.onMeasureResult`**: dopo i controlli su richiesta e utente, se c'è un override salva
  quel valore (anche se A2 ha mandato un valore fuori scala) e logga quello reale. Eventi, WS e feedback ad
  A1/A2 partono dal valore salvato.

**Test**: `AdminServiceTests`, `AdminControllerTests`, `MeasurementServiceTests` (override anche su valore non
valido), `AlcoholScaleTests` (inverso), `RepositoryTests`, `CorsTests`.

## Capitolo 14 — Fase `WARMUP` ✅

Il sensore (A2) passa i primi minuti a scaldarsi (`ready: false` nella presenza). Prima era solo un
dettaglio di A2 (login rifiutati con `sensor_not_ready`, ma il sistema risultava `IDLE`); ora è una fase
del sistema, così dashboard e API mostrano che si accettano solo registrazioni (PROJECT_SPECS §4.1).

- `Phase.WARMUP`, fase a riposo come `IDLE` (`SystemState.isResting()`). Transizioni in
  `SystemStateService` (capitolo 4): `IDLE ↔ WARMUP` su `DevicePresenceChangedEvent` del sensore
  (`Reason.PRESENCE`), `WARMUP → SIGNUP` permesso, `WARMUP → MEASURING` no; a fine operazione si torna
  alla fase a riposo che vale in quel momento. A2 offline non è `WARMUP` ma `OFFLINE` (capitolo 15).
- MQTT invariato: per A1 e A2 `WARMUP` è `IDLE` (A1 resta verde e risponde a un login con
  `ERROR sensor_not_ready`; A2 è viola per il suo stato locale).
- `status` su WebSocket e `GET /api/status` possono valere `WARMUP`. Eliminazioni e reset permessi.

**Test**: `SystemStateServiceTests` (transizioni, signup in riscaldamento, cambio durante un'operazione,
presenza), `MeasurementServiceTests` (login in `WARMUP`, card sconosciuta, corsa sull'avvio),
`AdminServiceTests`, `DeviceStatusListenerTests`, `MeasurementFlowIntegrationTests` (presenza `ready: false`
→ `WARMUP`, login rifiutato, A1 sempre `IDLE`).

## Capitolo 15 — Fase `OFFLINE` ✅

Il sistema è pronto (`IDLE`) solo con entrambi gli Arduino online (PROJECT_SPECS §4.1). Prima un Arduino
spento lasciava il sistema `IDLE`: con A2 offline i login erano rifiutati, con A1 offline la dashboard
diceva comunque "Pronto", e un A2 mai sentito contava come pronto.

- `Phase.OFFLINE`, fase a riposo con la priorità più alta: A1 o A2 offline o mai sentito. Il BE parte
  in `OFFLINE` e ci resta finché non riceve le presenze retained. `SystemStateService` tiene la presenza
  di entrambi (`updatePresence`, `Reason.PRESENCE`); `DevicePresenceService.sensorNotReady()` non ha più
  l'eccezione "mai visto = pronto".
- Signup: ammesso con il solo A2 offline; con A1 offline `ReaderOfflineException` → `409`
  `reader_offline` (la dashboard disabilita già il tasto). Misura: solo da `IDLE`.
- Un Arduino che cade durante un'operazione non la interrompe: scorre il timeout, poi `OFFLINE`.
- Login in `OFFLINE`: `sensor_not_ready` se è spento A2; se risulta spento solo A1 (scan da un lettore di
  cui si è persa la presenza) feedback `BUSY`.
- MQTT invariato: `OFFLINE` è `IDLE` per entrambi. Eliminazioni e reset permessi.

**Test**: `SystemStateServiceTests` (avvio `OFFLINE`, priorità su `WARMUP`, signup con A2 o A1 offline,
caduta durante un'operazione), `MeasurementServiceTests`, `DeviceStatusListenerTests`, `AdminServiceTests`,
`SignupControllerTests` e `GlobalExceptionHandlerTests` (`reader_offline`), `DevicePresenceServiceTests`,
`SignupFlowIntegrationTests` (A1 offline → `409`). Gli integration test mettono online entrambi gli Arduino
in memoria (`DevicePresenceService.update`) prima di ogni test, per non dipendere dai retained sul broker.

---

# Parte C — Riepilogo degli eventi di dominio

| Evento | Pubblicato da | Ascoltato da |
|--------|---------------|--------------|
| `SystemStateChangedEvent(previous, current, reason)` | `SystemStateService` | `DeviceStatusListener` (MQTT), `MeasurementService` / `SignupService` (scadenze), WS |
| `ScanRejectedEvent(currentPhase)` | `MeasurementService` | MQTT feedback |
| `UnknownCardScannedEvent(uid)` | `MeasurementService` | MQTT feedback, WS |
| `MeasurementStartedEvent(requestId, user)` | `MeasurementService` | MQTT request + feedback, WS |
| `MeasurementCompletedEvent(requestId, user, valueMv)` | `MeasurementService` | WS, MQTT feedback `MEASURED` (after commit) |
| `MeasurementFailedEvent(requestId?, user, reason)` (`timeout` / `invalid_value` / `sensor_not_ready`, senza requestId) | `MeasurementService` | WS, MQTT feedback `measure_failed` / `sensor_not_ready` |
| `SignupCompletedEvent(requestId, user)` | `SignupService` | SSE, MQTT feedback `REGISTERED` |
| `SignupFailedEvent(requestId, reason)` (`already_registered` / `internal_error`) | `SignupService` | SSE, MQTT feedback |
| `SignupExpiredEvent(requestId)` | `SignupService` | SSE, MQTT feedback |
| `SignupCancelledEvent(requestId)` | `SignupService` | SSE (`cancelled`), MQTT feedback `CANCELLED` |
| `SignupCompletedEvent` (anche) | `SignupService` | WS `user_registered` (after commit) |
| `DevicePresenceChangedEvent(device, presence)` | `DevicePresenceService` | WS `devices`, `SystemStateService` (fase a riposo) |
| `DataChangedEvent(scope)` | `AdminService` | WS `leaderboard` + `data_changed` (after commit) |
| `SettingsChangedEvent(settings)` | `SettingsService` | WS `settings` |

Gli eventi sono `record` in `event/` e contengono DTO (`UserDto`), mai entity.
