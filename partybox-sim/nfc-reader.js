#!/usr/bin/env node
// Simulatore di A1 (lettore NFC) — PROJECT_SPECS.md §3, §4.2, §5.
//
// Come il firmware: segue lo status retained su alcolbox/nfc/status e, allo scan,
// pubblica su nfc/scan (IDLE/BUSY) oppure su nfc/signup (SIGNUP, con il request_id).
// Il feedback su nfc/feedback fa un flash del LED e appare sul "display".

import { TOPICS } from './lib/topics.js';
import { createLogger, bold } from './lib/log.js';
import { Led } from './lib/led.js';
import { connectDevice, parseArgs, startCli } from './lib/device.js';

const opts = parseArgs(process.argv.slice(2), {
  url: process.env.MQTT_URL ?? 'mqtt://localhost:1883',
  card: process.env.CARD_UID ?? '04A1B2C3',
});

const log = createLogger('A1 NFC');
const led = new Led(log);

/** Ultimo status ricevuto dal BE: { state, request_id?, expires_in_s? } */
let status = null;
let connected = false;
let countdown = null;
const knownCards = new Set([opts.card]);

// ---- LED: colore di base dallo stato ----
// disconnesso → ROSSO lampeggiante · IDLE → VERDE fisso · SIGNUP → BLU lampeggiante · BUSY → GIALLO fisso
function refreshLed() {
  if (!connected) return led.set('red', 'blink', 'nessuna connessione al broker');
  if (!status) return led.set('yellow', 'blink', 'connesso, in attesa dello status dal backend');
  switch (status.state) {
    case 'IDLE': return led.set('green', 'steady', 'pronto: avvicina la card per misurare');
    case 'SIGNUP': return led.set('blue', 'blink', 'REGISTRAZIONE: avvicina la card da associare');
    case 'BUSY': return led.set('yellow', 'steady', 'misura in corso, attendere');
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
  clearInterval(countdown);
  countdown = null;
  log.info(`Stato ${bold(prev)} → ${bold(next.state)}${next.request_id ? ` (richiesta ${next.request_id})` : ''}`);
  if (next.state === 'SIGNUP') {
    let left = next.expires_in_s ?? 0;
    log.info(`Display: "Registrazione — ${left}s per avvicinare la card"`);
    countdown = setInterval(() => {
      left -= 5;
      if (left > 0) log.info(`Display: "Registrazione — ${left}s"`);
      else clearInterval(countdown);
    }, 5000);
  }
  refreshLed();
}

// ---- Feedback: flash del LED ----
// OK → VERDE lampeggio veloce · ERROR → ROSSO fisso · BUSY → ARANCIONE lampeggio veloce
const REASONS = {
  card_unknown: 'card non registrata',
  already_registered: 'card già registrata',
  expired: 'tempo scaduto',
  error: 'errore del server',
};

function onFeedback(fb) {
  switch (fb.result) {
    case 'OK':
      log.info(`Display: "Ciao ${fb.name ?? ''}!"`);
      led.flash('green', 'fast', `OK${fb.name ? ` — ${fb.name}` : ''}`);
      break;
    case 'ERROR': {
      const why = REASONS[fb.reason] ?? fb.reason ?? 'errore';
      log.info(`Display: "${why}"`);
      led.flash('red', 'steady', `ERRORE — ${why}`);
      break;
    }
    case 'BUSY':
      log.info('Display: "Occupato, riprova tra poco"');
      led.flash('orange', 'fast', 'BUSY — sistema occupato');
      break;
    default:
      log.warn(`Feedback sconosciuto: ${JSON.stringify(fb)}`);
  }
}

// ---- Scan ----
function scan(uid) {
  if (!/^[0-9A-Fa-f:\- ]{8,}$/.test(uid)) {
    log.warn(`"${uid}" non sembra uno UID esadecimale (lo invio comunque: il BE lo scarterà)`);
  }
  knownCards.add(uid);
  log.info(`Card avvicinata: ${bold(uid)}`);
  if (!connected) {
    log.warn('Non connesso: scan perso (il firmware reale non ha coda)');
    led.flash('red', 'fast', 'scan perso, nessuna connessione');
    return;
  }
  if (status?.state === 'SIGNUP') {
    device.publish(TOPICS.nfcSignup, { uid, request_id: status.request_id });
  } else {
    // IDLE, BUSY o status non ancora ricevuto: login. Se il BE è occupato risponde BUSY.
    device.publish(TOPICS.nfcScan, { uid });
  }
}

function randomUid() {
  const bytes = Array.from({ length: 4 }, () => Math.floor(Math.random() * 256));
  bytes[0] = 0x04;
  return bytes.map((b) => b.toString(16).padStart(2, '0')).join('').toUpperCase();
}

// ---- Avvio ----
refreshLed();
const device = connectDevice({
  url: opts.url,
  clientId: `sim-a1-nfc-${Math.random().toString(16).slice(2, 8)}`,
  subscribe: [TOPICS.nfcStatus, TOPICS.nfcFeedback],
  presenceTopic: TOPICS.nfcOnline,
  log,
  onConnection: (ok) => {
    connected = ok;
    if (!ok) status = null; // al riconnessione arriva di nuovo il retained
    refreshLed();
  },
  onMessage: (topic, json) => {
    if (topic === TOPICS.nfcStatus) onStatus(json);
    else if (topic === TOPICS.nfcFeedback) onFeedback(json);
  },
});

const help = () => log.info(
  'Comandi: scan [uid] (default ' + opts.card + ') · <uid> · random · cards · status · help · quit');

const quit = () => {
  log.info('Spegnimento');
  device.shutdown(() => process.exit(0));
  setTimeout(() => process.exit(0), 1500).unref();
};

startCli({
  prompt: 'A1> ',
  onQuit: quit,
  commands: {
    scan: ([uid]) => scan(uid ?? opts.card),
    random: () => scan(randomUid()),
    cards: () => log.info(`Card usate: ${[...knownCards].join(', ')}`),
    status: () => log.info(`Stato ${bold(status?.state ?? '—')}${connected ? '' : ' (disconnesso)'} · LED ${led.current()}`),
    help,
    quit,
    exit: quit,
    // una riga che non è un comando viene trattata come UID
    '*': (_args, word) => scan(word),
  },
});
help();
