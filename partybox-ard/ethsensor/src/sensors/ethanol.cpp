#include "ethanol.h"

#include <Arduino.h>

namespace ethanol {

namespace {
constexpr uint8_t SENSOR_PIN = A0;
constexpr uint16_t ADC_MAX = 4095;   // 12 bit
constexpr uint32_t VREF_MV = 3300;
constexpr uint8_t MAX_WINDOW = 32;

enum class Mode : uint8_t { IDLE, BASELINE, BLOW };

unsigned long intervalMs = 100;
uint8_t window = 8;
Mode mode = Mode::IDLE;
unsigned long lastSample = 0;

// Media mobile (soffio): il sensore MEMS è rumoroso, così né la soglia né il massimo dipendono da un
// picco di rumore.
uint32_t samples[MAX_WINDOW];
uint8_t sampleIndex = 0;
uint8_t sampleCount = 0;
uint32_t avgMv = 0;
uint32_t rawMv = 0;

// Linea di base
uint8_t baselineTarget = 0;
uint8_t baselineCount = 0;
uint32_t baselineSum = 0;
uint32_t baseline = 0;

// Soffio
uint32_t threshold = 0;
unsigned long blowTime = 0;
bool above = false;
unsigned long aboveSince = 0;
uint32_t blowMax = 0;

bool readMv(uint32_t& outMv) {
  const int raw = analogRead(SENSOR_PIN);
  if (raw < 0) {
    Serial.println("[ETH] analogRead() fallita su A0: campione saltato");
    return false;
  }
  outMv = ((uint32_t)raw * VREF_MV + ADC_MAX / 2) / ADC_MAX;
  if (outMv > VREF_MV) outMv = VREF_MV;
  return true;
}

void resetAverage() {
  sampleIndex = 0;
  sampleCount = 0;
  avgMv = 0;
}

uint32_t pushAverage(uint32_t mv) {
  samples[sampleIndex] = mv;
  sampleIndex = (sampleIndex + 1) % window;
  if (sampleCount < window) sampleCount++;
  uint32_t sum = 0;
  for (uint8_t i = 0; i < sampleCount; i++) sum += samples[i];
  return (sum + sampleCount / 2) / sampleCount;
}

void start(Mode m) {
  mode = m;
  lastSample = millis() - intervalMs;  // primo campione subito
}
}  // namespace

void begin(unsigned long sampleIntervalMs, uint8_t avgWindow) {
  intervalMs = sampleIntervalMs;
  window = avgWindow == 0 ? 1 : avgWindow > MAX_WINDOW ? MAX_WINDOW : avgWindow;
  analogReadResolution(12);  // il core mbed di default usa 10 bit
}

void startBaseline(uint8_t n) {
  baselineTarget = n == 0 ? 1 : n;
  baselineCount = 0;
  baselineSum = 0;
  start(Mode::BASELINE);
}

void startBlow(uint32_t thresholdMv, unsigned long blowTimeMs) {
  threshold = thresholdMv;
  blowTime = blowTimeMs;
  above = false;
  aboveSince = 0;
  blowMax = 0;
  resetAverage();
  start(Mode::BLOW);
}

void stop() {
  mode = Mode::IDLE;
  above = false;
}

Event update() {
  if (mode == Mode::IDLE) return Event::NONE;
  const unsigned long now = millis();
  if (now - lastSample < intervalMs) return Event::NONE;
  lastSample = now;

  uint32_t mv;
  if (!readMv(mv)) return Event::NONE;
  rawMv = mv;

  if (mode == Mode::BASELINE) {
    baselineSum += mv;
    if (++baselineCount >= baselineTarget) {
      baseline = (baselineSum + baselineCount / 2) / baselineCount;
      mode = Mode::IDLE;
      return Event::BASELINE_DONE;
    }
    return Event::SAMPLE;
  }

  // Mode::BLOW (ETH_SPECS §6.4)
  avgMv = pushAverage(mv);
  if (avgMv > threshold) {
    if (!above) {
      above = true;
      aboveSince = now;
      blowMax = avgMv;
    } else if (avgMv > blowMax) {
      blowMax = avgMv;
    }
    if (now - aboveSince >= blowTime) {
      mode = Mode::IDLE;
      return Event::BLOW_DONE;
    }
  } else {
    // Soffio interrotto: si riparte da zero.
    above = false;
    blowMax = 0;
  }
  return Event::SAMPLE;
}

bool busy() {
  return mode != Mode::IDLE;
}

bool baselineRunning() {
  return mode == Mode::BASELINE;
}

bool blowRunning() {
  return mode == Mode::BLOW;
}

uint32_t baselineMv() {
  return baseline;
}

uint32_t lastMv() {
  return rawMv;
}

uint32_t thresholdMv() {
  return threshold;
}

uint32_t averageMv() {
  return avgMv;
}

bool aboveThreshold() {
  return above;
}

unsigned long blowElapsedMs() {
  return above ? millis() - aboveSince : 0;
}

uint32_t blowMaxMv() {
  return blowMax;
}

}  // namespace ethanol
