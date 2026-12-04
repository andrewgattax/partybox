import { useEffect, useState, type CSSProperties } from 'react'
import type { LeaderboardEntry } from '../../api/types'
import { Confetti } from './Confetti'
import { mgL } from '../../format'
import { CountUp } from './CountUp'
import { playTakeoverSound } from './takeoverSound'

type Stage = 'blackout' | 'headline' | 'suspense' | 'reveal' | 'exit'

/** Tempi della sequenza (ms dall'inizio). Totale ~11 s. */
const TIMELINE: [Stage, number][] = [
  ['blackout', 0],
  ['headline', 900],
  ['suspense', 3600],
  ['reveal', 6900],
  ['exit', 10600],
]
const DONE_AT = 11400

const TAGLINES = [
  'Il palloncino ha parlato',
  'Stasera guida qualcun altro',
  'Nuovo re della pista',
  'Applausi (e un bicchiere d’acqua)',
  'La classifica trema',
]

const HEADLINE = 'TOP DESIGNATED DRIVER'
const SCRAMBLE = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ#@$%&!?*'

/**
 * Annuncio a tutto schermo del nuovo primo in classifica: blackout, titolo, suspense con il nome
 * che "gira" come una slot machine, rivelazione con valore e coriandoli, poi torna alla classifica.
 */
export function TopTakeover(props: {
  /** Identifica l'annuncio: l'audio parte una sola volta per id. */
  id: string
  entry: LeaderboardEntry
  onDone: () => void
}) {
  const { id, entry, onDone } = props
  const [stage, setStage] = useState<Stage>('blackout')
  const [tagline] = useState(() => TAGLINES[Math.floor(Math.random() * TAGLINES.length)])
  const name = `${entry.first_name} ${entry.last_name}`.toUpperCase()

  // l'audio parte insieme all'animazione (al blackout)
  useEffect(() => {
    playTakeoverSound(id)
  }, [id])

  useEffect(() => {
    const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches
    const scale = reduce ? 0.5 : 1
    const timers = TIMELINE.slice(1).map(([s, at]) => window.setTimeout(() => setStage(s), at * scale))
    timers.push(window.setTimeout(onDone, DONE_AT * scale))
    return () => timers.forEach(clearTimeout)
  }, [onDone])

  const scrambled = useScramble(name, stage === 'suspense', 3300)

  return (
    <div className={`takeover takeover--${stage}`} role="alert" aria-live="assertive">
      <div className="takeover__flash" aria-hidden />
      <div className="takeover__rays" aria-hidden />

      {(stage === 'headline' || stage === 'suspense') && (
        <div className="takeover__headline">
          <p className="takeover__kicker">⚠ Abbiamo un nuovo</p>
          <h1 className="takeover__title" aria-label={HEADLINE}>
            {/* lettere animate una a una, ma raggruppate per parola: si va a capo solo tra le parole */}
            {HEADLINE.split(' ').map((word, w, words) => {
              const offset = words.slice(0, w).join(' ').length + (w > 0 ? 1 : 0)
              return (
                <span key={w} className="takeover__word">
                  {word.split('').map((ch, i) => (
                    <span key={i} style={{ '--i': offset + i } as CSSProperties}>
                      {ch}
                    </span>
                  ))}
                </span>
              )
            })}
          </h1>
        </div>
      )}

      {stage === 'suspense' && (
        <div className="takeover__suspense">
          <p className="takeover__drumroll">e il nuovo re della pista è…</p>
          <p className="takeover__scramble" aria-hidden>
            <span>{scrambled}</span>
          </p>
        </div>
      )}

      {(stage === 'reveal' || stage === 'exit') && (
        <div className="takeover__reveal">
          <div className="takeover__crown" aria-hidden>
            👑
          </div>
          <div className="takeover__plate">
            <h2 className="takeover__name">{name}</h2>
          </div>
          <p className="takeover__value">
            <span>
              <CountUp value={entry.last_mg_l} duration={1800} fromZero format={mgL} />
              <small>mg/l</small>
            </span>
          </p>
          <p className="takeover__tagline">{tagline}</p>
          <Confetti />
        </div>
      )}
    </div>
  )
}

/** Testo che cicla caratteri casuali e si "blocca" lettera per lettera entro `lockMs`. */
function useScramble(target: string, active: boolean, lockMs: number): string {
  const [text, setText] = useState(() => target.replace(/\S/g, '?'))

  useEffect(() => {
    if (!active) return
    const start = performance.now()
    const timer = window.setInterval(() => {
      const t = (performance.now() - start) / lockMs
      // le lettere si bloccano da sinistra a destra nella seconda metà
      const locked = Math.floor(Math.max(0, (t - 0.45) / 0.55) * target.length)
      setText(
        target
          .split('')
          .map((ch, i) => (ch === ' ' || i < locked ? ch : SCRAMBLE[Math.floor(Math.random() * SCRAMBLE.length)]))
          .join(''),
      )
    }, 55)
    return () => clearInterval(timer)
  }, [active, target, lockMs])

  return text
}
