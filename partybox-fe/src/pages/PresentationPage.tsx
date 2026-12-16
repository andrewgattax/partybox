import { useEffect, type CSSProperties } from 'react'
import { useIsFullscreen } from '../hooks/useFullscreen'
import { navigate, type Route } from '../router'
import '@fontsource/poppins/600.css'
import '@fontsource/poppins/800.css'
import '../styles/presentation.css'

/** Tasti per passare subito a un'altra pagina, restando a schermo intero. */
const SHORTCUTS: Partial<Record<string, Route>> = { d: '/dashboard', l: '/leaderboard' }

/** Autori del progetto, nelle celle sotto il titolo. */
const AUTHORS = ['Manuel Montaruli', 'Andrea Gatta', 'Matteo De Finis']

/** Bollicine che salgono sullo sfondo: posizioni fisse, così la pagina è uguale a ogni apertura. */
const BUBBLES = Array.from({ length: 22 }, (_, i) => ({
  left: (i * 37 + 11) % 100,
  size: 0.8 + ((i * 7) % 5) * 0.55,
  duration: 11 + ((i * 5) % 9),
  delay: -((i * 13) % 20),
}))

/**
 * Sfondo per la presentazione del progetto: titolo PARTYBOX nello stile del tabellone, con poche
 * animazioni in loop. Tasto F per lo schermo intero (gestito per tutto il sito in App), D per passare subito
 * alla dashboard e L alla classifica: la navigazione è interna (niente ricaricamento), quindi lo schermo intero resta.
 */
export function PresentationPage() {
  const fullscreen = useIsFullscreen()

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.ctrlKey || e.metaKey || e.altKey || e.repeat) return
      const to = SHORTCUTS[e.key.toLowerCase()]
      if (to) navigate(to)
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [])

  return (
    <div className={`pres${fullscreen ? ' is-fullscreen' : ''}`}>
      <div className="pres__bands" aria-hidden />
      <div className="pres__bubbles" aria-hidden>
        {BUBBLES.map((b, i) => (
          <span
            key={i}
            style={
              {
                '--left': `${b.left}%`,
                '--size': `${b.size}vh`,
                '--duration': `${b.duration}s`,
                '--delay': `${b.delay}s`,
              } as CSSProperties
            }
          />
        ))}
      </div>

      <main className="pres__hero">
        <p className="pres__kicker">
          <span className="pres__live" aria-hidden />
          Progetto <span className="pres__iot">IoT</span>
        </p>
        <h1 className="pres__title">
          <span className="pres__medal" aria-hidden>
            🏅
          </span>
          <span className="pres__word" data-text="PartyBox">
            PartyBox
          </span>
          <span className="pres__medal" aria-hidden>
            🏅
          </span>
        </h1>
        <p className="pres__tagline">
          {AUTHORS.map((name) => (
            <span key={name} className="pres__cell">
              <span>{name}</span>
            </span>
          ))}
        </p>
      </main>

      {!fullscreen && <p className="pres__hint">Premi F per lo schermo intero</p>}
    </div>
  )
}
