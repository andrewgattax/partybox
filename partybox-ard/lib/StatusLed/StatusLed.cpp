#include "StatusLed.h"

#include <math.h>

namespace {
constexpr uint32_t WAKE_FLAG = 1;
constexpr float TWO_PI_F = 6.28318530718f;

struct Rgb {
  uint8_t r, g, b;
};

// Valori RGB dei colori. Il verde dei LED RGB domina: giallo e arancione hanno poco verde.
// Da ritoccare a occhio sul LED reale.
Rgb toRgb(LedColor color) {
  switch (color) {
    case LedColor::OFF:    return {0, 0, 0};
    case LedColor::WHITE:  return {255, 255, 255};
    case LedColor::RED:    return {255, 0, 0};
    case LedColor::ORANGE: return {255, 40, 0};
    case LedColor::YELLOW: return {255, 150, 0};
    case LedColor::GREEN:  return {0, 255, 0};
    case LedColor::CYAN:   return {0, 255, 255};
    case LedColor::BLUE:   return {0, 0, 255};
    case LedColor::VIOLET: return {150, 0, 255};
  }
  return {0, 0, 0};
}
}  // namespace

const char* ledColorName(LedColor color) {
  switch (color) {
    case LedColor::OFF:    return "spento";
    case LedColor::WHITE:  return "bianco";
    case LedColor::RED:    return "rosso";
    case LedColor::ORANGE: return "arancione";
    case LedColor::YELLOW: return "giallo";
    case LedColor::GREEN:  return "verde";
    case LedColor::CYAN:   return "ciano";
    case LedColor::BLUE:   return "blu";
    case LedColor::VIOLET: return "viola";
  }
  return "?";
}

void StatusLed::begin(const Config& config) {
  if (started_) return;
  cfg_ = config;
  if (cfg_.blinkHalfMs == 0) cfg_.blinkHalfMs = 1;
  if (cfg_.breathPeriodMs == 0) cfg_.breathPeriodMs = 1;
  if (cfg_.breathStepMs == 0) cfg_.breathStepMs = 1;
  if (cfg_.breathMinPercent > 100) cfg_.breathMinPercent = 100;
  colorSince_ = millis();
  pinMode(cfg_.pinR, OUTPUT);
  pinMode(cfg_.pinG, OUTPUT);
  pinMode(cfg_.pinB, OUTPUT);
  writeDuty(0, 0, 0);
  started_ = true;
  thread_.start(mbed::callback(this, &StatusLed::run));
}

void StatusLed::setColor(LedColor color) {
  mutex_.lock();
  const bool changed = color_ != color;
  if (changed) {
    color_ = color;
    colorSince_ = millis();  // il respiro riparte dal massimo: il cambio si vede subito
  }
  // Durante i lampi resta tutto com'è: il nuovo colore arriva alla fine (vedi run()).
  const bool visible = changed && !blinking_;
  mutex_.unlock();
  if (visible) wake();
}

void StatusLed::setColor(LedColor color, LedColor blinkColor) {
  mutex_.lock();
  color_ = color;
  blinkColor_ = blinkColor;
  blinkSince_ = millis();
  blinking_ = true;
  mutex_.unlock();
  wake();
}

LedColor StatusLed::color() {
  mutex_.lock();
  const LedColor c = color_;
  mutex_.unlock();
  return c;
}

void StatusLed::wake() {
  if (started_) flags_.set(WAKE_FLAG);
}

void StatusLed::run() {
  const unsigned long blinkTotalMs = 2UL * cfg_.blinkCount * cfg_.blinkHalfMs;

  while (true) {
    frames_ = frames_ + 1;
    mutex_.lock();
    const unsigned long now = millis();
    // Lampi finiti: si passa al colore, con il respiro che parte dal massimo.
    if (blinking_ && now - blinkSince_ >= blinkTotalMs) {
      blinking_ = false;
      colorSince_ = now;
    }
    const bool blinking = blinking_;
    const Rgb rgb = toRgb(blinking ? blinkColor_ : color_);
    const unsigned long elapsed = now - (blinking ? blinkSince_ : colorSince_);
    mutex_.unlock();

    float level;     // frazione della luminosità piena del colore
    uint32_t waitMs;
    if (blinking) {
      level = (elapsed / cfg_.blinkHalfMs) % 2 == 0 ? 1.0f : 0.0f;
      waitMs = cfg_.blinkHalfMs - elapsed % cfg_.blinkHalfMs;  // fino al prossimo fronte
    } else {
      // Respiro: coseno, parte dal massimo, a metà periodo è a breathMinPercent, poi torna su.
      const float phase = (float)(elapsed % cfg_.breathPeriodMs) / (float)cfg_.breathPeriodMs;
      const float min = cfg_.breathMinPercent / 100.0f;
      level = min + (1.0f - min) * (1.0f + cosf(TWO_PI_F * phase)) / 2.0f;
      const bool off = rgb.r == 0 && rgb.g == 0 && rgb.b == 0;
      waitMs = off ? osWaitForever : cfg_.breathStepMs;
    }

    auto duty = [level](uint8_t v) { return (uint8_t)lroundf(v * level); };
    writeDuty(duty(rgb.r), duty(rgb.g), duty(rgb.b));

    // Dorme fino al prossimo aggiornamento o finché setColor non lo sveglia.
    flags_.wait_any_for(WAKE_FLAG, rtos::Kernel::Clock::duration_u32{waitMs});
  }
}

void StatusLed::writeDuty(uint8_t r, uint8_t g, uint8_t b) {
  auto out = [this](pin_size_t pin, int& written, uint8_t v) {
    if (written == v) return;
    written = v;
    analogWrite(pin, cfg_.commonAnode ? 255 - v : v);
  };
  out(cfg_.pinR, writtenR_, r);
  out(cfg_.pinG, writtenG_, g);
  out(cfg_.pinB, writtenB_, b);
}
