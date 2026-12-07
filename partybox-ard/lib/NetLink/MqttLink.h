#pragma once

#include <Arduino.h>
#include <ArduinoMqttClient.h>
#include <WiFi.h>

// MQTT dei firmware (PROJECT_SPECS.md §4.3 e §5): Last Will {"online": false} retained sul topic di
// presenza, iscrizioni, presenza online, publish. Nessun retry interno: decide il firmware quando
// riprovare. Una sola istanza per firmware (la callback di ArduinoMqttClient è una funzione libera).
//
//   static const char* const SUBS[] = {TOPIC_A, TOPIC_B};
//   MqttLink mqtt;
//   mqtt.begin(cfg, onMessage);
//   mqtt.tryConnect("{\"online\":true}");   // ogni RETRY_DELAY_MS se non connesso
//   loop(): mqtt.poll();
class MqttLink {
 public:
  using MessageHandler = void (*)(const String& topic, const String& payload);

  struct Config {
    const char* broker;
    int port = 1883;
    const char* clientId;
    unsigned long keepAliveS = 6;           // Last Will entro 1,5 × keep-alive
    unsigned long connectTimeoutMs = 5000;
    size_t bufferSize = 512;                // payload massimo in uscita
    const char* onlineTopic;                // presenza retained + Last Will
    const char* const* subscriptions = nullptr;
    size_t subscriptionCount = 0;
  };

  // Da chiamare una volta in setup().
  void begin(const Config& config, MessageHandler handler);

  // Un tentativo di connessione al broker. BLOCCANTE (al massimo ~connectTimeoutMs).
  // Se riesce: si iscrive ai topic e pubblica onlinePayload retained sul topic di presenza.
  // Attenzione: subscribe() aspetta il SUBACK chiamando poll(), quindi l'handler può essere chiamato
  // già qui dentro (gli status retained arrivano subito dopo l'iscrizione).
  bool tryConnect(const String& onlinePayload);

  bool connected();

  // Processa i messaggi in arrivo (chiama l'handler). Da chiamare a ogni loop() quando connesso.
  void poll();

  bool publish(const char* topic, const String& payload, bool retained = false, uint8_t qos = 0);

  // Ripubblica la presenza (retained, QoS 1), es. {"online": true, "ready": true}.
  bool publishOnline(const String& onlinePayload);

  // Spegnimento ordinato: {"online": false} retained, poi disconnessione (niente Last Will).
  void shutdown();

 private:
  static void onRawMessage(int size);

  Config cfg_{};
  MessageHandler handler_ = nullptr;
  WiFiClient wifiClient_;
  MqttClient client_{wifiClient_};
};
