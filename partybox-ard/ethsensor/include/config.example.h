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
constexpr unsigned long MQTT_KEEPALIVE_S = 30;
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
constexpr unsigned long BLINK_SLOW_MS       = 500;            // mezzo periodo del lampeggio lento (1 Hz)
constexpr unsigned long BLINK_FAST_MS       = 125;            // mezzo periodo del lampeggio veloce (4 Hz)
constexpr unsigned long FEEDBACK_MS         = 1500;           // durata di un esito sul LED
constexpr unsigned long WARMUP_MS           = 5UL * 60 * 1000;  // riscaldamento del SEN0569 (> 5 min)
constexpr unsigned long MEASURE_DURATION_MS = 3000;           // finestra di misura: ben sotto il timeout del BE (15 s)

// ---- Debug ----
constexpr unsigned long SERIAL_BAUD = 115200;

// ---- Hardware ----
// Sensore DFRobot SEN0569 su A0 (a 3.3 V): pin e campionamento in src/sensors/ethanol.cpp
// LED di stato: DA COMPILARE quando il modello è noto (ETH_SPECS.md §2)
// constexpr int LED_PIN_... = ...;
