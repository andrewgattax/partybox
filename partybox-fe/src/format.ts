/** mg/l con la virgola italiana e due decimali, es. 0.7 → "0,70". */
export function mgL(value: number): string {
  return value.toLocaleString('it-IT', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

/** Posizione a due cifre, come sui tabelloni: 1 → "01". */
export const pad = (n: number) => String(n).padStart(2, '0')
