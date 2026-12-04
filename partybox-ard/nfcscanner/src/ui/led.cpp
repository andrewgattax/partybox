#include "led.h"

#include "config.h"

namespace ui_led {

namespace {
StatusLed led;
}

LedColor colorOf(LocalState state) {
  switch (state) {
    case LocalState::BOOT: return LedColor::WHITE;
    case LocalState::WIFI_CONNECTING: return LedColor::RED;
    case LocalState::MQTT_CONNECTING: return LedColor::ORANGE;
    case LocalState::WAITING_STATUS: return LedColor::CYAN;
    case LocalState::IDLE: return LedColor::GREEN;
    case LocalState::SIGNUP: return LedColor::BLUE;
    case LocalState::BUSY: return LedColor::YELLOW;
  }
  return LedColor::OFF;
}

void begin() {
  StatusLed::Config cfg{LED_PIN_R, LED_PIN_G, LED_PIN_B};
  cfg.commonAnode = LED_COMMON_ANODE;
  cfg.blinkHalfMs = BLINK_FAST_MS;
  cfg.breathPeriodMs = BREATH_PERIOD_MS;
  cfg.breathMinPercent = BREATH_MIN_PERCENT;
  led.begin(cfg);
  led.setColor(LedColor::WHITE);
}

void showState(LocalState state) {
  led.setColor(colorOf(state));
}

void showOutcome(LocalState state, LedColor color) {
  led.setColor(colorOf(state), color);
}

LedColor currentColor() {
  return led.color();
}

uint32_t frames() {
  return led.frames();
}

void showOff() {
  led.setColor(LedColor::WHITE);
}

}  // namespace ui_led
