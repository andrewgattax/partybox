#pragma once

#include <stddef.h>
#include <stdint.h>

// ---- Configurazione centralizzata di A1 (lettore NFC) ----
// Copiare in config.h (ignorato da git) e inserire i valori reali:
//   cp include/config.example.h include/config.h
// Specifiche: NFC_SPECS.md (sezione 3) e PROJECT_SPECS.md (sezioni 4 e 5).

// ---- WiFi ----
constexpr const char* WIFI_SSID     = "nome-rete";
constexpr const char* WIFI_PASSWORD = "password-rete";

// ---- MQTT (IP della macchina che esegue il broker di compose.yaml) ----
constexpr const char*   MQTT_BROKER      = "192.168.1.10";
constexpr int           MQTT_PORT        = 1883;
constexpr const char*   MQTT_CLIENT_ID   = "partybox-nfc";  // unico sul broker
constexpr unsigned long MQTT_KEEPALIVE_S = 30;
constexpr size_t        MQTT_BUFFER_SIZE = 512;             // status e feedback con nomi lunghi

// ---- Topic (PROJECT_SPECS.md §5) ----
constexpr const char* TOPIC_NFC_SCAN     = "alcolbox/nfc/scan";      // pubblica: login
constexpr const char* TOPIC_NFC_SIGNUP   = "alcolbox/nfc/signup";    // pubblica: registrazione
constexpr const char* TOPIC_NFC_STATUS   = "alcolbox/nfc/status";    // riceve (retained)
constexpr const char* TOPIC_NFC_FEEDBACK = "alcolbox/nfc/feedback";  // riceve
constexpr const char* TOPIC_NFC_ONLINE   = "alcolbox/nfc/online";    // pubblica (retained) + Last Will

// ---- Tempi (ms) ----
constexpr unsigned long RETRY_DELAY_MS      = 5000;  // tra due tentativi di WiFi, broker, lettore
constexpr unsigned long BLINK_SLOW_MS       = 500;   // mezzo periodo del lampeggio lento (1 Hz)
constexpr unsigned long BLINK_FAST_MS       = 125;   // mezzo periodo del lampeggio veloce (4 Hz)
constexpr unsigned long FEEDBACK_MS         = 1500;  // durata di un esito sul LED
constexpr unsigned long DISPLAY_FEEDBACK_MS = 3000;  // durata di un esito sul display
constexpr unsigned long DISPLAY_RESULT_MS   = 8000;  // durata della schermata con il risultato della misura
constexpr unsigned long SCAN_DEBOUNCE_MS    = 3000;  // stessa card ignorata entro questo tempo
constexpr unsigned long FEEDBACK_TIMEOUT_MS = 3000;  // [proposal] nessun feedback dopo uno scan → "Nessuna risposta"

// ---- Debug ----
constexpr unsigned long SERIAL_BAUD   = 115200;
constexpr bool          DEBUG_DISPLAY = true;  // riga di debug sul display (stato, RSSI, ultimo UID)

// ---- Hardware: DA COMPILARE quando i modelli sono noti (NFC_SPECS.md §2) ----
// Lettore NFC
// constexpr int NFC_PIN_...  = ...;
// Display OLED
// constexpr int     OLED_WIDTH   = ...;
// constexpr int     OLED_HEIGHT  = ...;
// constexpr uint8_t OLED_ADDRESS = 0x..;
// LED di stato
// constexpr int LED_PIN_... = ...;
