#include <Arduino.h>

// DFRobot SEN0569 - Fermion MEMS Ethanol (EtOH) sensor
// https://wiki.dfrobot.com/sen0569
//
// Wiring (Portenta H7):
//   SEN0569 VCC -> Portenta +3V3
//   SEN0569 GND -> Portenta GND
//   SEN0569 A   -> Portenta A0 (PA0_C / ADC2_INP0)
//
// The sensor's analog output is a resistive divider referenced to its own
// supply, so powering it from 3.3V keeps the output within the H7 ADC's
// 3.3V input range. Do NOT power it from 5V without a divider.
//
// Note: the sensor is uncalibrated and only supports qualitative
// measurement, so no ppm value is reported here.
//
// The module needs >5 minutes of warm-up on first power-on (24h after a
// long storage period) before readings are meaningful.

static const uint8_t SENSOR_PIN = A0;
static const uint16_t ADC_MAX = 4095;          // 12-bit reading
static const uint32_t VREF_MV = 3300;           // AREF default on Portenta H7
static const unsigned long SAMPLE_INTERVAL_MS = 100;

// Rolling average window. The MEMS sensor is noisy, so a short window keeps
// the trace readable without hiding real changes.
static const uint8_t AVG_WINDOW = 8;

static uint32_t samples[AVG_WINDOW];
static uint8_t sampleIndex = 0;
static bool windowFilled = false;

static unsigned long lastSample = 0;

void setup() {
  pinMode(LED_BUILTIN, OUTPUT);
  digitalWrite(LED_BUILTIN, LOW);

  // The mbed core defaults to 10-bit; ask for the full 12 bits.
  analogReadResolution(12);

  Serial.begin(115200);
  // Give the USB CDC host a moment to attach before we start printing.
  delay(1000);

  Serial.println();
  Serial.println("================================");
  Serial.println(" SEN0569 MEMS EtOH sensor");
  Serial.println("================================");
  Serial.print("ADC resolution : ");
  Serial.print(ADC_RESOLUTION);
  Serial.println(" bits");
  Serial.print("Sensor pin     : A0");
  Serial.println();
  Serial.println("Warm up the sensor for >5 min before trusting the readings.");
  Serial.println("Waiting for the first sample...");
}

void loop() {
  unsigned long now = millis();

  if (now - lastSample < SAMPLE_INTERVAL_MS) {
    return;
  }
  lastSample = now;

  int raw = analogRead(SENSOR_PIN);
  if (raw < 0) {
    Serial.println("ERROR: analogRead() failed on A0");
    return;
  }

  // Feed the rolling average
  samples[sampleIndex] = (uint32_t)raw;
  sampleIndex = (sampleIndex + 1) % AVG_WINDOW;
  if (sampleIndex == 0) {
    windowFilled = true;
  }

  uint32_t sum = 0;
  uint8_t count = windowFilled ? AVG_WINDOW : sampleIndex;
  for (uint8_t i = 0; i < count; i++) {
    sum += samples[i];
  }
  float avg = count ? (float)sum / count : 0.0f;
  uint32_t avgMv = (uint32_t)(avg * VREF_MV / ADC_MAX + 0.5f);

  // Heartbeat LED so you can tell the board is alive without watching serial
  digitalWrite(LED_BUILTIN, !digitalRead(LED_BUILTIN));

  Serial.print("raw=");
  Serial.print(raw);
  Serial.print("\tavg=");
  Serial.print(avg, 1);
  Serial.print("\tmV=");
  Serial.print(avgMv);
  Serial.print("\t");
  // Quick visual indicator of the level relative to the ADC's full scale.
  Serial.print('#');
  for (uint8_t i = 0; i < 40; i++) {
    Serial.print(avg * 40.0f / ADC_MAX > i ? '#' : ' ');
  }
  Serial.println();
}
