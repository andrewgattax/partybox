import { useState, type FormEvent, type ReactNode } from 'react'
import type { Phase } from '../api/types'
import { useCountdown } from '../hooks/useCountdown'
import { useSignup, type SignupState } from '../hooks/useSignup'

const MAX_LEN = 100

const FAIL_MESSAGES: Record<string, string> = {
  already_registered: 'Questa card è già registrata a un altro utente.',
  internal_error: 'Errore del server durante la registrazione. Riprova.',
}

type Field = 'first_name' | 'last_name'

/** Form di registrazione card: POST /api/signup + stream SSE (PROJECT_SPECS §3.2, §5c). */
export function SignupPanel({ systemState }: { systemState: Phase | undefined }) {
  const { state, start, cancel, reset } = useSignup()
  const [firstName, setFirstName] = useState('')
  const [lastName, setLastName] = useState('')
  const [localErrors, setLocalErrors] = useState<Partial<Record<Field, string>>>({})

  const active = state.phase === 'submitting' || state.phase === 'waiting'
  const serverErrors: Partial<Record<string, string>> =
    state.phase === 'invalid' ? Object.fromEntries(state.errors.map((e) => [e.field, e.message])) : {}
  const errorFor = (f: Field) => localErrors[f] ?? serverErrors[f]

  const onSubmit = (e: FormEvent) => {
    e.preventDefault()
    const first = firstName.trim()
    const last = lastName.trim()
    const errs: Partial<Record<Field, string>> = {}
    if (!first) errs.first_name = 'Inserisci il nome'
    else if (first.length > MAX_LEN) errs.first_name = `Massimo ${MAX_LEN} caratteri`
    if (!last) errs.last_name = 'Inserisci il cognome'
    else if (last.length > MAX_LEN) errs.last_name = `Massimo ${MAX_LEN} caratteri`
    setLocalErrors(errs)
    if (Object.keys(errs).length > 0) return
    void start({ first_name: first, last_name: last })
  }

  const again = () => {
    reset()
    setFirstName('')
    setLastName('')
  }

  return (
    <section className="panel signup" aria-labelledby="signup-title">
      <h2 id="signup-title">Registra un nuovo utente</h2>

      {state.phase === 'waiting' ? (
        <Waiting expiresAt={state.expiresAt} name={`${firstName.trim()} ${lastName.trim()}`} onCancel={cancel} />
      ) : state.phase === 'done' ? (
        <Outcome tone="ok" title="Registrazione completata!" onAgain={again} againLabel="Registra un'altra card">
          Ciao {firstName.trim()}! Ora appoggia la card sul lettore per fare la tua prima misura.
        </Outcome>
      ) : (
        <form onSubmit={onSubmit} noValidate>
          <p className="signup__intro">Inserisci nome e cognome, poi fai appoggiare la card NFC sul lettore.</p>
          <TextField
            id="first_name"
            label="Nome"
            value={firstName}
            onChange={setFirstName}
            error={errorFor('first_name')}
            disabled={active}
            autoComplete="given-name"
          />
          <TextField
            id="last_name"
            label="Cognome"
            value={lastName}
            onChange={setLastName}
            error={errorFor('last_name')}
            disabled={active}
            autoComplete="family-name"
          />

          <Banner state={state} systemState={systemState} />

          <div className="signup__actions">
            <button type="submit" className="btn btn--primary" disabled={active}>
              {state.phase === 'submitting' ? 'Invio…' : 'Registrati'}
            </button>
            {state.phase === 'submitting' && (
              <button type="button" className="btn btn--ghost" onClick={cancel}>
                Annulla
              </button>
            )}
          </div>
        </form>
      )}
    </section>
  )
}

function Banner({ state, systemState }: { state: SignupState; systemState: Phase | undefined }) {
  switch (state.phase) {
    case 'busy':
      // il sistema è tornato libero: l'avviso non serve più
      if (systemState === 'IDLE') return null
      return (
        <p className="banner banner--warn" role="alert">
          <strong>Sistema occupato.</strong> {state.detail ?? 'Riprova tra qualche secondo.'}
        </p>
      )
    case 'invalid':
      return (
        <p className="banner banner--error" role="alert">
          {state.detail ?? 'Controlla i campi evidenziati.'}
        </p>
      )
    case 'failed':
      return (
        <p className="banner banner--error" role="alert">
          {FAIL_MESSAGES[state.reason] ?? `Registrazione fallita (${state.reason}).`}
        </p>
      )
    case 'expired':
      return (
        <p className="banner banner--warn" role="alert">
          Tempo scaduto: nessuna card scansionata. Riprova.
        </p>
      )
    case 'cancelled':
      return <p className="banner banner--info">Registrazione annullata.</p>
    case 'error':
      return (
        <p className="banner banner--error" role="alert">
          {state.message}
        </p>
      )
    default:
      if (systemState && systemState !== 'IDLE') {
        return (
          <p className="banner banner--info">
            {systemState === 'MEASURING' ? 'Misura in corso: attendi che finisca.' : 'Un\'altra registrazione è in corso.'}
          </p>
        )
      }
      return null
  }
}

function Waiting({ expiresAt, name, onCancel }: { expiresAt: string; name: string; onCancel: () => void }) {
  const remaining = useCountdown(expiresAt)
  return (
    <div className="waiting" aria-live="polite">
      <div className="waiting__card" aria-hidden>
        <span className="waiting__wave" />
        <span className="waiting__wave waiting__wave--2" />
        <span className="waiting__chip">NFC</span>
      </div>
      <p className="waiting__title">Appoggia la card sul lettore</p>
      <p className="waiting__name">{name}</p>
      <p className="waiting__countdown">
        <span>{remaining ?? '—'}</span>s
      </p>
      <button type="button" className="btn btn--ghost" onClick={onCancel}>
        Annulla
      </button>
    </div>
  )
}

function Outcome(props: {
  tone: 'ok'
  title: string
  children: ReactNode
  onAgain: () => void
  againLabel: string
}) {
  return (
    <div className={`outcome outcome--${props.tone}`} role="status">
      <p className="outcome__title">{props.title}</p>
      <p>{props.children}</p>
      <button type="button" className="btn btn--primary" onClick={props.onAgain}>
        {props.againLabel}
      </button>
    </div>
  )
}

function TextField(props: {
  id: Field
  label: string
  value: string
  onChange: (v: string) => void
  error?: string
  disabled: boolean
  autoComplete: string
}) {
  const errId = `${props.id}-error`
  return (
    <div className={`field${props.error ? ' field--error' : ''}`}>
      <label htmlFor={props.id}>{props.label}</label>
      <input
        id={props.id}
        name={props.id}
        value={props.value}
        onChange={(e) => props.onChange(e.target.value)}
        disabled={props.disabled}
        maxLength={MAX_LEN + 20}
        autoComplete={props.autoComplete}
        aria-invalid={props.error ? true : undefined}
        aria-describedby={props.error ? errId : undefined}
      />
      {props.error && (
        <span id={errId} className="field__error">
          {props.error}
        </span>
      )}
    </div>
  )
}
