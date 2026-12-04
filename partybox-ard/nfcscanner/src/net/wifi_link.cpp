#include "wifi_link.h"

#include <WiFi.h>

#include "config.h"

namespace wifi_link {

bool tryConnect() {
  Serial.print("[WIFI] Connessione a ");
  Serial.println(WIFI_SSID);
  WiFi.setTimeout(WIFI_CONNECT_TIMEOUT_MS);
  if (WiFi.begin(WIFI_SSID, WIFI_PASSWORD) != WL_CONNECTED) {
    Serial.println("[WIFI] Connessione fallita");
    return false;
  }
  Serial.print("[WIFI] Connesso, IP ");
  Serial.println(WiFi.localIP());
  return true;
}

bool connected() {
  return WiFi.status() == WL_CONNECTED;
}

int rssi() {
  return connected() ? (int)WiFi.RSSI() : 0;
}

String ip() {
  if (!connected()) return "";
  IPAddress a = WiFi.localIP();
  return String(a[0]) + "." + a[1] + "." + a[2] + "." + a[3];
}

String mac() {
  // La versione String gestisce l'interfaccia non ancora pronta ("ff:ff:…" invece di un crash).
  String m = WiFi.macAddress();
  m.toUpperCase();
  return m;
}

}  // namespace wifi_link
