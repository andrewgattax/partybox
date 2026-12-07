// Esperimento: stampa sul seriale SOLO il valore grezzo del SEN0569 in mV, un numero per riga, ogni
// SAMPLE_INTERVAL_MS. Nessun altro output: lo legge tools/raw_logger.py e lo salva in CSV.
// Compilato solo nell'ambiente `raw` di platformio.ini (pio run -e raw -t upload).

#include <Arduino.h>

#include "config.h"

namespace {
constexpr uint8_t SENSOR_PIN = A0;
constexpr uint32_t ADC_MAX = 4095;  // 12 bit
constexpr uint32_t VREF_MV = 3300;

unsigned long lastSample = 0;
}  // namespace

void setup() {
  Serial.begin(SERIAL_BAUD);
  analogReadResolution(12);  // il core mbed di default usa 10 bit
}

void loop() {
  const unsigned long now = millis();
  if (now - lastSample < SAMPLE_INTERVAL_MS) return;
  lastSample = now;

  const int raw = analogRead(SENSOR_PIN);
  if (raw < 0) return;  // lettura fallita: nessuna riga
  uint32_t mv = ((uint32_t)raw * VREF_MV + ADC_MAX / 2) / ADC_MAX;
  if (mv > VREF_MV) mv = VREF_MV;
  Serial.println(mv);
}
