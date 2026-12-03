#include "ethanol.h"

#include <Arduino.h>

namespace ethanol {

namespace {
constexpr uint8_t SENSOR_PIN = A0;
constexpr uint16_t ADC_MAX = 4095;   // 12-bit
constexpr uint32_t VREF_MV = 3300;
constexpr unsigned long SAMPLE_INTERVAL_MS = 100;

// Media mobile: il sensore MEMS è rumoroso, così il max non è un picco di rumore
constexpr uint8_t AVG_WINDOW = 8;
uint32_t samples[AVG_WINDOW];
uint8_t sampleIndex = 0;
uint8_t sampleCount = 0;

bool measuring = false;
unsigned long measureStart = 0;
unsigned long measureDuration = 0;
unsigned long lastSample = 0;
uint32_t maxMv = 0;

void resetWindow() {
  sampleIndex = 0;
  sampleCount = 0;
}

// Legge un campione, aggiorna la media mobile e ritorna la media in mV
bool readSampleMv(uint32_t& outMv) {
  int raw = analogRead(SENSOR_PIN);
  if (raw < 0) {
    Serial.println("[ETH] ERROR: analogRead() failed on A0");
    return false;
  }

  samples[sampleIndex] = (uint32_t)raw;
  sampleIndex = (sampleIndex + 1) % AVG_WINDOW;
  if (sampleCount < AVG_WINDOW) sampleCount++;

  uint32_t sum = 0;
  for (uint8_t i = 0; i < sampleCount; i++) sum += samples[i];
  float avg = (float)sum / sampleCount;

  outMv = (uint32_t)(avg * VREF_MV / ADC_MAX + 0.5f);
  return true;
}
}  // namespace

void begin() {
  analogReadResolution(12);  // il core mbed di default usa 10 bit
}

bool startMeasurement(unsigned long durationMs) {
  if (measuring) return false;
  resetWindow();
  maxMv = 0;
  measuring = true;
  measureDuration = durationMs;
  measureStart = millis();
  lastSample = measureStart - SAMPLE_INTERVAL_MS;  // primo campione subito
  return true;
}

bool update() {
  if (!measuring) return false;

  unsigned long now = millis();

  if (now - measureStart >= measureDuration) {
    measuring = false;
    return true;
  }

  if (now - lastSample >= SAMPLE_INTERVAL_MS) {
    lastSample = now;
    uint32_t mv;
    if (readSampleMv(mv) && mv > maxMv) {
      maxMv = mv;
    }
  }
  return false;
}

bool isMeasuring() {
  return measuring;
}

uint32_t maxValueMv() {
  return maxMv;
}

}  // namespace ethanol
