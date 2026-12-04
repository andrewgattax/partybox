#pragma once

#include <Arduino.h>

// ---- Configurazione della prova nfctest (lettore NFC + LED RGB + display OLED) ----
// Copiare in config.h (ignorato da git, come negli altri progetti) e adattare:
//   cp include/config.example.h include/config.h

// ---- LED RGB di stato (PWM 8 bit, libreria ../lib/StatusLed) ----
constexpr pin_size_t LED_PIN_R        = D5;
constexpr pin_size_t LED_PIN_G        = D4;
constexpr pin_size_t LED_PIN_B        = D3;
constexpr bool       LED_COMMON_ANODE = false;  // true se il piedino comune del LED va a 3V3

// ---- Lettore NFC PN532 in I2C: SDA=D11, SCL=D12 (pin Wire), switch 1 ON / 2 OFF ----
// IRQ e RESET non esistono sul connettore a 4 pin, ma il costruttore I2C della libreria vuole due
// pin e li configura come I/O: due pin liberi e scollegati, mai quelli del LED.
constexpr pin_size_t NFC_PIN_IRQ_UNUSED   = D6;
constexpr pin_size_t NFC_PIN_RESET_UNUSED = D7;

// ---- Display OLED Waveshare 1.5" (SSD1327, 128x128) in SPI hardware: DIN=D8 (MOSI), CLK=D9 (SCK) ----
// CS non su D7 (pin finto del PN532). Libreria U8g2.
constexpr pin_size_t    OLED_PIN_CS  = D2;
constexpr pin_size_t    OLED_PIN_DC  = D1;
constexpr pin_size_t    OLED_PIN_RST = D0;
constexpr unsigned long OLED_SPI_HZ  = 8000000;  // clock dell'SPI

// ---- Tempi (ms) ----
constexpr unsigned long BLINK_FAST_MS      = 125;   // mezzo periodo dei lampi di setColor(colore, lampi) (4 Hz)
constexpr unsigned long BREATH_PERIOD_MS   = 2000;  // periodo del respiro del LED (massimo → minimo → massimo)
constexpr uint8_t       BREATH_MIN_PERCENT = 60;    // minimo del respiro, in % della luminosità del colore
constexpr unsigned long SAME_CARD_MS       = 1500;  // stessa card entro questo tempo: non ristampata
constexpr unsigned long NFC_RETRY_MS       = 3000;  // tra due tentativi di init del PN532
constexpr unsigned long NFC_POLL_TIMEOUT_MS = 100;  // attesa massima di una card a ogni poll (blocca il loop)
constexpr unsigned long OLED_FRAME_MS      = 250;   // animazione di attesa sul display (4 frame/s)

// ---- Debug ----
constexpr unsigned long SERIAL_BAUD = 115200;
