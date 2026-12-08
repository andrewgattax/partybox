#pragma once

#include <NfcReader.h>

// Lettore NFC di A1 in un thread dedicato (NFC_SPECS.md §2.1, §4). Il poll del PN532 blocca chi lo
// chiama: ~100 ms a giro senza card, fino a ~1 s per un tentativo di init. Lo fa il thread, così il
// loop() resta libero per MQTT, display e seriale. Il thread chiama solo NfcReader::update() e mette
// gli eventi in una coda; card, LED, display e MQTT restano nel loop(), che prende gli eventi con
// poll(). Nessuno stato condiviso tra i due: l'UID viaggia con l'evento.
//
//   nfc::begin();                                   // in setup(): init del lettore, poi il thread
//   switch (nfc::poll()) {                          // a ogni loop(); NONE se non c'è niente di nuovo
//     case NfcReader::Event::CARD: onCard(nfc::uid()); break;
//     ...
//   }
namespace nfc {

// Init del lettore (pin e tempi da config.h) e avvio del thread. False: il lettore non risponde
// (arriva READY quando torna).
bool begin();

// Evento del lettore in attesa (NONE: nessuno). Con CARD, uid() vale fino al prossimo CARD.
NfcReader::Event poll();

const char* uid();  // UID dell'ultimo CARD preso da poll(), esadecimale maiuscolo

// Spegnimento ordinato: il thread smette di leggere, le card non generano più eventi.
void pause();

// Diagnostica per `status`: giri del thread (se non aumentano, il thread è fermo).
uint32_t frames();

// Millisecondi da quando il thread ha finito un giro. Oltre WATCHDOG_TIMEOUT_MS è bloccato (I2C…):
// le card non si leggerebbero più e il loop() non se ne accorgerebbe, quindi lo riavvia app.
unsigned long idleMs();

}  // namespace nfc
