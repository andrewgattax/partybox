import { useEffect, useState, type CSSProperties } from 'react'
import '@fontsource/poppins/600.css'
import '@fontsource/poppins/800.css'
import '../styles/presentation.css'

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
 * animazioni in loop. Tasto F per lo schermo intero.
 */
export function PresentationPage() {
  const [fullscreen, setFullscreen] = useState(() => document.fullscreenElement != null)

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key.toLowerCase() !== 'f' || e.ctrlKey || e.metaKey || e.altKey) return
      if (document.fullscreenElement) void document.exitFullscreen()
      else void document.documentElement.requestFullscreen().catch(() => undefined)
    }
    const onChange = () => setFullscreen(document.fullscreenElement != null)
    window.addEventListener('keydown', onKey)
    document.addEventListener('fullscreenchange', onChange)
    return () => {
      window.removeEventListener('keydown', onKey)
      document.removeEventListener('fullscreenchange', onChange)
    }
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
