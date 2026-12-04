import type { LeaderboardEntry } from '../../api/types'
import { mgL, pad } from '../../format'

const MEDALS = ['gold', 'silver', 'bronze'] as const

/** Classifica compatta per il monitoraggio (top 10): il tabellone del TV in miniatura. */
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
        <ol className="mini">
          <li className="mini__head" aria-hidden>
            <span className="mini__cell mini__cell--rank">
              <span>Pos.</span>
            </span>
            <span className="mini__cell mini__cell--name">
              <span>Giocatore</span>
            </span>
            <span className="mini__cell mini__cell--score">
              <span>mg/l</span>
            </span>
          </li>
          {entries.slice(0, 10).map((e, i) => {
            const medal = MEDALS[i]
            const classes = ['mini__row', medal && `mini__row--${medal}`, e.user_id === highlightUserId && 'is-latest']
            return (
              <li key={e.user_id} className={classes.filter(Boolean).join(' ')}>
                <span className="mini__cell mini__cell--rank">
                  <span>{pad(e.rank)}</span>
                </span>
                <span className="mini__cell mini__cell--name">
                  <span className="mini__name">
                    <strong>
                      {e.first_name} {e.last_name}
                    </strong>
                    <small title={`${e.measurements_count} misure`}>
                      {e.last_percent}% · ×{e.measurements_count}
                    </small>
                  </span>
                </span>
                <span className="mini__cell mini__cell--score" title={`${e.last_value_mv} mV`}>
                  <span>{mgL(e.last_mg_l)}</span>
                </span>
              </li>
            )
          })}
        </ol>
      )}
      {entries && entries.length > 10 && <p className="more">+{entries.length - 10} altri</p>}
    </section>
  )
}
