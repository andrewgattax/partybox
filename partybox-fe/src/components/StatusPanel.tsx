import { useCountdown, useElapsed } from '../hooks/useCountdown'
import type { Measuring, SystemStatus } from '../hooks/useLiveFeed'

interface Props {
  status: SystemStatus | null
  measuring: Measuring | null
}

/** Stato globale del BE (IDLE / SIGNUP / MEASURING), PROJECT_SPECS §4.1. */
export function StatusPanel({ status, measuring }: Props) {
  const remaining = useCountdown(status?.state === 'SIGNUP' ? status.expires_at : null)
  const elapsed = useElapsed(status?.state === 'MEASURING' ? measuring?.started_at : null)

  if (!status) {
    return (
      <section className="panel status status--unknown" aria-live="polite">
        <p className="status__label">Stato</p>
        <p className="status__title">Sconosciuto</p>
        <p className="status__hint">In attesa della connessione al server…</p>
      </section>
    )
  }

  switch (status.state) {
    case 'IDLE':
      return (
        <section className="panel status status--idle" aria-live="polite">
          <p className="status__label">Stato</p>
          <p className="status__title">Pronto</p>
          <p className="status__hint">Appoggia la tua card sul lettore NFC per iniziare una misura.</p>
        </section>
      )
    case 'SIGNUP':
      return (
        <section className="panel status status--signup" aria-live="polite">
          <p className="status__label">Stato</p>
          <p className="status__title">Registrazione in corso</p>
          <p className="status__hint">
            Il lettore attende una nuova card{remaining !== null ? ` · ${remaining}s` : ''}. Le misure sono in pausa.
          </p>
        </section>
      )
    case 'MEASURING': {
      const who = measuring?.name ?? (status.user_id !== undefined ? `Utente #${status.user_id}` : 'Qualcuno')
      return (
        <section className="panel status status--measuring" aria-live="polite">
          <p className="status__label">Stato</p>
          <p className="status__title">Misura in corso</p>
          <p className="status__who">{who}</p>
          <p className="status__hint">
            Soffia nel sensore{elapsed !== null ? ` · ${elapsed}s` : ''}
          </p>
          <div className="status__pulse" aria-hidden />
        </section>
      )
    }
  }
}
