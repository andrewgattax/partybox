#include "app.h"

#include <ArduinoJson.h>
#include <EthDisplay.h>
#include <HwWatchdog.h>
#include <MqttLink.h>
#include <StatusLed.h>
#include <WifiLink.h>

#include "config.h"
#include "sensors/ethanol.h"

namespace app {

namespace {

constexpr unsigned long BOOT_SCREEN_MS = 2000;   // S-BOOT prima del primo tentativo di WiFi
constexpr unsigned long DEBUG_LINE_MS = 500;     // aggiornamento della riga di debug
constexpr uint32_t MAX_MV = 3300;

WifiLink wifi;
MqttLink mqtt;
EthDisplay display;
StatusLed led;

const char* const SUBSCRIPTIONS[] = {TOPIC_SENSOR_STATUS, TOPIC_SENSOR_FEEDBACK, TOPIC_MEASURE_REQUEST};

// ---- Ultimo status ricevuto dal BE (PROJECT_SPECS §4.2) ----
enum class BeState : uint8_t { IDLE, MEASURING };

struct BeStatus {
  bool valid = false;  // false finché non arriva il primo status (WAITING_STATUS)
  BeState state = BeState::IDLE;
  long userId = 0;     // MEASURING
  String name;         // MEASURING: chi sta soffiando
};

BeStatus status;
LocalState local = LocalState::BOOT;
unsigned long bootAt = 0;

// ---- Connessione ----
bool wifiTried = false, mqttTried = false;
unsigned long lastWifiAttempt = 0, lastMqttAttempt = 0;
unsigned wifiAttempts = 0;

// ---- Riscaldamento e linea di base (ETH_SPECS §6.1, §6.6) ----
bool warm = false;              // WARMUP_MS passati e prima linea di base letta: presenza ready true
bool firstBaselineStarted = false;
bool hasBaseline = false;
uint32_t baselineMv = 0;
unsigned long lastBaselineAt = 0;

// ---- Misura in corso (ETH_SPECS §6.3–§6.5) ----
enum class Phase : uint8_t {
  SAMPLING,  // in attesa del soffio / soffio in corso
  SENT,      // risultato pubblicato, in attesa dell'esito
  EXPIRED,   // tempo scaduto senza soffio completo: nulla pubblicato, in attesa dell'esito
  STOPPED,   // interrotta dallo status IDLE: nulla pubblicato, in attesa dell'esito
};

struct Measure {
  bool active = false;
  Phase phase = Phase::SAMPLING;
  long userId = 0;
  String requestId;
  String name;
  unsigned long startedAt = 0;
  unsigned long timeoutMs = 0;
  unsigned long endedAt = 0;
  uint32_t thresholdMv = 0;
  bool above = false;  // fase sopra soglia (colore del LED), congelata a fine campionamento
};
Measure measure;

// ---- Esito in corso: schermata temporanea (ETH_SPECS §6, §7.1) ----
struct Outcome {
  bool active = false;
  ScreenData screen;
  unsigned long since = 0;
  unsigned long durationMs = 0;
};
Outcome outcome;

String lastResult;  // "Mario Rossi 0.69" per S-IDLE
unsigned long lastDebugLine = 0;

const char* phaseName(Phase p) {
  switch (p) {
    case Phase::SAMPLING: return "campionamento";
    case Phase::SENT: return "inviata";
    case Phase::EXPIRED: return "scaduta";
    case Phase::STOPPED: return "interrotta";
  }
  return "?";
}

String onlinePayload() {
  return warm ? "{\"online\":true,\"ready\":true}" : "{\"online\":true,\"ready\":false}";
}

// ---- Stato locale ----

LocalState computeLocal() {
  if (!wifiTried) return LocalState::BOOT;
  if (!wifi.connected()) return LocalState::WIFI_CONNECTING;
  if (!mqtt.connected()) return LocalState::MQTT_CONNECTING;
  if (!warm) return LocalState::WARMUP;
  if (measure.active) return LocalState::MEASURING;
  if (!status.valid) return LocalState::WAITING_STATUS;
  return LocalState::IDLE;  // anche con status MEASURING senza comando (6.2)
}

bool isConnectedState(LocalState s) {
  return s == LocalState::WAITING_STATUS || s == LocalState::WARMUP || s == LocalState::IDLE ||
         s == LocalState::MEASURING;
}

// Colore del LED per lo stato (PROJECT_SPECS §4.5). Respira sempre; in MEASURING blu sotto soglia,
// arancione sopra, con cambio immediato.
LedColor stateColor(LocalState s) {
  switch (s) {
    case LocalState::BOOT: return LedColor::WHITE;
    case LocalState::WIFI_CONNECTING: return LedColor::RED;
    case LocalState::MQTT_CONNECTING: return LedColor::ORANGE;
    case LocalState::WAITING_STATUS: return LedColor::CYAN;
    case LocalState::WARMUP: return LedColor::VIOLET;
    case LocalState::IDLE: return LedColor::GREEN;
    case LocalState::MEASURING: return measure.above ? LedColor::ORANGE : LedColor::BLUE;
  }
  return LedColor::OFF;
}

void endMeasureLocally(Phase phase);

void updateLocal() {
  const LocalState next = computeLocal();
  if (next != local) {
    Serial.print("[APP] ");
    Serial.print(localStateName(local));
    Serial.print(" -> ");
    Serial.println(localStateName(next));

    // Connessione persa: lo status ricevuto può essere vecchio e il risultato non si può pubblicare.
    // La misura si chiude senza esito; dopo la riconnessione lo status retained riallinea A2.
    if (isConnectedState(local) && !isConnectedState(next)) {
      status.valid = false;
      if (measure.active) {
        Serial.println("[APP] Connessione persa durante la misura: misura annullata");
        ethanol::stop();
        measure.active = false;
        lastBaselineAt = millis();
      }
    }
    local = next;
  }
  led.setColor(stateColor(local));  // nessun effetto se il colore è già quello
}

// Esito: 3 lampi del colore, poi il colore dello stato (calcolato dopo aver chiuso la misura).
void flash(LedColor color) {
  updateLocal();
  led.setColor(stateColor(local), color);
}

void setOutcome(Screen s, unsigned long durationMs, const String& name = "", float mgL = 0) {
  outcome.active = true;
  outcome.screen = ScreenData();
  outcome.screen.screen = s;
  outcome.screen.name = name;
  outcome.screen.mgL = mgL;
  outcome.since = millis();
  outcome.durationMs = durationMs;
  display.wake();
}

// ---- Schermata (priorità di ETH_SPECS §7.1) ----

int secondsLeft(unsigned long totalMs, unsigned long elapsedMs) {
  if (elapsedMs >= totalMs) return 0;
  return (int)((totalMs - elapsedMs + 999) / 1000);
}

ScreenData currentScreen() {
  ScreenData d;
  const unsigned long now = millis();

  if (local == LocalState::BOOT) {
    d.screen = Screen::BOOT;
    d.text2 = FIRMWARE_VERSION;
    return d;
  }

  // 1. problemi di connessione
  switch (local) {
    case LocalState::WIFI_CONNECTING:
      d.screen = Screen::WIFI;
      d.text = WIFI_SSID;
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

  // 3. stato locale
  switch (local) {
    case LocalState::WARMUP: {
      const unsigned long elapsed = now - bootAt;
      d.screen = Screen::WARMUP;
      d.number = secondsLeft(WARMUP_MS, elapsed);
      d.bar = elapsed >= WARMUP_MS ? 100 : (int)((uint64_t)elapsed * 100 / WARMUP_MS);
      if (elapsed >= WARMUP_MS) d.text = "Linea di base...";
      return d;
    }
    case LocalState::MEASURING:
      d.name = measure.name;
      switch (measure.phase) {
        case Phase::SAMPLING: {
          const unsigned long elapsed = now - measure.startedAt;
          d.screen = Screen::MEASURING;
          d.number = secondsLeft(measure.timeoutMs, elapsed);
          d.bar = elapsed >= measure.timeoutMs
                      ? 0
                      : (int)((measure.timeoutMs - elapsed) * 100UL / measure.timeoutMs);
          d.flag = measure.above;
          d.bar2 = measure.above ? (int)(ethanol::blowElapsedMs() * 100UL / BLOW_TIME_MS) : 0;
          return d;
        }
        case Phase::SENT:
          d.screen = Screen::SENT;
          return d;
        case Phase::EXPIRED:
          d.screen = Screen::TIMEOUT;
          d.text = "Tempo scaduto";
          return d;
        case Phase::STOPPED:
          d.screen = Screen::TIMEOUT;
          d.text = "Misura interrotta";
          return d;
      }
      return d;
    default:
      d.screen = Screen::IDLE;
      if (hasBaseline) d.text = "Base " + String(baselineMv) + " mV";
      if (lastResult.length()) d.text2 = "Ultimo: " + lastResult;
      return d;
  }
}

void render() {
  display.show(currentScreen());
  if (DEBUG_DISPLAY && millis() - lastDebugLine >= DEBUG_LINE_MS) {
    lastDebugLine = millis();
    String line = localStateName(local);
    if (measure.active && measure.phase == Phase::SAMPLING) {
      line = String(ethanol::averageMv()) + "/" + String(measure.thresholdMv) + " mV";
    } else if (wifi.connected()) {
      line += " " + String(wifi.rssi()) + "dBm";
    }
    display.setDebugLine(line);
  }
}

// Aggiorna LED e display subito: prima di una chiamata bloccante, che altrimenti li congelerebbe.
void refreshNow() {
  updateLocal();
  render();
  display.flush();
}

// ---- Connessione (ETH_SPECS §5, §6.1) ----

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
    mqtt.tryConnect(onlinePayload());
    hw_watchdog::kick();
    lastMqttAttempt = millis();
    return;
  }

  mqtt.poll();
}

// ---- Misura ----

// Fine del campionamento senza risultato da pubblicare (tempo scaduto, status IDLE): si aspetta
// l'esito dal BE (6.5).
void endMeasureLocally(Phase phase) {
  if (!measure.active || measure.phase != Phase::SAMPLING) return;
  ethanol::stop();
  measure.phase = phase;
  measure.endedAt = millis();
}

// Misura chiusa (esito ricevuto o FEEDBACK_TIMEOUT_MS): torna allo stato dell'ultimo status.
void closeMeasure() {
  if (!measure.active) return;
  if (measure.phase == Phase::SAMPLING) ethanol::stop();
  measure.active = false;
  lastBaselineAt = millis();  // niente linea di base subito dopo un soffio: il sensore deve scaricarsi
}

void publishResult() {
  uint32_t value = ethanol::blowMaxMv();
  if (value > MAX_MV) value = MAX_MV;

  JsonDocument doc;
  doc["user_id"] = measure.userId;
  doc["request_id"] = measure.requestId;
  doc["value_mv"] = value;
  if (hasBaseline) doc["baseline_mv"] = baselineMv;
  String payload;
  serializeJson(doc, payload);

  Serial.print("[ETH] Soffio completato: ");
  Serial.print(value);
  Serial.println(" mV");
  if (!mqtt.publish(TOPIC_MEASURE_RESULT, payload)) {
    // Nessun nuovo tentativo: il BE va in timeout e manda ERROR (o scatta FEEDBACK_TIMEOUT_MS).
    Serial.println("[ETH] Pubblicazione del risultato fallita");
  }
  measure.phase = Phase::SENT;
  measure.endedAt = millis();
}

void startMeasure(long userId, const String& requestId, const String& name, long expiresInS) {
  measure = Measure();
  measure.active = true;
  measure.phase = Phase::SAMPLING;
  measure.userId = userId;
  measure.requestId = requestId;
  measure.name = name;
  measure.startedAt = millis();
  measure.timeoutMs = (unsigned long)expiresInS * 1000UL;
  if (!hasBaseline) Serial.println("[ETH] Nessuna linea di base: soglia = BLOW_THRESHOLD_MV");
  measure.thresholdMv = (hasBaseline ? baselineMv : 0) + BLOW_THRESHOLD_MV;
  ethanol::startBlow(measure.thresholdMv, BLOW_TIME_MS);  // interrompe un'eventuale linea di base

  outcome.active = false;  // una nuova misura sostituisce l'esito precedente
  display.wake();
  Serial.print("[ETH] Misura per ");
  Serial.print(name);
  Serial.print(" (user ");
  Serial.print(userId);
  Serial.print("): ");
  Serial.print(expiresInS);
  Serial.print(" s, soglia ");
  Serial.print(measure.thresholdMv);
  Serial.println(" mV");
}

// Debug sul seriale a ogni campione durante la misura: valore grezzo, media, linea di base, soglia e
// quanto manca per superarla (o di quanto la si supera), avanzamento del soffio e secondi rimasti.
void logSample() {
  const uint32_t avg = ethanol::averageMv();
  const uint32_t thr = measure.thresholdMv;
  char gap[32];
  if (avg > thr) {
    snprintf(gap, sizeof(gap), "sopra di %lu mV", (unsigned long)(avg - thr));
  } else {
    snprintf(gap, sizeof(gap), "mancano %lu mV", (unsigned long)(thr - avg + 1));
  }
  char line[160];
  snprintf(line, sizeof(line),
           "[ETH] raw %4lu mV | media %4lu mV | base %4lu mV | soglia %4lu mV (+%lu) | %s | soffio %lu.%lu/%lu.%lu s | %d s",
           (unsigned long)ethanol::lastMv(), (unsigned long)avg, (unsigned long)(hasBaseline ? baselineMv : 0),
           (unsigned long)thr, (unsigned long)BLOW_THRESHOLD_MV, gap,
           ethanol::blowElapsedMs() / 1000, (ethanol::blowElapsedMs() % 1000) / 100,
           BLOW_TIME_MS / 1000, (BLOW_TIME_MS % 1000) / 100,
           secondsLeft(measure.timeoutMs, millis() - measure.startedAt));
  Serial.println(line);
}

void updateSensor() {
  const unsigned long now = millis();

  // Riscaldamento: dopo WARMUP_MS la prima linea di base, poi ready true.
  if (!warm && !firstBaselineStarted && now - bootAt >= WARMUP_MS) {
    firstBaselineStarted = true;
    Serial.println("[ETH] Riscaldamento finito: prima linea di base");
    ethanol::startBaseline(BASELINE_SAMPLES);
  }

  // Linea di base periodica, solo senza misura in corso.
  if (warm && !measure.active && !ethanol::busy() && now - lastBaselineAt >= BASELINE_INTERVAL_MS) {
    ethanol::startBaseline(BASELINE_SAMPLES);
  }

  switch (ethanol::update()) {
    case ethanol::Event::NONE:
      break;
    case ethanol::Event::SAMPLE:
      if (measure.active && measure.phase == Phase::SAMPLING) {
        logSample();
        const bool above = ethanol::aboveThreshold();
        if (above != measure.above) {
          measure.above = above;
          Serial.println(above ? "[ETH] Sopra soglia: soffio in corso" : "[ETH] Sotto soglia");
        }
      }
      break;
    case ethanol::Event::BASELINE_DONE:
      baselineMv = ethanol::baselineMv();
      hasBaseline = true;
      lastBaselineAt = now;
      Serial.print("[ETH] Linea di base ");
      Serial.print(baselineMv);
      Serial.println(" mV");
      if (!warm) {
        warm = true;
        Serial.println("[ETH] Sensore pronto");
        if (mqtt.connected()) mqtt.publishOnline(onlinePayload());
      }
      break;
    case ethanol::Event::BLOW_DONE:
      if (measure.active && measure.phase == Phase::SAMPLING) {
        logSample();
        publishResult();
      }
      break;
  }
}

// ---- Messaggi dal BE ----

// measure/request (ETH_SPECS §6.3)
void onRequest(const String& payload) {
  JsonDocument doc;
  if (deserializeJson(doc, payload)) {
    Serial.println("[APP] Comando di misura non valido: ignorato");
    return;
  }
  if (!doc["user_id"].is<long>() || !doc["request_id"].is<const char*>() ||
      strlen(doc["request_id"] | "") == 0) {
    Serial.println("[APP] Comando di misura senza user_id o request_id: ignorato");
    return;
  }
  if (!warm) {
    Serial.println("[APP] Comando di misura durante il riscaldamento: ignorato");
    return;
  }
  if (measure.active) {
    Serial.println("[APP] Comando di misura con una misura già in corso: ignorato");
    return;
  }

  const long userId = doc["user_id"];
  String name = doc["name"] | "";
  if (name.length() == 0) name = "Utente #" + String(userId);
  long expiresInS = doc["expires_in_s"] | 0L;
  if (expiresInS <= 0) {
    Serial.println("[APP] Comando senza expires_in_s: uso MEASURE_TIMEOUT_FALLBACK_S");
    expiresInS = MEASURE_TIMEOUT_FALLBACK_S;
  }
  startMeasure(userId, doc["request_id"].as<String>(), name, expiresInS);
}

// sensor/status (ETH_SPECS §6.2)
void onStatus(const String& payload) {
  JsonDocument doc;
  if (deserializeJson(doc, payload)) {
    Serial.println("[APP] Status non valido: ignorato");
    return;
  }
  const char* state = doc["state"] | "";
  if (strcmp(state, "IDLE") == 0) {
    status.valid = true;
    status.state = BeState::IDLE;
    status.userId = 0;
    status.name = "";
    if (measure.active && measure.phase == Phase::SAMPLING) {
      Serial.println("[APP] Status IDLE durante la misura: interrotta, attendo l'esito");
      endMeasureLocally(Phase::STOPPED);
    }
  } else if (strcmp(state, "MEASURING") == 0) {
    // Solo informativo: la misura parte con il comando, che porta request_id e timeout.
    status.valid = true;
    status.state = BeState::MEASURING;
    status.userId = doc["user_id"] | 0L;
    status.name = doc["name"] | "";
  } else {
    Serial.print("[APP] Status sconosciuto '");
    Serial.print(state);
    Serial.println("': ignorato");
  }
}

// sensor/feedback (ETH_SPECS §6.5)
void onFeedback(const String& payload) {
  JsonDocument doc;
  if (deserializeJson(doc, payload)) {
    Serial.println("[APP] Feedback non valido: ignorato");
    return;
  }
  const char* result = doc["result"] | "";
  const String fallbackName = measure.active ? measure.name : status.name;

  if (strcmp(result, "MEASURED") == 0) {
    String name = doc["name"] | "";
    if (name.length() == 0) name = fallbackName;
    const float mgL = doc["mg_l"] | 0.0f;
    closeMeasure();
    setOutcome(Screen::RESULT, DISPLAY_RESULT_MS, name, mgL);
    lastResult = name + " " + String(mgL, 2);
    flash(LedColor::GREEN);
  } else if (strcmp(result, "ERROR") == 0) {
    Serial.print("[APP] Misura fallita: ");
    Serial.println((const char*)(doc["reason"] | "error"));
    closeMeasure();
    setOutcome(Screen::FAIL, DISPLAY_FEEDBACK_MS, fallbackName);
    flash(LedColor::RED);
  } else {
    Serial.print("[APP] Feedback sconosciuto '");
    Serial.print(result);
    Serial.println("': ignorato");
  }
}

void onMessage(const String& topic, const String& payload) {
  if (topic == TOPIC_MEASURE_REQUEST) {
    onRequest(payload);
  } else if (topic == TOPIC_SENSOR_STATUS) {
    onStatus(payload);
  } else if (topic == TOPIC_SENSOR_FEEDBACK) {
    onFeedback(payload);
  }
}

// ---- Timeout (ETH_SPECS §6.4, §6.5) ----

void checkTimeouts() {
  const unsigned long now = millis();

  if (measure.active && measure.phase == Phase::SAMPLING && now - measure.startedAt >= measure.timeoutMs) {
    Serial.println("[ETH] Tempo scaduto senza soffio completo: nessun risultato, attendo l'esito");
    endMeasureLocally(Phase::EXPIRED);
  }

  if (measure.active && measure.phase != Phase::SAMPLING && now - measure.endedAt >= FEEDBACK_TIMEOUT_MS) {
    Serial.println("[APP] Nessun esito dal server: misura chiusa");
    closeMeasure();
    setOutcome(Screen::NO_REPLY, DISPLAY_FEEDBACK_MS);
    flash(LedColor::RED);
  }

  if (outcome.active && now - outcome.since >= outcome.durationMs) outcome.active = false;
}

}  // namespace

// ---- API ----

void begin() {
  bootAt = millis();

  StatusLed::Config lcfg{LED_PIN_R, LED_PIN_G, LED_PIN_B};
  lcfg.commonAnode = LED_COMMON_ANODE;
  lcfg.blinkHalfMs = BLINK_FAST_MS;
  lcfg.breathPeriodMs = BREATH_PERIOD_MS;
  lcfg.breathMinPercent = BREATH_MIN_PERCENT;
  led.begin(lcfg);
  led.setColor(LedColor::WHITE);  // BOOT

  EthDisplay::Config dcfg;
  dcfg.i2cAddress = OLED_I2C_ADDR;
  dcfg.i2cHz = OLED_I2C_HZ;
  dcfg.frameMs = OLED_FRAME_MS;
  dcfg.minRedrawMs = OLED_MIN_REDRAW_MS;
  dcfg.scrollStepMs = SCROLL_STEP_MS;
  dcfg.dimAfterMs = OLED_DIM_AFTER_MS;
  dcfg.shiftEveryMs = OLED_SHIFT_EVERY_MS;
  display.begin(dcfg);
  render();
  display.flush();

  ethanol::begin(SAMPLE_INTERVAL_MS, N_AVG_VALUE_SMOOTHING);

  wifi.begin({WIFI_SSID, WIFI_PASSWORD, WIFI_CONNECT_TIMEOUT_MS});

  MqttLink::Config mcfg;
  mcfg.broker = MQTT_BROKER;
  mcfg.port = MQTT_PORT;
  mcfg.clientId = MQTT_CLIENT_ID;
  mcfg.keepAliveS = MQTT_KEEPALIVE_S;
  mcfg.connectTimeoutMs = MQTT_CONNECT_TIMEOUT_MS;
  mcfg.bufferSize = MQTT_BUFFER_SIZE;
  mcfg.onlineTopic = TOPIC_SENSOR_ONLINE;
  mcfg.subscriptions = SUBSCRIPTIONS;
  mcfg.subscriptionCount = sizeof(SUBSCRIPTIONS) / sizeof(SUBSCRIPTIONS[0]);
  mqtt.begin(mcfg, onMessage);
}

void loop() {
  updateConnection();
  updateSensor();
  checkTimeouts();
  updateLocal();
  render();
  display.update();
}

LocalState state() {
  return local;
}

void printStatus() {
  const unsigned long now = millis();
  Serial.print("[APP] Stato ");
  Serial.print(localStateName(local));
  Serial.print(" · schermata ");
  Serial.print(screenCode(display.current().screen));
  Serial.print(display.ok() ? "" : " (display assente)");
  Serial.print(" · WiFi ");
  if (wifi.connected()) {
    Serial.print(wifi.ip());
    Serial.print(" ");
    Serial.print(wifi.rssi());
    Serial.print(" dBm");
  } else {
    Serial.print("no");
  }
  Serial.print(" · broker ");
  Serial.print(mqtt.connected() ? "ok" : "no");
  Serial.print(" · LED ");
  Serial.print(ledColorName(led.color()));
  Serial.print(" (thread: ");
  Serial.print(led.frames());
  Serial.println(" giri)");

  Serial.print("[APP] Sensore ");
  if (warm) {
    Serial.print("pronto");
  } else {
    Serial.print("in riscaldamento, ");
    Serial.print(secondsLeft(WARMUP_MS, now - bootAt));
    Serial.print(" s");
  }
  Serial.print(" · linea di base ");
  if (hasBaseline) {
    Serial.print(baselineMv);
    Serial.print(" mV");
  } else {
    Serial.print("assente");
  }
  if (measure.active) {
    Serial.print(" · misura ");
    Serial.print(phaseName(measure.phase));
    Serial.print(" per ");
    Serial.print(measure.name);
    Serial.print(", media ");
    Serial.print(ethanol::averageMv());
    Serial.print("/");
    Serial.print(measure.thresholdMv);
    Serial.print(" mV, ");
    Serial.print(secondsLeft(measure.timeoutMs, now - measure.startedAt));
    Serial.print(" s rimasti");
  }
  Serial.println();
}

}  // namespace app
