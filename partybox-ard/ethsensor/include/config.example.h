#pragma once

// ---- Configurazione centralizzata ----
// Copiare in config.h (ignorato da git) e inserire i valori reali:
//   cp include/config.example.h include/config.h

// WiFi
constexpr const char* WIFI_SSID     = "nome-rete";
constexpr const char* WIFI_PASSWORD = "password-rete";

// MQTT (IP della macchina che esegue il broker di partybox-be/compose.yaml)
constexpr const char* MQTT_BROKER = "192.168.1.10";
constexpr int         MQTT_PORT   = 1883;
constexpr const char* MQTT_TOPIC  = "ethsensor";

// Varie
constexpr unsigned long SERIAL_BAUD      = 115200;
constexpr unsigned long RETRY_DELAY_MS   = 5000;

// Sensore etanolo (DFRobot SEN0569)
constexpr unsigned long MEASURE_DURATION_MS = 3000;
