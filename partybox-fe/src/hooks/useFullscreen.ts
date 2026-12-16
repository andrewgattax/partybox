import { useEffect, useState } from 'react'

/** Il tasto arriva da un campo in cui si sta scrivendo (lì la F è una lettera, non un comando). */
function isTyping(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) return false
  return target.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName)
}

/**
 * Tasto F su qualsiasi pagina del sito: entra o esce dallo schermo intero. Ignorato mentre si scrive in
 * un campo e con Ctrl/Cmd/Alt (così Cmd+F e simili restano al browser). Da registrare una volta sola (App).
 */
export function useFullscreenKey() {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key.toLowerCase() !== 'f' || e.ctrlKey || e.metaKey || e.altKey || e.repeat || isTyping(e.target)) return
      if (document.fullscreenElement) void document.exitFullscreen()
      else void document.documentElement.requestFullscreen().catch(() => undefined)
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [])
}

/** Se la pagina è a schermo intero (per nascondere suggerimenti o cursore). */
export function useIsFullscreen(): boolean {
  const [fullscreen, setFullscreen] = useState(() => document.fullscreenElement != null)
  useEffect(() => {
    const onChange = () => setFullscreen(document.fullscreenElement != null)
    document.addEventListener('fullscreenchange', onChange)
    return () => document.removeEventListener('fullscreenchange', onChange)
  }, [])
  return fullscreen
}
