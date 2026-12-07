#pragma once

#include <Arduino.h>

#include "app/local_state.h"

// Macchina a stati di A2 (ETH_SPECS.md §4–§7): stato locale, ultimo status del BE, misura in corso e
// attesa dell'esito; decide cosa pubblicare, LED e schermata.
namespace app {

// Init di LED, display e sensore, poi schermata di avvio. Da chiamare in setup().
void begin();

// Un giro: connessione, MQTT, sensore, timeout, LED, display. Da chiamare a ogni loop().
void loop();

// Riepilogo sul seriale (comando `status`).
void printStatus();

LocalState state();

}  // namespace app
