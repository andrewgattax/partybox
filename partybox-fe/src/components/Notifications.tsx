import type { Notice } from '../hooks/useLiveFeed'

const ICONS: Record<Notice['kind'], string> = {
  started: '🌬️',
  result: '🍻',
  failed: '⚠️',
  unknown: '❓',
}

export function Notifications({ notices, onDismiss }: { notices: Notice[]; onDismiss: (id: number) => void }) {
  return (
    <div className="toasts" aria-live="polite" aria-relevant="additions">
      {notices.map((n) => (
        <div key={n.id} className={`toast toast--${n.kind}`} role="status">
          <span className="toast__icon" aria-hidden>
            {ICONS[n.kind]}
          </span>
          <div className="toast__text">
            <strong>{n.title}</strong>
            <span>{n.body}</span>
          </div>
          <button type="button" className="toast__close" onClick={() => onDismiss(n.id)} aria-label="Chiudi">
            ×
          </button>
        </div>
      ))}
    </div>
  )
}
