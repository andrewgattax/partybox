#pragma once

#include <stdint.h>

// DFRobot SEN0569 - Fermion MEMS Ethanol (EtOH) sensor (ETH_SPECS.md §2, §4, §6.4, §6.6)
// Wiring (Portenta H7): VCC -> +3V3, GND -> GND, A -> A0
// Alimentarlo a 3.3V (NON 5V). Serve un warm-up di >5 min.
//
// Campionamento non bloccante, un campione ogni SAMPLE_INTERVAL_MS, solo durante un'attività:
//   - linea di base: media semplice di N campioni in aria pulita;
//   - soffio: media mobile sugli ultimi N_AVG_VALUE_SMOOTHING campioni; il soffio è valido quando la
//     media resta sopra la soglia per blowTimeMs di fila. Risultato: il massimo della media durante
//     quel soffio.
namespace ethanol {

enum class Event : uint8_t {
  NONE,           // nessun campione nuovo
  SAMPLE,         // nuovo campione (la fase sopra/sotto soglia può essere cambiata)
  BASELINE_DONE,  // linea di base pronta: baselineMv()
  BLOW_DONE,      // soffio completato: blowMaxMv()
};

// Configura ADC e pin. Da chiamare in setup().
void begin(unsigned long sampleIntervalMs, uint8_t avgWindow);

// Linea di base: media di `samples` campioni. Interrompe un'eventuale attività in corso.
void startBaseline(uint8_t samples);

// Attesa del soffio: soglia assoluta in mV (linea di base + BLOW_THRESHOLD_MV) e durata del soffio
// continuo richiesta. Azzera la media mobile. Interrompe un'eventuale attività in corso.
void startBlow(uint32_t thresholdMv, unsigned long blowTimeMs);

// Interrompe l'attività in corso senza risultato.
void stop();

// Da chiamare a ogni loop().
Event update();

bool busy();            // linea di base o soffio in corso
bool baselineRunning();
bool blowRunning();

uint32_t baselineMv();  // ultima linea di base calcolata
uint32_t lastMv();      // ultimo campione grezzo (prima della media)
uint32_t averageMv();   // media mobile corrente (soffio)
uint32_t thresholdMv(); // soffio: soglia assoluta in uso
bool aboveThreshold();  // soffio: media sopra soglia all'ultimo campione
unsigned long blowElapsedMs();  // soffio: da quanto la media è sopra soglia di fila (0 se sotto)
uint32_t blowMaxMv();   // soffio: massimo della media durante il soffio in corso / completato

}  // namespace ethanol
