import { useState } from 'react'
import { errorMessage, setTakeoverEnabled } from '../../api/admin'

/**
 * Interruttore dell'annuncio "TOP DESIGNATED DRIVER" sul TV: spento, chi spodesta il primo sale sul
 * tabellone senza takeover; acceso, parte l'annuncio. Lo stato vive nel BE (arriva via WS `settings`),
 * così vale per tutti i TV aperti. `enabled` null = non ancora noto o BE non connesso.
 */
export function TakeoverPanel({ enabled }: { enabled: boolean | null }) {
  const [pending, setPending] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const toggle = async () => {
    if (enabled === null) return
    setPending(true)
    setError(null)
    try {
      await setTakeoverEnabled(!enabled)
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setPending(false)
    }
  }

  return (
    <section className={`card tvswitch${enabled ? ' is-on' : ''}`} aria-labelledby="takeover-title">
      <h2 id="takeover-title">Annuncio TV</h2>
      <div className="tvswitch__body">
        <div>
          <p className="tvswitch__title">{enabled === null ? '—' : enabled ? 'Attivo' : 'Disattivato'}</p>
          <p className="tvswitch__detail">
            {enabled
              ? 'Chi spodesta il primo fa partire “Top designated driver” sul TV'
              : 'Il nuovo primo sale in classifica senza annuncio'}
          </p>
        </div>
        <button
          type="button"
          className={`btn ${enabled ? 'btn--ghost' : 'btn--primary'}`}
          aria-pressed={enabled ?? undefined}
          disabled={enabled === null || pending}
          onClick={toggle}
        >
          {enabled ? 'Disattiva' : 'Attiva'}
        </button>
      </div>
      {error && <p className="banner banner--warn">{error}</p>}
    </section>
  )
}
