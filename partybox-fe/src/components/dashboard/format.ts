/** Ora locale HH:MM:SS per i log della dashboard. */
export function clock(iso: string | null | undefined): string {
  if (!iso) return '—'
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? '—' : d.toLocaleTimeString('it-IT', { hour12: false })
}
