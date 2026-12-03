// Log con timestamp e tag del dispositivo, compatibile con il prompt di readline.

const useColor = process.stdout.isTTY && !process.env.NO_COLOR;
const paint = (code, s) => (useColor ? `\x1b[${code}m${s}\x1b[0m` : s);

export const dim = (s) => paint('2', s);
export const bold = (s) => paint('1', s);

let rl = null;

/** Collega il readline attivo, così i log non sporcano la riga che l'utente sta scrivendo. */
export function attachReadline(readline) {
  rl = readline;
}

function timestamp() {
  const d = new Date();
  const pad = (n, w = 2) => String(n).padStart(w, '0');
  return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}.${pad(d.getMilliseconds(), 3)}`;
}

export function createLogger(tag) {
  const write = (level, msg) => {
    const line = `${dim(timestamp())} ${bold(`[${tag}]`)} ${level}${msg}`;
    if (rl && process.stdout.isTTY) {
      process.stdout.write('\r\x1b[K');
      console.log(line);
      rl.prompt(true);
    } else {
      console.log(line);
    }
  };
  return {
    info: (msg) => write('', msg),
    warn: (msg) => write(paint('33', 'WARN ') , msg),
    error: (msg) => write(paint('31', 'ERRORE '), msg),
    mqttIn: (topic, payload, retained) =>
      write(paint('36', '◀ MQTT '), `${topic} ${payload}${retained ? dim(' (retained)') : ''}`),
    mqttOut: (topic, payload) => write(paint('35', '▶ MQTT '), `${topic} ${payload}`),
  };
}
