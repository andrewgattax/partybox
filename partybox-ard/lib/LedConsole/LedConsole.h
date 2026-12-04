#pragma once

#include <Arduino.h>
#include <StatusLed.h>

// Comandi da seriale per provare a mano uno StatusLed. Solo per test e debug: un carattere per
// comando, invio facoltativo.
//   lettera minuscola: passa a quel colore            (r → rosso)
//   lettera maiuscola: 3 lampi di quel colore, poi torna al colore attuale (R → lampi rossi)
//
//   LedConsole console(led, Serial);
//   console.printHelp();
//   loop(): console.update();   // non bloccante, tranne il comando 'd' (giro dei colori)

class LedConsole {
 public:
  LedConsole(StatusLed& led, Stream& io);

  // Legge i caratteri arrivati sul seriale ed esegue i comandi. Da chiamare dal loop().
  void update();

  void printHelp();

  // Giro di tutti i colori (stepMs ciascuno) e prova dei lampi. Bloccante: da usare in setup()
  // o col comando 'd'. Alla fine rimette il colore di prima.
  void colorSweep(unsigned long stepMs = 1500);

 private:
  StatusLed& led_;
  Stream& io_;
};
