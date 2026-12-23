/** Something on a day of the month, counted from 1, whose card starts at [left] days and goes in [lane], from the line outwards. */
export type Placed<T> = T & { left: number; lane: number }

/** How far two cards side by side stay, in days. */
const GAP = 0.05

/**
 * Places cards [width] days wide over a month of [days], each starting on its own: where several would
 * be over one another the earliest goes furthest from the line, so none covers the stem of another.
 */
export function pack<T extends { day: number }>(marks: T[], width: number, days: number): Placed<T>[] {
  const placed: Placed<T>[] = []
  for (const mark of marks.toSorted((a, b) => b.day - a.day)) {
    const left = Math.min(mark.day - 0.5, days - width)
    const over = placed.filter((other) => other.left < left + width + GAP && left < other.left + width + GAP)
    placed.push({ ...mark, left, lane: Math.max(-1, ...over.map(({ lane }) => lane)) + 1 })
  }
  return placed.reverse()
}
