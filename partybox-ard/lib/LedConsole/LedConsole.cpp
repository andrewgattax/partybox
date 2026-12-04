#include "LedConsole.h"

#include <ctype.h>

namespace {
struct Key {
  char key;
  LedColor color;
};

constexpr Key KEYS[] = {
    {'r', LedColor::RED},   {'o', LedColor::ORANGE}, {'y', LedColor::YELLOW},
    {'g', LedColor::GREEN}, {'c', LedColor::CYAN},   {'b', LedColor::BLUE},
    {'v', LedColor::VIOLET}, {'w', LedColor::WHITE}, {'x', LedColor::OFF},
};

bool findColor(char key, LedColor& out) {
  for (const auto& k : KEYS) {
    if (k.key == key) {
      out = k.color;
      return true;
    }
  }
  return false;
}
}  // namespace

LedConsole::LedConsole(StatusLed& led, Stream& io) : led_(led), io_(io) {}

void LedConsole::printHelp() {
  io_.println(F("Comandi LED:"));
  io_.println(F("  colore:     r rosso · o arancione · y giallo · g verde · c ciano · b blu · v viola · w bianco · x spento"));
  io_.println(F("  lampi:      stessa lettera MAIUSCOLA (es. R): 3 lampi di quel colore, poi il colore attuale"));
  io_.println(F("  altro:      d giro dei colori · h aiuto"));
}

void LedConsole::update() {
  while (io_.available()) {
    const char ch = io_.read();
    LedColor color;

    if (findColor(ch, color)) {
      led_.setColor(color);
      io_.print(F("[LED] colore "));
      io_.println(ledColorName(color));
    } else if (isupper(ch) && findColor(tolower(ch), color)) {
      led_.setColor(led_.color(), color);
      io_.print(F("[LED] lampi "));
      io_.print(ledColorName(color));
      io_.print(F(", poi "));
      io_.println(ledColorName(led_.color()));
    } else if (ch == 'd') {
      colorSweep();
    } else if (ch == 'h') {
      printHelp();
    }
    // invio, spazi e caratteri sconosciuti: ignorati
  }
}

void LedConsole::colorSweep(unsigned long stepMs) {
  const LedColor before = led_.color();

  io_.println(F("[LED] Giro dei colori"));
  for (const auto& k : KEYS) {
    if (k.color == LedColor::OFF) continue;
    io_.print(F("[LED]   "));
    io_.println(ledColorName(k.color));
    led_.setColor(k.color);
    delay(stepMs);
  }
  io_.println(F("[LED]   lampi rossi, poi verde"));
  led_.setColor(LedColor::GREEN, LedColor::RED);
  delay(stepMs + 1000);

  led_.setColor(before);
}
