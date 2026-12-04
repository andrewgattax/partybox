#pragma once

#include <Arduino.h>

// WiFi di A1 (NFC_SPECS.md §6.1). Nessun retry interno: decide l'app quando riprovare, così tra
// un tentativo e l'altro il loop() resta libero (NFC, display, watchdog).
namespace wifi_link {

// Un tentativo di connessione alla rete di config.h. BLOCCANTE: scansione delle reti più al
// massimo WIFI_CONNECT_TIMEOUT_MS. Ritorna true se connesso.
bool tryConnect();

bool connected();

int rssi();        // dBm, 0 se non connesso
String ip();       // "192.168.1.20", "" se non connesso
String mac();      // "AA:BB:CC:DD:EE:FF"

}  // namespace wifi_link
