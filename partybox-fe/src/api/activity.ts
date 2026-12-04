import { API_URL } from '../config'
import type { Activity } from './types'

/** `GET /api/activity`: ultime registrazioni e misure, più recenti prima. */
export async function fetchActivity(limit = 30, signal?: AbortSignal): Promise<Activity> {
  const res = await fetch(`${API_URL}/api/activity?limit=${limit}`, { signal })
  if (!res.ok) throw new Error(`GET /api/activity: HTTP ${res.status}`)
  return (await res.json()) as Activity
}
