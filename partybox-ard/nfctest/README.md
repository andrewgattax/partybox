# nfctest — prova di lettore NFC PN532, LED RGB e display OLED

Progetto PlatformIO isolato (nessun WiFi/MQTT): verifica che il Portenta H7 legga le card dal
modulo Elechouse PN532 V3 in I2C, piloti il LED RGB e il display OLED, e stampi l'UID sul seriale e
sul display. Non fa parte del firmware di A1
(`../nfcscanner/`).

## Collegamenti (connettore a 4 pin, I2C)

| Modulo | Portenta H7 |
|--------|-------------|
| VCC | `3V3` |
| GND | `GND` |
| SDA | `D11` (I2C SDA) |
| SCL | `D12` (I2C SCL) |

**Switch del modulo: canale 1 ON, canale 2 OFF** (I2C). Con entrambi OFF il modulo è in HSU
(UART) e non risponde sull'I2C. D6/D7 restano scollegati (pin "finti" per la libreria PN532).

## LED RGB (PWM)

| LED | Portenta H7 |
|-----|-------------|
| R | `D5` |
| G | `D4` |
| B | `D3` |
| comune | `GND` (catodo comune) — se è ad anodo comune va a `3V3` e `LED_COMMON_ANODE = true` in `config.h` |

Librerie condivise `../lib/StatusLed/` e `../lib/LedConsole/` (`lib_extra_dirs` in `platformio.ini`,
vedi `../lib/README.md`). Il LED respira sempre. All'avvio fa il giro dei colori e una prova dei lampi;
poi bianco in init, rosso se il PN532 non risponde, verde quando è pronto e 3 lampi verdi a ogni card.
Da seriale: lettera minuscola = colore (`r`, `g`, `b`…), maiuscola = 3 lampi di quel colore (`R`),
`d` giro dei colori, `h` aiuto. I comandi si attivano togliendo il commento a `ledConsole.update()`
nel `loop()`.

## Display OLED (SPI)

Waveshare 1.5" (SSD1327, 128×128), in SPI come esce di fabbrica (non va toccato niente sul modulo).
Libreria U8g2 (`lib_deps`).

| Display | Portenta H7 |
|---------|-------------|
| VCC | `3V3` |
| GND | `GND` |
| DIN | `D8` (MOSI) |
| CLK | `D9` (SCK) |
| CS | `D2` |
| DC | `D1` |
| RST | `D0` |

All'avvio: cornice e scacchiera (se manca una riga o una colonna, o il display è ruotato, si vede
subito), poi una schermata con il tempo di un ridisegno completo (atteso sotto i 10 ms, anche sul
seriale) e le lettere accentate. Poi mostra lo stato del lettore, le card lette e l'ultimo UID, con
uno spinner che gira finché il `loop()` è vivo. Se il display non risponde la prova continua senza.

## Configurazione

Pin e tempi stanno in `include/config.h` (ignorato da git), da creare dopo un clone:

```bash
cp include/config.example.h include/config.h
```

## Uso

```bash
export PATH="$HOME/.platformio/penv/bin:$PATH"
pio run -t upload && pio device monitor -b 115200
```

Output atteso sul seriale: `[OLED] Schermata intera inviata in N ms`, `[NFC] PN532 firmware 1.6`,
poi `[NFC] UID 04A1B2C3 (4 byte)` a ogni card.
Se compare "PN532 non trovato" (anche sul display): controlla cavi e switch. Se `[OLED] Init fallita`
o lo schermo resta nero: controlla VCC/GND e i cinque fili dell'SPI.
