#include "mqtt_manager.h"

#include <ArduinoMqttClient.h>
#include <WiFi.h>

#include "config.h"

namespace mqtt {

// Stato "privato" del modulo: non visibile fuori da questo file
namespace {
WiFiClient wifiClient;
MqttClient client(wifiClient);
MessageHandler userHandler = nullptr;

void onRawMessage(int /*messageSize*/) {
  String topic = client.messageTopic();
  String payload;
  while (client.available()) {
    payload += (char)client.read();
  }
  if (userHandler) {
    userHandler(topic, payload);
  }
}
}  // namespace

void setMessageHandler(MessageHandler handler) {
  userHandler = handler;
}

void connect() {
  Serial.print("Connecting to MQTT broker ");
  Serial.print(MQTT_BROKER);
  Serial.print(":");
  Serial.println(MQTT_PORT);
  while (!client.connect(MQTT_BROKER, MQTT_PORT)) {
    Serial.print("MQTT connection failed, error = ");
    Serial.print(client.connectError());
    Serial.println(", retrying in 5s...");
    delay(RETRY_DELAY_MS);
  }
  Serial.println("MQTT connected");

  client.onMessage(onRawMessage);
  client.subscribe(MQTT_TOPIC);
  Serial.print("Subscribed to topic: ");
  Serial.println(MQTT_TOPIC);
}

void loop() {
  if (!client.connected()) {
    connect();
  }
  client.poll();
}

bool publish(const char* topic, const String& payload) {
  if (!client.beginMessage(topic)) return false;
  client.print(payload);
  return client.endMessage();
}

}  // namespace mqtt
