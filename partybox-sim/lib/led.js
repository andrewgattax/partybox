// LED "teorico" di un Arduino: un segnale di base (dallo stato) più esiti temporanei (feedback).
// Segnali e pattern come in PROJECT_SPECS.md §4.5. Ogni cambio viene loggato con il colore,
// così si vede cosa mostrerebbe la scheda reale.

const useColor = process.stdout.isTTY && !process.env.NO_COLOR;

export const COLORS = {
  off: { name: 'SPENTO', ansi: '90', dot: '○' },
  white: { name: 'BIANCO', ansi: '97', dot: '●' },
  purple: { name: 'VIOLA', ansi: '35', dot: '●' },
  green: { name: 'VERDE', ansi: '32', dot: '●' },
  yellow: { name: 'GIALLO', ansi: '33', dot: '●' },
  blue: { name: 'BLU', ansi: '34', dot: '●' },
  red: { name: 'ROSSO', ansi: '31', dot: '●' },
  orange: { name: 'ARANCIONE', ansi: '38;5;208', dot: '●' },
};

export const MODES = {
  steady: 'fisso',
  slow: 'lento (1 Hz)',
  fast: 'veloce (4 Hz)',
};

export function describe(color, mode) {
  const c = COLORS[color];
  const text = color === 'off' ? c.name : `${c.name} ${MODES[mode]}`;
  return useColor ? `\x1b[${c.ansi}m${c.dot} ${text}\x1b[0m` : `${c.dot} ${text}`;
}

export class Led {
  constructor(logger) {
    this.log = logger;
    this.base = { color: 'off', mode: 'steady', why: 'avvio' };
    this.flashTimer = null;
  }

  /** Colore legato allo stato corrente: resta finché lo stato non cambia. */
  set(color, mode, why) {
    const same = this.base.color === color && this.base.mode === mode && this.base.why === why;
    this.base = { color, mode, why };
    if (this.flashTimer) return; // durante un flash il nuovo stato si vedrà alla fine del flash
    if (!same) this.#show(color, mode, why);
  }

  /** Flash temporaneo (feedback), poi torna al colore di base. */
  flash(color, mode, why, ms = 1500) {
    clearTimeout(this.flashTimer);
    this.#show(color, mode, `${why} (per ${ms / 1000}s)`);
    this.flashTimer = setTimeout(() => {
      this.flashTimer = null;
      this.#show(this.base.color, this.base.mode, `${this.base.why} (fine flash)`);
    }, ms);
  }

  current() {
    return describe(this.base.color, this.base.mode) + ` — ${this.base.why}`;
  }

  #show(color, mode, why) {
    this.log.info(`LED → ${describe(color, mode)}  ${why}`);
  }
}
