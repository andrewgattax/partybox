import type { LeaderboardEntry } from '../../api/types'
import { mgL } from '../../format'

/** Classifica compatta per il monitoraggio (top 10). */
export function MiniLeaderboard({ entries, highlightUserId }: { entries: LeaderboardEntry[] | null; highlightUserId: number | null }) {
  return (
    <section className="card" aria-labelledby="mini-title">
      <h2 id="mini-title">
        Classifica{' '}
        <a className="link" href="/leaderboard" target="_blank" rel="noreferrer">
          apri schermo TV ↗
        </a>
      </h2>
      {!entries ? (
        <p className="empty">Caricamento…</p>
      ) : entries.length === 0 ? (
        <p className="empty">Classifica vuota.</p>
      ) : (
        <table className="mini">
          <tbody>
            {entries.slice(0, 10).map((e) => (
              <tr key={e.user_id} className={e.user_id === highlightUserId ? 'is-latest' : undefined}>
                <td className="mini__rank">{e.rank}</td>
                <td>
                  {e.first_name} {e.last_name}
                </td>
                <td className="mini__value" title={`${e.last_value_mv} mV`}>
                  {mgL(e.last_mg_l)} mg/l
                </td>
                <td className="mini__pct">{e.last_percent}%</td>
                <td className="mini__count">×{e.measurements_count}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {entries && entries.length > 10 && <p className="more">+{entries.length - 10} altri</p>}
    </section>
  )
}
