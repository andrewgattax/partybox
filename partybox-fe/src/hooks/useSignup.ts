import { useCallback, useEffect, useRef, useState } from 'react'
import { ProblemError, signup, type SignupRequest } from '../api/signup'
import type { FieldViolation, SignupFailReason } from '../api/types'

export type SignupState =
  | { phase: 'idle' }
  | { phase: 'submitting' }
  | { phase: 'waiting'; requestId: string; expiresAt: string }
  | { phase: 'done'; userId: number }
  | { phase: 'failed'; reason: SignupFailReason }
  | { phase: 'expired' }
  | { phase: 'busy'; detail?: string }
  | { phase: 'invalid'; errors: FieldViolation[]; detail?: string }
  | { phase: 'error'; message: string }
  | { phase: 'cancelled' }

/**
 * Stato del signup: una sola richiesta alla volta, annullabile.
 * L'abort (bottone Annulla o smontaggio / chiusura pagina) chiude lo stream e il BE annulla il signup.
 */
export function useSignup() {
  const [state, setState] = useState<SignupState>({ phase: 'idle' })
  const controller = useRef<AbortController | null>(null)

  const start = useCallback(async (req: SignupRequest) => {
    controller.current?.abort()
    const ac = new AbortController()
    controller.current = ac
    setState({ phase: 'submitting' })

    try {
      const result = await signup(req, ac.signal, (ev) => {
        if (ev.event === 'waiting') {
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
      }
    } catch (err) {
      if (ac.signal.aborted) return // annullato dall'utente: lo stato è già stato impostato
      if (err instanceof ProblemError) {
        const p = err.problem
        if (p.code === 'system_busy') setState({ phase: 'busy', detail: p.detail })
        else if (p.code === 'validation_failed') setState({ phase: 'invalid', errors: p.errors ?? [], detail: p.detail })
        else setState({ phase: 'error', message: p.detail ?? p.title ?? `Errore ${p.status}` })
      } else {
        console.error('[signup]', err)
        setState({ phase: 'error', message: 'Impossibile contattare il server. Riprova.' })
      }
    } finally {
      if (controller.current === ac) controller.current = null
    }
  }, [])

  const cancel = useCallback(() => {
    controller.current?.abort()
    controller.current = null
    setState({ phase: 'cancelled' })
  }, [])

  const reset = useCallback(() => setState({ phase: 'idle' }), [])

  // chiusura pagina / smontaggio: chiude lo stream così il BE annulla il signup
  useEffect(() => {
    const abort = () => controller.current?.abort()
    window.addEventListener('pagehide', abort)
    return () => {
      window.removeEventListener('pagehide', abort)
      abort()
    }
  }, [])

  return { state, start, cancel, reset }
}
