#include "mqtt_link.h"

#include <ArduinoMqttClient.h>
#include <WiFi.h>

#include "config.h"

namespace mqtt_link {

namespace {
WiFiClient wifiClient;
MqttClient client(wifiClient);
MessageHandler userHandler = nullptr;

constexpr const char* ONLINE_TRUE = "{\"online\":true}";
constexpr const char* ONLINE_FALSE = "{\"online\":false}";

void onRawMessage(int /*size*/) {
  const String topic = client.messageTopic();
  String payload;
  while (client.available()) payload += (char)client.read();
  Serial.print("[MQTT] <- ");
  Serial.print(topic);
  Serial.print(' ');
  Serial.println(payload);
  if (userHandler) userHandler(topic, payload);
}
}  // namespace

void begin(MessageHandler handler) {
  userHandler = handler;
  client.setId(MQTT_CLIENT_ID);
  client.setKeepAliveInterval(MQTT_KEEPALIVE_S * 1000UL);
  client.setConnectionTimeout(MQTT_CONNECT_TIMEOUT_MS);
  client.setTxPayloadSize(MQTT_BUFFER_SIZE);
  client.onMessage(onRawMessage);
  wifiClient.setSocketTimeout(MQTT_CONNECT_TIMEOUT_MS);
}

bool tryConnect() {
  Serial.print("[MQTT] Connessione a ");
  Serial.print(MQTT_BROKER);
  Serial.print(':');
  Serial.println(MQTT_PORT);

  // Last Will: se la connessione cade è il broker a dichiarare A1 offline (PROJECT_SPECS §4.3).
  client.beginWill(TOPIC_NFC_ONLINE, true, 1);
  client.print(ONLINE_FALSE);
  client.endWill();

  if (!client.connect(MQTT_BROKER, MQTT_PORT)) {
    Serial.print("[MQTT] Connessione fallita, errore ");
    Serial.println(client.connectError());
    return false;
  }
  Serial.println("[MQTT] Connesso");

  client.subscribe(TOPIC_NFC_STATUS, 1);
  client.subscribe(TOPIC_NFC_FEEDBACK, 1);
  Serial.print("[MQTT] Iscritto a ");
  Serial.print(TOPIC_NFC_STATUS);
  Serial.print(" e ");
  Serial.println(TOPIC_NFC_FEEDBACK);

  publish(TOPIC_NFC_ONLINE, ONLINE_TRUE, true, 1);
  return true;
}

bool connected() {
  return client.connected();
}

void poll() {
  client.poll();
}

bool publish(const char* topic, const String& payload, bool retained, uint8_t qos) {
  Serial.print("[MQTT] -> ");
  Serial.print(topic);
  Serial.print(' ');
  Serial.println(payload);
  if (!client.beginMessage(topic, retained, qos)) return false;
  client.print(payload);
  const bool ok = client.endMessage();
  if (!ok) Serial.println("[MQTT] Publish fallito");
  return ok;
}

void shutdown() {
  if (client.connected()) {
    publish(TOPIC_NFC_ONLINE, ONLINE_FALSE, true, 1);
    client.poll();  // fa partire il messaggio prima della disconnessione
    client.stop();  // DISCONNECT pulito: il broker non pubblica il Last Will
  }
  Serial.println("[MQTT] Disconnesso (spegnimento ordinato)");
}

}  // namespace mqtt_link
