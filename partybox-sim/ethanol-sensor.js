#!/usr/bin/env node
// Simulatore di A2 (etilometro DFRobot SEN0569) — PROJECT_SPECS.md §3.1, §4, §5 e
// partybox-ard/ethsensor/ETH_SPECS.md.
//
// Su alcolbox/measure/request (user_id, request_id, name, expires_in_s) parte subito il campionamento
// (campione ogni 100 ms, media mobile su 8) con il timeout che arriva dal backend. Il soffio è valido
// quando la media resta sopra linea di base + 150 mV per 3 s di fila: allora pubblica il massimo su
// alcolbox/measure/result con la linea di base. Senza soffio completo entro il timeout non pubblica
// nulla. L'esito arriva dal backend su alcolbox/sensor/feedback (3 lampi verdi o rossi); senza esito
// entro 5 s dalla fine chiude da solo con 3 lampi rossi. La presenza dichiara ready: false durante il
// riscaldamento. Lo status retained su alcolbox/sensor/status pilota il LED.

import { TOPICS } from './lib/topics.js';
import { createLogger, bold } from './lib/log.js';
import { Led } from './lib/led.js';
import { connectDevice, parseArgs, startCli } from './lib/device.js';

const opts = parseArgs(process.argv.slice(2), {
  url: process.env.MQTT_URL ?? 'mqtt://localhost:1883',
  warmup: '5',      // secondi; il sensore reale ne vuole più di 300
  duration: '4',    // secondi di soffio simulato (deve superare BLOW_TIME_MS per valere)
});

const SAMPLE_INTERVAL_MS = 100;
const AVG_WINDOW = 8;           // N_AVG_VALUE_SMOOTHING
const VREF_MV = 3300;
const BASELINE_MV = 180; // aria pulita
// ETH_SPECS 6.4–6.6, come config.example.h del firmware
const BLOW_THRESHOLD_MV = 150;
const BLOW_TIME_MS = 3000;
const MEASURE_TIMEOUT_FALLBACK_S = 30;
const FEEDBACK_TIMEOUT_MS = 5000;
const BASELINE_INTERVAL_MS = 60_000;

const log = createLogger('A2 EtOH');
const led = new Led(log);

let connected = false;
let warming = true;
let status = null;       // ultimo sensor/status: { state, user_id?, name? }
let measuring = null;    // misura in corso (vedi onRequest)
let fixedValue = null;   // valore forzato con "value <mV>"
let mode = 'normal';     // normal | noreply | invalid | noblow | short
let baselineMv = null;   // ultima linea di base letta in IDLE

// ---- LED ----
// PROJECT_SPECS §4.5: broker non raggiungibile → ARANCIONE · warm-up → VIOLA · attesa status → CIANO
// IDLE → VERDE · misura: BLU sotto soglia ("soffia"), ARANCIONE sopra soglia (soffio in corso);
// a fine misura il colore resta finché arriva l'esito
function refreshLed() {
  if (!connected) return led.set('orange', 'nessuna connessione al broker');
  if (warming) return led.set('purple', 'riscaldamento del sensore');
  if (measuring) {
    return measuring.above
      ? led.set('orange', `${measuring.name}: soffio in corso`)
      : led.set('blue', `${measuring.name}: soffia!`);
  }
  if (!status) return led.set('cyan', 'connesso, in attesa dello status dal backend');
  return led.set('green', status.state === 'MEASURING' ? `pronto (status MEASURING, in attesa del comando)` : 'pronto');
}

function onStatus(next) {
  const prev = status?.state ?? '—';
  const changed = prev !== next.state;
  status = next;
  if (!changed) return refreshLed();
  log.info(`Stato ${bold(prev)} → ${bold(next.state)}${next.name ? ` (${next.name})` : ''}`);
  if (next.state === 'IDLE' && measuring?.phase === 'sampling') {
    // il BE è già andato in timeout o ha chiuso la misura: interrompere senza pubblicare (ETH_SPECS 6.2)
    log.warn(`Status IDLE durante la misura: ${measuring.requestId} interrotta, attendo l'esito`);
    endSampling('stopped');
  }
  refreshLed();
}

// ---- Misura (ETH_SPECS 6.3–6.5) ----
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
  let expiresInS = req.expires_in_s;
  if (!(expiresInS > 0)) {
    log.warn(`Richiesta senza expires_in_s: uso ${MEASURE_TIMEOUT_FALLBACK_S} s`);
    expiresInS = MEASURE_TIMEOUT_FALLBACK_S;
  }

  const threshold = (baselineMv ?? BASELINE_MV) + BLOW_THRESHOLD_MV;
  measuring = {
    phase: 'sampling',            // sampling | sent | expired | stopped
    userId: req.user_id,
    requestId: req.request_id,
    name: req.name || `utente ${req.user_id}`,
    start: Date.now(),
    timeoutMs: expiresInS * 1000,
    threshold,
    peak: fixedValue ?? randomPeak(),
    blowDelayMs: 1000 + Math.random() * 2000, // l'utente si avvicina al sensore
    blowMs: Number(opts.duration) * 1000,
    window: [],
    above: false,
    aboveSince: null,
    blowMax: 0,
    lastLog: 0,
  };
  log.info(`Misura per ${bold(measuring.name)} (utente ${req.user_id}, richiesta ${req.request_id}): `
    + `${expiresInS} s, soglia ${threshold} mV, modalità ${mode}`);
  refreshLed();
  measuring.timer = setInterval(sample, SAMPLE_INTERVAL_MS);
}

/** Valore grezzo simulato: aria pulita, poi il soffio (sale, plateau, cala) con rumore del MEMS. */
function rawValue(m, elapsed) {
  const base = baselineMv ?? BASELINE_MV;
  const noise = (Math.random() - 0.5) * 60;
  if (mode === 'noblow') return base + noise;
  let t = elapsed - m.blowDelayMs;
  let blowMs = m.blowMs;
  if (mode === 'short') {
    // soffi da 1,5 s con pause di 1 s: mai abbastanza lunghi
    blowMs = 1500;
    t = t < 0 ? t : t % 2500;
  }
  const rise = 400, fall = 400;
  const shape = t < 0 ? 0 : t < rise ? t / rise : t < blowMs ? 1 : Math.max(0, 1 - (t - blowMs) / fall);
  return base + (m.peak - base) * shape + noise;
}

function sample() {
  const m = measuring;
  const now = Date.now();
  const elapsed = now - m.start;

  if (elapsed >= m.timeoutMs) {
    log.warn('Tempo scaduto senza soffio completo: nessun risultato, attendo l\'esito');
    return endSampling('expired');
  }

  m.window.push(Math.max(0, Math.min(VREF_MV, rawValue(m, elapsed))));
  if (m.window.length > AVG_WINDOW) m.window.shift();
  const avg = Math.round(m.window.reduce((a, b) => a + b, 0) / m.window.length);

  const above = avg > m.threshold;
  if (above !== m.above) {
    m.above = above;
    m.aboveSince = above ? now : null;
    m.blowMax = above ? avg : 0;   // soffio interrotto: si riparte da zero
    log.info(above ? `Sopra soglia (media ${avg} mV > ${m.threshold} mV)` : `Sotto soglia (media ${avg} mV)`);
    refreshLed();
  } else if (above) {
    m.blowMax = Math.max(m.blowMax, avg);
  }

  if (elapsed - m.lastLog >= 1000) {
    m.lastLog = elapsed;
    const left = Math.ceil((m.timeoutMs - elapsed) / 1000);
    const blow = above ? ` · soffio ${((now - m.aboveSince) / 1000).toFixed(1)}/${BLOW_TIME_MS / 1000}s` : '';
    log.info(`${left}s rimasti · media ${avg} mV${blow}`);
  }

  if (above && now - m.aboveSince >= BLOW_TIME_MS) publishResult();
}

function endSampling(phase) {
  const m = measuring;
  clearInterval(m.timer);
  m.phase = phase;
  m.feedbackTimer = setTimeout(() => {
    log.warn('Nessun esito dal backend: misura chiusa');
    led.blink('red', 'nessuna risposta dal server');
    closeMeasure();
  }, FEEDBACK_TIMEOUT_MS);
}

function publishResult() {
  const m = measuring;
  const value = mode === 'invalid' ? 5000 : m.blowMax;
  log.info(`Soffio completato: ${bold(`${value} mV`)} (${m.name})`);
  endSampling('sent');
  if (mode === 'noreply') {
    log.warn('Modalità noreply: risultato NON inviato (il backend andrà in timeout)');
    return;
  }
  const result = { user_id: m.userId, request_id: m.requestId, value_mv: value };
  if (baselineMv !== null) result.baseline_mv = baselineMv;
  if (!device.publish(TOPICS.measureResult, result)) log.warn('Pubblicazione del risultato fallita');
}

function closeMeasure() {
  if (!measuring) return;
  clearInterval(measuring.timer);
  clearTimeout(measuring.feedbackTimer);
  measuring = null;
  refreshLed();
}

// ---- Esito dal backend (ETH_SPECS 6.5) ----
function onFeedback(fb) {
  const name = fb.name || measuring?.name || '';
  if (fb.result === 'MEASURED') {
    log.info(`Esito: ${bold('MEASURED')} ${name} ${fb.mg_l} mg/l`);
    led.blink('green', `misura salvata: ${fb.mg_l} mg/l`);
    closeMeasure();
  } else if (fb.result === 'ERROR') {
    log.warn(`Esito: ${bold('ERROR')} ${fb.reason ?? ''}${name ? ` (${name})` : ''}`);
    led.blink('red', 'misura non riuscita');
    closeMeasure();
  } else {
    log.warn(`Feedback sconosciuto, ignorato: ${JSON.stringify(fb)}`);
  }
}

/** Linea di base in aria pulita (ETH_SPECS 6.5): solo in IDLE, mai durante warm-up o misura. */
function readBaseline() {
  if (warming || measuring) return;
  baselineMv = Math.round(BASELINE_MV + (Math.random() - 0.5) * 30);
  log.info(`Linea di base: ${baselineMv} mV`);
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
  subscribe: [TOPICS.measureRequest, TOPICS.sensorStatus, TOPICS.sensorFeedback],
  presenceTopic: TOPICS.sensorOnline,
  presence: () => ({ online: true, ready: !warming }),
  log,
  onConnection: (ok) => {
    connected = ok;
    if (!ok) {
      status = null;
      if (measuring) {
        // senza broker il risultato non si può pubblicare: misura annullata (ETH_SPECS 6.1)
        log.warn('Connessione persa durante la misura: misura annullata');
        closeMeasure();
      }
    }
    refreshLed();
  },
  onMessage: (topic, json) => {
    if (topic === TOPICS.sensorStatus) onStatus(json);
    else if (topic === TOPICS.measureRequest) onRequest(json);
    else if (topic === TOPICS.sensorFeedback) onFeedback(json);
  },
});

const MODES = {
  normal: 'soffio valido, risultato dopo 3 s sopra soglia',
  noreply: 'soffio valido ma risultato non inviato (timeout del backend, esito ERROR)',
  invalid: 'invia 5000 mV, fuori scala (il backend scarta la misura, esito ERROR)',
  noblow: 'l\'utente non soffia: nessun risultato, timeout del backend (esito ERROR)',
  short: 'soffi da 1,5 s: mai abbastanza lunghi, timeout del backend (esito ERROR)',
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
    help: () => log.info('Comandi: value <mV> · random · mode [normal|noreply|invalid|noblow|short] · status · help · quit'),
    quit,
    exit: quit,
    '*': (_a, w) => log.warn(`Comando sconosciuto "${w}", scrivi help`),
  },
});
log.info('Comandi: value <mV> · random · mode [normal|noreply|invalid|noblow|short] · status · help · quit');
