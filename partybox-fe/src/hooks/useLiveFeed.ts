import { useCallback, useEffect, useRef, useState } from 'react'
import { WS_URL } from '../config'
import type { Devices, LeaderboardEntry, Phase, WsMessage } from '../api/types'

export type ConnectionState = 'connecting' | 'open' | 'reconnecting'

export interface SystemStatus {
  state: Phase
  user_id?: number
  expires_at?: string
}

export interface Measuring {
  user_id: number
  name?: string
  started_at: number
}

export type FeedListener = (msg: WsMessage) => void

export interface LiveFeed {
  connection: ConnectionState
  /** Secondi al prossimo tentativo quando la connessione è caduta. */
  retryIn: number | null
  entries: LeaderboardEntry[] | null
  generatedAt: string | null
  status: SystemStatus | null
  measuring: Measuring | null
  devices: Devices | null
  /** Annuncio del nuovo primo sul TV attivo (null finché il BE non l'ha detto). */
  takeoverEnabled: boolean | null
  /** Ultimo utente misurato, per evidenziarne la riga. */
  lastResultUserId: number | null
  /** Riceve ogni messaggio WS dopo che lo stato è stato aggiornato (per i log della dashboard). */
  subscribe: (listener: FeedListener) => () => void
}

const BACKOFF_MIN_MS = 1_000
const BACKOFF_MAX_MS = 30_000

/**
 * Connessione WebSocket nativa a `/ws` (PROJECT_SPECS §5d), con riconnessione a backoff
 * esponenziale. Alla (ri)connessione il BE manda subito `leaderboard`, `status`, `devices` e `settings`.
 */
export function useLiveFeed(): LiveFeed {
  const [connection, setConnection] = useState<ConnectionState>('connecting')
  const [retryIn, setRetryIn] = useState<number | null>(null)
  const [entries, setEntries] = useState<LeaderboardEntry[] | null>(null)
  const [generatedAt, setGeneratedAt] = useState<string | null>(null)
  const [status, setStatus] = useState<SystemStatus | null>(null)
  const [measuring, setMeasuring] = useState<Measuring | null>(null)
  const [devices, setDevices] = useState<Devices | null>(null)
  const [takeoverEnabled, setTakeoverEnabled] = useState<boolean | null>(null)
  const [lastResultUserId, setLastResultUserId] = useState<number | null>(null)

  // nomi noti per user_id (da leaderboard e measure_started), per lo status MEASURING
  const names = useRef(new Map<number, string>())
  const listeners = useRef(new Set<FeedListener>())

  const subscribe = useCallback((listener: FeedListener) => {
    listeners.current.add(listener)
    return () => {
      listeners.current.delete(listener)
    }
  }, [])

  const handle = useCallback((msg: WsMessage) => {
    switch (msg.type) {
      case 'leaderboard':
        for (const e of msg.entries) names.current.set(e.user_id, `${e.first_name} ${e.last_name}`)
        setEntries(msg.entries)
        setGeneratedAt(msg.generated_at)
        break
      case 'status':
        setStatus({ state: msg.state, user_id: msg.user_id, expires_at: msg.expires_at })
        if (msg.state === 'MEASURING' && msg.user_id !== undefined) {
          const userId = msg.user_id
          setMeasuring((prev) =>
            prev?.user_id === userId ? prev : { user_id: userId, name: names.current.get(userId), started_at: Date.now() },
          )
        } else {
          setMeasuring(null)
        }
        break
      case 'measure_started': {
        const name = `${msg.first_name} ${msg.last_name}`
        names.current.set(msg.user_id, name)
        setMeasuring((prev) =>
          prev?.user_id === msg.user_id ? { ...prev, name } : { user_id: msg.user_id, name, started_at: Date.now() },
        )
        break
      }
      case 'measure_result':
        names.current.set(msg.user_id, `${msg.first_name} ${msg.last_name}`)
        setLastResultUserId(msg.user_id)
        break
      case 'devices':
        setDevices({ nfc: msg.nfc, sensor: msg.sensor })
        break
      case 'settings':
        setTakeoverEnabled(msg.takeover_enabled)
        break
      case 'measure_failed':
      case 'card_unknown':
      case 'user_registered':
        break // solo per i listener (log della dashboard)
      default:
        console.warn('[ws] messaggio sconosciuto', msg)
    }
    for (const listener of listeners.current) listener(msg)
  }, [])

  useEffect(() => {
    let socket: WebSocket | null = null
    let attempt = 0
    let reconnectTimer: number | undefined
    let countdownTimer: number | undefined
    let disposed = false

    const connect = () => {
      clearInterval(countdownTimer)
      setRetryIn(null)
      setConnection(attempt === 0 ? 'connecting' : 'reconnecting')

      const ws = new WebSocket(WS_URL)
      socket = ws

      ws.onopen = () => {
        attempt = 0
        setConnection('open')
      }
      ws.onmessage = (ev) => {
        try {
          handle(JSON.parse(ev.data as string) as WsMessage)
        } catch (err) {
          console.error('[ws] messaggio non valido', ev.data, err)
        }
      }
      ws.onclose = () => {
        if (disposed || socket !== ws) return
        socket = null
        // backoff esponenziale con jitter: 1s, 2s, 4s ... max 30s
        const base = Math.min(BACKOFF_MAX_MS, BACKOFF_MIN_MS * 2 ** attempt)
        const delay = Math.round(base / 2 + Math.random() * (base / 2))
        attempt++
        setConnection('reconnecting')
        // stato e presenza non sono più affidabili finché non arriva il nuovo snapshot
        setStatus(null)
        setMeasuring(null)
        setDevices(null)

        const deadline = Date.now() + delay
        setRetryIn(Math.ceil(delay / 1000))
        countdownTimer = window.setInterval(() => {
          setRetryIn(Math.max(0, Math.ceil((deadline - Date.now()) / 1000)))
        }, 250)
        reconnectTimer = window.setTimeout(connect, delay)
      }
      // onerror è sempre seguito da onclose: la riconnessione è gestita lì
    }

    connect()

    return () => {
      disposed = true
      clearTimeout(reconnectTimer)
      clearInterval(countdownTimer)
      socket?.close()
    }
  }, [handle])

  return { connection, retryIn, entries, generatedAt, status, measuring, devices, takeoverEnabled, lastResultUserId, subscribe }
}
