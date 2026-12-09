#pragma once

#include <Arduino.h>

class U8G2;

// Display OLED Waveshare 1.5" (SSD1327, 128x128) in SPI per A1 (NFC_SPECS.md §2.3, §7).
// Sa disegnare le schermate di NFC_SPECS §7.2 a partire da ScreenData; quale mostrare lo decide
// il firmware. Ridisegna solo quando i dati cambiano, più animazione di attesa, scorrimento dei
// nomi lunghi e anti burn-in, aggiornati da update().
//
//   display.begin(cfg);
//   loop(): display.show(dati);  display.update();

enum class Screen : uint8_t {
  NONE,
  BOOT,          // text2 = versione del firmware
  WIFI,          // text = SSID, number = tentativo
  MQTT,          // text = broker
  WAIT,          // attesa dello status
  IDLE,
  READING,
  SIGNUP,        // name, number = secondi rimasti
  REGISTERED,    // name
  CANCELLED,     // name (facoltativo)
  MEASURING,     // name
  RESULT,        // name, mgL, number = rank (0 = assente)
  UNKNOWN,
  ALREADY,
  EXPIRED,
  MEASURE_FAIL,  // name (facoltativo)
  SERVER_ERR,
  BUSY,          // name di chi sta soffiando (facoltativo)
  NO_REPLY,
  OFFLINE,
  NFC_ERR,
  NOT_READY,
  OFF,
};

const char* screenCode(Screen screen);  // "S-IDLE"… per i log

struct ScreenData {
  Screen screen = Screen::NONE;
  String name;
  String text;
  String text2;
  float mgL = 0;
  int number = 0;

  bool operator==(const ScreenData& o) const {
    return screen == o.screen && name == o.name && text == o.text && text2 == o.text2 &&
           mgL == o.mgL && number == o.number;
  }
  bool operator!=(const ScreenData& o) const { return !(*this == o); }
};

class OledDisplay {
 public:
  struct Config {
    pin_size_t pinCs, pinDc, pinRst;       // DIN = MOSI, CLK = SCK (SPI hardware)
    unsigned long spiHz = 8000000;
    unsigned long frameMs = 250;           // animazione di attesa (~4 frame/s)
    unsigned long scrollStepMs = 150;      // un passo di scorrimento dei nomi lunghi
    unsigned long scrollPauseMs = 1200;    // pausa all'inizio e alla fine dello scorrimento
    unsigned long dimAfterMs = 5UL * 60 * 1000;  // anti burn-in: in S-IDLE senza eventi da tanto
    unsigned long shiftEveryMs = 60UL * 1000;    // anti burn-in: sposta il contenuto
    uint8_t contrast = 255;                // luminosità normale
    uint8_t dimContrast = 30;              // luminosità ridotta
  };

  // Init del display. false: non risponde (il firmware continua senza display).
  bool begin(const Config& config);
  bool ok() const { return ok_; }

  // Schermata da mostrare. Se è uguale a quella attuale non succede nulla.
  void show(const ScreenData& data);

  // Uptime in minuti, mostrato in piccolo in fondo a ogni schermata. Ridisegna solo se cambia.
  void setUptimeMin(uint32_t minutes);

  // Animazione, scorrimento, anti burn-in. Da chiamare a ogni loop() (non blocca: < 10 ms a ridisegno).
  void update();

  // Un evento: luminosità piena e contenuto al suo posto (anti burn-in).
  void wake();

  const ScreenData& current() const { return data_; }

 private:
  void draw();
  void drawCentered(const char* text, int y);
  void drawLine(const String& text, int y, bool scroll);
  void drawPending(int y);
  bool animated() const;

  Config cfg_{};
  U8G2* u8g2_ = nullptr;
  bool ok_ = false;

  ScreenData raw_;   // ultimo input di show(), per il confronto veloce
  ScreenData data_;  // raw_ con i caratteri fuori da Latin-1 sostituiti
  int nameW_ = 0;    // larghezza del nome in pixel (font del titolo), calcolata al cambio
  uint32_t uptimeMin_ = 0;
  bool dirty_ = false;

  uint8_t frame_ = 0;
  unsigned long lastFrame_ = 0;

  int scrollX_ = 0;
  unsigned long scrollAt_ = 0;
  bool scrollPaused_ = true;

  unsigned long lastEvent_ = 0;
  bool dimmed_ = false;
  uint8_t shift_ = 0;
  unsigned long lastShift_ = 0;
};
