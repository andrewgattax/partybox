// Contratti BE → FE (PROJECT_SPECS.md §5b–5d). Tutti i JSON sono snake_case.

/**
 * `IDLE`, `WARMUP` e `OFFLINE` sono a riposo (§4.1). In `WARMUP` (sensore in riscaldamento) e in `OFFLINE`
 * con il solo etilometro spento si accettano solo registrazioni; con il lettore NFC spento nemmeno quelle.
 */
export type Phase = 'IDLE' | 'WARMUP' | 'OFFLINE' | 'SIGNUP' | 'MEASURING'

/** `true` se non c'è nessuna operazione in corso: si possono modificare i dati. */
export function isResting(phase: Phase | undefined): boolean {
  return phase === 'IDLE' || phase === 'WARMUP' || phase === 'OFFLINE'
}

export interface LeaderboardEntry {
  rank: number
  user_id: number
  first_name: string
  last_name: string
  /** Valore dell'ultima misura: è quello che conta in classifica. */
  last_value_mv: number
  /** mg/l di aria espirata (PROJECT_SPECS §6b), 2 decimali. */
  last_mg_l: number
  /** Scala 0 (sobrio) – 100 (coma etilico). */
  last_percent: number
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
  first_name: string
  last_name: string
  value_mv: number
  mg_l: number
  percent: number
  measured_at: string
}

export interface WsMeasureFailed {
  type: 'measure_failed'
  user_id: number
  reason: 'timeout' | 'invalid_value' | 'sensor_not_ready' | (string & {})
}

export interface WsCardUnknown {
  type: 'card_unknown'
  uid: string
}

export interface WsUserRegistered {
  type: 'user_registered'
  user_id: number
  first_name: string
  last_name: string
  /** UID della card NFC associata, esadecimale maiuscolo (es. 04A1B2C3). */
  card_uid: string
  registered_at: string
}

/** Presenza di un Arduino (§4.3). `since` null = mai visto dal BE. */
export interface DevicePresence {
  online: boolean
  /** Solo l'etilometro: false durante il riscaldamento; assente se non dichiarato. */
  ready?: boolean
  since: string | null
}

export interface Devices {
  nfc: DevicePresence
  sensor: DevicePresence
}

export interface WsDevices extends Devices {
  type: 'devices'
}

export interface WsDataChanged {
  type: 'data_changed'
  scope: 'users' | 'measurements'
}

/** Impostazioni della serata (GET|PATCH /api/settings). */
export interface Settings {
  /** Annuncio "TOP DESIGNATED DRIVER" sul TV quando qualcuno spodesta il primo. */
  takeover_enabled: boolean
}

export interface WsSettings extends Settings {
  type: 'settings'
}

export type WsMessage =
  | WsLeaderboard
  | WsStatus
  | WsMeasureStarted
  | WsMeasureResult
  | WsMeasureFailed
  | WsCardUnknown
  | WsUserRegistered
  | WsDevices
  | WsDataChanged
  | WsSettings

// ---- Gestione utenti (GET /api/users) ----

export interface UserSummary {
  user_id: number
  first_name: string
  last_name: string
  card_uid: string
  registered_at: string
  measurements_count: number
  /** Assenti se l'utente non ha misure. */
  best_mg_l?: number
  best_percent?: number
  /** Override delle misure (mock del sensore): assenti se le misure usano il valore letto da A2. */
  override_mg_l?: number
  override_percent?: number
}

/** Risposta di PUT /api/users/{id}/override. */
export interface MeasurementOverride {
  user_id: number
  mg_l: number
  percent: number
  updated_at: string
}

// ---- Storico (GET /api/activity) ----

export interface Registration {
  user_id: number
  first_name: string
  last_name: string
  card_uid: string
  registered_at: string
}

export interface MeasurementLog {
  measurement_id: number
  user_id: number
  first_name: string
  last_name: string
  value_mv: number
  mg_l: number
  percent: number
  measured_at: string
}

export interface Activity {
  registrations: Registration[]
  measurements: MeasurementLog[]
}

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
