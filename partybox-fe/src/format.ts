/** mg/l con la virgola italiana e due decimali, es. 0.7 → "0,70". */
export function mgL(value: number): string {
  return value.toLocaleString('it-IT', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}
