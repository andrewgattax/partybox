#!/usr/bin/env node
// Simulatore di A2 (etilometro DFRobot SEN0569) — PROJECT_SPECS.md §3.1, §4, §5 e
// partybox-ard/ethsensor/ETH_SPECS.md.
//
// Su alcolbox/measure/request: conto alla rovescia di 3 s, poi campionamento del soffio
// (campione ogni 100 ms, media mobile su 8, massimo; finisce quando il soffio cala, al massimo
// dopo 8 s) e pubblicazione su alcolbox/measure/result con la linea di base in aria pulita.
// La presenza dichiara ready: false durante il riscaldamento. Lo status retained su
// alcolbox/sensor/status pilota il LED.

import { TOPICS } from './lib/topics.js';
import { createLogger, bold } from './lib/log.js';
import { Led } from './lib/led.js';
import { connectDevice, parseArgs, startCli } from './lib/device.js';

const opts = parseArgs(process.argv.slice(2), {
  url: process.env.MQTT_URL ?? 'mqtt://localhost:1883',
  warmup: '5',      // secondi; il sensore reale ne vuole più di 300
  countdown: '3',   // secondi, COUNTDOWN_MS del firmware
  duration: '3',    // secondi di soffio simulato
});

const SAMPLE_INTERVAL_MS = 100;
const AVG_WINDOW = 8;
const VREF_MV = 3300;
const BASELINE_MV = 180; // aria pulita
// ETH_SPECS 6.4–6.5, come config.example.h del firmware
const MEASURE_MAX_MS = 8000;
const BLOW_THRESHOLD_MV = 150;
const BLOW_WAIT_MS = 5000;
const BLOW_END_DROP_PCT = 20;
const BLOW_END_MS = 500;
const BASELINE_INTERVAL_MS = 60_000;

const log = createLogger('A2 EtOH');
const led = new Led(log);

let connected = false;
let warming = true;
let status = null;       // ultimo sensor/status: { state, user_id?, name? }
let measuring = null;    // misura in corso: { userId, requestId, timer, ... }
let fixedValue = null;   // valore forzato con "value <mV>"
let mode = 'normal';     // normal | noreply | invalid | slow | noblow
let baselineMv = null;   // ultima linea di base letta in IDLE

// ---- LED ----
// PROJECT_SPECS §4.5: broker non raggiungibile → ARANCIONE · warm-up → VIOLA · attesa status → CIANO
// IDLE → VERDE · MEASURING → GIALLO (si prepara) · conto alla rovescia → GIALLO con 3 lampi
// BIANCHI a ogni secondo · campionamento → BLU ("soffia!")
function refreshLed() {
  if (!connected) return led.set('orange', 'nessuna connessione al broker');
  if (warming) return led.set('purple', 'riscaldamento del sensore');
  if (measuring?.phase === 'countdown') return led.set('yellow', `conto alla rovescia (${measuring.label})`);
  if (measuring) return led.set('blue', `campionamento in corso (${measuring.label}): soffia!`);
  if (!status) return led.set('cyan', 'connesso, in attesa dello status dal backend');
  switch (status.state) {
    case 'IDLE': return led.set('green', 'pronto');
    case 'MEASURING': return led.set('yellow', `${status.name ?? 'utente ' + status.user_id}: preparati`);
    default: return led.set('red', `stato sconosciuto ${status.state}`);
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
    clearInterval(measuring.countdownTimer);
    log.warn(`Status IDLE durante la misura: ${measuring.requestId} interrotta, nessun risultato`);
    measuring = null;
  }
  refreshLed();
}

// ---- Misura (ETH_SPECS 6.3–6.4) ----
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
    // non dovrebbe succedere: con ready: false il BE rifiuta il login
    log.warn(`Sensore ancora in riscaldamento: richiesta ${req.request_id} ignorata`);
    return;
  }

  const blowMs = (mode === 'slow' ? 20 : Number(opts.duration)) * 1000;
  measuring = {
    phase: 'countdown',
    userId: req.user_id,
    requestId: req.request_id,
    label: `utente ${req.user_id}`,
    peak: fixedValue ?? randomPeak(),
    blowDelayMs: 300 + Math.random() * 900, // reazione dell'utente dopo il "soffia!"
    blowMs,
    maxMs: mode === 'slow' ? 20_000 : MEASURE_MAX_MS,
    window: [],
    maxMv: 0,
    blowStartedAt: null,
    belowSince: null,
    lastLog: 0,
  };
  let left = Number(opts.countdown);
  log.info(`Misura richiesta per utente ${req.user_id} (richiesta ${req.request_id}, modalità ${mode})`);
  log.info(`Conto alla rovescia: ${bold(String(left))}`);
  refreshLed();
  led.blink('white', `conto alla rovescia: ${left}`);
  measuring.countdownTimer = setInterval(() => {
    left -= 1;
    if (left > 0) {
      led.blink('white', `conto alla rovescia: ${left}`);
      return log.info(`Conto alla rovescia: ${bold(String(left))}`);
    }
    clearInterval(measuring.countdownTimer);
    log.info(bold('Soffia!'));
    measuring.phase = 'sampling';
    measuring.start = Date.now();
    refreshLed();
    measuring.timer = setInterval(sample, SAMPLE_INTERVAL_MS);
  }, 1000);
}

/** Valore grezzo simulato: aria pulita, poi il soffio (sale, plateau, cala) con rumore del MEMS. */
function rawValue(m, elapsed) {
  const base = baselineMv ?? BASELINE_MV;
  if (mode === 'noblow') return base + (Math.random() - 0.5) * 40;
  const t = (elapsed - m.blowDelayMs) / m.blowMs;
  const shape = t < 0 ? 0 : t < 0.33 ? t / 0.33 : t < 0.8 ? 1 : Math.max(0, 1 - (t - 0.8) / 0.4);
  return base + (m.peak - base) * shape + (Math.random() - 0.5) * 80;
}

function sample() {
  const m = measuring;
  const elapsed = Date.now() - m.start;
  m.window.push(Math.max(0, Math.min(VREF_MV, rawValue(m, elapsed))));
  if (m.window.length > AVG_WINDOW) m.window.shift();
  const avg = Math.round(m.window.reduce((a, b) => a + b, 0) / m.window.length);
  m.maxMv = Math.max(m.maxMv, avg);

  const threshold = (baselineMv ?? BASELINE_MV) + BLOW_THRESHOLD_MV;
  if (m.blowStartedAt === null && avg > threshold) {
    m.blowStartedAt = elapsed;
    log.info(`Soffio rilevato (media ${avg} mV > ${threshold} mV)`);
  }

  if (elapsed - m.lastLog >= 500) {
    m.lastLog = elapsed;
    const what = m.blowStartedAt === null ? 'attesa del soffio' : 'soffio';
    log.info(`Campionamento (${what}) ${(elapsed / 1000).toFixed(1)}s  media ${avg} mV · max ${m.maxMv} mV`);
  }

  // fine: soffio calato del 20% sotto il massimo per 500 ms, nessun soffio, o tempo massimo
  if (m.blowStartedAt !== null) {
    const dropped = avg < m.maxMv * (1 - BLOW_END_DROP_PCT / 100);
    m.belowSince = dropped ? (m.belowSince ?? elapsed) : null;
    if (m.belowSince !== null && elapsed - m.belowSince >= BLOW_END_MS) return finish('soffio finito');
  } else if (elapsed >= BLOW_WAIT_MS) {
    return finish('nessun soffio');
  }
  if (elapsed >= m.maxMs) finish('tempo massimo');
}

/** Linea di base in aria pulita (ETH_SPECS 6.5): solo in IDLE, mai durante warm-up o misura. */
function readBaseline() {
  if (warming || measuring) return;
  baselineMv = Math.round(BASELINE_MV + (Math.random() - 0.5) * 30);
  log.info(`Linea di base: ${baselineMv} mV`);
}

function finish(why) {
  const m = measuring;
  clearInterval(m.timer);
  measuring = null;
  const value = mode === 'invalid' ? 5000 : m.maxMv;
  log.info(`Misura conclusa (${why}): ${bold(`${value} mV`)} (utente ${m.userId})`);

  if (mode === 'noreply') {
    log.warn('Modalità noreply: risultato NON inviato (il backend andrà in timeout)');
    refreshLed();
    return;
  }
  const result = { user_id: m.userId, request_id: m.requestId, value_mv: value };
  if (baselineMv !== null) result.baseline_mv = baselineMv;
  const sent = device.publish(TOPICS.measureResult, result);
  if (sent) led.blink('green', `risultato inviato: ${value} mV`);
  else led.blink('red', 'pubblicazione del risultato fallita');
  refreshLed(); // durante i lampi aggiorna solo il colore a cui tornare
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
  log.info('Riscaldamento completato: sensore pronto');
  device.publishPresence(); // ready: true
  readBaseline();
  setInterval(readBaseline, BASELINE_INTERVAL_MS);
  refreshLed();
}, warmupMs);

const device = connectDevice({
  url: opts.url,
  clientId: `sim-a2-etoh-${Math.random().toString(16).slice(2, 8)}`,
  subscribe: [TOPICS.measureRequest, TOPICS.sensorStatus],
  presenceTopic: TOPICS.sensorOnline,
  presence: () => ({ online: true, ready: !warming }),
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
  slow: 'soffio di 20s: il risultato arriva dopo il timeout del backend (scartato)',
  noblow: 'l\'utente non soffia: risultato vicino alla linea di base dopo 5s',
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
    help: () => log.info('Comandi: value <mV> · random · mode [normal|noreply|invalid|slow|noblow] · status · help · quit'),
    quit,
    exit: quit,
    '*': (_a, w) => log.warn(`Comando sconosciuto "${w}", scrivi help`),
  },
});
log.info('Comandi: value <mV> · random · mode [normal|noreply|invalid|slow|noblow] · status · help · quit');
