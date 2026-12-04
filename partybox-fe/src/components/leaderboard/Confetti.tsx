import { useState, type CSSProperties } from 'react'

const COLORS = ['#ffd24a', '#fff6c2', '#ffffff', '#d9def2', '#e08a4a', '#b98cff']

/** Pioggia di coriandoli solo CSS: ogni pezzo ha posizione, ritardo e rotazione casuali. */
export function Confetti({ pieces = 140 }: { pieces?: number }) {
  // generati una sola volta, al montaggio
  const [bits] = useState(() =>
    Array.from({ length: pieces }, (_, i) => ({
      id: i,
      style: {
        '--x': `${Math.random() * 100}vw`,
        '--drift': `${(Math.random() - 0.5) * 30}vw`,
        '--delay': `${Math.random() * 0.9}s`,
        '--dur': `${2.6 + Math.random() * 2.2}s`,
        '--spin': `${(Math.random() > 0.5 ? 1 : -1) * (360 + Math.random() * 900)}deg`,
        '--w': `${0.5 + Math.random() * 0.9}vw`,
        '--color': COLORS[i % COLORS.length],
      } as CSSProperties,
    })),
  )
  return (
    <div className="confetti" aria-hidden>
      {bits.map((b) => (
        <i key={b.id} style={b.style} />
      ))}
    </div>
  )
}
