#pragma once

namespace wifi {

// Si connette (bloccante, con retry) alla rete definita in config.h
void connect();

// Da chiamare nel loop: riconnette se la connessione è caduta
void ensureConnected();

}  // namespace wifi
