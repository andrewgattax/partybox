// Connessione MQTT di un "Arduino" simulato: stesso comportamento del firmware
// (MQTT 3.1.1, clean session, riconnessione automatica, iscrizione ai topic a ogni connessione).

import mqtt from 'mqtt';
import readline from 'node:readline';
import { attachReadline } from './log.js';

export function parseArgs(argv, defaults) {
  const opts = { ...defaults };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (!a.startsWith('--')) continue;
    const key = a.slice(2);
    const next = argv[i + 1];
    if (next === undefined || next.startsWith('--')) {
      opts[key] = true;
    } else {
      opts[key] = next;
      i++;
    }
  }
  return opts;
}

/**
 * @param {object} o
 * @param {string} o.url         broker, es. mqtt://localhost:1883
 * @param {string} o.clientId
 * @param {string[]} o.subscribe topic da sottoscrivere a ogni connessione
 * @param {object} o.log         logger del dispositivo
 * @param {(topic: string, json: any, raw: string, retained: boolean) => void} o.onMessage
 * @param {(connected: boolean) => void} o.onConnection
 */
export function connectDevice({ url, clientId, subscribe, log, onMessage, onConnection }) {
  log.info(`Connessione al broker ${url} come ${clientId}…`);
  const client = mqtt.connect(url, {
    clientId,
    clean: true,
    protocolVersion: 4, // MQTT 3.1.1 come ArduinoMqttClient
    reconnectPeriod: 5000, // RETRY_DELAY_MS del firmware
    connectTimeout: 5000,
  });

  client.on('connect', () => {
    log.info('Connesso al broker');
    client.subscribe(subscribe, { qos: 1 }, (err) => {
      if (err) log.error(`Iscrizione fallita: ${err.message}`);
      else log.info(`Iscritto a ${subscribe.join(', ')}`);
    });
    onConnection(true);
  });
  client.on('reconnect', () => log.warn('Riconnessione al broker…'));
  client.on('offline', () => {
    log.warn('Broker non raggiungibile');
    onConnection(false);
  });
  client.on('error', (err) => log.error(`MQTT: ${err.message}`));

  client.on('message', (topic, payload, packet) => {
    const raw = payload.toString();
    log.mqttIn(topic, raw === '' ? '(vuoto)' : raw, packet.retain);
    if (raw === '') return; // retained cancellato
    let json;
    try {
      json = JSON.parse(raw);
    } catch {
      log.warn(`Payload non JSON su ${topic}, ignorato`);
      return;
    }
    onMessage(topic, json, raw, packet.retain);
  });

  const publish = (topic, obj) => {
    const payload = JSON.stringify(obj);
    if (!client.connected) {
      log.warn(`Non connesso: ${topic} ${payload} non inviato`);
      return false;
    }
    log.mqttOut(topic, payload);
    client.publish(topic, payload, { qos: 1, retain: false });
    return true;
  };

  return { client, publish };
}

/** Prompt dei comandi. Con stdin non interattivo (pipe) il programma resta vivo a fine input. */
export function startCli({ prompt, commands, onQuit }) {
  const rl = readline.createInterface({ input: process.stdin, output: process.stdout, prompt });
  attachReadline(rl);
  rl.on('line', (line) => {
    const [cmd, ...args] = line.trim().split(/\s+/);
    if (cmd) {
      const handler = commands[cmd.toLowerCase()] ?? commands['*'];
      handler?.(args, cmd);
    }
    rl.prompt();
  });
  rl.on('close', () => {
    if (process.stdin.isTTY) onQuit();
  });
  process.on('SIGINT', onQuit);
  rl.prompt();
  return rl;
}
