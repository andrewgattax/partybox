#pragma once

#include <Arduino.h>

#include "app/local_state.h"

// Macchina a stati di A1 (NFC_SPECS.md §4–§7): tiene lo stato locale e l'ultimo status del BE,
// reagisce a card, status e feedback, decide topic, LED e schermata.
namespace app {

// Init di LED, display e lettore NFC, poi schermata di avvio. Da chiamare in setup().
void begin();

// Un giro: NFC, connessione, MQTT, timeout, LED, display. Da chiamare a ogni loop().
void loop();

// Spegnimento ordinato (comando seriale `shutdown`): online false, disconnessione, S-OFF.
void shutdown();
bool isOff();

// Riepilogo sul seriale (comando `status`).
void printStatus();

LocalState state();

}  // namespace app
