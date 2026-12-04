#!/usr/bin/env node
// Simulatore di A2 (etilometro DFRobot SEN0569) — PROJECT_SPECS.md §3.1, §4.2, §5.
//
// Come il firmware (partybox/ethsensor): su alcolbox/measure/request avvia una misura non
// bloccante (campione ogni 100 ms, media mobile su 8 campioni, massimo su 3 s) e pubblica
// il risultato su alcolbox/measure/result. Una richiesta durante una misura viene ignorata.
// Lo status retained su alcolbox/sensor/status pilota LED e display.

import { TOPICS } from './lib/topics.js';
import { createLogger, bold } from './lib/log.js';
import { Led } from './lib/led.js';
import { connectDevice, parseArgs, startCli } from './lib/device.js';

const opts = parseArgs(process.argv.slice(2), {
  url: process.env.MQTT_URL ?? 'mqtt://localhost:1883',
  warmup: '5',      // secondi; il sensore reale ne vuole più di 300
  duration: '3',    // secondi, MEASURE_DURATION_MS del firmware
});

const SAMPLE_INTERVAL_MS = 100;
const AVG_WINDOW = 8;
const VREF_MV = 3300;
const BASELINE_MV = 180; // aria pulita

const log = createLogger('A2 EtOH');
const led = new Led(log);

let connected = false;
let warming = true;
let status = null;       // ultimo sensor/status: { state, user_id?, name? }
let measuring = null;    // misura in corso: { userId, requestId, timer, ... }
let fixedValue = null;   // valore forzato con "value <mV>"
let mode = 'normal';     // normal | noreply | invalid | slow

// ---- LED ----
// PROJECT_SPECS §4.5: disconnesso → ROSSO veloce · warm-up → VIOLA lento · attesa status → GIALLO lento
// IDLE → VERDE fisso · MEASURING → BLU fisso · campionamento → BLU veloce
// MEASURING dal BE → BLU fisso ("soffia!") · IDLE → VERDE fisso
function refreshLed() {
  if (!connected) return led.set('red', 'fast', 'nessuna connessione al broker');
  if (warming) return led.set('purple', 'slow', 'riscaldamento del sensore');
  if (measuring) return led.set('blue', 'fast', `campionamento in corso (${measuring.label})`);
  if (!status) return led.set('yellow', 'slow', 'connesso, in attesa dello status dal backend');
  switch (status.state) {
    case 'IDLE': return led.set('green', 'steady', 'pronto');
    case 'MEASURING': return led.set('blue', 'steady', `${status.name ?? 'utente ' + status.user_id}: soffia!`);
    default: return led.set('red', 'fast', `stato sconosciuto ${status.state}`);
  }
}

function onStatus(next) {
  const prev = status?.state ?? '—';
  const changed = prev !== next.state || status?.request_id !== next.request_id;
  status = next;
  if (!changed) {
    // il BE ripubblica lo status (retained) a ogni transizione: stesso stato, niente da fare
    refreshLed();
    return;
  }
  log.info(`Stato ${bold(prev)} → ${bold(next.state)}${next.name ? ` (${next.name}: soffia!)` : ''}`);
  if (next.state === 'IDLE' && measuring) {
    // il BE è già andato in timeout o ha chiuso la misura: interrompere senza pubblicare (ETH_SPECS 6.2)
    clearInterval(measuring.timer);
    log.warn(`Status IDLE durante il campionamento: misura ${measuring.requestId} interrotta, nessun risultato`);
    measuring = null;
  }
  refreshLed();
}

// ---- Misura ----
function onRequest(req) {
  if (typeof req.user_id !== 'number' || typeof req.request_id !== 'string') {
    log.warn(`Richiesta di misura non valida, ignorata: ${JSON.stringify(req)}`);
    return;
  }
  if (measuring) {
    log.warn(`Misura già in corso (richiesta ${measuring.requestId}), richiesta ${req.request_id} ignorata`);
    return;
  }
  if (warming) {
    // ETH_SPECS 6.3: ignorata, il BE andrà in timeout e la dashboard mostrerà la misura fallita
    log.warn(`Sensore ancora in riscaldamento: richiesta ${req.request_id} ignorata`);
    return;
  }

  const durationMs = (mode === 'slow' ? 20 : Number(opts.duration)) * 1000;
  const peak = fixedValue ?? randomPeak();
  measuring = {
    userId: req.user_id,
    requestId: req.request_id,
    label: `utente ${req.user_id}`,
    start: Date.now(),
    durationMs,
    peak,
    window: [],
    maxMv: 0,
    lastLog: 0,
  };
  log.info(`Misura avviata per utente ${req.user_id} (richiesta ${req.request_id}, ${durationMs / 1000}s, modalità ${mode})`);
  refreshLed();
  measuring.timer = setInterval(sample, SAMPLE_INTERVAL_MS);
}

function sample() {
  const m = measuring;
  const elapsed = Date.now() - m.start;
  // curva del soffio: sale nel primo terzo, plateau, scende alla fine; più rumore del MEMS
  const t = elapsed / m.durationMs;
  const shape = t < 0.33 ? t / 0.33 : t < 0.8 ? 1 : Math.max(0, 1 - (t - 0.8) / 0.4);
  const raw = BASELINE_MV + (m.peak - BASELINE_MV) * shape + (Math.random() - 0.5) * 80;
  m.window.push(Math.max(0, Math.min(VREF_MV, raw)));
  if (m.window.length > AVG_WINDOW) m.window.shift();
  const avg = Math.round(m.window.reduce((a, b) => a + b, 0) / m.window.length);
  m.maxMv = Math.max(m.maxMv, avg);

  if (elapsed - m.lastLog >= 500) {
    m.lastLog = elapsed;
    const pct = Math.min(100, Math.round((elapsed / m.durationMs) * 100));
    const bar = '█'.repeat(Math.round(pct / 10)).padEnd(10, '░');
    log.info(`Campionamento ${bar} ${String(pct).padStart(3)}%  media ${avg} mV · max ${m.maxMv} mV`);
  }
  if (elapsed >= m.durationMs) finish();
}

function finish() {
  const m = measuring;
  clearInterval(m.timer);
  measuring = null;
  const value = mode === 'invalid' ? 5000 : m.maxMv;
  log.info(`Misura conclusa: ${bold(`${value} mV`)} (utente ${m.userId})`);

  if (mode === 'noreply') {
    log.warn('Modalità noreply: risultato NON inviato (il backend andrà in timeout)');
    refreshLed();
    return;
  }
  const sent = device.publish(TOPICS.measureResult, { user_id: m.userId, request_id: m.requestId, value_mv: value });
  if (sent) led.flash('green', 'fast', `risultato inviato: ${value} mV`);
  else led.flash('red', 'steady', 'pubblicazione del risultato fallita');
  refreshLed(); // durante il flash aggiorna solo il colore a cui tornare
}

function randomPeak() {
  // da sobrio a molto alto, con più probabilità sui valori medi
  return Math.round(300 + Math.pow(Math.random(), 1.5) * 2600);
}

// ---- Avvio ----
refreshLed();
const warmupMs = Number(opts.warmup) * 1000;
log.info(`Riscaldamento del sensore: ${opts.warmup}s (il SEN0569 reale vuole > 5 min)`);
setTimeout(() => {
  warming = false;
  log.info('Riscaldamento completato');
  refreshLed();
}, warmupMs);

const device = connectDevice({
  url: opts.url,
  clientId: `sim-a2-etoh-${Math.random().toString(16).slice(2, 8)}`,
  subscribe: [TOPICS.measureRequest, TOPICS.sensorStatus],
  presenceTopic: TOPICS.sensorOnline,
  log,
  onConnection: (ok) => {
    connected = ok;
    if (!ok) status = null;
    refreshLed();
  },
  onMessage: (topic, json) => {
    if (topic === TOPICS.sensorStatus) onStatus(json);
    else if (topic === TOPICS.measureRequest) onRequest(json);
  },
});

const MODES = {
  normal: 'risultato reale dopo la misura',
  noreply: 'misura ma non invia il risultato (timeout del backend)',
  invalid: 'invia 5000 mV, fuori scala (il backend scarta la misura)',
  slow: 'misura di 20s: il risultato arriva dopo il timeout del backend (scartato)',
};

const quit = () => {
  log.info('Spegnimento');
  device.shutdown(() => process.exit(0));
  setTimeout(() => process.exit(0), 1500).unref();
};

startCli({
  prompt: 'A2> ',
  onQuit: quit,
  commands: {
    value: ([v]) => {
      const n = Number(v);
      if (!Number.isInteger(n) || n < 0 || n > VREF_MV) return log.warn(`Valore tra 0 e ${VREF_MV} mV`);
      fixedValue = n;
      log.info(`Prossime misure con picco ${n} mV`);
    },
    random: () => {
      fixedValue = null;
      log.info('Prossime misure con picco casuale');
    },
    mode: ([m]) => {
      if (!MODES[m]) return log.info(`Modalità: ${Object.entries(MODES).map(([k, d]) => `${k} (${d})`).join(' · ')}`);
      mode = m;
      log.info(`Modalità ${bold(m)}: ${MODES[m]}`);
    },
    status: () => log.info(
      `Stato ${bold(status?.state ?? '—')}${connected ? '' : ' (disconnesso)'} · modalità ${mode}`
      + ` · picco ${fixedValue ?? 'casuale'} · LED ${led.current()}`),
    help: () => log.info('Comandi: value <mV> · random · mode [normal|noreply|invalid|slow] · status · help · quit'),
    quit,
    exit: quit,
    '*': (_a, w) => log.warn(`Comando sconosciuto "${w}", scrivi help`),
  },
});
log.info('Comandi: value <mV> · random · mode [normal|noreply|invalid|slow] · status · help · quit');
