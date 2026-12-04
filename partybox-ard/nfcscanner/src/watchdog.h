#pragma once

#include <mbed.h>

// Watchdog hardware (NFC_SPECS.md §6.1): se il loop() non lo rinfresca entro WATCHDOG_TIMEOUT_MS,
// la scheda si riavvia. Va rinfrescato anche subito prima e dopo le chiamate bloccanti (WiFi, broker).
namespace watchdog {

inline void start(uint32_t timeoutMs) {
  mbed::Watchdog& wd = mbed::Watchdog::get_instance();
  const uint32_t max = wd.get_max_timeout();
  wd.start(timeoutMs < max ? timeoutMs : max);
}

inline void kick() {
  mbed::Watchdog::get_instance().kick();
}

}  // namespace watchdog
