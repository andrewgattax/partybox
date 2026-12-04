#include <Arduino.h>
#include <Wire.h>
#include <SPI.h>
#include <Adafruit_PN532.h>
#include <U8g2lib.h>
#include <StatusLed.h>
#include <LedConsole.h>

#include "config.h"

// Prova di lettore NFC PN532 (Elechouse V3, I2C), LED RGB di stato (PWM) e display OLED
// (Waveshare 1.5", SSD1327, SPI) sul Portenta H7. Collegamenti in README.md. Niente WiFi/MQTT.
//
// LED (sempre in respiro): giro dei colori all'avvio, poi bianco in init, rosso se il PN532 non
// risponde, verde quando è pronto, 3 lampi verdi a ogni card letta.
// Display: test dei pixel e tempo di un ridisegno all'avvio, poi lo stato del lettore, l'ultimo UID
// e il numero di card lette, con uno spinner che gira finché il loop() è vivo.
// Comandi da seriale per provare il LED a mano: libreria LedConsole ('h' per l'elenco).
// Pin e tempi in include/config.h.

Adafruit_PN532 nfc(NFC_PIN_IRQ_UNUSED, NFC_PIN_RESET_UNUSED, &Wire);
U8G2_SSD1327_WS_128X128_F_4W_HW_SPI oled(U8G2_R0, OLED_PIN_CS, OLED_PIN_DC, OLED_PIN_RST);
StatusLed led;
LedConsole ledConsole(led, Serial);

bool oledOk = false;
String lastUid;
uint8_t lastUidLen = 0;
unsigned long cardCount = 0;

// ---- Display ----

// Disegna una schermata: titolo in alto, fino a 4 righe sotto. Ritorna i ms di sendBuffer().
unsigned long drawScreen(const char* title, const char* l1 = nullptr, const char* l2 = nullptr,
                         const char* l3 = nullptr, const char* l4 = nullptr) {
  if (!oledOk) return 0;
  oled.clearBuffer();
  oled.setFont(u8g2_font_7x14B_tf);
  oled.drawUTF8(0, 14, title);
  oled.drawHLine(0, 18, 128);
  oled.setFont(u8g2_font_6x12_tf);
  const char* lines[] = {l1, l2, l3, l4};
  for (int i = 0; i < 4; i++)
    if (lines[i]) oled.drawUTF8(0, 34 + i * 14, lines[i]);
  const unsigned long t = millis();
  oled.sendBuffer();
  return millis() - t;
}

void displayTest() {
  // Cornice e scacchiera: si vede subito se mancano righe/colonne o se il display è ruotato.
  oled.clearBuffer();
  oled.drawFrame(0, 0, 128, 128);
  for (int y = 8; y < 120; y += 8)
    for (int x = 8; x < 120; x += 8)
      if (((x + y) / 8) % 2 == 0) oled.drawBox(x, y, 8, 8);
  const unsigned long t = millis();
  oled.sendBuffer();
  const unsigned long fullMs = millis() - t;
  Serial.print("[OLED] Schermata intera inviata in ");
  Serial.print(fullMs);
  Serial.println(" ms");
  delay(1500);  // solo nel test

  char line[24];
  snprintf(line, sizeof line, "ridisegno: %lu ms", fullMs);
  drawScreen("PARTYBOX NFC", "Prova del display", "128x128 SSD1327", line, "àèéìòù ß");
  delay(1500);
}

void drawReady(char spinner) {
  char l1[24], l2[24], l4[24];
  snprintf(l1, sizeof l1, "Avvicina la card  %c", spinner);
  snprintf(l2, sizeof l2, "Card lette: %lu", cardCount);
  if (cardCount > 0) {
    snprintf(l4, sizeof l4, "(%u byte)", lastUidLen);
    drawScreen("PRONTO", l1, l2, lastUid.c_str(), l4);
  } else {
    drawScreen("PRONTO", l1, l2);
  }
}

// Spinner: un frame ogni OLED_FRAME_MS. Se si ferma, il loop() è bloccato.
void updateDisplay(bool force = false) {
  static const char FRAMES[] = {'|', '/', '-', '\\'};
  static uint8_t frame = 0;
  static unsigned long lastFrame = 0;
  const unsigned long now = millis();
  if (!force && now - lastFrame < OLED_FRAME_MS) return;
  lastFrame = now;
  frame = (frame + 1) % 4;
  drawReady(FRAMES[frame]);
}

// ---- Lettore NFC ----

void waitForPn532() {
  unsigned attempt = 0;
  while (true) {
    attempt++;
    nfc.begin();
    uint32_t version = nfc.getFirmwareVersion();
    if (version) {
      Serial.print("[NFC] PN5");
      Serial.print((version >> 24) & 0xFF, HEX);
      Serial.print(" firmware ");
      Serial.print((version >> 16) & 0xFF);
      Serial.print('.');
      Serial.println((version >> 8) & 0xFF);
      return;
    }
    // Il loop è fermo qui, ma il LED continua a respirare: lo gestisce il suo thread.
    led.setColor(LedColor::RED);
    char line[24];
    snprintf(line, sizeof line, "Tentativo %u", attempt);
    drawScreen("LETTORE NFC", "non trovato", "SDA=D11 SCL=D12", "switch 1 ON, 2 OFF", line);
    Serial.println("[NFC] PN532 non trovato: controlla cavi (SDA=D11, SCL=D12, VCC=3V3) e switch (1 ON, 2 OFF). Riprovo...");
    delay(NFC_RETRY_MS);
  }
}

void setup() {
  Serial.begin(SERIAL_BAUD);
  unsigned long t0 = millis();
  while (!Serial && millis() - t0 < 3000) {}  // aspetta il monitor seriale, al massimo 3 s

  Serial.println("[APP] Prova lettore NFC PN532 (I2C) + LED RGB + display OLED (SPI)");
  StatusLed::Config cfg{LED_PIN_R, LED_PIN_G, LED_PIN_B};
  cfg.commonAnode      = LED_COMMON_ANODE;
  cfg.blinkHalfMs      = BLINK_FAST_MS;
  cfg.breathPeriodMs   = BREATH_PERIOD_MS;
  cfg.breathMinPercent = BREATH_MIN_PERCENT;
  led.begin(cfg);
  led.setColor(LedColor::WHITE);  // BOOT

  oled.setBusClock(OLED_SPI_HZ);
  oledOk = oled.begin();
  if (oledOk) {
    Serial.println("[OLED] Display inizializzato");
    displayTest();
  } else {
    Serial.println("[OLED] Init fallita: continuo senza display");
  }

  drawScreen("PARTYBOX NFC", "Giro dei colori", "del LED...");
  ledConsole.colorSweep();
  led.setColor(LedColor::WHITE);  // BOOT

  drawScreen("PARTYBOX NFC", "Avvio del lettore", "NFC...");
  Wire.begin();
  waitForPn532();
  nfc.SAMConfig();  // modalità lettura normale

  led.setColor(LedColor::GREEN);  // IDLE
  Serial.println("[NFC] Pronto: avvicina una card");
  ledConsole.printHelp();
  updateDisplay(true);
}

void loop() {
  static unsigned long lastAt = 0;

  // ledConsole.update();
  updateDisplay();

  uint8_t uid[16];  // la libreria copia tanti byte quanti ne dichiara la card (fino a 10)
  uint8_t uidLen = 0;
  // Timeout breve: il loop resta reattivo (lo spinner lo dimostra).
  if (!nfc.readPassiveTargetID(PN532_MIFARE_ISO14443A, uid, &uidLen, NFC_POLL_TIMEOUT_MS)) return;

  String hex;
  for (uint8_t i = 0; i < uidLen; i++) {
    if (uid[i] < 0x10) hex += '0';
    hex += String(uid[i], HEX);
  }
  hex.toUpperCase();

  if (hex == lastUid && millis() - lastAt < SAME_CARD_MS) {
    lastAt = millis();  // card ancora appoggiata
    return;
  }
  lastUid = hex;
  lastUidLen = uidLen;
  lastAt = millis();
  cardCount++;

  led.setColor(LedColor::GREEN, LedColor::GREEN);  // card letta: 3 lampi verdi, poi verde
  updateDisplay(true);
  Serial.print("[NFC] UID ");
  Serial.print(hex);
  Serial.print(" (");
  Serial.print(uidLen);
  Serial.println(" byte)");
}
