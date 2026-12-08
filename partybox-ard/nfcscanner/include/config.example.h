#pragma once

#include <Arduino.h>  // pin_size_t, D0…D7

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
constexpr unsigned long MQTT_KEEPALIVE_S = 6;   // Last Will entro 1,5 × 6 = 9 s (PROJECT_SPECS §4.3)
constexpr size_t        MQTT_BUFFER_SIZE = 512;             // status e feedback con nomi lunghi

// ---- Topic (PROJECT_SPECS.md §5) ----
constexpr const char* TOPIC_NFC_SCAN     = "alcolbox/nfc/scan";      // pubblica: login
constexpr const char* TOPIC_NFC_SIGNUP   = "alcolbox/nfc/signup";    // pubblica: registrazione
constexpr const char* TOPIC_NFC_STATUS   = "alcolbox/nfc/status";    // riceve (retained)
constexpr const char* TOPIC_NFC_FEEDBACK = "alcolbox/nfc/feedback";  // riceve
constexpr const char* TOPIC_NFC_ONLINE   = "alcolbox/nfc/online";    // pubblica (retained) + Last Will

// ---- Tempi (ms) ----
constexpr unsigned long RETRY_DELAY_MS      = 5000;  // tra due tentativi di WiFi, broker, lettore
constexpr unsigned long WIFI_CONNECT_TIMEOUT_MS = 8000;  // un tentativo di WiFi (blocca il loop: + scansione reti)
constexpr unsigned long MQTT_CONNECT_TIMEOUT_MS = 5000;  // un tentativo di connessione al broker (blocca il loop)
constexpr unsigned long NFC_POLL_TIMEOUT_MS = 100;   // attesa massima di una card a ogni poll del PN532 (blocca solo il thread del lettore)
constexpr unsigned long BLINK_FAST_MS       = 125;   // mezzo periodo dei 3 lampi di un esito (StatusLed)
constexpr unsigned long BREATH_PERIOD_MS    = 2000;  // periodo del respiro del LED (massimo → minimo → massimo)
constexpr uint8_t       BREATH_MIN_PERCENT  = 60;    // minimo del respiro, in % della luminosità del colore
constexpr unsigned long DISPLAY_FEEDBACK_MS = 3000;  // durata di un esito sul display
constexpr unsigned long DISPLAY_RESULT_MS   = 8000;  // durata della schermata con il risultato della misura
constexpr unsigned long SCAN_DEBOUNCE_MS    = 3000;  // stessa card di nuovo valida dopo questo tempo senza vederla
constexpr unsigned long FEEDBACK_TIMEOUT_MS = 3000;  // nessun feedback dopo uno scan → "Nessuna risposta"
constexpr unsigned long WATCHDOG_TIMEOUT_MS = 20000; // loop() bloccato oltre → riavvio (> un tentativo di WiFi)

// ---- Display (NFC_SPECS.md §7) ----
constexpr unsigned long OLED_DIM_AFTER_MS   = 5UL * 60 * 1000;  // anti burn-in: luminosità bassa dopo 5 min di S-IDLE
constexpr unsigned long OLED_SHIFT_EVERY_MS = 60UL * 1000;      // anti burn-in: sposta il contenuto ogni minuto
constexpr unsigned long SCROLL_STEP_MS      = 150;              // scorrimento dei nomi lunghi
constexpr unsigned long OLED_FRAME_MS       = 250;              // animazione di attesa (~4 frame/s)

// ---- Debug ----
constexpr unsigned long SERIAL_BAUD   = 115200;
constexpr bool          DEBUG_DISPLAY = true;  // riga di debug sul display (stato, RSSI, ultimo UID)
constexpr const char*   FIRMWARE_VERSION = "0.1.0";  // mostrata in S-BOOT

// ---- Hardware (NFC_SPECS.md §2) ----
// Lettore NFC PN532 (Elechouse V3) in I2C: SDA=D11, SCL=D12 (pin Wire), switch 1 ON / 2 OFF, indirizzo 0x24.
// IRQ e RESET non servono, ma il costruttore I2C di Adafruit_PN532 vuole due pin e li configura come I/O:
// due pin liberi e scollegati, mai quelli del LED (NFC_SPECS.md §2.1).
constexpr pin_size_t NFC_PIN_IRQ_UNUSED   = D6;
constexpr pin_size_t NFC_PIN_RESET_UNUSED = D7;

// LED di stato RGB in PWM 8 bit (libreria ../lib/StatusLed, NFC_SPECS.md §2.2)
constexpr pin_size_t LED_PIN_R        = D5;
constexpr pin_size_t LED_PIN_G        = D4;
constexpr pin_size_t LED_PIN_B        = D3;
constexpr bool       LED_COMMON_ANODE = false;  // true se il piedino comune del LED va a 3V3

// Display OLED Waveshare 1.5" (SSD1327, 128x128) in SPI hardware: DIN=D8 (MOSI), CLK=D9 (SCK)
// (NFC_SPECS.md §2.3). CS non su D7, che è il pin finto del PN532.
constexpr pin_size_t    OLED_PIN_CS  = D2;
constexpr pin_size_t    OLED_PIN_DC  = D1;
constexpr pin_size_t    OLED_PIN_RST = D0;
constexpr unsigned long OLED_SPI_HZ  = 8000000;  // clock dell'SPI: schermata intera in < 10 ms
