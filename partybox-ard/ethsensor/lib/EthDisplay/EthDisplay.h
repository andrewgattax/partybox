#pragma once

#include <Arduino.h>

class U8G2;

// Display OLED SSD1306 128x64 in I2C per A2 (ETH_SPECS.md §2.2, §7). Sa disegnare le schermate di
// ETH_SPECS §7.2 a partire da ScreenData; quale mostrare lo decide il firmware. Ridisegna solo quando
// i dati cambiano (al massimo ogni minRedrawMs, tranne i cambi di schermata), più animazione di attesa,
// scorrimento dei nomi lunghi e anti burn-in, aggiornati da update(). Un ridisegno costa ~25 ms a 400 kHz.
//
//   display.begin(cfg);
//   loop(): display.show(dati);  display.update();

enum class Screen : uint8_t {
  NONE,
  BOOT,       // text2 = versione del firmware
  WIFI,       // text = SSID, number = tentativo
  MQTT,       // text = "broker:porta", text2 = IP di A2
  WARMUP,     // number = secondi rimasti, bar = avanzamento 0–100, text = riga facoltativa
  WAIT,       // attesa dello status
  IDLE,       // text = linea di base ("Base 210 mV"), text2 = ultimo risultato, entrambi facoltativi
  MEASURING,  // name, number = secondi rimasti, bar = timeout rimasto 0–100, flag = sopra soglia,
              // bar2 = avanzamento del soffio 0–100
  SENT,       // name: risultato pubblicato, in attesa dell'esito
  TIMEOUT,    // name, text = "Tempo scaduto" / "Misura interrotta": in attesa dell'esito
  RESULT,     // name, mgL
  FAIL,       // name (facoltativo)
  NO_REPLY,
};

const char* screenCode(Screen screen);  // "S-IDLE"… per i log

struct ScreenData {
  Screen screen = Screen::NONE;
  String name;
  String text;
  String text2;
  float mgL = 0;
  int number = 0;
  int bar = 0;
  int bar2 = 0;
  bool flag = false;

  bool operator==(const ScreenData& o) const {
    return screen == o.screen && name == o.name && text == o.text && text2 == o.text2 &&
           mgL == o.mgL && number == o.number && bar == o.bar && bar2 == o.bar2 && flag == o.flag;
  }
  bool operator!=(const ScreenData& o) const { return !(*this == o); }
};

class EthDisplay {
 public:
  struct Config {
    uint8_t i2cAddress = 0x3C;            // indirizzo a 7 bit
    uint32_t i2cHz = 400000;
    unsigned long frameMs = 250;          // animazione di attesa (~4 frame/s)
    unsigned long minRedrawMs = 200;      // barre e countdown: al massimo 5 ridisegni al secondo
    unsigned long scrollStepMs = 150;     // un passo di scorrimento dei nomi lunghi
    unsigned long scrollPauseMs = 1200;   // pausa all'inizio e alla fine dello scorrimento
    unsigned long dimAfterMs = 5UL * 60 * 1000;  // anti burn-in: in S-IDLE senza eventi da tanto
    unsigned long shiftEveryMs = 60UL * 1000;    // anti burn-in: sposta il contenuto
    uint8_t contrast = 255;               // luminosità normale
    uint8_t dimContrast = 20;             // luminosità ridotta
  };

  // Init del display. false: non risponde sull'I2C (il firmware continua senza display).
  bool begin(const Config& config);
  bool ok() const { return ok_; }

  // Schermata da mostrare. Se è uguale a quella attuale non succede nulla.
  void show(const ScreenData& data);

  // Riga di debug in fondo allo schermo ("" = nessuna).
  void setDebugLine(const String& line);

  // Animazione, scorrimento, anti burn-in, ridisegno. Da chiamare a ogni loop().
  void update();

  // Un evento: luminosità piena e contenuto al suo posto (anti burn-in).
  void wake();

  // Ridisegna subito se serve, ignorando minRedrawMs (prima di una chiamata bloccante).
  void flush();

  const ScreenData& current() const { return data_; }

 private:
  void draw();
  void drawCentered(const char* text, int y);
  void drawLine(const String& text, int y, bool scroll);
  void drawBar(int x, int y, int w, int h, int percent);
  void drawPending(int y);
  bool animated() const;
  int nameWidth();

  Config cfg_{};
  U8G2* u8g2_ = nullptr;
  bool ok_ = false;

  ScreenData data_;
  String debug_;
  bool dirty_ = false;
  bool urgent_ = false;  // cambio di schermata: ridisegna senza aspettare minRedrawMs
  unsigned long lastDraw_ = 0;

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
