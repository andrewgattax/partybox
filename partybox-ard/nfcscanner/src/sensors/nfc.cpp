#include "nfc.h"

#include <mbed.h>
#include <rtos.h>
#include <string.h>

#include "config.h"

namespace nfc {

namespace {

constexpr uint32_t QUEUE_SIZE = 8;  // eventi in attesa del loop(), che li prende a ogni giro
constexpr unsigned long IDLE_SLEEP_MS = 100;  // senza lettore o in pausa: dorme invece di girare a vuoto

// Messaggio dal thread al loop(): l'evento e, per CARD, l'UID (copiato: nessuno stato condiviso).
struct Message {
  NfcReader::Event event = NfcReader::Event::NONE;
  char uid[21] = {0};
};

NfcReader reader;
rtos::Mail<Message, QUEUE_SIZE> queue_;

// Priorità Normal, come il loop(): il poll dorme quasi sempre (delay(10) dentro la libreria del
// PN532) e non deve fare concorrenza al thread "readSocket" del WiFi (vedi StatusLed.h).
// Stack di default di mbed: il poll da solo ne usa ~1 KB, init e log (I2C e USB) qualcosa in più.
rtos::Thread thread_{osPriorityNormal, 4096, nullptr, "NfcReader"};

char uid_[21] = {0};  // solo loop(): UID dell'ultimo CARD preso da poll()
volatile bool paused_ = false;          // loop() scrive, thread legge
volatile uint32_t frames_ = 0;          // solo thread scrive
volatile unsigned long lastDoneAt_ = 0;  // solo thread scrive

void sleepMs(unsigned long ms) {
  rtos::ThisThread::sleep_for(rtos::Kernel::Clock::duration_u32{ms});
}

void run() {
  while (true) {
    // In pausa, o senza lettore (update() tornerebbe subito: il prossimo tentativo di init lo decide
    // NfcReader ogni retryMs), il thread dorme invece di girare a vuoto.
    if (paused_) {
      sleepMs(IDLE_SLEEP_MS);
      continue;
    }
    if (!reader.ready()) sleepMs(IDLE_SLEEP_MS);

    const NfcReader::Event event = reader.update();
    lastDoneAt_ = millis();
    frames_ = frames_ + 1;
    if (event == NfcReader::Event::NONE) continue;

    Message* m = queue_.try_alloc();
    if (!m) {  // il loop() non svuota da troppo: resta il log
      Serial.println("[NFC] Coda degli eventi piena: evento del lettore perso");
      continue;
    }
    m->event = event;
    if (event == NfcReader::Event::CARD) strcpy(m->uid, reader.uid());
    queue_.put(m);
  }
}

}  // namespace

bool begin() {
  NfcReader::Config ncfg{NFC_PIN_IRQ_UNUSED, NFC_PIN_RESET_UNUSED};
  ncfg.pollTimeoutMs = NFC_POLL_TIMEOUT_MS;
  ncfg.debounceMs = SCAN_DEBOUNCE_MS;
  ncfg.retryMs = RETRY_DELAY_MS;
  reader.begin(ncfg);
  lastDoneAt_ = millis();
  thread_.start(mbed::callback(run));
  return reader.ready();
}

NfcReader::Event poll() {
  Message* m = queue_.try_get();
  if (!m) return NfcReader::Event::NONE;
  const NfcReader::Event event = m->event;
  if (event == NfcReader::Event::CARD) strcpy(uid_, m->uid);
  queue_.free(m);
  return event;
}

const char* uid() {
  return uid_;
}

void pause() {
  paused_ = true;
}

uint32_t frames() {
  return frames_;
}

unsigned long idleMs() {
  // Prima il timbro e poi l'orologio: il thread può aggiornare lastDoneAt_ tra le due letture, e un
  // timbro più nuovo dell'orologio renderebbe la differenza negativa (cioè, unsigned, enorme).
  const unsigned long last = lastDoneAt_;
  const unsigned long d = millis() - last;
  return d > 0x80000000UL ? 0 : d;  // un orologio tornato indietro non è un blocco
}

}  // namespace nfc
