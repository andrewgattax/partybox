import { useEffect, useState } from 'react'

/** Secondi rimanenti fino a `deadline` (ISO), aggiornati due volte al secondo. */
export function useCountdown(deadline: string | undefined | null): number | null {
  const [now, setNow] = useState(() => Date.now())

  useEffect(() => {
    if (!deadline) return
    // primo tick subito (asincrono): `now` può essere vecchio se il timer era fermo
    const tick = () => setNow(Date.now())
    const first = window.setTimeout(tick, 0)
    const timer = window.setInterval(tick, 500)
    return () => {
      clearTimeout(first)
      clearInterval(timer)
    }
  }, [deadline])

  if (!deadline) return null
  const ms = Date.parse(deadline) - now
  return Number.isNaN(ms) ? null : Math.max(0, Math.ceil(ms / 1000))
}

/** Secondi trascorsi da `start` (epoch ms). */
export function useElapsed(start: number | undefined | null): number | null {
  const [now, setNow] = useState(() => Date.now())

  useEffect(() => {
    if (start == null) return
    const tick = () => setNow(Date.now())
    const first = window.setTimeout(tick, 0)
    const timer = window.setInterval(tick, 250)
    return () => {
      clearTimeout(first)
      clearInterval(timer)
    }
  }, [start])

  return start == null ? null : Math.max(0, Math.floor((now - start) / 1000))
}
