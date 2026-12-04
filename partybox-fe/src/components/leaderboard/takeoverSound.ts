import { useEffect, useState } from 'react'

/**
 * Audio dell'annuncio del nuovo primo (public/designateddriver.mp3).
 *
 * I browser bloccano l'audio finché l'utente non ha interagito con la pagina (autoplay policy).
 * Un audio `muted` parte sempre, quindi non dice niente: per sapere se siamo sbloccati si prova a
 * riprodurlo **non muted ma a volume 0**, che è soggetto alla stessa regola dell'audio vero.
 */
const SRC = `${import.meta.env.BASE_URL}designateddriver.mp3`

let audio: HTMLAudioElement | null = null
/** Annuncio per cui l'audio è già partito: un secondo play dello stesso annuncio va ignorato. */
let playedFor: string | null = null

function element(): HTMLAudioElement {
  if (!audio) {
    audio = new Audio(SRC)
    audio.preload = 'auto'
  }
  return audio
}

/** Prova a riprodurre in silenzio: true se il browser permette l'audio. Va chiamata dentro un gesto per sbloccare. */
async function probe(): Promise<boolean> {
  const a = element()
  a.volume = 0
  try {
    await a.play()
    a.pause()
    a.currentTime = 0
    return true
  } catch {
    return false
  } finally {
    a.volume = 1
  }
}

/**
 * Fa partire l'audio dall'inizio per l'annuncio `id`. Una sola volta per annuncio: un secondo
 * mount dello stesso componente (StrictMode in sviluppo) non lo riavvia. Un annuncio nuovo invece
 * riparte da zero anche se il precedente non è finito. C'è un solo elemento audio per pagina,
 * quindi due suoni non si sovrappongono mai.
 */
export function playTakeoverSound(id: string) {
  if (playedFor === id) return
  playedFor = id
  const a = element()
  a.volume = 1
  a.currentTime = 0
  a.play().catch((e: unknown) => console.warn('[audio] annuncio senza audio:', e))
}

/**
 * Stato dell'audio: `locked` finché il browser lo blocca. Al primo click o tasto sulla pagina
 * riprova (dentro il gesto, così il browser sblocca) e passa a `ready`.
 */
export function useAudioUnlock(): 'checking' | 'locked' | 'ready' {
  const [state, setState] = useState<'checking' | 'locked' | 'ready'>('checking')

  useEffect(() => {
    let alive = true
    probe().then((ok) => alive && setState(ok ? 'ready' : 'locked'))
    return () => {
      alive = false
    }
  }, [])

  useEffect(() => {
    if (state !== 'locked') return
    const unlock = () => {
      probe().then((ok) => ok && setState('ready'))
    }
    window.addEventListener('pointerdown', unlock)
    window.addEventListener('keydown', unlock)
    return () => {
      window.removeEventListener('pointerdown', unlock)
      window.removeEventListener('keydown', unlock)
    }
  }, [state])

  return state
}
