import type { ConnectionState } from '../hooks/useLiveFeed'

export function ConnectionBadge({ connection, retryIn }: { connection: ConnectionState; retryIn: number | null }) {
  const label =
    connection === 'open'
      ? 'Live'
      : connection === 'connecting'
        ? 'Connessione…'
        : retryIn
          ? `Disconnesso · riprovo tra ${retryIn}s`
          : 'Riconnessione…'
  return (
    <span className={`conn conn--${connection}`} role="status" aria-live="polite">
      <span className="conn__dot" aria-hidden />
      {label}
    </span>
  )
}
