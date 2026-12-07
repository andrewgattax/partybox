#pragma once

#include <mbed.h>

// Watchdog hardware: se il loop() non lo rinfresca entro il timeout, la scheda si riavvia.
// Va rinfrescato anche subito prima e dopo le chiamate bloccanti (WiFi, broker).
//
//   hw_watchdog::start(WATCHDOG_TIMEOUT_MS);   // in setup()
//   hw_watchdog::kick();                       // a ogni loop()
namespace hw_watchdog {

inline void start(uint32_t timeoutMs) {
  mbed::Watchdog& wd = mbed::Watchdog::get_instance();
  const uint32_t max = wd.get_max_timeout();
  wd.start(timeoutMs < max ? timeoutMs : max);
}

inline void kick() {
  mbed::Watchdog::get_instance().kick();
}

}  // namespace hw_watchdog
