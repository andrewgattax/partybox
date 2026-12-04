import { useEffect, useRef, useState } from 'react'
import { fetchActivity } from '../api/activity'
import { mgL } from '../format'
import type { MeasurementLog, Registration } from '../api/types'
import type { LiveFeed } from './useLiveFeed'

const MAX_ITEMS = 50

export type DeviceEvent = { at: string; text: string; tone: 'ok' | 'warn' | 'error' }

export interface ActivityState {
  registrations: Registration[]
  measurements: MeasurementLog[]
  /** Ultimo evento rilevante per ciascun Arduino (card sconosciuta, risultato, misura fallita). */
  lastNfcEvent: DeviceEvent | null
  lastSensorEvent: DeviceEvent | null
  error: string | null
}

/**
 * Chiave stabile di una misura: l'evento live non ha l'id e il suo istante può avere più decimali
 * di quello salvato su MySQL (microsecondi), quindi si confronta al secondo.
 */
const measurementKey = (m: { user_id: number; value_mv: number; measured_at: string }) =>
  `${m.user_id}@${m.value_mv}@${m.measured_at.slice(0, 19)}`

const newestFirst = (a: string, b: string) => Date.parse(b) - Date.parse(a)

/**
 * Log della dashboard: storico da `GET /api/activity` (al caricamento e dopo ogni riconnessione,
 * per coprire i buchi) più gli eventi live del WebSocket.
 */
export function useActivity(feed: LiveFeed): ActivityState {
  const [registrations, setRegistrations] = useState<Registration[]>([])
  const [measurements, setMeasurements] = useState<MeasurementLog[]>([])
  const [lastNfcEvent, setLastNfcEvent] = useState<DeviceEvent | null>(null)
  const [lastSensorEvent, setLastSensorEvent] = useState<DeviceEvent | null>(null)
  const [error, setError] = useState<string | null>(null)

  const online = feed.connection === 'open'
  // incrementato da `data_changed`: si ricarica lo storico sostituendo le liste (dati eliminati o rinominati)
  const [reloadKey, setReloadKey] = useState(0)
  const replace = useRef(false)

  useEffect(() => {
    if (!online) return
    const ac = new AbortController()
    fetchActivity(MAX_ITEMS, ac.signal)
      .then((a) => {
        if (replace.current) {
          replace.current = false
          setRegistrations(a.registrations)
          setMeasurements(a.measurements)
        } else {
          setRegistrations((live) => mergeRegistrations(live, a.registrations))
          setMeasurements((live) => mergeMeasurements(live, a.measurements))
        }
        setError(null)
      })
      .catch((err: unknown) => {
        if (!ac.signal.aborted) setError(err instanceof Error ? err.message : String(err))
      })
    return () => ac.abort()
  }, [online, reloadKey])

  const { subscribe } = feed
  useEffect(
    () =>
      subscribe((msg) => {
        const now = new Date().toISOString()
        switch (msg.type) {
          case 'user_registered':
            setRegistrations((list) => mergeRegistrations([msg], list))
            setLastNfcEvent({ at: msg.registered_at, text: `Card registrata: ${msg.first_name} ${msg.last_name}`, tone: 'ok' })
            break
          case 'measure_result':
            setMeasurements((list) => mergeMeasurements([{ ...msg, measurement_id: -1 }], list))
            setLastSensorEvent({
              at: msg.measured_at,
              text: `Risultato ${mgL(msg.mg_l)} mg/l (${msg.percent}%) — ${msg.first_name} ${msg.last_name}`,
              tone: 'ok',
            })
            break
          case 'measure_started':
            setLastNfcEvent({ at: now, text: `Login: ${msg.first_name} ${msg.last_name}`, tone: 'ok' })
            break
          case 'measure_failed':
            setLastSensorEvent({
              at: now,
              text:
                msg.reason === 'timeout'
                  ? 'Nessun risultato entro il timeout'
                  : msg.reason === 'sensor_not_ready'
                    ? 'Login rifiutato: sensore in riscaldamento'
                    : `Misura scartata (${msg.reason})`,
              tone: 'error',
            })
            break
          case 'card_unknown':
            setLastNfcEvent({ at: now, text: `Card sconosciuta ${msg.uid} — da registrare`, tone: 'warn' })
            break
          case 'data_changed':
            replace.current = true
            setReloadKey((k) => k + 1)
            break
        }
      }),
    [subscribe],
  )

  return { registrations, measurements, lastNfcEvent, lastSensorEvent, error }
}

function mergeRegistrations(first: Registration[], second: Registration[]): Registration[] {
  const seen = new Set<number>()
  return [...first, ...second]
    .filter((r) => (seen.has(r.user_id) ? false : (seen.add(r.user_id), true)))
    .sort((a, b) => newestFirst(a.registered_at, b.registered_at))
    .slice(0, MAX_ITEMS)
}

function mergeMeasurements(first: MeasurementLog[], second: MeasurementLog[]): MeasurementLog[] {
  const seen = new Set<string>()
  return [...first, ...second]
    .filter((m) => {
      const k = measurementKey(m)
      return seen.has(k) ? false : (seen.add(k), true)
    })
    .sort((a, b) => newestFirst(a.measured_at, b.measured_at))
    .slice(0, MAX_ITEMS)
}
