import { useEffect, useState, type ReactNode } from 'react'

/**
 * Pulsante per azioni distruttive: il primo click lo "arma" (chiede conferma per qualche secondo),
 * il secondo esegue. Niente popup del browser.
 */
export function ConfirmButton(props: {
  children: ReactNode
  confirmLabel: string
  onConfirm: () => void | Promise<void>
  disabled?: boolean
  className?: string
  title?: string
}) {
  const [armed, setArmed] = useState(false)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    if (!armed) return
    const timer = window.setTimeout(() => setArmed(false), 4000)
    return () => clearTimeout(timer)
  }, [armed])

  const onClick = async () => {
    if (!armed) {
      setArmed(true)
      return
    }
    setArmed(false)
    setBusy(true)
    try {
      await props.onConfirm()
    } finally {
      setBusy(false)
    }
  }

  return (
    <button
      type="button"
      className={`btn btn--danger${armed ? ' is-armed' : ''}${props.className ? ` ${props.className}` : ''}`}
      onClick={() => void onClick()}
      disabled={props.disabled || busy}
      title={props.title}
    >
      {busy ? 'Attendi…' : armed ? props.confirmLabel : props.children}
    </button>
  )
}
