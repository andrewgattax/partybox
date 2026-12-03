#pragma once

#include <Arduino.h>

namespace mqtt {

// Firma della callback: topic e payload del messaggio ricevuto
using MessageHandler = void (*)(const String& topic, const String& payload);

// Registra chi deve gestire i messaggi in arrivo (va chiamata prima di connect)
void setMessageHandler(MessageHandler handler);

// Si connette al broker e si iscrive al topic di config.h (bloccante, con retry)
void connect();

// Da chiamare nel loop: riconnette se serve e processa i messaggi in arrivo
void loop();

// Pubblica un messaggio su un topic
bool publish(const char* topic, const String& payload);

}  // namespace mqtt
