import { useCallback, useEffect, useRef, useState } from 'react'
import { WS_URL } from '../config'
import type { LeaderboardEntry, Phase, WsMessage } from '../api/types'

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

export type NoticeKind = 'started' | 'result' | 'failed' | 'unknown'

export interface Notice {
  id: number
  kind: NoticeKind
  title: string
  body: string
}

export interface LiveFeed {
  connection: ConnectionState
  /** Secondi al prossimo tentativo quando la connessione è caduta. */
  retryIn: number | null
  entries: LeaderboardEntry[] | null
  generatedAt: string | null
  status: SystemStatus | null
  measuring: Measuring | null
  /** Ultimo utente misurato, per evidenziarne la riga. */
  lastResultUserId: number | null
  notices: Notice[]
  dismiss: (id: number) => void
}

const BACKOFF_MIN_MS = 1_000
const BACKOFF_MAX_MS = 30_000
const NOTICE_TTL_MS = 7_000

const FAIL_REASONS: Record<string, string> = {
  timeout: 'Nessun risultato dal sensore entro il tempo limite',
  invalid_value: 'Il sensore ha inviato un valore non valido',
}

/**
 * Connessione WebSocket nativa a `/ws` (PROJECT_SPECS §5d), con riconnessione a backoff
 * esponenziale. Alla (ri)connessione il BE manda subito `leaderboard` e `status`.
 */
export function useLiveFeed(): LiveFeed {
  const [connection, setConnection] = useState<ConnectionState>('connecting')
  const [retryIn, setRetryIn] = useState<number | null>(null)
  const [entries, setEntries] = useState<LeaderboardEntry[] | null>(null)
  const [generatedAt, setGeneratedAt] = useState<string | null>(null)
  const [status, setStatus] = useState<SystemStatus | null>(null)
  const [measuring, setMeasuring] = useState<Measuring | null>(null)
  const [lastResultUserId, setLastResultUserId] = useState<number | null>(null)
  const [notices, setNotices] = useState<Notice[]>([])

  // nomi noti per user_id (da leaderboard e measure_started), per lo status MEASURING
  const names = useRef(new Map<number, string>())
  const noticeSeq = useRef(0)
  const noticeTimers = useRef(new Map<number, number>())

  const dismiss = useCallback((id: number) => {
    setNotices((list) => list.filter((n) => n.id !== id))
    const timer = noticeTimers.current.get(id)
    if (timer !== undefined) {
      clearTimeout(timer)
      noticeTimers.current.delete(id)
    }
  }, [])

  const notify = useCallback(
    (kind: NoticeKind, title: string, body: string) => {
      const id = ++noticeSeq.current
      setNotices((list) => [...list.slice(-4), { id, kind, title, body }])
      noticeTimers.current.set(id, window.setTimeout(() => dismiss(id), NOTICE_TTL_MS))
    },
    [dismiss],
  )

  const handle = useCallback(
    (msg: WsMessage) => {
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
              prev?.user_id === userId
                ? prev
                : { user_id: userId, name: names.current.get(userId), started_at: Date.now() },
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
          notify('started', 'Misura avviata', `${name}, soffia nel sensore!`)
          break
        }
        case 'measure_result': {
          const name = names.current.get(msg.user_id) ?? `Utente #${msg.user_id}`
          setLastResultUserId(msg.user_id)
          notify('result', 'Risultato', `${name}: ${msg.value_mv} mV`)
          break
        }
        case 'measure_failed': {
          const name = names.current.get(msg.user_id) ?? `Utente #${msg.user_id}`
          notify('failed', `Misura fallita — ${name}`, FAIL_REASONS[msg.reason] ?? msg.reason)
          break
        }
        case 'card_unknown':
          notify('unknown', 'Card sconosciuta', `La card ${msg.uid} non è registrata. Registrati qui a fianco.`)
          break
        default:
          console.warn('[ws] messaggio sconosciuto', msg)
      }
    },
    [notify],
  )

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
        // lo stato del sistema non è più affidabile finché non arriva il nuovo snapshot
        setStatus(null)
        setMeasuring(null)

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

    const timers = noticeTimers.current
    return () => {
      disposed = true
      clearTimeout(reconnectTimer)
      clearInterval(countdownTimer)
      socket?.close()
      for (const t of timers.values()) clearTimeout(t)
      timers.clear()
    }
  }, [handle])

  return { connection, retryIn, entries, generatedAt, status, measuring, lastResultUserId, notices, dismiss }
}
