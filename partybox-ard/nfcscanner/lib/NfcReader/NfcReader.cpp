#include "NfcReader.h"

#include <Adafruit_PN532.h>
#include <string.h>

namespace {
// La libreria copia tanti byte quanti ne dichiara la card, senza limiti: buffer abbondante.
constexpr uint8_t UID_BUFFER = 16;

void toHex(const uint8_t* bytes, uint8_t len, char* out) {
  static const char DIGITS[] = "0123456789ABCDEF";
  for (uint8_t i = 0; i < len; i++) {
    out[2 * i] = DIGITS[bytes[i] >> 4];
    out[2 * i + 1] = DIGITS[bytes[i] & 0x0F];
  }
  out[2 * len] = '\0';
}
}  // namespace

void NfcReader::begin(const Config& config) {
  cfg_ = config;
  // Il costruttore configura i pin: va creato qui, non come globale prima dell'init della scheda.
  if (!pn532_) pn532_ = new Adafruit_PN532(cfg_.irqPin, cfg_.resetPin, cfg_.wire);
  cfg_.wire->begin();
  tryInit();
}

bool NfcReader::tryInit() {
  lastInitAttempt_ = millis();
  {  // DIAGNOSTICA TEMPORANEA
    const unsigned long t = millis();
    cfg_.wire->beginTransmission((uint8_t)PN532_I2C_ADDRESS);
    const uint8_t r = cfg_.wire->endTransmission();
    Serial.print("[NFC] sonda I2C 0x24: risultato ");
    Serial.print(r);
    Serial.print(" in ");
    Serial.print(millis() - t);
    Serial.println(" ms");
  }
  pn532_->begin();
  const uint32_t version = pn532_->getFirmwareVersion();
  if (version == 0) {
    ready_ = false;
    Serial.print("[NFC] PN532 non risponde (tentativo di ");
    Serial.print(millis() - lastInitAttempt_);
    Serial.println(" ms): controlla cavi (SDA=D11, SCL=D12) e switch (1 ON, 2 OFF)");
    return false;
  }
  firmware_ = version;
  pn532_->SAMConfig();  // lettura normale
  // Ogni ricerca di card finisce da sola (vedi Config::activationRetries).
  if (!setActivationRetries()) {
    Serial.println("[NFC] Impostazione dei tentativi di attivazione fallita");
  }
  ready_ = true;
  reportedLost_ = false;
  lastHealthCheck_ = millis();
  Serial.print("[NFC] PN5");
  Serial.print((version >> 24) & 0xFF, HEX);
  Serial.print(" firmware ");
  Serial.print((version >> 16) & 0xFF);
  Serial.print('.');
  Serial.println((version >> 8) & 0xFF);
  return true;
}

// Come Adafruit_PN532::setPassiveActivationRetries(), che però NON legge la risposta del PN532: in
// I2C la risposta resta in attesa e il comando successivo legge quella al posto del proprio ACK, così
// tutte le risposte da lì in poi sono sfasate di uno (getFirmwareVersion fallisce → "non trovato").
bool NfcReader::setActivationRetries() {
  uint8_t cmd[] = {
      PN532_COMMAND_RFCONFIGURATION,
      5,                       // config item 5: MaxRetries
      0xFF,                    // MxRtyATR (default)
      0x01,                    // MxRtyPSL (default)
      cfg_.activationRetries,  // MxRtyPassiveActivation
  };
  if (!pn532_->sendCommandCheckAck(cmd, sizeof cmd)) return false;  // aspetta ACK e risposta pronta
  // Legge e scarta la risposta (byte di stato + frame D5 33, 10 byte in tutto).
  cfg_.wire->requestFrom((uint8_t)PN532_I2C_ADDRESS, (uint8_t)10);
  while (cfg_.wire->available()) cfg_.wire->read();
  return true;
}

NfcReader::Event NfcReader::update() {
  const unsigned long now = millis();

  if (!ready_) {
    if (!reportedLost_) {
      reportedLost_ = true;
      return Event::LOST;
    }
    if (now - lastInitAttempt_ >= cfg_.retryMs && tryInit()) return Event::READY;
    return Event::NONE;
  }

  uint8_t buf[UID_BUFFER];
  uint8_t len = 0;
  stats_.polls++;
  const unsigned long pollStart = millis();
  const bool found = pn532_->readPassiveTargetID(PN532_MIFARE_ISO14443A, buf, &len, cfg_.pollTimeoutMs);
  if (!found && millis() - pollStart >= cfg_.pollTimeoutMs) stats_.timeouts++;
  if (!found) {
    // Nessuna card: ogni tanto controlla che il lettore risponda ancora (cavo staccato…).
    if (now - lastHealthCheck_ >= cfg_.healthCheckMs) {
      lastHealthCheck_ = now;
      if (pn532_->getFirmwareVersion() == 0) {
        Serial.println("[NFC] Il PN532 non risponde più");
        ready_ = false;
        reportedLost_ = true;
        lastInitAttempt_ = now;
        return Event::LOST;
      }
      pn532_->SAMConfig();
      setActivationRetries();
    }
    return Event::NONE;
  }
  lastHealthCheck_ = millis();

  if (len != 4 && len != 7 && len != 10) {
    Serial.print("[NFC] Card con UID di ");
    Serial.print(len);
    Serial.println(" byte: ignorata");
    return Event::NONE;
  }

  char hex[21];
  toHex(buf, len, hex);
  const unsigned long seen = millis();

  // Card appoggiata: il lettore la rivede a ogni poll. Stessa card = scan nuovo solo dopo
  // debounceMs senza vederla (NFC_SPECS.md §2.1).
  const bool sameCard = seenAny_ && strcmp(hex, seenHex_) == 0;
  const bool stillThere = sameCard && seen - seenAt_ < cfg_.debounceMs;
  strcpy(seenHex_, hex);
  seenAt_ = seen;
  seenAny_ = true;
  if (stillThere) return Event::NONE;

  strcpy(uidHex_, hex);
  uidLen_ = len;
  stats_.cards++;
  return Event::CARD;
}
