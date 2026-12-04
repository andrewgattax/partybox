#pragma once

#include <Arduino.h>
#include <mbed.h>
#include <rtos.h>

// LED RGB di stato in PWM (8 bit per canale). Il LED "respira" sempre: oscilla dolcemente tra il
// 100% e breathMinPercent della luminosità del colore. Animazioni su un thread dedicato, che continua
// anche quando il loop() è bloccato (WiFi.begin, connessione MQTT).
//
//   led.setColor(LedColor::GREEN);                  // passa al verde
//   led.setColor(LedColor::GREEN, LedColor::RED);   // 3 lampi rossi, poi verde
//
// I pin non sono qui: li passa chi usa la libreria (dal config.h del progetto) con Config.

enum class LedColor : uint8_t {
  OFF,
  WHITE,
  RED,
  ORANGE,
  YELLOW,
  GREEN,
  CYAN,
  BLUE,
  VIOLET,
};

const char* ledColorName(LedColor color);  // "rosso", "verde"… per i log

class StatusLed {
 public:
  struct Config {
    pin_size_t pinR, pinG, pinB;        // pin PWM
    bool commonAnode = false;           // true: anodo comune, logica invertita
    unsigned long blinkHalfMs = 125;    // mezzo periodo dei lampi (BLINK_FAST_MS)
    uint8_t blinkCount = 3;             // lampi prima di passare al nuovo colore
    unsigned long breathPeriodMs = 2000;  // periodo del respiro (massimo → minimo → massimo)
    uint8_t breathMinPercent = 60;      // minimo del respiro, in % della luminosità del colore
    unsigned long breathStepMs = 20;    // passo di aggiornamento del respiro (~50 Hz)
  };

  // Configura i pin e avvia il thread. Da chiamare una volta in setup(). Parte spento.
  void begin(const Config& config);

  // Passa al colore. Se è già quello attuale non succede nulla (il respiro non riparte).
  // Durante dei lampi non li interrompe: cambia solo il colore a cui si arriva dopo. Così l'ordine
  // in cui arrivano status ed esiti dal BE non conta (PROJECT_SPECS §4.2).
  void setColor(LedColor color);

  // blinkCount lampi di blinkColor (a blinkHalfMs), poi passa a color. Una nuova chiamata durante
  // i lampi li sostituisce.
  void setColor(LedColor color, LedColor blinkColor);

  LedColor color();

  // Giri fatti dal thread del LED (diagnostica: se non aumenta, il thread non gira e il LED è fermo).
  uint32_t frames() const { return frames_; }

 private:
  void run();
  void writeDuty(uint8_t r, uint8_t g, uint8_t b);
  void wake();

  Config cfg_{};
  // Priorità SOPRA Normal: con un socket TCP aperto il thread "readSocket" del core (priorità Normal)
  // non dorme mai (recv non bloccante + yield in un ciclo), e yield() cede la CPU solo a thread di pari
  // priorità. Un thread del LED a BelowNormal resterebbe fermo per sempre sull'ultimo colore scritto.
  // Il thread del LED dorme quasi sempre (si sveglia ogni 20 ms per pochi µs): non toglie CPU a nessuno.
  rtos::Thread thread_{osPriorityAboveNormal, 2048, nullptr, "StatusLed"};
  rtos::Mutex mutex_;
  rtos::EventFlags flags_;

  // Protetti da mutex_
  LedColor color_ = LedColor::OFF;
  unsigned long colorSince_ = 0;
  bool blinking_ = false;
  LedColor blinkColor_ = LedColor::OFF;
  unsigned long blinkSince_ = 0;

  // Solo thread del LED: ultimo duty scritto, per non riscrivere i pin se non cambia
  int writtenR_ = -1, writtenG_ = -1, writtenB_ = -1;
  bool started_ = false;
  volatile uint32_t frames_ = 0;
};
