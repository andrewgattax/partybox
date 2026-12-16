import { useCallback, useEffect, useRef, useState, type CSSProperties } from 'react'
import type { LeaderboardEntry } from '../api/types'
import { CountUp } from '../components/leaderboard/CountUp'
import { FitText } from '../components/leaderboard/FitText'
import { TopTakeover } from '../components/leaderboard/TopTakeover'
import { useAudioUnlock } from '../components/leaderboard/takeoverSound'
import { useFlip } from '../components/leaderboard/useFlip'
import { mgL, pad } from '../format'
import type { LiveFeed } from '../hooks/useLiveFeed'
import '@fontsource/poppins/600.css'
import '@fontsource/poppins/600-italic.css'
import '@fontsource/poppins/700.css'
import '@fontsource/poppins/800.css'
import '../styles/leaderboard.css'

/** Top 10 sempre visibile, in due tabelle affiancate da 5 righe (1–5 e 6–10). */
const SLOTS = 10
const PER_TABLE = 5

const TICKER = [
  'Registrati in cassa e sfida la classifica',
  'Più alto il numero, più alta la gloria',
  'Il designated driver offre l’acqua',
  'Bevi responsabilmente · torna a casa in taxi',
  'Una card, una leggenda',
]

const MEDALS = ['gold', 'silver', 'bronze'] as const

/**
 * Con un nuovo primo il tabellone mostra ancora la classifica precedente per questo tempo, così il
 * nome non si vede salire prima che l'annuncio copra lo schermo.
 */
const HOLD_MS = 2000

/** Schermata per il TV sopra il DJ: solo classifica, festa e annuncio del nuovo primo. */
export function LeaderboardPage({ feed }: { feed: LiveFeed }) {
  const entries = feed.entries
  // audio dell'annuncio: il browser lo blocca finché qualcuno non clicca o preme un tasto sulla pagina
  const audio = useAudioUnlock()

  // ---- nuovo primo in classifica (annuncio solo se attivato dalla dashboard) ----
  const [queue, setQueue] = useState<LeaderboardEntry[]>([])
  // chi ha appena fatto una misura: l'annuncio parte solo se è lui il nuovo primo, non per un primo
  // cambiato da un'eliminazione o da un reset fatto dalla dashboard
  const [justMeasured, setJustMeasured] = useState<number | null>(null)
  // ultima classifica già valutata (null = primo snapshot non ancora arrivato)
  const [seen, setSeen] = useState(entries)
  // classifica trattenuta mentre parte l'annuncio (null = mostra quella live); holdId riavvia il timer
  const [held, setHeld] = useState<LeaderboardEntry[] | null>(null)
  const [holdId, setHoldId] = useState(0)

  // deciso durante il render, non in un effect: il nuovo primo non deve finire sul tabellone
  // nemmeno per un frame prima che l'annuncio copra lo schermo
  if (entries !== seen) {
    setSeen(entries)
    const top = entries?.[0]
    // serve un primo da spodestare: chi entra in una classifica vuota compare e basta. Con l'annuncio
    // disattivato dalla dashboard il nuovo primo sale sul tabellone senza takeover
    const previousTop = seen?.[0]
    if (feed.takeoverEnabled && previousTop && top && top.user_id !== previousTop.user_id && top.user_id === justMeasured) {
      setQueue((q) => [...q, top])
      setHeld(held ?? seen)
      setHoldId((n) => n + 1)
    }
    setJustMeasured(null)
  }

  useEffect(() => {
    if (!held) return
    const timer = window.setTimeout(() => setHeld(null), HOLD_MS)
    return () => clearTimeout(timer)
  }, [held, holdId])

  const shown = held ?? entries
  const rootRef = useRef<HTMLDivElement>(null)
  useFlip(rootRef, shown)

  const { subscribe } = feed
  useEffect(
    () =>
      subscribe((msg) => {
        if (msg.type === 'measure_result') setJustMeasured(msg.user_id)
        if (msg.type === 'data_changed') setJustMeasured(null)
      }),
    [subscribe],
  )

  // tasto T: prova dell'annuncio con il primo attuale (per controllare il TV)
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key.toLowerCase() === 't' && entries?.[0]) setQueue((q) => [...q, entries[0]])
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [entries])

  // annunci già conclusi: identifica quello corrente. Non dipende dalla lunghezza della coda, così un
  // nuovo annuncio accodato non fa ripartire (animazione e audio) quello in corso
  const [doneCount, setDoneCount] = useState(0)
  // unico per ogni apertura della pagina: rientrando, doneCount riparte da 0 ma l'id non si ripete
  const [pageId] = useState(() => Math.random().toString(36).slice(2, 8))
  const finishTakeover = useCallback(() => {
    setQueue((q) => q.slice(1))
    setDoneCount((n) => n + 1)
  }, [])

  // riga appena aggiornata: pulsazione, riavviata a ogni nuova classifica (chiave = generated_at)
  const pulseUserId = held ? null : feed.lastResultUserId
  const pulseKey = feed.generatedAt

  // posti 1–10: quelli senza misura restano visibili con "—"
  const slots = Array.from({ length: SLOTS }, (_, i) => shown?.[i] ?? null)
  const tables = [slots.slice(0, PER_TABLE), slots.slice(PER_TABLE)]

  return (
    <div className="lb" ref={rootRef}>
      <header className="lb__head">
        <p className="lb__kicker">
          <span className="lb__live" aria-hidden />
          Classifica live
        </p>
        <h1 className="lb__title">
          <span className="lb__medal" aria-hidden>
            🏅
          </span>
          Partybox
          <span className="lb__medal" aria-hidden>
            🏅
          </span>
        </h1>
      </header>

      {shown === null ? (
        <p className="lb__empty">{feed.connection === 'open' ? 'Caricamento…' : 'Connessione alla classifica…'}</p>
      ) : (
        <main className="lb__board">
          {tables.map((rows, t) => (
            <section key={t} className="lb__table">
              <div className="lb__thead" aria-hidden>
                <span className="lb__cell lb__cell--rank">
                  <span>Pos.</span>
                </span>
                <span className="lb__cell lb__cell--name">
                  <span>Giocatore</span>
                </span>
                <span className="lb__cell lb__cell--score">
                  <span>mg/l</span>
                </span>
              </div>
              <ol className="lb__rows" start={t * PER_TABLE + 1}>
                {rows.map((e, i) => {
                  const position = t * PER_TABLE + i + 1
                  return e ? (
                    <Row
                      key={e.user_id}
                      entry={e}
                      medal={MEDALS[position - 1]}
                      pulse={pulseUserId === e.user_id ? pulseKey : undefined}
                    />
                  ) : (
                    <EmptyRow key={`empty-${position}`} position={position} />
                  )
                })}
              </ol>
            </section>
          ))}
        </main>
      )}

      <footer className="lb__ticker" aria-hidden>
        <div className="lb__ticker-track">
          {[0, 1].map((copy) => (
            <span key={copy}>
              {feed.measuring?.name && <b>🎤 {feed.measuring.name} sta soffiando…</b>}
              {TICKER.map((t) => (
                <span key={t}>{t}</span>
              ))}
            </span>
          ))}
        </div>
      </footer>

      {feed.connection !== 'open' && shown !== null && <div className="lb__offline">riconnessione…</div>}

      {audio === 'locked' && (
        <div className="lb__audio" role="status">
          <span aria-hidden>🔇</span> Clicca o premi un tasto per attivare l'audio
        </div>
      )}

      {queue[0] && (
        <TopTakeover
          key={`${pageId}-${doneCount}`}
          id={`${pageId}-${doneCount}`}
          entry={queue[0]}
          onDone={finishTakeover}
        />
      )}
    </div>
  )
}

function Row(props: {
  entry: LeaderboardEntry
  medal?: (typeof MEDALS)[number]
  /** Presente se la riga è appena stata aggiornata: cambia a ogni nuova classifica per riavviare l'effetto. */
  pulse?: string | null
}) {
  const { entry: e, medal, pulse } = props
  const classes = ['lb__row', medal && `lb__row--${medal}`, pulse !== undefined && 'is-pulsing']
  return (
    <li
      data-flip={`u${e.user_id}`}
      className={classes.filter(Boolean).join(' ')}
      style={medal ? ({ '--shimmer-delay': `${MEDALS.indexOf(medal) * 1.3}s` } as CSSProperties) : undefined}
    >
      {pulse !== undefined && <span key={pulse ?? ''} className="lb__burst" aria-hidden />}
      <span className="lb__cell lb__cell--rank">
        <span>{pad(e.rank)}</span>
      </span>
      <span className="lb__cell lb__cell--name">
        <FitText className="lb__name">
          {e.first_name} {e.last_name}
        </FitText>
      </span>
      <span className="lb__cell lb__cell--score">
        <span>
          <CountUp value={e.last_mg_l} format={mgL} />
        </span>
      </span>
    </li>
  )
}

/** Posto ancora libero. */
function EmptyRow({ position }: { position: number }) {
  return (
    <li className="lb__row lb__row--empty" aria-label={`Posto ${position} libero`}>
      <span className="lb__cell lb__cell--rank">
        <span>{pad(position)}</span>
      </span>
      <span className="lb__cell lb__cell--name">
        <span className="lb__name">—</span>
      </span>
      <span className="lb__cell lb__cell--score">
        <span>—</span>
      </span>
    </li>
  )
}
