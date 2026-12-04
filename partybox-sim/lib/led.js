// LED "teorico" di un Arduino, come la libreria StatusLed dei firmware (PROJECT_SPECS.md §4.5):
// il LED respira sempre nel colore dello stato; un esito sono 3 lampi veloci del suo colore
// (750 ms), poi torna il colore dello stato. Un cambio di stato durante i lampi non li interrompe:
// cambia solo il colore a cui si torna. Ogni cambio viene loggato con il colore.

const useColor = process.stdout.isTTY && !process.env.NO_COLOR;

export const BLINK_MS = 6 * 125; // 3 lampi a BLINK_FAST_MS (125 ms acceso / 125 ms spento)

export const COLORS = {
  off: { name: 'SPENTO', ansi: '90', dot: '○' },
  white: { name: 'BIANCO', ansi: '97', dot: '●' },
  red: { name: 'ROSSO', ansi: '31', dot: '●' },
  orange: { name: 'ARANCIONE', ansi: '38;5;208', dot: '●' },
  yellow: { name: 'GIALLO', ansi: '33', dot: '●' },
  green: { name: 'VERDE', ansi: '32', dot: '●' },
  cyan: { name: 'CIANO', ansi: '36', dot: '●' },
  blue: { name: 'BLU', ansi: '34', dot: '●' },
  purple: { name: 'VIOLA', ansi: '35', dot: '●' },
};

export function describe(color) {
  const c = COLORS[color];
  return useColor ? `\x1b[${c.ansi}m${c.dot} ${c.name}\x1b[0m` : `${c.dot} ${c.name}`;
}

export class Led {
  constructor(logger) {
    this.log = logger;
    this.base = { color: 'off', why: 'avvio' };
    this.blinkTimer = null;
  }

  /** Colore dello stato corrente: resta finché lo stato non cambia. */
  set(color, why) {
    const same = this.base.color === color && this.base.why === why;
    this.base = { color, why };
    if (this.blinkTimer) return; // durante i lampi il nuovo colore si vedrà alla fine
    if (!same) this.log.info(`LED → ${describe(color)}  ${why}`);
  }

  /** Esito: 3 lampi del colore, poi il colore dello stato. */
  blink(color, why) {
    clearTimeout(this.blinkTimer);
    this.log.info(`LED → 3 lampi ${describe(color)}  ${why}`);
    this.blinkTimer = setTimeout(() => {
      this.blinkTimer = null;
      this.log.info(`LED → ${describe(this.base.color)}  ${this.base.why} (fine lampi)`);
    }, BLINK_MS);
  }

  current() {
    return describe(this.base.color) + ` — ${this.base.why}`;
  }
}
