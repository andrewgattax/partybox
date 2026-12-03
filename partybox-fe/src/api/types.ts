// Contratti BE → FE (PROJECT_SPECS.md §5b–5d). Tutti i JSON sono snake_case.

export type Phase = 'IDLE' | 'SIGNUP' | 'MEASURING'

export interface LeaderboardEntry {
  rank: number
  user_id: number
  first_name: string
  last_name: string
  best_value_mv: number
  measurements_count: number
  last_measured_at: string
}

// ---- WebSocket (§5d) ----

export interface WsLeaderboard {
  type: 'leaderboard'
  generated_at: string
  entries: LeaderboardEntry[]
}

export interface WsStatus {
  type: 'status'
  state: Phase
  user_id?: number
  expires_at?: string
}

export interface WsMeasureStarted {
  type: 'measure_started'
  user_id: number
  first_name: string
  last_name: string
}

export interface WsMeasureResult {
  type: 'measure_result'
  user_id: number
  value_mv: number
}

export interface WsMeasureFailed {
  type: 'measure_failed'
  user_id: number
  reason: 'timeout' | 'invalid_value' | (string & {})
}

export interface WsCardUnknown {
  type: 'card_unknown'
  uid: string
}

export type WsMessage =
  | WsLeaderboard
  | WsStatus
  | WsMeasureStarted
  | WsMeasureResult
  | WsMeasureFailed
  | WsCardUnknown

// ---- Errori REST (application/problem+json, BACKEND_SPECS.md A.3) ----

export interface FieldViolation {
  field: string
  message: string
}

export interface Problem {
  type?: string
  title?: string
  status: number
  detail?: string
  instance?: string
  code: string
  timestamp?: string
  errors?: FieldViolation[]
}

// ---- Stream SSE del signup (§5c) ----

export type SignupFailReason = 'already_registered' | 'internal_error' | (string & {})

export type SignupEvent =
  | { event: 'waiting'; request_id: string; expires_at: string }
  | { event: 'done'; request_id: string; user_id: number }
  | { event: 'failed'; request_id: string; reason: SignupFailReason }
  | { event: 'expired'; request_id: string }
  | { event: 'cancelled'; request_id: string }
