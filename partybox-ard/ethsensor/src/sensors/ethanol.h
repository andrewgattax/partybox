#pragma once

#include <stdint.h>

// DFRobot SEN0569 - Fermion MEMS Ethanol (EtOH) sensor (ETH_SPECS.md §2, §4, §6.4, §6.6)
// Wiring (Portenta H7): VCC -> +3V3, GND -> GND, A -> A0
// Alimentarlo a 3.3V (NON 5V). Serve un warm-up di >5 min.
//
// Campionamento non bloccante, un campione ogni SAMPLE_INTERVAL_MS, solo durante un'attività:
//   - linea di base: media semplice di N campioni in aria pulita;
//   - soffio (variante override): finestra fissa di durationMs con media mobile sugli ultimi
//     N_AVG_VALUE_SMOOTHING campioni. Risultato: il massimo della media nella finestra, qualunque sia.
namespace ethanol {

enum class Event : uint8_t {
  NONE,           // nessun campione nuovo
  SAMPLE,         // nuovo campione (la fase sopra/sotto soglia può essere cambiata)
  BASELINE_DONE,  // linea di base pronta: baselineMv()
  BLOW_DONE,      // finestra del soffio finita: blowMaxMv()
};

// Configura ADC e pin. Da chiamare in setup().
void begin(unsigned long sampleIntervalMs, uint8_t avgWindow);

// Linea di base: media di `samples` campioni. Interrompe un'eventuale attività in corso.
void startBaseline(uint8_t samples);

// Finestra del soffio di durationMs: campiona e tiene il massimo della media mobile. Azzera la media.
// Interrompe un'eventuale attività in corso.
void startBlow(unsigned long durationMs);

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
unsigned long blowElapsedMs();  // soffio: tempo passato dall'inizio della finestra
uint32_t blowMaxMv();   // soffio: massimo della media nella finestra in corso / finita

}  // namespace ethanol
