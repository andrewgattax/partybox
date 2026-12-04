#!/usr/bin/env node
// Simulatore di A1 (lettore NFC) — PROJECT_SPECS.md §3, §4.2, §5.
//
// Come il firmware (partybox-ard/nfcscanner/NFC_SPECS.md): segue lo status retained su
// alcolbox/nfc/status e, allo scan, pubblica su nfc/scan (IDLE/BUSY) oppure su nfc/signup
// (SIGNUP, con il request_id). Ogni feedback su nfc/feedback è un esito sul LED e una
// schermata sul display OLED, che qui viene loggata.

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

/** Ultimo status ricevuto dal BE: { state, request_id?, expires_in_s?, user_id?, name? } */
let status = null;
let connected = false;
let countdown = null;
/** Nome dell'ultimo signup, per la schermata "annullata" (lo status IDLE non ce l'ha più). */
let signupName = null;
const knownCards = new Set([opts.card]);

// ---- Display OLED "teorico": schermate di NFC_SPECS.md §7 ----
function display(code, ...lines) {
  log.info(`OLED ${bold(code.padEnd(14))} │ ${lines.filter(Boolean).join(' │ ')}`);
}

// ---- LED: segnale di base dallo stato (PROJECT_SPECS §4.5) ----
// disconnesso → ROSSO veloce · attesa status → GIALLO lento · IDLE → VERDE fisso
// SIGNUP → BLU lento · BUSY → GIALLO fisso
function refreshLed() {
  if (!connected) return led.set('red', 'fast', 'nessuna connessione al broker');
  if (!status) return led.set('yellow', 'slow', 'connesso, in attesa dello status dal backend');
  switch (status.state) {
    case 'IDLE': return led.set('green', 'steady', 'pronto: avvicina la card per misurare');
    case 'SIGNUP': return led.set('blue', 'slow', 'REGISTRAZIONE: avvicina la card da associare');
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
    signupName = next.name ?? null;
    let left = next.expires_in_s ?? 0;
    display('S-SIGNUP', 'REGISTRAZIONE', signupName, 'Avvicina la card', `${left} s`);
    countdown = setInterval(() => {
      left -= 5;
      if (left > 0) display('S-SIGNUP', 'REGISTRAZIONE', signupName, `${left} s`);
      else clearInterval(countdown);
    }, 5000);
  } else if (next.state === 'BUSY') {
    display('S-MEASURING', next.name, 'Misura in corso…');
  } else if (next.state === 'IDLE') {
    display('S-IDLE', 'Avvicina la card');
  }
  refreshLed();
}

// ---- Feedback: esito su LED e display (NFC_SPECS §6.4) ----
// OK, REGISTERED, MEASURED → VERDE veloce · ERROR → ROSSO fisso · BUSY → ARANCIONE veloce
// CANCELLED → nessun esito sul LED (torna al segnale di IDLE)
const ERRORS = {
  card_unknown: ['S-UNKNOWN', 'Card non registrata', 'Registrati in cassa'],
  already_registered: ['S-ALREADY', 'Card già registrata'],
  expired: ['S-EXPIRED', 'Tempo scaduto', 'Registrazione annullata'],
  measure_failed: ['S-MEASURE-FAIL', 'Misura non riuscita', 'Riprova'],
  error: ['S-SERVER-ERR', 'Errore del server'],
};

function onFeedback(fb) {
  switch (fb.result) {
    case 'OK':
      display('S-MEASURING', fb.name, 'Misura in corso…');
      led.flash('green', 'fast', `login OK — ${fb.name ?? ''}`);
      break;
    case 'REGISTERED':
      display('S-REGISTERED', 'REGISTRATO!', fb.name);
      led.flash('green', 'fast', `card registrata — ${fb.name ?? ''}`);
      break;
    case 'CANCELLED':
      display('S-CANCELLED', 'Registrazione annullata', signupName);
      log.info('Signup annullato: nessun esito sul LED');
      break;
    case 'MEASURED':
      display('S-RESULT', fb.name, `${Number(fb.mg_l).toFixed(2)} mg/l`);
      led.flash('green', 'fast', `misura completata — ${fb.mg_l} mg/l`);
      break;
    case 'ERROR': {
      const [code, ...lines] = ERRORS[fb.reason] ?? ERRORS.error;
      display(code, ...lines);
      led.flash('red', 'steady', `ERRORE — ${fb.reason ?? 'error'}`);
      break;
    }
    case 'BUSY':
      display('S-BUSY', 'Attendi', 'Misura in corso', status?.name);
      led.flash('orange', 'fast', 'BUSY — sistema occupato');
      break;
    default:
      log.warn(`Feedback sconosciuto, ignorato: ${JSON.stringify(fb)}`);
  }
}

// ---- Scan ----
function scan(uid) {
  if (!/^[0-9A-Fa-f:\- ]{8,}$/.test(uid)) {
    log.warn(`"${uid}" non sembra uno UID esadecimale (lo invio comunque: il BE lo scarterà)`);
  }
  knownCards.add(uid);
  log.info(`Card avvicinata: ${bold(uid)}`);
  if (!connected || !status) {
    // NFC_SPECS §6.3: senza connessione o senza status non si pubblica nulla
    log.warn(connected ? 'Status non ancora ricevuto: card ignorata' : 'Non connesso: card ignorata');
    display('S-OFFLINE', 'Non connesso', 'Card ignorata');
    led.flash('red', 'steady', 'card ignorata');
    return;
  }
  display('S-READING', 'Card letta…');
  if (status.state === 'SIGNUP') {
    device.publish(TOPICS.nfcSignup, { uid, request_id: status.request_id });
  } else {
    // IDLE o BUSY: login. Se il BE è occupato risponde BUSY.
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
