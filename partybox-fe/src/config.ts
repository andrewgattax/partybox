/** Porta del backend quando VITE_API_URL non è impostato. */
const DEFAULT_BACKEND_PORT = 8080

/**
 * URL base del backend.
 * - VITE_API_URL impostato (build o .env.local): si usa quello, es. BE su un'altra macchina.
 * - Vuoto o assente: stesso host da cui è stata caricata la pagina, porta 8080. Così il FE servito
 *   da `http://192.168.1.10:5173` parla con `http://192.168.1.10:8080` senza ricompilare.
 */
const configured = import.meta.env.VITE_API_URL?.trim()

export const API_URL = (
  configured || `${window.location.protocol}//${window.location.hostname}:${DEFAULT_BACKEND_PORT}`
).replace(/\/+$/, '')

/** Endpoint WebSocket: stesso host del BE, schema ws/wss. */
export const WS_URL = `${API_URL.replace(/^http/, 'ws')}/ws`
