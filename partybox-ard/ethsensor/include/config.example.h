#pragma once

#include <stddef.h>
#include <stdint.h>

// ---- Configurazione centralizzata di A2 (sensore etanolo) ----
// Copiare in config.h (ignorato da git) e inserire i valori reali:
//   cp include/config.example.h include/config.h
// Specifiche: ETH_SPECS.md (sezione 3) e PROJECT_SPECS.md (sezioni 4 e 5).

// ---- WiFi ----
constexpr const char* WIFI_SSID     = "nome-rete";
constexpr const char* WIFI_PASSWORD = "password-rete";

// ---- MQTT (IP della macchina che esegue il broker di compose.yaml) ----
constexpr const char*   MQTT_BROKER      = "192.168.1.10";
constexpr int           MQTT_PORT        = 1883;
constexpr const char*   MQTT_CLIENT_ID   = "partybox-eth";  // unico sul broker
constexpr unsigned long MQTT_KEEPALIVE_S = 6;   // Last Will entro 1,5 × 6 = 9 s (PROJECT_SPECS §4.3)
constexpr size_t        MQTT_BUFFER_SIZE = 512;

// ---- Topic (PROJECT_SPECS.md §5) ----
constexpr const char* TOPIC_MEASURE_REQUEST = "alcolbox/measure/request";  // riceve
constexpr const char* TOPIC_MEASURE_RESULT  = "alcolbox/measure/result";   // pubblica
constexpr const char* TOPIC_SENSOR_STATUS   = "alcolbox/sensor/status";    // riceve (retained)
constexpr const char* TOPIC_SENSOR_ONLINE   = "alcolbox/sensor/online";    // pubblica (retained) + Last Will
// Protocollo vecchio (testo MEASURE / "Max Value: <mV>"), usato dal firmware attuale:
// da togliere con la migrazione (ETH_SPECS.md §8)
constexpr const char* MQTT_TOPIC = "ethsensor";

// ---- Tempi (ms) ----
constexpr unsigned long RETRY_DELAY_MS      = 5000;           // tra due tentativi di WiFi e broker
constexpr unsigned long BLINK_FAST_MS       = 125;            // mezzo periodo dei 3 lampi di un esito (StatusLed)
constexpr unsigned long BREATH_PERIOD_MS    = 2000;           // periodo del respiro del LED (massimo → minimo → massimo)
constexpr uint8_t       BREATH_MIN_PERCENT  = 60;             // minimo del respiro, in % della luminosità del colore
constexpr unsigned long WARMUP_MS           = 5UL * 60 * 1000;  // riscaldamento del SEN0569 (> 5 min)
constexpr unsigned long COUNTDOWN_MS        = 3000;           // "3, 2, 1, soffia!" prima del campionamento
constexpr unsigned long MEASURE_MAX_MS      = 8000;           // campionamento massimo: COUNTDOWN + MAX ben sotto i 15 s del BE
constexpr unsigned long WATCHDOG_TIMEOUT_MS = 8000;           // loop() bloccato oltre questo tempo → riavvio
// Firmware attuale (finestra fissa): da togliere con la migrazione (ETH_SPECS.md §8)
constexpr unsigned long MEASURE_DURATION_MS = 3000;

// ---- Rilevamento del soffio (ETH_SPECS.md §6.4) ----
constexpr uint32_t      BLOW_THRESHOLD_MV = 150;   // soffio iniziato: media > linea di base + soglia
constexpr unsigned long BLOW_WAIT_MS      = 5000;  // attesa massima dell'inizio del soffio
constexpr uint8_t       BLOW_END_DROP_PCT = 20;    // soffio finito: media scesa del 20% sotto il massimo...
constexpr unsigned long BLOW_END_MS       = 500;   // ...per almeno questo tempo

// ---- Linea di base (ETH_SPECS.md §6.5) ----
constexpr unsigned long BASELINE_INTERVAL_MS = 60UL * 1000;  // lettura in aria pulita, solo in IDLE
constexpr uint8_t       BASELINE_SAMPLES     = 16;

// ---- Debug ----
constexpr unsigned long SERIAL_BAUD = 115200;

// ---- Hardware ----
// Sensore DFRobot SEN0569 su A0 (a 3.3 V): pin e campionamento in src/sensors/ethanol.cpp
// LED di stato: RGB in PWM 8 bit (libreria ../lib/StatusLed), tre pin PWM DA COMPILARE (ETH_SPECS.md §2)
// constexpr pin_size_t LED_PIN_R = D?;
// constexpr pin_size_t LED_PIN_G = D?;
// constexpr pin_size_t LED_PIN_B = D?;
// constexpr bool       LED_COMMON_ANODE = false;  // true se il piedino comune va a 3V3
