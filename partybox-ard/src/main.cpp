#include <Arduino.h>

#include "config.h"
#include "net/mqtt_manager.h"
#include "net/wifi_manager.h"
#include "sensors/ethanol.h"

void handleMessage(const String& topic, const String& payload) {
  Serial.print("[MQTT] '");
  Serial.print(topic);
  Serial.print("': ");
  Serial.println(payload);

  String cmd = payload;
  cmd.trim();  // tollera newline/spazi (es. da mosquitto_pub o terminali)

  if (cmd == "MEASURE") {
    if (ethanol::startMeasurement(MEASURE_DURATION_MS)) {
      Serial.println("[ETH] Measurement started");
    } else {
      Serial.println("[ETH] Measurement already in progress, ignored");
    }
  }
}

void setup() {
  Serial.begin(SERIAL_BAUD);
  while (!Serial && millis() < 5000) {}  // wait for USB serial (max 5s)

  ethanol::begin();
  wifi::connect();
  mqtt::setMessageHandler(handleMessage);
  mqtt::connect();
}

void loop() {
  wifi::ensureConnected();
  mqtt::loop();

  if (ethanol::update()) {
    String msg = "Max Value: " + String(ethanol::maxValueMv());
    Serial.print("[ETH] ");
    Serial.println(msg);
    if (!mqtt::publish(MQTT_TOPIC, msg)) {
      Serial.println("[MQTT] Publish failed");
    }
  }
}
