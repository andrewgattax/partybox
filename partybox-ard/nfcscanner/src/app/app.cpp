#include "app.h"

#include <ArduinoJson.h>
#include <OledDisplay.h>

#include "config.h"
#include <HwWatchdog.h>
#include <MqttLink.h>
#include <WifiLink.h>

#include "sensors/nfc.h"
#include "ui/led.h"

namespace app {

namespace {

constexpr unsigned long BOOT_SCREEN_MS = 2000;   // S-BOOT prima del primo tentativo di WiFi
constexpr unsigned long DEBUG_LINE_MS = 1000;    // aggiornamento della riga di debug (RSSI)

OledDisplay display;
WifiLink wifi;
MqttLink mqtt;

const char* const SUBSCRIPTIONS[] = {TOPIC_NFC_STATUS, TOPIC_NFC_FEEDBACK};
constexpr const char* ONLINE_TRUE = "{\"online\":true}";

// ---- Ultimo status ricevuto dal BE (PROJECT_SPECS §4.2) ----
enum class BeState : uint8_t { IDLE, SIGNUP, BUSY };

struct BeStatus {
  bool valid = false;  // false finché non arriva il primo status (WAITING_STATUS)
  BeState state = BeState::IDLE;
  String requestId;          // SIGNUP
  long expiresInS = 0;       // SIGNUP, al momento della ricezione
  unsigned long receivedAt = 0;
  long userId = 0;           // BUSY
  String name;               // SIGNUP: chi si registra; BUSY: chi soffia
};

BeStatus status;
LocalState local = LocalState::BOOT;
bool off = false;
unsigned long bootAt = 0;

// ---- Connessione ----
bool wifiTried = false, mqttTried = false;
unsigned long lastWifiAttempt = 0, lastMqttAttempt = 0;
unsigned wifiAttempts = 0;

// ---- Esito in corso: schermata temporanea (NFC_SPECS §6, §7.1) ----
struct Outcome {
  bool active = false;
  ScreenData screen;
  unsigned long since = 0;
  unsigned long durationMs = 0;
  bool overConnection = false;  // S-OFFLINE: si vede anche sopra le schermate di connessione
};
Outcome outcome;

// ---- Scan in attesa di feedback (NFC_SPECS §6.5) ----
bool awaiting = false;
unsigned long awaitingSince = 0;
String lastUid;

// ---- Dati per le schermate ----
bool stickyMeasuring = false;  // dopo OK: S-MEASURING finché arriva MEASURED, ERROR o status IDLE
String measuringName;
String signupName;             // dall'ultimo status SIGNUP, per S-CANCELLED
String lastResult;             // "Mario Rossi 0.69" per S-IDLE
bool nfcOk = false;
String mac;                    // il modulo WiFi lo dà solo dopo una connessione riuscita (prima: FF:FF:…)
bool signupZeroLogged = false;
unsigned long lastDebugLine = 0;

// ---- Esiti ----

void setOutcome(const ScreenData& screen, unsigned long durationMs, bool overConnection = false) {
  outcome.active = true;
  outcome.screen = screen;
  outcome.since = millis();
  outcome.durationMs = durationMs;
  outcome.overConnection = overConnection;
}

void setOutcome(Screen s, unsigned long durationMs = DISPLAY_FEEDBACK_MS, const String& name = "",
                const String& text = "") {
  ScreenData d;
  d.screen = s;
  d.name = name;
  d.text = text;
  setOutcome(d, durationMs);
}

void clearOutcome() {
  outcome.active = false;
}

// ---- Stato locale ----

LocalState computeLocal() {
  if (!wifiTried) return LocalState::BOOT;
  if (!wifi.connected()) return LocalState::WIFI_CONNECTING;
  if (!mqtt.connected()) return LocalState::MQTT_CONNECTING;
  if (!status.valid) return LocalState::WAITING_STATUS;
  switch (status.state) {
    case BeState::IDLE: return LocalState::IDLE;
    case BeState::SIGNUP: return LocalState::SIGNUP;
    case BeState::BUSY: return LocalState::BUSY;
  }
  return LocalState::WAITING_STATUS;
}

bool isConnectedState(LocalState s) {
  return s == LocalState::IDLE || s == LocalState::SIGNUP || s == LocalState::BUSY ||
         s == LocalState::WAITING_STATUS;
}

void updateLocal() {
  const LocalState next = computeLocal();
  if (next == local) return;

  Serial.print("[APP] ");
  Serial.print(localStateName(local));
  Serial.print(" -> ");
  Serial.println(localStateName(next));

  // Connessione persa: lo status ricevuto può essere vecchio. Dopo la riconnessione lo status
  // retained riallinea A1; i feedback persi nel frattempo sono persi (NFC_SPECS §6.5).
  if (isConnectedState(local) && !isConnectedState(next)) {
    status.valid = false;
    awaiting = false;
    stickyMeasuring = false;
  }

  local = next;
  ui_led::showState(local);
}

int signupSecondsLeft() {
  const long elapsed = (long)((millis() - status.receivedAt) / 1000);
  const long left = status.expiresInS - elapsed;
  return left > 0 ? (int)left : 0;
}

// ---- Schermata (priorità di NFC_SPECS §7.1) ----

ScreenData currentScreen() {
  ScreenData d;

  if (off) {
    d.screen = Screen::OFF;
    return d;
  }
  if (local == LocalState::BOOT) {
    d.screen = Screen::BOOT;
    d.text2 = FIRMWARE_VERSION;
    return d;
  }
  if (outcome.active && outcome.overConnection) return outcome.screen;

  // 1. problemi di connessione
  switch (local) {
    case LocalState::WIFI_CONNECTING:
      d.screen = Screen::WIFI;
      d.text = WIFI_SSID;
      d.text2 = mac;
      d.number = wifiAttempts;
      return d;
    case LocalState::MQTT_CONNECTING:
      d.screen = Screen::MQTT;
      d.text = String(MQTT_BROKER) + ":" + MQTT_PORT;
      d.text2 = wifi.ip();
      return d;
    case LocalState::WAITING_STATUS:
      d.screen = Screen::WAIT;
      return d;
    default:
      break;
  }

  // 2. esito in corso
  if (outcome.active) return outcome.screen;

  // card letta, in attesa del feedback
  if (awaiting && (local == LocalState::IDLE || local == LocalState::SIGNUP)) {
    d.screen = Screen::READING;
    if (DEBUG_DISPLAY) d.text = lastUid;
    return d;
  }

  if (!nfcOk) {
    d.screen = Screen::NFC_ERR;
    return d;
  }

  // 3. stato locale
  if (stickyMeasuring || local == LocalState::BUSY) {
    d.screen = Screen::MEASURING;
    d.name = local == LocalState::BUSY && status.name.length() ? status.name : measuringName;
    return d;
  }
  if (local == LocalState::SIGNUP) {
    d.screen = Screen::SIGNUP;
    d.name = status.name;
    d.number = signupSecondsLeft();
    return d;
  }
  d.screen = Screen::IDLE;
  d.text = lastResult;
  return d;
}

void render() {
  display.show(currentScreen());
  if (DEBUG_DISPLAY && millis() - lastDebugLine >= DEBUG_LINE_MS) {
    lastDebugLine = millis();
    String line = localStateName(local);
    if (wifi.connected()) line += " " + String(wifi.rssi()) + "dBm";
    if (lastUid.length()) line += " " + lastUid;
    display.setDebugLine(line);
  }
}

// Aggiorna LED e display subito: prima di una chiamata bloccante, che altrimenti li congelerebbe.
void refreshNow() {
  updateLocal();
  render();
  display.update();
}

// ---- Connessione (NFC_SPECS §6.1) ----

void updateConnection() {
  const unsigned long now = millis();
  if (!wifiTried && now - bootAt < BOOT_SCREEN_MS) return;

  if (!wifi.connected()) {
    if (wifiTried && now - lastWifiAttempt < RETRY_DELAY_MS) return;
    wifiTried = true;
    wifiAttempts++;
    refreshNow();  // S-WIFI con il numero del tentativo, LED rosso
    hw_watchdog::kick();
    const bool ok = wifi.tryConnect();
    hw_watchdog::kick();
    lastWifiAttempt = millis();
    if (ok) wifiAttempts = 0;
    if (mac.length() == 0 || mac.startsWith("FF:FF")) {
      mac = wifi.mac();
      if (!mac.startsWith("FF:FF")) {
        Serial.print("[WIFI] MAC ");
        Serial.println(mac);
      }
    }
    mqttTried = false;  // con il WiFi nuovo si prova subito il broker
    return;
  }

  if (!mqtt.connected()) {
    if (mqttTried && now - lastMqttAttempt < RETRY_DELAY_MS) return;
    mqttTried = true;
    refreshNow();  // S-MQTT, LED arancione
    hw_watchdog::kick();
    // WAITING_STATUS finché non arriva lo status retained. Va azzerato PRIMA: subscribe() aspetta il
    // SUBACK chiamando poll(), quindi lo status retained arriva (ed è già elaborato) dentro tryConnect().
    status.valid = false;
    mqtt.tryConnect(ONLINE_TRUE);
    hw_watchdog::kick();
    lastMqttAttempt = millis();
    return;
  }

  mqtt.poll();
}

// ---- Card (NFC_SPECS §6.3) ----

void onCard(const char* uid) {
  lastUid = uid;
  Serial.print("[NFC] Card ");
  Serial.print(uid);
  Serial.print(" in ");
  Serial.println(localStateName(local));
  display.wake();

  JsonDocument doc;
  doc["uid"] = uid;
  String payload;

  switch (local) {
    case LocalState::IDLE:
    case LocalState::BUSY:  // in BUSY il BE risponde con il feedback BUSY
      serializeJson(doc, payload);
      mqtt.publish(TOPIC_NFC_SCAN, payload);
      break;
    case LocalState::SIGNUP:
      // Si pubblica anche con il countdown locale a 0: decide il BE.
      doc["request_id"] = status.requestId;
      serializeJson(doc, payload);
      mqtt.publish(TOPIC_NFC_SIGNUP, payload);
      break;
    default:  // BOOT, WIFI, MQTT, WAITING_STATUS: senza connessione o status non si pubblica
      Serial.println("[NFC] Non connesso: card ignorata");
      ScreenData d;
      d.screen = Screen::OFFLINE;
      setOutcome(d, DISPLAY_FEEDBACK_MS, true);
      ui_led::showOutcome(local, LedColor::RED);
      return;
  }

  clearOutcome();  // una nuova azione sostituisce l'esito precedente
  awaiting = true;
  awaitingSince = millis();
}

// ---- Status dal BE (NFC_SPECS §6.2) ----

void onStatus(const String& payload) {
  JsonDocument doc;
  if (deserializeJson(doc, payload)) {
    Serial.println("[APP] Status non valido: ignorato");
    return;
  }
  const char* state = doc["state"] | "";
  BeStatus next;
  next.valid = true;
  next.receivedAt = millis();

  if (strcmp(state, "IDLE") == 0) {
    next.state = BeState::IDLE;
  } else if (strcmp(state, "SIGNUP") == 0) {
    next.state = BeState::SIGNUP;
    next.requestId = doc["request_id"] | "";
    next.expiresInS = doc["expires_in_s"] | 0;
    next.name = doc["name"] | "";
    if (next.requestId.length() == 0) {
      Serial.println("[APP] Status SIGNUP senza request_id: ignorato");
      return;
    }
  } else if (strcmp(state, "BUSY") == 0) {
    next.state = BeState::BUSY;
    next.userId = doc["user_id"] | 0;
    next.name = doc["name"] | "";
  } else {
    Serial.print("[APP] Status sconosciuto '");
    Serial.print(state);
    Serial.println("': ignorato");
    return;
  }

  if (status.valid && status.state == next.state) {
    // SIGNUP ripubblicato ogni 5 s: aggiorna solo il countdown.
    if (next.state == BeState::SIGNUP && next.requestId == status.requestId) {
      status.expiresInS = next.expiresInS;
      status.receivedAt = next.receivedAt;
      signupZeroLogged = false;
      return;
    }
    if (next.state == BeState::IDLE) return;  // idempotente
    if (next.state == BeState::BUSY && next.userId == status.userId && next.name == status.name) return;
  }

  switch (next.state) {
    case BeState::IDLE:
      stickyMeasuring = false;
      break;
    case BeState::SIGNUP:  // inizia una nuova azione: interrompe l'esito
      clearOutcome();
      stickyMeasuring = false;
      signupName = next.name;
      signupZeroLogged = false;
      break;
    case BeState::BUSY:
      clearOutcome();
      break;
  }
  status = next;
}

// ---- Feedback dal BE (NFC_SPECS §6.4) ----

void onFeedback(const String& payload) {
  JsonDocument doc;
  if (deserializeJson(doc, payload)) {
    Serial.println("[APP] Feedback non valido: ignorato");
    return;
  }
  const char* result = doc["result"] | "";
  const String name = doc["name"] | "";
  awaiting = false;  // un feedback chiude l'attesa dello scan
  display.wake();

  if (strcmp(result, "OK") == 0) {
    clearOutcome();
    stickyMeasuring = true;
    measuringName = name;
    ui_led::showOutcome(local, LedColor::GREEN);
  } else if (strcmp(result, "REGISTERED") == 0) {
    setOutcome(Screen::REGISTERED, DISPLAY_FEEDBACK_MS, name);
    ui_led::showOutcome(local, LedColor::GREEN);
  } else if (strcmp(result, "CANCELLED") == 0) {
    setOutcome(Screen::CANCELLED, DISPLAY_FEEDBACK_MS, signupName);  // nessun esito sul LED
  } else if (strcmp(result, "MEASURED") == 0) {
    ScreenData d;
    d.screen = Screen::RESULT;
    d.name = name;
    d.mgL = doc["mg_l"] | 0.0f;
    d.number = doc["rank"] | 0;
    setOutcome(d, DISPLAY_RESULT_MS);
    lastResult = name + " " + String(d.mgL, 2);
    stickyMeasuring = false;
    ui_led::showOutcome(local, LedColor::GREEN);
  } else if (strcmp(result, "ERROR") == 0) {
    const char* reason = doc["reason"] | "error";
    if (strcmp(reason, "card_unknown") == 0) {
      setOutcome(Screen::UNKNOWN, DISPLAY_FEEDBACK_MS, "", lastUid);
    } else if (strcmp(reason, "already_registered") == 0) {
      setOutcome(Screen::ALREADY);
    } else if (strcmp(reason, "expired") == 0) {
      setOutcome(Screen::EXPIRED);
    } else if (strcmp(reason, "measure_failed") == 0) {
      setOutcome(Screen::MEASURE_FAIL, DISPLAY_FEEDBACK_MS, measuringName);
    } else if (strcmp(reason, "sensor_not_ready") == 0) {
      setOutcome(Screen::NOT_READY);
    } else {
      setOutcome(Screen::SERVER_ERR);
    }
    stickyMeasuring = false;
    ui_led::showOutcome(local, LedColor::RED);
  } else if (strcmp(result, "BUSY") == 0) {
    const String who = status.valid && status.state == BeState::BUSY ? status.name : measuringName;
    setOutcome(Screen::BUSY, DISPLAY_FEEDBACK_MS, who);
    ui_led::showOutcome(local, LedColor::ORANGE);
  } else {
    Serial.print("[APP] Feedback sconosciuto '");
    Serial.print(result);
    Serial.println("': ignorato");
  }
}

void onMessage(const String& topic, const String& payload) {
  if (topic == TOPIC_NFC_STATUS) {
    onStatus(payload);
  } else if (topic == TOPIC_NFC_FEEDBACK) {
    onFeedback(payload);
  }
}

// ---- Timeout (NFC_SPECS §6.5) ----

void checkTimeouts() {
  const unsigned long now = millis();

  if (awaiting && now - awaitingSince >= FEEDBACK_TIMEOUT_MS) {
    awaiting = false;
    Serial.println("[APP] Nessun feedback dal server");
    setOutcome(Screen::NO_REPLY);
    ui_led::showOutcome(local, LedColor::RED);
  }

  if (outcome.active && now - outcome.since >= outcome.durationMs) outcome.active = false;

  if (local == LocalState::SIGNUP && signupSecondsLeft() == 0 && !signupZeroLogged &&
      now - status.receivedAt >= (unsigned long)status.expiresInS * 1000UL + RETRY_DELAY_MS) {
    signupZeroLogged = true;
    Serial.println("[APP] Countdown del signup a 0 e nessuno status nuovo dal BE");
  }
}

}  // namespace

// ---- API ----

void begin() {
  bootAt = millis();
  ui_led::begin();  // bianco: BOOT

  OledDisplay::Config dcfg{OLED_PIN_CS, OLED_PIN_DC, OLED_PIN_RST};
  dcfg.spiHz = OLED_SPI_HZ;
  dcfg.frameMs = OLED_FRAME_MS;
  dcfg.scrollStepMs = SCROLL_STEP_MS;
  dcfg.dimAfterMs = OLED_DIM_AFTER_MS;
  dcfg.shiftEveryMs = OLED_SHIFT_EVERY_MS;
  display.begin(dcfg);

  render();
  display.update();

  nfcOk = nfc::begin();  // il lettore polla nel suo thread, il loop() ne prende gli eventi

  wifi.begin({WIFI_SSID, WIFI_PASSWORD, WIFI_CONNECT_TIMEOUT_MS});

  MqttLink::Config mcfg;
  mcfg.broker = MQTT_BROKER;
  mcfg.port = MQTT_PORT;
  mcfg.clientId = MQTT_CLIENT_ID;
  mcfg.keepAliveS = MQTT_KEEPALIVE_S;
  mcfg.connectTimeoutMs = MQTT_CONNECT_TIMEOUT_MS;
  mcfg.bufferSize = MQTT_BUFFER_SIZE;
  mcfg.onlineTopic = TOPIC_NFC_ONLINE;
  mcfg.subscriptions = SUBSCRIPTIONS;
  mcfg.subscriptionCount = sizeof(SUBSCRIPTIONS) / sizeof(SUBSCRIPTIONS[0]);
  mqtt.begin(mcfg, onMessage);
}

void loop() {
  if (off) {
    display.update();
    return;
  }

  // Come il loop() col watchdog: se il thread del lettore non finisce un giro da WATCHDOG_TIMEOUT_MS
  // è bloccato (es. I2C): le card non si leggerebbero più e il display mostrerebbe comunque PRONTO.
  if (nfc::idleMs() >= WATCHDOG_TIMEOUT_MS) {
    Serial.println("[NFC] Thread del lettore bloccato: riavvio");
    delay(100);
    NVIC_SystemReset();
  }

  switch (nfc::poll()) {
    case NfcReader::Event::READY:
      nfcOk = true;
      break;
    case NfcReader::Event::LOST:
      nfcOk = false;
      break;
    case NfcReader::Event::CARD:
      onCard(nfc::uid());
      break;
    case NfcReader::Event::NONE:
      break;
  }

  updateConnection();
  checkTimeouts();
  updateLocal();
  render();
  display.update();
}

void shutdown() {
  if (off) return;
  Serial.println("[APP] Spegnimento ordinato");
  off = true;
  nfc::pause();
  ui_led::showOff();
  mqtt.shutdown();
  render();
  display.update();
}

bool isOff() {
  return off;
}

LocalState state() {
  return local;
}

void printStatus() {
  Serial.print("[APP] Stato ");
  Serial.print(off ? "SPENTO" : localStateName(local));
  Serial.print(" · schermata ");
  Serial.print(screenCode(display.current().screen));
  Serial.print(" · NFC ");
  Serial.print(nfcOk ? "ok" : "non trovato");
  Serial.print(" (thread: ");
  Serial.print(nfc::frames());
  Serial.print(" giri)");
  Serial.print(" · WiFi ");
  if (wifi.connected()) {
    Serial.print(wifi.ip());
    Serial.print(" ");
    Serial.print(wifi.rssi());
    Serial.print(" dBm");
  } else {
    Serial.print("no");
  }
  if (mac.length() && !mac.startsWith("FF:FF")) {
    Serial.print(" · MAC ");
    Serial.print(mac);
  }
  Serial.print(" · LED ");
  Serial.print(ledColorName(ui_led::currentColor()));
  Serial.print(" (thread: ");
  Serial.print(ui_led::frames());
  Serial.print(" giri)");
  Serial.print(" · broker ");
  Serial.print(mqtt.connected() ? "ok" : "no");
  if (lastUid.length()) {
    Serial.print(" · ultimo UID ");
    Serial.print(lastUid);
  }
  Serial.println();
}

}  // namespace app
