#include "wifi_manager.h"

#include <Arduino.h>
#include <WiFi.h>

#include "config.h"

namespace wifi {

void connect() {
  Serial.print("Connecting to WiFi SSID: ");
  Serial.println(WIFI_SSID);
  while (WiFi.begin(WIFI_SSID, WIFI_PASSWORD) != WL_CONNECTED) {
    Serial.println("WiFi connection failed, retrying in 5s...");
    delay(RETRY_DELAY_MS);
  }
  Serial.print("WiFi connected, IP: ");
  Serial.println(WiFi.localIP());
}

void ensureConnected() {
  if (WiFi.status() != WL_CONNECTED) {
    connect();
  }
}

}  // namespace wifi
