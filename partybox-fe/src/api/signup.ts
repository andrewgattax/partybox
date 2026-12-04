import { API_URL } from '../config'
import { readSse } from './sse'
import type { Problem, SignupEvent } from './types'

export interface SignupRequest {
  first_name: string
  last_name: string
}

/** Risposta di errore del BE prima dell'apertura dello stream (400/409/...). */
export class ProblemError extends Error {
  readonly problem: Problem

  constructor(problem: Problem) {
    super(problem.detail ?? problem.title ?? `HTTP ${problem.status}`)
    this.name = 'ProblemError'
    this.problem = problem
  }
}

const TERMINAL = new Set(['done', 'failed', 'expired', 'cancelled'])

/**
 * `POST /api/signup` e lettura dello stream SSE (PROJECT_SPECS §3.2, §5c).
 *
 * - Errori prima dello stream → `ProblemError` (body `application/problem+json`).
 * - Ogni evento SSE (`waiting`, poi uno tra `done` / `failed` / `expired` / `cancelled`) → `onEvent`.
 * - Restituisce l'evento terminale. Se lo stream si chiude prima, lancia un errore.
 * - Per annullare usare `cancelSignup` (il BE torna IDLE subito); `signal.abort()` chiude solo lo stream.
 */
export async function signup(
  req: SignupRequest,
  signal: AbortSignal,
  onEvent: (event: SignupEvent) => void,
): Promise<SignupEvent> {
  const res = await fetch(`${API_URL}/api/signup`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'text/event-stream, application/problem+json',
    },
    body: JSON.stringify(req),
    signal,
  })

  const contentType = res.headers.get('Content-Type') ?? ''
  if (!res.ok || !contentType.startsWith('text/event-stream')) {
    throw new ProblemError(await readProblem(res))
  }
  if (!res.body) throw new Error('Risposta senza body')

  for await (const msg of readSse(res.body)) {
    const event = { event: msg.event, ...JSON.parse(msg.data) } as SignupEvent
    onEvent(event)
    if (TERMINAL.has(event.event)) return event
  }
  throw new Error('Lo stream si è chiuso senza esito')
}

/**
 * `POST /api/signup/{requestId}/cancel`: il BE annulla subito il signup e torna IDLE (204, idempotente).
 * Con `beacon` usa `navigator.sendBeacon`, che parte anche mentre la pagina si sta chiudendo.
 * Errori di rete solo loggati: se la chiamata non arriva, il BE annulla comunque al heartbeat fallito.
 */
export function cancelSignup(requestId: string, { beacon = false } = {}): void {
  const url = `${API_URL}/api/signup/${encodeURIComponent(requestId)}/cancel`
  if (beacon && navigator.sendBeacon?.(url)) return
  fetch(url, { method: 'POST', keepalive: true }).catch((err) => console.warn('[signup] cancel non inviato', err))
}

export async function readProblem(res: Response): Promise<Problem> {
  try {
    const body = (await res.json()) as Partial<Problem>
    return { ...body, status: body.status ?? res.status, code: body.code ?? `http_${res.status}` }
  } catch {
    return { status: res.status, code: `http_${res.status}`, detail: res.statusText || undefined }
  }
}
