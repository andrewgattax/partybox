import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react'
import {
  clearOverride,
  deleteAllMeasurements,
  deleteAllUsers,
  deleteUser,
  errorMessage,
  listUsers,
  setOverride,
  updateUser,
} from '../../api/admin'
import { isResting, type UserSummary } from '../../api/types'
import { mgL } from '../../format'
import type { LiveFeed } from '../../hooks/useLiveFeed'
import { ConfirmButton } from './ConfirmButton'
import { clock } from './format'

type Notice = { tone: 'ok' | 'error'; text: string } | null

const MAX_LEN = 100

/** Tab Utenti: elenco, modifica ed eliminazione, override delle misure, reset di misure e registrazioni. */
export function UsersTab({ feed }: { feed: LiveFeed }) {
  const [users, setUsers] = useState<UserSummary[] | null>(null)
  const [query, setQuery] = useState('')
  const [editing, setEditing] = useState<number | null>(null)
  const [notice, setNotice] = useState<Notice>(null)
  const [loadError, setLoadError] = useState<string | null>(null)

  const reload = useCallback(async () => {
    try {
      setUsers(await listUsers())
      setLoadError(null)
    } catch (err) {
      setLoadError(errorMessage(err))
    }
  }, [])

  // primo caricamento e dopo ogni riconnessione
  const online = feed.connection === 'open'
  useEffect(() => {
    if (!online) return
    const ac = new AbortController()
    listUsers(ac.signal)
      .then((list) => {
        setUsers(list)
        setLoadError(null)
      })
      .catch((err: unknown) => {
        if (!ac.signal.aborted) setLoadError(errorMessage(err))
      })
    return () => ac.abort()
  }, [online])

  // aggiornamenti live: nuove registrazioni, misure (contatori), modifiche da un'altra dashboard
  const { subscribe } = feed
  useEffect(
    () =>
      subscribe((msg) => {
        if (msg.type === 'user_registered' || msg.type === 'measure_result' || msg.type === 'data_changed') {
          void reload()
        }
      }),
    [subscribe, reload],
  )

  const busy = feed.status != null && !isResting(feed.status.state)
  const busyReason = busy
    ? feed.status?.state === 'SIGNUP'
      ? 'Non disponibile durante una registrazione'
      : 'Non disponibile durante una misura'
    : undefined

  const run = async (action: () => Promise<void>, ok: string) => {
    try {
      await action()
      setNotice({ tone: 'ok', text: ok })
      void reload()
    } catch (err) {
      setNotice({ tone: 'error', text: errorMessage(err) })
    }
  }

  const visible = useMemo(() => {
    const q = query.trim().toLowerCase()
    if (!users || !q) return users
    // ricerca per card solo con un pezzo di UID (esadecimale, separatori ammessi, almeno 4 cifre)
    const hex = q.replace(/[\s:-]/g, '')
    const byCard = hex.length >= 4 && /^[0-9a-f]+$/.test(hex)
    return users.filter(
      (u) =>
        `${u.first_name} ${u.last_name}`.toLowerCase().includes(q) ||
        (byCard && u.card_uid.toLowerCase().includes(hex)) ||
        String(u.user_id) === q,
    )
  }, [users, query])

  return (
    <div className="users">
      <section className="card users__list" aria-labelledby="users-title">
        <h2 id="users-title">
          Utenti <span className="count">{users?.length ?? 0}</span>
          <input
            className="users__search"
            type="search"
            placeholder="Cerca per nome, card o #id"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            aria-label="Cerca utente"
          />
        </h2>

        {notice && (
          <p className={`banner banner--${notice.tone === 'ok' ? 'info' : 'error'}`} role="status">
            {notice.text}
            <button type="button" className="banner__close" onClick={() => setNotice(null)} aria-label="Chiudi">
              ×
            </button>
          </p>
        )}
        {loadError && <p className="banner banner--error">Elenco non disponibile: {loadError}</p>}

        {!visible ? (
          <p className="empty">Caricamento…</p>
        ) : visible.length === 0 ? (
          <p className="empty">{query ? 'Nessun utente trovato.' : 'Nessun utente registrato.'}</p>
        ) : (
          <table className="utable">
            <thead>
              <tr>
                <th>#</th>
                <th>Nome</th>
                <th>Card NFC</th>
                <th>Registrato</th>
                <th className="num">Misure</th>
                <th className="num">Migliore</th>
                <th title="Valore imposto alle prossime misure, al posto di quello letto dall'etilometro">Override</th>
                <th aria-label="Azioni" />
              </tr>
            </thead>
            <tbody>
              {visible.map((u) =>
                editing === u.user_id ? (
                  <EditRow
                    key={u.user_id}
                    user={u}
                    onCancel={() => setEditing(null)}
                    onSave={async (first, last) => {
                      await run(() => updateUser(u.user_id, first, last).then(() => undefined), `Utente #${u.user_id} aggiornato`)
                      setEditing(null)
                    }}
                  />
                ) : (
                  <tr key={u.user_id}>
                    <td className="utable__id">{u.user_id}</td>
                    <td className="utable__name">
                      {u.first_name} {u.last_name}
                    </td>
                    <td>
                      <span className="uid">{u.card_uid}</span>
                    </td>
                    <td className="utable__muted">{clock(u.registered_at)}</td>
                    <td className="num">{u.measurements_count}</td>
                    <td className="num utable__best">
                      {u.best_mg_l != null ? `${mgL(u.best_mg_l)} mg/l · ${u.best_percent}%` : '—'}
                    </td>
                    <OverrideCell
                      user={u}
                      onSave={(value) =>
                        run(
                          () => setOverride(u.user_id, value).then(() => undefined),
                          `Override per ${u.first_name} ${u.last_name}: ${mgL(value)} mg/l`,
                        )
                      }
                      onClear={() => run(() => clearOverride(u.user_id), `Override tolto per ${u.first_name} ${u.last_name}`)}
                    />
                    <td className="utable__actions">
                      <button type="button" className="btn btn--ghost btn--sm" onClick={() => setEditing(u.user_id)}>
                        Modifica
                      </button>
                      <ConfirmButton
                        className="btn--sm"
                        confirmLabel="Confermi?"
                        disabled={busy}
                        title={busyReason}
                        onConfirm={() => run(() => deleteUser(u.user_id), `${u.first_name} ${u.last_name} eliminato`)}
                      >
                        Elimina
                      </ConfirmButton>
                    </td>
                  </tr>
                ),
              )}
            </tbody>
          </table>
        )}
      </section>

      <section className="card danger" aria-labelledby="danger-title">
        <h2 id="danger-title">Zona pericolosa</h2>
        <p className="danger__hint">
          Azioni irreversibili. Clicca una volta, poi di nuovo entro 4 secondi per confermare.
          {busy && <strong> {busyReason}.</strong>}
        </p>
        <div className="danger__item">
          <div>
            <h3>Azzera tutte le misure</h3>
            <p>La classifica torna vuota. Gli utenti e le loro card restano registrati.</p>
          </div>
          <ConfirmButton
            confirmLabel="Sì, azzera le misure"
            disabled={busy}
            title={busyReason}
            onConfirm={() => run(deleteAllMeasurements, 'Tutte le misure sono state eliminate')}
          >
            Azzera misure
          </ConfirmButton>
        </div>
        <div className="danger__item">
          <div>
            <h3>Elimina tutte le registrazioni</h3>
            <p>Elimina tutti gli utenti e tutte le misure: le card dovranno essere registrate di nuovo.</p>
          </div>
          <ConfirmButton
            confirmLabel="Sì, elimina tutto"
            disabled={busy}
            title={busyReason}
            onConfirm={() => run(deleteAllUsers, 'Tutte le registrazioni sono state eliminate')}
          >
            Elimina registrazioni
          </ConfirmButton>
        </div>
      </section>
    </div>
  )
}

function EditRow(props: { user: UserSummary; onCancel: () => void; onSave: (first: string, last: string) => Promise<void> }) {
  const [first, setFirst] = useState(props.user.first_name)
  const [last, setLast] = useState(props.user.last_name)
  const [saving, setSaving] = useState(false)
  const invalid = !first.trim() || !last.trim() || first.trim().length > MAX_LEN || last.trim().length > MAX_LEN

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (invalid) return
    setSaving(true)
    try {
      await props.onSave(first.trim(), last.trim())
    } finally {
      setSaving(false)
    }
  }

  return (
    <tr className="utable__editing">
      <td className="utable__id">{props.user.user_id}</td>
      <td colSpan={6}>
        <form id={`edit-${props.user.user_id}`} className="utable__form" onSubmit={(e) => void submit(e)}>
          <input value={first} onChange={(e) => setFirst(e.target.value)} aria-label="Nome" autoFocus />
          <input value={last} onChange={(e) => setLast(e.target.value)} aria-label="Cognome" />
        </form>
      </td>
      <td className="utable__actions">
        <button type="submit" form={`edit-${props.user.user_id}`} className="btn btn--primary btn--sm" disabled={invalid || saving}>
          Salva
        </button>
        <button type="button" className="btn btn--ghost btn--sm" onClick={props.onCancel}>
          Annulla
        </button>
      </td>
    </tr>
  )
}

/** Massimo che sta nel fondo scala del sensore (3300 mV, PROJECT_SPECS §6b): lo stesso limite del BE. */
const OVERRIDE_MAX = 2.06

/**
 * Override delle misure di un utente: finché è impostato, ogni sua misura viene salvata con questo valore
 * in mg/l, qualunque cosa legga l'etilometro.
 */
function OverrideCell(props: { user: UserSummary; onSave: (mgL: number) => Promise<void>; onClear: () => Promise<void> }) {
  const current = props.user.override_mg_l
  const [editing, setEditing] = useState(false)
  const [value, setValue] = useState('')
  const [saving, setSaving] = useState(false)

  const parsed = Number(value.replace(',', '.'))
  const invalid = value.trim() === '' || !Number.isFinite(parsed) || parsed < 0 || parsed > OVERRIDE_MAX

  const start = () => {
    setValue(current != null ? current.toFixed(2) : '')
    setEditing(true)
  }

  const save = async (e: FormEvent) => {
    e.preventDefault()
    if (invalid) return
    setSaving(true)
    try {
      await props.onSave(Math.round(parsed * 100) / 100)
      setEditing(false)
    } finally {
      setSaving(false)
    }
  }

  const clear = async () => {
    setSaving(true)
    try {
      await props.onClear()
    } finally {
      setSaving(false)
    }
  }

  if (editing) {
    return (
      <td className="utable__override is-editing">
        <form
          className="override__form"
          onSubmit={(e) => void save(e)}
          onKeyDown={(e) => e.key === 'Escape' && setEditing(false)}
        >
          <input
            type="number"
            inputMode="decimal"
            min={0}
            max={OVERRIDE_MAX}
            step={0.01}
            value={value}
            onChange={(e) => setValue(e.target.value)}
            aria-label={`Override in mg/l per ${props.user.first_name} ${props.user.last_name}`}
            placeholder="mg/l"
            autoFocus
          />
          <button type="submit" className="btn btn--primary btn--sm" disabled={invalid || saving}>
            Salva
          </button>
          <button type="button" className="btn btn--ghost btn--sm" onClick={() => setEditing(false)}>
            Annulla
          </button>
        </form>
      </td>
    )
  }

  return (
    <td className={`utable__override${current != null ? ' is-set' : ''}`}>
      <span className="override__row">
        {current != null ? (
          <>
            <span className="override__value" title="Le prossime misure useranno questo valore">
              {mgL(current)} mg/l · {props.user.override_percent}%
            </span>
            <button type="button" className="btn btn--ghost btn--sm" onClick={start} disabled={saving}>
              Cambia
            </button>
            <button type="button" className="btn btn--danger btn--sm" onClick={() => void clear()} disabled={saving}>
              Togli
            </button>
          </>
        ) : (
          <>
            <span className="utable__muted">—</span>
            <button type="button" className="btn btn--ghost btn--sm" onClick={start}>
              Imposta
            </button>
          </>
        )}
      </span>
    </td>
  )
}
