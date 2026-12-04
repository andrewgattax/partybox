#pragma once

#include <StatusLed.h>

#include "app/local_state.h"

// LED di stato di A1: colori di PROJECT_SPECS.md §4.5 sopra la libreria StatusLed.
namespace ui_led {

void begin();

// Colore dello stato locale. Durante i lampi di un esito cambia solo il colore finale.
void showState(LocalState state);

// Esito: 3 lampi del colore, poi il colore dello stato.
void showOutcome(LocalState state, LedColor color);

// Spegnimento ordinato: bianco.
void showOff();

LedColor colorOf(LocalState state);

// Per `status`: colore attuale e giri del thread del LED.
LedColor currentColor();
uint32_t frames();

}  // namespace ui_led
