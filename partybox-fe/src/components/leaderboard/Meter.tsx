import type { CSSProperties } from 'react'
import { CountUp } from './CountUp'

/**
 * Barra 0–100 (scala di PROJECT_SPECS §6b). Al momento NON è usata dalla classifica: tenuta qui
 * per poterla rimettere (stili `.lb__meter*` in leaderboard.css).
 *
 * Il gradiente è disegnato su tutta la lunghezza e la parte non raggiunta viene nascosta
 * (clip-path): così il colore dipende dal valore, non dalla lunghezza riempita.
 */
export function Meter({ percent }: { percent: number }) {
  const fill = Math.max(2, Math.min(100, percent))
  return (
    <span className="lb__meter">
      <span className="lb__meter-track" aria-hidden>
        <span className="lb__meter-fill" style={{ '--fill': `${fill}%` } as CSSProperties} />
      </span>
      <span className="lb__meter-pct">
        <CountUp value={percent} />%
      </span>
    </span>
  )
}
