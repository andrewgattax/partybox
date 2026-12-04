import { useEffect, useRef, useState } from 'react'

/**
 * Numero che conta fino al nuovo valore (da quello precedente, o da 0 al primo render se `fromZero`).
 * `format` decide come mostrarlo (es. mg/l con due decimali); di default intero.
 */
export function CountUp({
  value,
  duration = 1200,
  fromZero = false,
  format = (n: number) => String(Math.round(n)),
}: {
  value: number
  duration?: number
  fromZero?: boolean
  format?: (n: number) => string
}) {
  const [shown, setShown] = useState(fromZero ? 0 : value)
  const from = useRef(fromZero ? 0 : value)

  useEffect(() => {
    // con movimento ridotto il valore arriva subito (durata zero, sempre nel callback rAF)
    const total = window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : duration
    const start = performance.now()
    const startValue = from.current
    let frame = 0
    const tick = (now: number) => {
      const t = total === 0 ? 1 : Math.min(1, (now - start) / total)
      const eased = 1 - Math.pow(1 - t, 4)
      setShown(startValue + (value - startValue) * eased)
      if (t < 1) frame = requestAnimationFrame(tick)
      else from.current = value
    }
    frame = requestAnimationFrame(tick)
    return () => cancelAnimationFrame(frame)
  }, [value, duration])

  return <>{format(shown)}</>
}
