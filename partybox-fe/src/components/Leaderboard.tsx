import type { LeaderboardEntry } from '../api/types'

/** Fondo scala del sensore (SEN0569 a 3.3V): usato solo per la barra. */
const FULL_SCALE_MV = 3300

interface Props {
  entries: LeaderboardEntry[] | null
  generatedAt: string | null
  highlightUserId: number | null
  measuringUserId: number | null
}

const timeFmt = new Intl.DateTimeFormat('it-CH', { hour: '2-digit', minute: '2-digit' })

export function Leaderboard({ entries, generatedAt, highlightUserId, measuringUserId }: Props) {
  return (
    <section className="panel board" aria-labelledby="board-title">
      <header className="board__head">
        <h2 id="board-title">Classifica</h2>
        {generatedAt && <span className="board__meta">aggiornata alle {timeFmt.format(new Date(generatedAt))}</span>}
      </header>

      {entries === null ? (
        <p className="board__empty">Caricamento…</p>
      ) : entries.length === 0 ? (
        <p className="board__empty">Nessuna misura ancora. Chi apre le danze?</p>
      ) : (
        <table className="board__table">
          <thead>
            <tr>
              <th scope="col" className="col-rank">#</th>
              <th scope="col">Nome</th>
              <th scope="col" className="col-value">Miglior valore</th>
              <th scope="col" className="col-count">Misure</th>
            </tr>
          </thead>
          <tbody>
            {entries.map((e) => {
              const pct = Math.min(100, Math.max(0, (e.best_value_mv / FULL_SCALE_MV) * 100))
              const classes = [
                'row',
                e.rank <= 3 ? `row--top row--top${e.rank}` : '',
                e.user_id === highlightUserId ? 'row--flash' : '',
                e.user_id === measuringUserId ? 'row--measuring' : '',
              ]
                .filter(Boolean)
                .join(' ')
              return (
                // la key include il valore così la riga ri-anima quando cambia
                <tr key={`${e.user_id}-${e.best_value_mv}-${e.measurements_count}`} className={classes}>
                  <td className="col-rank">
                    <span className="rank">{e.rank}</span>
                  </td>
                  <td className="col-name">
                    {e.first_name} {e.last_name}
                  </td>
                  <td className="col-value">
                    <span className="value">
                      {e.best_value_mv}
                      <small> mV</small>
                    </span>
                    <span className="bar" aria-hidden>
                      <span className="bar__fill" style={{ width: `${pct}%` }} />
                    </span>
                  </td>
                  <td className="col-count">{e.measurements_count}</td>
                </tr>
              )
            })}
          </tbody>
        </table>
      )}
    </section>
  )
}
