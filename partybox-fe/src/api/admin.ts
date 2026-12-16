import { API_URL } from '../config'
import { ProblemError, readProblem } from './signup'
import type { Registration, Settings, UserSummary } from './types'

/** Chiamata REST: errori del BE come `ProblemError` (application/problem+json). */
async function call(path: string, init?: RequestInit): Promise<Response> {
  const res = await fetch(`${API_URL}${path}`, init)
  if (!res.ok) throw new ProblemError(await readProblem(res))
  return res
}

export async function listUsers(signal?: AbortSignal): Promise<UserSummary[]> {
  return (await call('/api/users', { signal })).json() as Promise<UserSummary[]>
}

export async function updateUser(id: number, firstName: string, lastName: string): Promise<Registration> {
  const res = await call(`/api/users/${id}`, {
    method: 'PATCH',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ first_name: firstName, last_name: lastName }),
  })
  return res.json() as Promise<Registration>
}

export async function deleteUser(id: number): Promise<void> {
  await call(`/api/users/${id}`, { method: 'DELETE' })
}

/** Elimina tutti gli utenti e tutte le misure. */
export async function deleteAllUsers(): Promise<void> {
  await call('/api/users', { method: 'DELETE' })
}

/** Elimina tutte le misure (gli utenti restano). */
export async function deleteAllMeasurements(): Promise<void> {
  await call('/api/measurements', { method: 'DELETE' })
}

/** Attiva o disattiva l'annuncio del nuovo primo sul TV (arriva a tutti anche via WS `settings`). */
export async function setTakeoverEnabled(enabled: boolean): Promise<Settings> {
  const res = await call('/api/settings', {
    method: 'PATCH',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ takeover_enabled: enabled }),
  })
  return res.json() as Promise<Settings>
}

/** Messaggio leggibile da un errore di chiamata. */
export function errorMessage(err: unknown): string {
  if (err instanceof ProblemError) return err.problem.detail ?? err.problem.title ?? `Errore ${err.problem.status}`
  return 'Impossibile contattare il server'
}
