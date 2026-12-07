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
constexpr const char* TOPIC_SENSOR_FEEDBACK = "alcolbox/sensor/feedback";  // riceve: esito della misura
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
constexpr unsigned long MEASURE_TIMEOUT_FALLBACK_S = 30;     // solo se measure/request non ha expires_in_s (il timeout lo decide il BE)
constexpr unsigned long FEEDBACK_TIMEOUT_MS = 5000;           // fine misura senza esito dal BE → 3 lampi rossi e IDLE (ETH_SPECS.md §6.5)
constexpr unsigned long WATCHDOG_TIMEOUT_MS = 8000;           // loop() bloccato oltre questo tempo → riavvio
// Firmware attuale (finestra fissa): da togliere con la migrazione (ETH_SPECS.md §8)
constexpr unsigned long MEASURE_DURATION_MS = 3000;

// ---- Rilevamento del soffio (ETH_SPECS.md §6.4) ----
constexpr unsigned long SAMPLE_INTERVAL_MS    = 100;   // un campione da A0 ogni 100 ms
constexpr uint8_t       N_AVG_VALUE_SMOOTHING = 8;     // media mobile sugli ultimi N campioni
constexpr uint32_t      BLOW_THRESHOLD_MV     = 150;   // si sta soffiando: media > linea di base + soglia
constexpr unsigned long BLOW_TIME_MS          = 3000;  // soffio valido: sopra soglia di fila per questo tempo

// ---- Linea di base (ETH_SPECS.md §6.5) ----
constexpr unsigned long BASELINE_INTERVAL_MS = 60UL * 1000;  // lettura in aria pulita, solo in IDLE
constexpr uint8_t       BASELINE_SAMPLES     = 16;

// ---- Display (ETH_SPECS.md §7) ----
constexpr unsigned long DISPLAY_FEEDBACK_MS = 3000;            // schermata di un esito negativo
constexpr unsigned long DISPLAY_RESULT_MS   = 5000;            // schermata del risultato (mg/l)
constexpr unsigned long SCROLL_STEP_MS      = 150;             // scorrimento dei nomi lunghi
constexpr unsigned long OLED_DIM_AFTER_MS   = 5UL * 60 * 1000; // anti burn-in: abbassa la luminosità in IDLE...
constexpr unsigned long OLED_SHIFT_EVERY_MS = 60UL * 1000;     // ...e sposta il contenuto ogni minuto

// ---- Debug ----
constexpr unsigned long SERIAL_BAUD      = 115200;
constexpr bool          DEBUG_DISPLAY    = false;     // riga di debug sul display (media/soglia in MEASURING)
constexpr const char*   FIRMWARE_VERSION = "0.1.0";

// ---- Hardware ----
// Sensore DFRobot SEN0569 su A0 (a 3.3 V): pin e campionamento in src/sensors/ethanol.cpp
// LED di stato: RGB in PWM 8 bit (libreria ../lib/StatusLed), tre pin PWM DA COMPILARE (ETH_SPECS.md §2)
// constexpr pin_size_t LED_PIN_R = D?;
// constexpr pin_size_t LED_PIN_G = D?;
// constexpr pin_size_t LED_PIN_B = D?;
// constexpr bool       LED_COMMON_ANODE = false;  // true se il piedino comune va a 3V3
// Display OLED SSD1306 128x64 in I2C (ETH_SPECS.md §2.2): SDA → D11, SCL → D12 (Wire)
constexpr uint8_t  OLED_I2C_ADDR = 0x3C;    // 0x3D su alcuni moduli (ponticello sul retro)
constexpr uint32_t OLED_I2C_HZ   = 400000;
