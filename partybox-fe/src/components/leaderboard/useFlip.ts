import { useLayoutEffect, useRef, type RefObject } from 'react'

/**
 * Animazione FLIP: gli elementi con `data-flip="<chiave>"` dentro `root` scivolano dalla vecchia
 * alla nuova posizione quando cambia `version`; quelli nuovi entrano dal basso.
 */
export function useFlip(root: RefObject<HTMLElement | null>, version: unknown) {
  const previous = useRef(new Map<string, DOMRect>())
  const first = useRef(true)

  useLayoutEffect(() => {
    const el = root.current
    if (!el) return
    const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches
    const next = new Map<string, DOMRect>()
    let entering = 0

    el.querySelectorAll<HTMLElement>('[data-flip]').forEach((node) => {
      const key = node.dataset.flip!
      const rect = node.getBoundingClientRect()
      next.set(key, rect)
      if (reduce) return
      const before = previous.current.get(key)
      if (before) {
        const dx = before.left - rect.left
        const dy = before.top - rect.top
        if (Math.abs(dx) > 1 || Math.abs(dy) > 1) {
          node.animate(
            [{ transform: `translate(${dx}px, ${dy}px) scale(1.03)`, zIndex: 5 }, { transform: 'none', zIndex: 5 }],
            { duration: 900, easing: 'cubic-bezier(.2,.9,.2,1)' },
          )
        }
      } else {
        // prima comparsa: ingresso a cascata
        node.animate(
          [
            { opacity: 0, transform: 'translateY(40px) scale(.94)' },
            { opacity: 1, transform: 'none' },
          ],
          { duration: 650, delay: first.current ? entering * 70 : 0, easing: 'cubic-bezier(.2,.9,.3,1.2)', fill: 'backwards' },
        )
        entering++
      }
    })

    previous.current = next
    if (next.size > 0) first.current = false
  }, [root, version])
}
