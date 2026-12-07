#pragma once

#include <Arduino.h>

// WiFi dei firmware. Nessun retry interno: decide il firmware quando riprovare, così tra un
// tentativo e l'altro il loop() resta libero.
//
//   WifiLink wifi;
//   wifi.begin({WIFI_SSID, WIFI_PASSWORD, WIFI_CONNECT_TIMEOUT_MS});
//   if (!wifi.connected()) wifi.tryConnect();   // ogni RETRY_DELAY_MS
class WifiLink {
 public:
  struct Config {
    const char* ssid;
    const char* password;
    unsigned long connectTimeoutMs = 8000;
  };

  void begin(const Config& config) { cfg_ = config; }

  // Un tentativo di connessione. BLOCCANTE: scansione delle reti più al massimo connectTimeoutMs.
  bool tryConnect();

  bool connected() const;

  int rssi() const;   // dBm, 0 se non connesso
  String ip() const;  // "192.168.1.20", "" se non connesso
  String mac() const; // "AA:BB:CC:DD:EE:FF" ("FF:FF:…" finché il modulo non si è mai connesso)

 private:
  Config cfg_{};
};
