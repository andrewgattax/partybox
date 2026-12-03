/** URL base del backend, configurabile con VITE_API_URL (default: BE locale). */
export const API_URL = (import.meta.env.VITE_API_URL ?? 'http://localhost:8080').replace(/\/+$/, '')

/** Endpoint WebSocket: stesso host del BE, schema ws/wss. */
export const WS_URL = `${API_URL.replace(/^http/, 'ws')}/ws`
