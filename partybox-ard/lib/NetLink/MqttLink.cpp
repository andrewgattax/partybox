#include "MqttLink.h"

namespace {
MqttClient* rawClient = nullptr;
MqttLink::MessageHandler rawHandler = nullptr;

constexpr const char* ONLINE_FALSE = "{\"online\":false}";
}  // namespace

void MqttLink::onRawMessage(int /*size*/) {
  if (!rawClient) return;
  const String topic = rawClient->messageTopic();
  String payload;
  while (rawClient->available()) payload += (char)rawClient->read();
  Serial.print("[MQTT] <- ");
  Serial.print(topic);
  Serial.print(' ');
  Serial.println(payload);
  if (rawHandler) rawHandler(topic, payload);
}

void MqttLink::begin(const Config& config, MessageHandler handler) {
  cfg_ = config;
  handler_ = handler;
  rawClient = &client_;
  rawHandler = handler;
  client_.setId(cfg_.clientId);
  client_.setKeepAliveInterval(cfg_.keepAliveS * 1000UL);
  client_.setConnectionTimeout(cfg_.connectTimeoutMs);
  client_.setTxPayloadSize(cfg_.bufferSize);
  client_.onMessage(onRawMessage);
  wifiClient_.setSocketTimeout(cfg_.connectTimeoutMs);
}

bool MqttLink::tryConnect(const String& onlinePayload) {
  Serial.print("[MQTT] Connessione a ");
  Serial.print(cfg_.broker);
  Serial.print(':');
  Serial.println(cfg_.port);

  // Last Will: se la connessione cade è il broker a dichiarare il dispositivo offline (PROJECT_SPECS §4.3).
  client_.beginWill(cfg_.onlineTopic, true, 1);
  client_.print(ONLINE_FALSE);
  client_.endWill();

  if (!client_.connect(cfg_.broker, cfg_.port)) {
    Serial.print("[MQTT] Connessione fallita, errore ");
    Serial.println(client_.connectError());
    return false;
  }
  Serial.println("[MQTT] Connesso");

  for (size_t i = 0; i < cfg_.subscriptionCount; i++) {
    client_.subscribe(cfg_.subscriptions[i], 1);
    Serial.print("[MQTT] Iscritto a ");
    Serial.println(cfg_.subscriptions[i]);
  }

  publishOnline(onlinePayload);
  return true;
}

bool MqttLink::connected() {
  return client_.connected();
}

void MqttLink::poll() {
  client_.poll();
}

bool MqttLink::publish(const char* topic, const String& payload, bool retained, uint8_t qos) {
  Serial.print("[MQTT] -> ");
  Serial.print(topic);
  Serial.print(' ');
  Serial.println(payload);
  if (!client_.beginMessage(topic, retained, qos)) return false;
  client_.print(payload);
  const bool ok = client_.endMessage();
  if (!ok) Serial.println("[MQTT] Publish fallito");
  return ok;
}

bool MqttLink::publishOnline(const String& onlinePayload) {
  return publish(cfg_.onlineTopic, onlinePayload, true, 1);
}

void MqttLink::shutdown() {
  if (client_.connected()) {
    publish(cfg_.onlineTopic, ONLINE_FALSE, true, 1);
    client_.poll();  // fa partire il messaggio prima della disconnessione
    client_.stop();  // DISCONNECT pulito: il broker non pubblica il Last Will
  }
  Serial.println("[MQTT] Disconnesso (spegnimento ordinato)");
}
