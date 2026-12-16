#include "EthDisplay.h"

#include <U8g2lib.h>
#include <Wire.h>

namespace {
constexpr int W = 128;
constexpr int TITLE_Y = 12;      // titolo nelle prime 16 righe (gialle sui moduli bicolore)
constexpr int RULE_Y = 14;
constexpr int LINE_Y0 = 27;      // prima riga sotto il titolo
constexpr int LINE_H = 11;
constexpr int DEBUG_Y = 63;

// Spostamenti dell'anti burn-in (pixel): il contenuto gira su queste posizioni.
constexpr int8_t SHIFTS[][2] = {{0, 0}, {1, 1}, {2, 0}, {1, -1}, {-1, 0}};
constexpr uint8_t SHIFT_COUNT = sizeof(SHIFTS) / sizeof(SHIFTS[0]);

// I font _tf di U8g2 hanno i caratteri fino a U+00FF (Latin-1: à é ß…). Quelli oltre non hanno
// glifo e sparirebbero: li sostituisce con '?'.
String latin1Only(const String& in) {
  String out;
  out.reserve(in.length());
  for (unsigned i = 0; i < in.length();) {
    const uint8_t c = in[i];
    int len = c < 0x80 ? 1 : (c >> 5) == 0x06 ? 2 : (c >> 4) == 0x0E ? 3 : (c >> 3) == 0x1E ? 4 : 1;
    if (i + len > in.length()) len = 1;
    if (len == 1 && c >= 0x80) {          // byte non valido
      out += '?';
    } else if (len == 2 && c <= 0xC3) {   // U+0080..U+00FF
      out += in.substring(i, i + 2);
    } else if (len == 1) {
      out += (char)c;
    } else {
      out += '?';
    }
    i += len;
  }
  return out;
}

bool hasName(Screen s) {
  switch (s) {
    case Screen::MEASURING: case Screen::SENT: case Screen::TIMEOUT: case Screen::RESULT:
    case Screen::FAIL:
      return true;
    default:
      return false;
  }
}

int clampPercent(int p) {
  return p < 0 ? 0 : p > 100 ? 100 : p;
}
}  // namespace

const char* screenCode(Screen s) {
  switch (s) {
    case Screen::NONE: return "-";
    case Screen::BOOT: return "S-BOOT";
    case Screen::WIFI: return "S-WIFI";
    case Screen::MQTT: return "S-MQTT";
    case Screen::WARMUP: return "S-WARMUP";
    case Screen::WAIT: return "S-WAIT";
    case Screen::IDLE: return "S-IDLE";
    case Screen::MEASURING: return "S-MEASURING";
    case Screen::SENT: return "S-SENT";
    case Screen::TIMEOUT: return "S-TIMEOUT";
    case Screen::RESULT: return "S-RESULT";
    case Screen::FAIL: return "S-FAIL";
    case Screen::NO_REPLY: return "S-NO-REPLY";
  }
  return "?";
}

bool EthDisplay::begin(const Config& config) {
  cfg_ = config;

  // U8g2 non controlla l'ACK: si verifica prima che sull'I2C ci sia qualcuno all'indirizzo.
  Wire.begin();
  Wire.beginTransmission(cfg_.i2cAddress);
  if (Wire.endTransmission() != 0) {
    Serial.print("[UI] Display non trovato all'indirizzo 0x");
    Serial.print(cfg_.i2cAddress, HEX);
    Serial.println(" (SDA=D11, SCL=D12): continuo senza");
    ok_ = false;
    return false;
  }

  if (!u8g2_) u8g2_ = new U8G2_SSD1306_128X64_NONAME_F_HW_I2C(U8G2_R0, U8X8_PIN_NONE);
  u8g2_->setI2CAddress(cfg_.i2cAddress << 1);  // U8g2 vuole l'indirizzo a 8 bit
  u8g2_->setBusClock(cfg_.i2cHz);
  ok_ = u8g2_->begin();
  if (!ok_) {
    Serial.println("[UI] Init del display fallita: continuo senza");
    return false;
  }
  u8g2_->setContrast(cfg_.contrast);
  u8g2_->enableUTF8Print();
  lastEvent_ = millis();
  Serial.println("[UI] Display pronto");
  return true;
}

void EthDisplay::show(const ScreenData& in) {
  ScreenData data = in;
  data.name = latin1Only(in.name);
  data.text = latin1Only(in.text);
  data.text2 = latin1Only(in.text2);
  data.bar = clampPercent(in.bar);
  data.bar2 = clampPercent(in.bar2);
  if (data == data_) return;

  const bool screenChanged = data.screen != data_.screen;
  const bool nameChanged = data.name != data_.name;
  data_ = data;
  if (screenChanged || nameChanged) {
    scrollX_ = 0;
    scrollPaused_ = true;
    scrollAt_ = millis();
  }
  if (screenChanged) {
    wake();
    urgent_ = true;
  }
  dirty_ = true;
}

void EthDisplay::setDebugLine(const String& line) {
  const String l = latin1Only(line);
  if (l == debug_) return;
  debug_ = l;
  dirty_ = true;
}

void EthDisplay::wake() {
  lastEvent_ = millis();
  if (dimmed_ || shift_ != 0) {
    dimmed_ = false;
    shift_ = 0;
    if (ok_) u8g2_->setContrast(cfg_.contrast);
    dirty_ = true;
  }
}

bool EthDisplay::animated() const {
  return data_.screen == Screen::WAIT || data_.screen == Screen::SENT || data_.screen == Screen::TIMEOUT;
}

int EthDisplay::nameWidth() {
  u8g2_->setFont(u8g2_font_7x14B_tf);
  return u8g2_->getUTF8Width(data_.name.c_str());
}

void EthDisplay::flush() {
  if (!ok_ || !dirty_) return;
  dirty_ = false;
  urgent_ = false;
  lastDraw_ = millis();
  draw();
}

void EthDisplay::update() {
  if (!ok_) return;
  const unsigned long now = millis();

  // Animazione di attesa
  if (animated() && now - lastFrame_ >= cfg_.frameMs) {
    lastFrame_ = now;
    frame_++;
    dirty_ = true;
  }

  // Scorrimento del nome se non entra nello schermo: pausa, scorre fino alla fine, pausa, ricomincia.
  if (hasName(data_.screen)) {
    const int overflow = nameWidth() - W;
    if (overflow > 0) {
      if (scrollPaused_) {
        if (now - scrollAt_ >= cfg_.scrollPauseMs) {
          scrollPaused_ = false;
          if (scrollX_ >= overflow) scrollX_ = 0;  // dopo la pausa finale torna all'inizio
          scrollAt_ = now;
          dirty_ = true;
        }
      } else if (now - scrollAt_ >= cfg_.scrollStepMs) {
        scrollAt_ = now;
        scrollX_ += 3;
        if (scrollX_ >= overflow) {
          scrollX_ = overflow;
          scrollPaused_ = true;
        }
        dirty_ = true;
      }
    }
  }

  // Anti burn-in: in S-IDLE senza eventi da dimAfterMs abbassa la luminosità, poi sposta il contenuto.
  if (data_.screen == Screen::IDLE) {
    if (!dimmed_ && now - lastEvent_ >= cfg_.dimAfterMs) {
      dimmed_ = true;
      lastShift_ = now;
      u8g2_->setContrast(cfg_.dimContrast);
      Serial.println("[UI] Display abbassato (anti burn-in)");
    }
    if (dimmed_ && now - lastShift_ >= cfg_.shiftEveryMs) {
      lastShift_ = now;
      shift_ = (shift_ + 1) % SHIFT_COUNT;
      dirty_ = true;
    }
  }

  // Ogni ridisegno blocca il loop() per ~25 ms: al massimo uno ogni minRedrawMs, tranne i cambi di
  // schermata.
  if (dirty_ && (urgent_ || now - lastDraw_ >= cfg_.minRedrawMs)) flush();
}

// ---- Disegno ----

void EthDisplay::drawCentered(const char* text, int y) {
  const int w = u8g2_->getUTF8Width(text);
  u8g2_->drawUTF8((W - w) / 2 + SHIFTS[shift_][0], y + SHIFTS[shift_][1], text);
}

void EthDisplay::drawLine(const String& text, int y, bool scroll) {
  const int x = (scroll ? -scrollX_ : 0) + SHIFTS[shift_][0];
  u8g2_->drawUTF8(x, y + SHIFTS[shift_][1], text.c_str());
}

void EthDisplay::drawBar(int x, int y, int w, int h, int percent) {
  u8g2_->drawFrame(x, y, w, h);
  const int inner = (w - 4) * percent / 100;
  if (inner > 0) u8g2_->drawBox(x + 2, y + 2, inner, h - 4);
}

void EthDisplay::drawPending(int y) {
  // Un segmento che va avanti e indietro su una barra: si vede che il dispositivo è vivo.
  const int barW = 100, segW = 24, x0 = (W - barW) / 2;
  const int steps = (barW - segW) / 4;
  int pos = frame_ % (2 * steps);
  if (pos >= steps) pos = 2 * steps - pos;
  u8g2_->drawFrame(x0, y, barW, 7);
  u8g2_->drawBox(x0 + 2 + pos * 4, y + 2, segW - 4, 3);
}

void EthDisplay::draw() {
  U8G2& g = *u8g2_;
  const ScreenData& d = data_;
  g.clearBuffer();

  auto title = [&](const char* t) {
    g.setFont(u8g2_font_7x14B_tf);
    g.drawUTF8(SHIFTS[shift_][0], TITLE_Y + SHIFTS[shift_][1], t);
    g.drawHLine(0, RULE_Y + SHIFTS[shift_][1], W);
  };
  auto nameTitle = [&]() {  // il nome come titolo, scorre se è lungo
    g.setFont(u8g2_font_7x14B_tf);
    drawLine(d.name, TITLE_Y, true);
    g.drawHLine(0, RULE_Y + SHIFTS[shift_][1], W);
  };
  auto line = [&](int i, const String& t) {
    g.setFont(u8g2_font_6x10_tf);
    drawLine(t, LINE_Y0 + i * LINE_H, false);
  };
  auto centered = [&](int i, const String& t) {
    g.setFont(u8g2_font_6x10_tf);
    drawCentered(t.c_str(), LINE_Y0 + i * LINE_H);
  };
  // Numero grande centrato con l'unità in piccolo a destra.
  auto bigNumber = [&](const String& value, const char* unit, int y) {
    g.setFont(u8g2_font_logisoso16_tn);
    const int w = g.getUTF8Width(value.c_str());
    drawCentered(value.c_str(), y);
    if (unit) {
      g.setFont(u8g2_font_6x10_tf);
      g.drawUTF8(W / 2 + w / 2 + 3 + SHIFTS[shift_][0], y + SHIFTS[shift_][1], unit);
    }
  };

  switch (d.screen) {
    case Screen::NONE:
      break;
    case Screen::BOOT:
      g.setFont(u8g2_font_logisoso16_tr);
      drawCentered("PARTYBOX", 24);
      g.setFont(u8g2_font_7x14B_tf);
      drawCentered("ETILOMETRO", 42);
      g.setFont(u8g2_font_6x10_tf);
      drawCentered(("Firmware " + d.text2).c_str(), 60);
      break;
    case Screen::WIFI:
      title("WiFi...");
      line(0, d.text);
      line(1, "Tentativo " + String(d.number));
      break;
    case Screen::MQTT:
      title("Broker...");
      line(0, d.text);
      line(1, "IP " + d.text2);
      break;
    case Screen::WARMUP: {
      title("Riscaldamento");
      const int m = d.number / 60, s = d.number % 60;
      bigNumber(String(m) + ":" + (s < 10 ? "0" : "") + String(s), nullptr, 38);
      drawBar(4, 44, W - 8, 8, d.bar);
      if (d.text.length()) centered(3, d.text);
      break;
    }
    case Screen::WAIT:
      title("PARTYBOX ETH");
      line(0, "Attendo il server");
      drawPending(LINE_Y0 + LINE_H);
      break;
    case Screen::IDLE:
      title("PRONTO");
      line(0, "Passa la card");
      line(1, "sul lettore");
      if (d.text.length()) line(2, d.text);
      if (d.text2.length()) line(3, d.text2);
      break;
    case Screen::MEASURING:
      nameTitle();
      if (!d.flag) {
        // Conto alla rovescia: 3, 2, 1 grande al centro.
        g.setFont(u8g2_font_logisoso24_tn);
        drawCentered(String(d.number).c_str(), 48);
        g.setFont(u8g2_font_6x10_tf);
        drawCentered("Preparati...", 62);
      } else {
        g.setFont(u8g2_font_logisoso16_tr);
        drawCentered("SOFFIA!", 38);
        drawBar(0, 46, W, 10, d.bar2);  // si riempie in BLOW_TIME_MS
      }
      break;
    case Screen::SENT:
      nameTitle();
      centered(0, "Misura inviata");
      drawPending(LINE_Y0 + 8);
      break;
    case Screen::TIMEOUT:
      nameTitle();
      centered(0, d.text);
      drawPending(LINE_Y0 + 8);
      break;
    case Screen::RESULT: {
      nameTitle();
      g.setFont(u8g2_font_logisoso24_tn);
      const String v = String(d.mgL, 2);
      drawCentered(v.c_str(), 46);
      g.setFont(u8g2_font_6x10_tf);
      drawCentered("mg/l", 60);
      break;
    }
    case Screen::FAIL:
      if (d.name.length()) nameTitle(); else title("Misura");
      centered(0, "Misura non riuscita");
      centered(2, "Riprova");
      break;
    case Screen::NO_REPLY:
      title("Errore");
      line(0, "Nessuna risposta");
      line(1, "dal server");
      break;
  }

  if (debug_.length()) {
    g.setDrawColor(0);
    g.drawBox(0, DEBUG_Y - 7, W, 8);  // fondo pulito sotto la riga di debug
    g.setDrawColor(1);
    g.setFont(u8g2_font_5x7_tf);
    g.drawUTF8(0, DEBUG_Y, debug_.c_str());
  }
  g.sendBuffer();
}
