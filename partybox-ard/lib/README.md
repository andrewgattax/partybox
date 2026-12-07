# Librerie condivise dei firmware

Usate dai progetti PlatformIO di `partybox-ard/` con, nel loro `platformio.ini`:

```ini
lib_extra_dirs = ../lib
```

Poi basta `#include <StatusLed.h>` (PlatformIO le trova da sé). Le librerie **non contengono pin
né tempi**: li passa il progetto, presi dal suo `include/config.h`.

| Libreria | Cosa fa |
|----------|---------|
| `StatusLed/` | LED RGB di stato in PWM (8 bit per canale), sempre in **respiro** (oscilla tra il 100% e il 60% del colore). Colori dall'enum `LedColor`. Una sola funzione: `setColor(colore)` cambia colore, `setColor(colore, coloreLampi)` fa 3 lampi veloci di `coloreLampi` e poi passa a `colore`. Animazioni su un `rtos::Thread`: continuano anche con il `loop()` bloccato |
| `NetLink/` | `WifiLink` (un tentativo di connessione WiFi, bloccante con timeout; RSSI, IP, MAC) e `MqttLink` (Last Will `{"online": false}` retained, connessione, iscrizioni passate dal progetto, presenza, publish, `poll()`, spegnimento ordinato). Nessun retry interno: decide il firmware quando riprovare. Dipende da `ArduinoMqttClient` |
| `HwWatchdog/` | Watchdog hardware di mbed: `hw_watchdog::start(ms)` e `hw_watchdog::kick()` |
| `LedConsole/` | Comandi da seriale (un carattere) per provare uno `StatusLed` a mano, più il giro dei colori. Solo test e debug |

Esempio:

```cpp
#include <StatusLed.h>
#include "config.h"

StatusLed led;

void setup() {
  StatusLed::Config cfg{LED_PIN_R, LED_PIN_G, LED_PIN_B};
  cfg.commonAnode      = LED_COMMON_ANODE;
  cfg.blinkHalfMs      = BLINK_FAST_MS;
  cfg.breathPeriodMs   = BREATH_PERIOD_MS;
  cfg.breathMinPercent = BREATH_MIN_PERCENT;
  led.begin(cfg);

  led.setColor(LedColor::GREEN);                  // verde
  led.setColor(LedColor::GREEN, LedColor::RED);   // 3 lampi rossi, poi verde
}
```
