#pragma once

#include <stdint.h>

// DFRobot SEN0569 - Fermion MEMS Ethanol (EtOH) sensor
// Wiring (Portenta H7): VCC -> +3V3, GND -> GND, A -> A0
// Alimentarlo a 3.3V (NON 5V). Serve un warm-up di >5 min.
namespace ethanol {

// Configura ADC e pin. Da chiamare in setup().
void begin();

// Avvia una misura non bloccante della durata indicata.
// Ritorna false se una misura è già in corso.
bool startMeasurement(unsigned long durationMs);

// Da chiamare a ogni loop(). Ritorna true UNA volta, quando la misura è finita.
bool update();

bool isMeasuring();

// Valore massimo (in mV, media mobile) registrato nell'ultima misura.
uint32_t maxValueMv();

}  // namespace ethanol
