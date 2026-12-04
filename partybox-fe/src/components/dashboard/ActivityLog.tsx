import type { LeaderboardEntry, MeasurementLog, Registration } from '../../api/types'
import { mgL } from '../../format'
import { clock } from './format'

export function RegistrationsLog({ items }: { items: Registration[] }) {
  return (
    <section className="card card--scroll" aria-labelledby="reg-title">
      <h2 id="reg-title">
        Registrazioni <span className="count">{items.length}</span>
      </h2>
      {items.length === 0 ? (
        <p className="empty">Ancora nessuna registrazione.</p>
      ) : (
        <ul className="log">
          {items.map((r) => (
            <li key={r.user_id}>
              <time>{clock(r.registered_at)}</time>
              <span className="log__main">
                {r.first_name} {r.last_name}
              </span>
              <span className="uid" title="UID della card NFC">
                {r.card_uid}
              </span>
              <span className="log__meta">#{r.user_id}</span>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

/** Nuove entrate in classifica: ogni misura salvata, con la posizione attuale dell'utente. */
export function MeasurementsLog({ items, entries }: { items: MeasurementLog[]; entries: LeaderboardEntry[] | null }) {
  const rankOf = new Map(entries?.map((e) => [e.user_id, e.rank]) ?? [])
  return (
    <section className="card card--scroll" aria-labelledby="meas-title">
      <h2 id="meas-title">
        Misure in classifica <span className="count">{items.length}</span>
      </h2>
      {items.length === 0 ? (
        <p className="empty">Ancora nessuna misura.</p>
      ) : (
        <ul className="log">
          {items.map((m) => (
            <li key={`${m.user_id}@${m.measured_at}`}>
              <time>{clock(m.measured_at)}</time>
              <span className="log__main">
                {m.first_name} {m.last_name}
              </span>
              <span className="log__value" title={`${m.value_mv} mV`}>
                {mgL(m.mg_l)} mg/l · {m.percent}%
              </span>
              <span className="log__meta">{rankOf.has(m.user_id) ? `${rankOf.get(m.user_id)}°` : ''}</span>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}
