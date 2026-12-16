import { useCallback, useEffect, useRef, useState } from 'react'
import { cancelSignup, ProblemError, signup, type SignupRequest } from '../api/signup'
import type { FieldViolation, SignupFailReason } from '../api/types'

export type SignupState =
  | { phase: 'idle' }
  | { phase: 'submitting' }
  | { phase: 'waiting'; requestId: string; expiresAt: string }
  | { phase: 'done'; userId: number }
  | { phase: 'failed'; reason: SignupFailReason }
  | { phase: 'expired' }
  | { phase: 'busy'; detail?: string }
  /** 409 `reader_offline`: il lettore NFC è spento, nessuna card potrebbe essere scansionata. */
  | { phase: 'reader_offline' }
  | { phase: 'invalid'; errors: FieldViolation[]; detail?: string }
  | { phase: 'error'; message: string }
  | { phase: 'cancelled' }

/**
 * Stato del signup: una sola richiesta alla volta, annullabile.
 * Annulla (bottone, smontaggio, chiusura pagina) chiama `POST /api/signup/{id}/cancel`, così il BE torna
 * subito IDLE, poi chiude lo stream.
 */
export function useSignup() {
  const [state, setState] = useState<SignupState>({ phase: 'idle' })
  const controller = useRef<AbortController | null>(null)
  /** request_id del signup in attesa dello scan: serve per annullarlo. */
  const pendingId = useRef<string | null>(null)

  const start = useCallback(async (req: SignupRequest) => {
    controller.current?.abort()
    const ac = new AbortController()
    controller.current = ac
    setState({ phase: 'submitting' })

    try {
      const result = await signup(req, ac.signal, (ev) => {
        if (ev.event === 'waiting') {
          pendingId.current = ev.request_id
          setState({ phase: 'waiting', requestId: ev.request_id, expiresAt: ev.expires_at })
        }
      })
      switch (result.event) {
        case 'done':
          setState({ phase: 'done', userId: result.user_id })
          break
        case 'failed':
          setState({ phase: 'failed', reason: result.reason })
          break
        case 'expired':
          setState({ phase: 'expired' })
          break
        case 'cancelled':
          setState({ phase: 'cancelled' })
          break
      }
    } catch (err) {
      if (ac.signal.aborted) return // annullato dall'utente: lo stato è già stato impostato
      if (err instanceof ProblemError) {
        const p = err.problem
        if (p.code === 'system_busy') setState({ phase: 'busy', detail: p.detail })
        else if (p.code === 'reader_offline') setState({ phase: 'reader_offline' })
        else if (p.code === 'validation_failed') setState({ phase: 'invalid', errors: p.errors ?? [], detail: p.detail })
        else setState({ phase: 'error', message: p.detail ?? p.title ?? `Errore ${p.status}` })
      } else {
        console.error('[signup]', err)
        setState({ phase: 'error', message: 'Impossibile contattare il server. Riprova.' })
      }
    } finally {
      if (controller.current === ac) {
        controller.current = null
        pendingId.current = null
      }
    }
  }, [])

  /** Annulla il signup in corso: avvisa il BE (torna IDLE subito) e chiude lo stream. */
  const stop = useCallback((beacon: boolean) => {
    if (pendingId.current) cancelSignup(pendingId.current, { beacon })
    pendingId.current = null
    controller.current?.abort()
    controller.current = null
  }, [])

  const cancel = useCallback(() => {
    stop(false)
    setState({ phase: 'cancelled' })
  }, [stop])

  const reset = useCallback(() => setState({ phase: 'idle' }), [])

  // chiusura pagina / smontaggio: annulla il signup (sendBeacon parte anche a pagina in chiusura)
  useEffect(() => {
    const onPageHide = () => stop(true)
    window.addEventListener('pagehide', onPageHide)
    return () => {
      window.removeEventListener('pagehide', onPageHide)
      stop(true)
    }
  }, [stop])

  return { state, start, cancel, reset }
}
