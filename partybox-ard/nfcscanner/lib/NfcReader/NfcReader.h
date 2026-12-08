#pragma once

#include <Arduino.h>
#include <Wire.h>

class Adafruit_PN532;

// Lettore NFC PN532 (Elechouse V3) in I2C per A1 (NFC_SPECS.md §2.1, §6.3).
// Gestisce init con nuovi tentativi, polling con timeout breve, UID in esadecimale maiuscolo,
// card lasciata appoggiata e debounce, controllo periodico che il lettore risponda ancora.
// Non conosce MQTT né display: dice solo cosa è successo (Event).
//
//   reader.begin(cfg);
//   loop(): switch (reader.update()) { case NfcReader::Event::CARD: use(reader.uid()); ... }

class NfcReader {
 public:
  struct Config {
    pin_size_t irqPin;                    // non collegato: serve solo al costruttore della libreria
    pin_size_t resetPin;                  // non collegato, idem (mai pin usati da altro)
    TwoWire* wire = &Wire;
    unsigned long pollTimeoutMs = 100;    // attesa massima di una card a ogni poll (blocca il chiamante)
    unsigned long debounceMs = 3000;      // stessa card di nuovo valida dopo questo tempo senza vederla
    unsigned long retryMs = 5000;         // tra due tentativi di init
    unsigned long healthCheckMs = 10000;  // ogni quanto, senza card, verificare che il PN532 risponda
    // Tentativi di attivazione di una card per ogni poll (MxRtyPassiveActivation). Il default del PN532
    // (0xFF) ritenta all'infinito: il comando resterebbe in corso oltre pollTimeoutMs e il poll
    // successivo si mescolerebbe con la sua risposta (letture "a caso"). Con pochi tentativi ogni
    // comando finisce da solo, con o senza card, ben prima di pollTimeoutMs.
    uint8_t activationRetries = 5;
  };

  // Diagnostica: polls = poll fatti, timeouts = poll arrivati a pollTimeoutMs (il comando era ancora in
  // corso nel PN532: con activationRetries giusto restano a 0), cards = card nuove.
  struct Stats {
    unsigned long polls = 0;
    unsigned long timeouts = 0;
    unsigned long cards = 0;
  };

  enum class Event : uint8_t {
    NONE,
    READY,  // init riuscita (anche dopo un errore)
    LOST,   // init fallita, o il lettore non risponde più: si riprova ogni retryMs
    CARD,   // card nuova: uid() e uidLength() valgono fino al prossimo CARD
  };

  // Configura e fa il primo tentativo di init (bloccante, ~1 s se il lettore non risponde).
  void begin(const Config& config);

  // Un poll. Blocca al massimo pollTimeoutMs (o ~1 s durante un tentativo di init): nel firmware di A1
  // lo chiama il thread di src/sensors/nfc, non il loop().
  Event update();

  bool ready() const { return ready_; }
  const char* uid() const { return uidHex_; }  // es. "04A1B2C3D4E5F6"
  uint8_t uidLength() const { return uidLen_; }  // 4, 7 o 10
  uint32_t firmwareVersion() const { return firmware_; }  // 0 se mai trovato
  const Stats& stats() const { return stats_; }

 private:
  bool tryInit();
  bool setActivationRetries();

  Config cfg_{};
  Adafruit_PN532* pn532_ = nullptr;
  bool ready_ = false;
  bool reportedLost_ = false;
  uint32_t firmware_ = 0;
  unsigned long lastInitAttempt_ = 0;
  unsigned long lastHealthCheck_ = 0;

  char uidHex_[21] = {0};      // fino a 10 byte → 20 caratteri
  uint8_t uidLen_ = 0;
  char seenHex_[21] = {0};     // ultima card vista dal lettore (anche se ignorata)
  unsigned long seenAt_ = 0;   // ultima volta che è stata vista
  bool seenAny_ = false;
  Stats stats_;
};
