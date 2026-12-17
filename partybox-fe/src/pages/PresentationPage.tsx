import { useEffect } from 'react'
import { useIsFullscreen } from '../hooks/useFullscreen'
import { navigate, type Route } from '../router'
import '../styles/presentation.css'

/** Tasti per passare subito a un'altra pagina, restando a schermo intero. */
const SHORTCUTS: Partial<Record<string, Route>> = { d: '/dashboard', l: '/leaderboard' }

/**
 * Slide del corso (EdgeComputingIoT26, in `public/presentation.png`) a tutto schermo. Tasto F per lo schermo
 * intero (gestito per tutto il sito in App), D per passare subito alla dashboard e L alla classifica: la
 * navigazione è interna (niente ricaricamento), quindi lo schermo intero resta.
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
    <div className="pres-slide">
      <img className="pres-slide__img" src="/presentation.png" alt="Edge Computing in the IoT" />
      {!fullscreen && <p className="pres-slide__hint">Premi F per lo schermo intero</p>}
    </div>
  )
}
