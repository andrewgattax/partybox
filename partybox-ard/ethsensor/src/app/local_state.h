#pragma once

#include <stdint.h>

// Stati locali di A2 (PROJECT_SPECS.md §4.4, ETH_SPECS.md §4).
enum class LocalState : uint8_t {
  BOOT,
  WIFI_CONNECTING,
  MQTT_CONNECTING,
  WAITING_STATUS,
  WARMUP,
  IDLE,
  MEASURING,
};

inline const char* localStateName(LocalState s) {
  switch (s) {
    case LocalState::BOOT: return "BOOT";
    case LocalState::WIFI_CONNECTING: return "WIFI_CONNECTING";
    case LocalState::MQTT_CONNECTING: return "MQTT_CONNECTING";
    case LocalState::WAITING_STATUS: return "WAITING_STATUS";
    case LocalState::WARMUP: return "WARMUP";
    case LocalState::IDLE: return "IDLE";
    case LocalState::MEASURING: return "MEASURING";
  }
  return "?";
}
