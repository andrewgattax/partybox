import { useLayoutEffect, useRef, type ReactNode } from 'react'

/**
 * Testo su una riga che mantiene la dimensione del CSS finché ci sta e si rimpicciolisce
 * (fino a `minScale`) solo quando altrimenti verrebbe tagliato. Usato per i nomi della classifica.
 */
export function FitText({ children, className, minScale = 0.7 }: { children: ReactNode; className?: string; minScale?: number }) {
  const ref = useRef<HTMLSpanElement>(null)

  useLayoutEffect(() => {
    const el = ref.current
    if (!el) return
    const fit = () => {
      el.style.fontSize = ''
      const base = parseFloat(getComputedStyle(el).fontSize)
      let scale = 1
      while (el.scrollWidth > el.clientWidth && scale > minScale) {
        scale = Math.max(minScale, scale - 0.04)
        el.style.fontSize = `${base * scale}px`
      }
    }
    fit()
    const observer = new ResizeObserver(fit)
    observer.observe(el)
    void document.fonts?.ready.then(fit) // misura di nuovo quando il font è caricato
    return () => observer.disconnect()
  }, [children, minScale])

  return (
    <span ref={ref} className={className}>
      {children}
    </span>
  )
}
