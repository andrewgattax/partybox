import { useCountdown, useElapsed } from '../../hooks/useCountdown'
import type { ConnectionState, Measuring, SystemStatus } from '../../hooks/useLiveFeed'

/**
 * Stato globale del sistema in un pannello grande, colorato come il LED del lettore:
 * verde pronto, viola riscaldamento del sensore, blu registrazione, giallo misura in corso,
 * rosso se non connessi.
 */
export function SystemStatePanel(props: { status: SystemStatus | null; measuring: Measuring | null; connection: ConnectionState }) {
  const { status, measuring } = props
  const signupLeft = useCountdown(status?.state === 'SIGNUP' ? status.expires_at : null)
  const elapsed = useElapsed(status?.state === 'MEASURING' ? measuring?.started_at : null)

  const view: { tone: string; title: string; detail: string } =
    !status || props.connection !== 'open'
      ? { tone: 'unknown', title: 'Non connesso', detail: 'In attesa del backend…' }
      : status.state === 'SIGNUP'
        ? {
            tone: 'signup',
            title: 'Registrazione',
            detail: `In attesa della card sul lettore${signupLeft != null ? ` · ${signupLeft}s` : ''}`,
          }
        : status.state === 'MEASURING'
          ? {
              tone: 'measuring',
              title: 'Misura in corso',
              detail: `${measuring?.name ?? `Utente #${status.user_id}`} sta soffiando${elapsed != null ? ` · ${elapsed}s` : ''}`,
            }
          : status.state === 'WARMUP'
            ? {
                tone: 'warmup',
                title: 'Riscaldamento',
                detail: 'Il sensore si sta scaldando: il sistema accetta solo nuove registrazioni',
              }
            : { tone: 'idle', title: 'Pronto', detail: 'Il lettore accetta login e nuove registrazioni' }

  return (
    <section className={`card sysstate sysstate--${view.tone}`} aria-live="polite" aria-labelledby="sysstate-title">
      <h2 id="sysstate-title">Stato del sistema</h2>
      <div className="sysstate__body">
        <span className="sysstate__led" aria-hidden />
        <div>
          <p className="sysstate__title">{view.title}</p>
          <p className="sysstate__detail">{view.detail}</p>
        </div>
      </div>
    </section>
  )
}
