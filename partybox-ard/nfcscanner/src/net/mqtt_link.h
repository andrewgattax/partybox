#pragma once

#include <Arduino.h>

// MQTT di A1 (NFC_SPECS.md §5, PROJECT_SPECS.md §4.3 e §5): Last Will, iscrizioni, presenza,
// publish. Nessun retry interno: decide l'app quando riprovare.
namespace mqtt_link {

using MessageHandler = void (*)(const String& topic, const String& payload);

// Da chiamare una volta in setup().
void begin(MessageHandler handler);

// Un tentativo di connessione al broker. BLOCCANTE (al massimo ~MQTT_CONNECT_TIMEOUT_MS).
// Se riesce: si iscrive a status e feedback e pubblica {"online": true} retained.
// Attenzione: subscribe() aspetta il SUBACK chiamando poll(), quindi l'handler può essere chiamato
// già qui dentro (lo status retained arriva subito dopo l'iscrizione).
bool tryConnect();

bool connected();

// Processa i messaggi in arrivo (chiama l'handler). Da chiamare a ogni loop() quando connesso.
void poll();

bool publish(const char* topic, const String& payload, bool retained = false, uint8_t qos = 0);

// Spegnimento ordinato: {"online": false} retained, poi disconnessione (niente Last Will).
void shutdown();

}  // namespace mqtt_link
