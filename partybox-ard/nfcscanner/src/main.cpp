#include <Arduino.h>
#include <HwWatchdog.h>
#include <mbed.h>

#include "app/app.h"
#include "config.h"

// Arduino 1 — lettore NFC (NFC_SPECS.md). Tutta la logica sta in app/; qui solo avvio, watchdog e
// comandi da seriale.

namespace {

String serialLine;

void printHelp() {
  Serial.println("Comandi: status · shutdown (spegnimento ordinato) · restart · help");
}

void handleCommand(String cmd) {
  cmd.trim();
  cmd.toLowerCase();
  if (cmd.length() == 0) return;
  if (cmd == "status") {
    app::printStatus();
  } else if (cmd == "shutdown") {
    app::shutdown();
  } else if (cmd == "restart") {
    Serial.println("[APP] Riavvio");
    delay(100);
    NVIC_SystemReset();
  } else if (cmd == "help") {
    printHelp();
  } else {
    Serial.print("Comando sconosciuto: ");
    Serial.println(cmd);
    printHelp();
  }
}

// Legge il seriale senza bloccare: un comando per riga.
void readSerial() {
  while (Serial.available()) {
    const char c = Serial.read();
    if (c == '\n' || c == '\r') {
      handleCommand(serialLine);
      serialLine = "";
    } else if (serialLine.length() < 32) {
      serialLine += c;
    }
  }
}

void printResetReason() {
  Serial.print("[APP] Avvio, causa del reset: ");
  switch (mbed::ResetReason::get()) {
    case RESET_REASON_WATCHDOG: Serial.println("WATCHDOG (loop bloccato)"); break;
    case RESET_REASON_POWER_ON: Serial.println("accensione"); break;
    case RESET_REASON_PIN_RESET: Serial.println("tasto di reset"); break;
    case RESET_REASON_SOFTWARE: Serial.println("software"); break;
    default: Serial.println("altro"); break;
  }
}

}  // namespace

void setup() {
  Serial.begin(SERIAL_BAUD);
  const unsigned long t0 = millis();
  while (!Serial && millis() - t0 < 2000) {}  // aspetta il monitor seriale, al massimo 2 s

  Serial.print("[APP] PARTYBOX NFC (A1) firmware ");
  Serial.println(FIRMWARE_VERSION);
  printResetReason();

  app::begin();
  hw_watchdog::start(WATCHDOG_TIMEOUT_MS);
  printHelp();
}

void loop() {
  hw_watchdog::kick();
  readSerial();
  app::loop();
}
