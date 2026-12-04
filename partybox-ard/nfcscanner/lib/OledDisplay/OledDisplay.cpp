#include "OledDisplay.h"

#include <SPI.h>
#include <U8g2lib.h>

namespace {
constexpr int W = 128;
constexpr int TITLE_Y = 14;
constexpr int LINE_Y0 = 34;      // prima riga sotto il titolo
constexpr int LINE_H = 14;
constexpr int DEBUG_Y = 126;

// Spostamenti dell'anti burn-in (pixel): il contenuto gira su queste posizioni.
constexpr int8_t SHIFTS[][2] = {{0, 0}, {2, 1}, {1, 2}, {-1, 1}, {1, -1}};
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
    case Screen::SIGNUP: case Screen::REGISTERED: case Screen::CANCELLED: case Screen::MEASURING:
    case Screen::RESULT: case Screen::MEASURE_FAIL: case Screen::BUSY:
      return true;
    default:
      return false;
  }
}
}  // namespace

const char* screenCode(Screen s) {
  switch (s) {
    case Screen::NONE: return "-";
    case Screen::BOOT: return "S-BOOT";
    case Screen::WIFI: return "S-WIFI";
    case Screen::MQTT: return "S-MQTT";
    case Screen::WAIT: return "S-WAIT";
    case Screen::IDLE: return "S-IDLE";
    case Screen::READING: return "S-READING";
    case Screen::SIGNUP: return "S-SIGNUP";
    case Screen::REGISTERED: return "S-REGISTERED";
    case Screen::CANCELLED: return "S-CANCELLED";
    case Screen::MEASURING: return "S-MEASURING";
    case Screen::RESULT: return "S-RESULT";
    case Screen::UNKNOWN: return "S-UNKNOWN";
    case Screen::ALREADY: return "S-ALREADY";
    case Screen::EXPIRED: return "S-EXPIRED";
    case Screen::MEASURE_FAIL: return "S-MEASURE-FAIL";
    case Screen::SERVER_ERR: return "S-SERVER-ERR";
    case Screen::BUSY: return "S-BUSY";
    case Screen::NO_REPLY: return "S-NO-REPLY";
    case Screen::OFFLINE: return "S-OFFLINE";
    case Screen::NFC_ERR: return "S-NFC-ERR";
    case Screen::NOT_READY: return "S-NOT-READY";
    case Screen::OFF: return "S-OFF";
  }
  return "?";
}

bool OledDisplay::begin(const Config& config) {
  cfg_ = config;
  if (!u8g2_) {
    u8g2_ = new U8G2_SSD1327_WS_128X128_F_4W_HW_SPI(U8G2_R0, cfg_.pinCs, cfg_.pinDc, cfg_.pinRst);
  }
  u8g2_->setBusClock(cfg_.spiHz);
  ok_ = u8g2_->begin();
  if (!ok_) {
    Serial.println("[UI] Init del display fallita: continuo senza");
    return false;
  }
  u8g2_->setContrast(cfg_.contrast);
  u8g2_->enableUTF8Print();
  lastEvent_ = millis();
  return true;
}

void OledDisplay::show(const ScreenData& in) {
  ScreenData data = in;
  data.name = latin1Only(in.name);
  data.text = latin1Only(in.text);
  data.text2 = latin1Only(in.text2);
  if (data == data_) return;

  const bool screenChanged = data.screen != data_.screen;
  const bool nameChanged = data.name != data_.name;
  data_ = data;
  if (screenChanged || nameChanged) {
    scrollX_ = 0;
    scrollPaused_ = true;
    scrollAt_ = millis();
  }
  if (screenChanged) wake();
  dirty_ = true;
}

void OledDisplay::setDebugLine(const String& line) {
  const String l = latin1Only(line);
  if (l == debug_) return;
  debug_ = l;
  dirty_ = true;
}

void OledDisplay::wake() {
  lastEvent_ = millis();
  if (dimmed_ || shift_ != 0) {
    dimmed_ = false;
    shift_ = 0;
    if (ok_) u8g2_->setContrast(cfg_.contrast);
    dirty_ = true;
  }
}

bool OledDisplay::animated() const {
  return data_.screen == Screen::WAIT || data_.screen == Screen::READING || data_.screen == Screen::MEASURING;
}

int OledDisplay::nameWidth() {
  u8g2_->setFont(u8g2_font_7x14B_tf);
  return u8g2_->getUTF8Width(data_.name.c_str());
}

void OledDisplay::update() {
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
        scrollX_ += 2;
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

  if (dirty_) {
    dirty_ = false;
    draw();
  }
}

// ---- Disegno ----

void OledDisplay::drawCentered(const char* text, int y) {
  const int w = u8g2_->getUTF8Width(text);
  u8g2_->drawUTF8((W - w) / 2 + SHIFTS[shift_][0], y + SHIFTS[shift_][1], text);
}

void OledDisplay::drawLine(const String& text, int y, bool scroll) {
  const int x = (scroll ? -scrollX_ : 0) + SHIFTS[shift_][0];
  u8g2_->drawUTF8(x, y + SHIFTS[shift_][1], text.c_str());
}

void OledDisplay::drawPending(int y) {
  // Un segmento che va avanti e indietro su una barra: si vede che il dispositivo è vivo.
  const int barW = 100, segW = 24, x0 = (W - barW) / 2;
  const int steps = (barW - segW) / 4;
  int pos = frame_ % (2 * steps);
  if (pos >= steps) pos = 2 * steps - pos;
  u8g2_->drawFrame(x0, y, barW, 8);
  u8g2_->drawBox(x0 + 2 + pos * 4, y + 2, segW - 4, 4);
}

void OledDisplay::draw() {
  U8G2& g = *u8g2_;
  const ScreenData& d = data_;
  g.clearBuffer();

  auto title = [&](const char* t) {
    g.setFont(u8g2_font_7x14B_tf);
    g.drawUTF8(SHIFTS[shift_][0], TITLE_Y + SHIFTS[shift_][1], t);
    g.drawHLine(0, 18 + SHIFTS[shift_][1], W);
  };
  auto nameTitle = [&]() {  // il nome come titolo, scorre se è lungo
    g.setFont(u8g2_font_7x14B_tf);
    drawLine(d.name, TITLE_Y, true);
    g.drawHLine(0, 18 + SHIFTS[shift_][1], W);
  };
  auto line = [&](int i, const String& t) {
    g.setFont(u8g2_font_6x12_tf);
    drawLine(t, LINE_Y0 + i * LINE_H, false);
  };
  auto big = [&](int i, const char* t) {  // riga grande centrata
    g.setFont(u8g2_font_7x14B_tf);
    drawCentered(t, LINE_Y0 + i * LINE_H);
  };

  switch (d.screen) {
    case Screen::NONE:
      break;
    case Screen::BOOT:
      g.setFont(u8g2_font_logisoso16_tr);
      drawCentered("PARTYBOX", 40);
      g.setFont(u8g2_font_7x14B_tf);
      drawCentered("NFC", 60);
      g.setFont(u8g2_font_6x12_tf);
      drawCentered(("Firmware " + d.text2).c_str(), 90);
      break;
    case Screen::WIFI:
      title("WiFi...");
      line(0, d.text);
      line(1, "Tentativo " + String(d.number));
      if (d.text2.length() && !d.text2.startsWith("FF:FF")) {
        line(3, "MAC");
        line(4, d.text2);
      }
      break;
    case Screen::MQTT:
      title("Broker...");
      line(0, d.text);
      line(1, "IP " + d.text2);
      break;
    case Screen::WAIT:
      title("PARTYBOX NFC");
      line(0, "Attendo il server");
      drawPending(LINE_Y0 + LINE_H);
      break;
    case Screen::IDLE:
      title("PRONTO");
      big(1, "Avvicina");
      big(2, "la card");
      g.setFont(u8g2_font_6x12_tf);
      line(4, "WiFi ok  Broker ok");
      if (d.text.length()) line(5, "Ultimo: " + d.text);
      break;
    case Screen::READING:
      title("Card letta");
      drawPending(LINE_Y0);
      if (d.text.length()) line(2, d.text);
      break;
    case Screen::SIGNUP: {
      title("REGISTRAZIONE");
      g.setFont(u8g2_font_7x14B_tf);
      drawLine(d.name, LINE_Y0 + 2, true);
      line(2, "Avvicina la card");
      g.setFont(u8g2_font_logisoso24_tn);
      const String secs = String(d.number);
      drawCentered(secs.c_str(), 112);
      g.setFont(u8g2_font_6x12_tf);
      g.setFont(u8g2_font_logisoso24_tn);
      const int secsW = g.getUTF8Width(secs.c_str());
      g.setFont(u8g2_font_6x12_tf);
      g.drawUTF8(W / 2 + secsW / 2 + 3 + SHIFTS[shift_][0], 112 + SHIFTS[shift_][1], "s");
      break;
    }
    case Screen::REGISTERED:
      title("REGISTRATO!");
      g.setFont(u8g2_font_7x14B_tf);
      drawLine(d.name, LINE_Y0 + 2, true);
      break;
    case Screen::CANCELLED:
      title("Registrazione");
      line(0, "annullata");
      if (d.name.length()) {
        g.setFont(u8g2_font_7x14B_tf);
        drawLine(d.name, LINE_Y0 + 2 * LINE_H + 2, true);
      }
      break;
    case Screen::MEASURING:
      nameTitle();
      line(0, "Misura in corso");
      drawPending(LINE_Y0 + 8);
      line(3, "Soffia nel sensore");
      break;
    case Screen::RESULT: {
      nameTitle();
      g.setFont(u8g2_font_logisoso24_tn);
      const String v = String(d.mgL, 2);
      drawCentered(v.c_str(), 62);
      g.setFont(u8g2_font_7x14B_tf);
      drawCentered("mg/l", 80);
      if (d.number > 0) {
        g.setFont(u8g2_font_6x12_tf);
        drawCentered(("#" + String(d.number) + " in classifica").c_str(), 104);
      }
      break;
    }
    case Screen::UNKNOWN:
      title("Card sconosciuta");
      line(0, "Card non registrata");
      line(1, "Registrati in cassa");
      line(3, d.text);
      break;
    case Screen::ALREADY:
      title("Errore");
      line(0, "Card già registrata");
      break;
    case Screen::EXPIRED:
      title("Tempo scaduto");
      line(0, "Registrazione");
      line(1, "annullata");
      break;
    case Screen::MEASURE_FAIL:
      if (d.name.length()) nameTitle(); else title("Misura");
      line(0, "Misura non riuscita");
      line(1, "Riprova");
      break;
    case Screen::SERVER_ERR:
      title("Errore");
      line(0, "Errore del server");
      break;
    case Screen::BUSY:
      title("Attendi");
      line(0, "Misura in corso");
      if (d.name.length()) {
        g.setFont(u8g2_font_7x14B_tf);
        drawLine(d.name, LINE_Y0 + LINE_H + 2, true);
      }
      break;
    case Screen::NO_REPLY:
      title("Errore");
      line(0, "Nessuna risposta");
      line(1, "dal server");
      break;
    case Screen::OFFLINE:
      title("Non connesso");
      line(0, "Card ignorata");
      break;
    case Screen::NFC_ERR:
      title("Lettore NFC");
      line(0, "non trovato");
      line(2, "SDA=D11 SCL=D12");
      line(3, "switch 1 ON, 2 OFF");
      break;
    case Screen::NOT_READY:
      title("Attendi");
      line(0, "Sensore in");
      line(1, "riscaldamento");
      line(2, "Riprova tra poco");
      break;
    case Screen::OFF:
      g.setFont(u8g2_font_logisoso16_tr);
      drawCentered("Spento", 70);
      break;
  }

  if (debug_.length()) {
    g.setDrawColor(0);
    g.drawBox(0, DEBUG_Y - 8, W, 10);  // fondo pulito sotto la riga di debug
    g.setDrawColor(1);
    g.setFont(u8g2_font_5x7_tf);
    g.drawUTF8(0, DEBUG_Y, debug_.c_str());
  }
  g.sendBuffer();
}
