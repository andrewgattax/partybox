#include "WifiLink.h"

#include <WiFi.h>

bool WifiLink::tryConnect() {
  Serial.print("[WIFI] Connessione a ");
  Serial.println(cfg_.ssid);
  WiFi.setTimeout(cfg_.connectTimeoutMs);
  if (WiFi.begin(cfg_.ssid, cfg_.password) != WL_CONNECTED) {
    Serial.println("[WIFI] Connessione fallita");
    return false;
  }
  Serial.print("[WIFI] Connesso, IP ");
  Serial.println(WiFi.localIP());
  return true;
}

bool WifiLink::connected() const {
  return WiFi.status() == WL_CONNECTED;
}

int WifiLink::rssi() const {
  return connected() ? (int)WiFi.RSSI() : 0;
}

String WifiLink::ip() const {
  if (!connected()) return "";
  IPAddress a = WiFi.localIP();
  return String(a[0]) + "." + a[1] + "." + a[2] + "." + a[3];
}

String WifiLink::mac() const {
  // La versione String gestisce l'interfaccia non ancora pronta ("ff:ff:…" invece di un crash).
  String m = WiFi.macAddress();
  m.toUpperCase();
  return m;
}
