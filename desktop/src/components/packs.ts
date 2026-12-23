/** Something told by a tile at a point of a chart. */
export type Spot<T> = { x: number; y: number; of: T; weight: number }
export type Pack<T> = Spot<T> & { all: T[] }

/** Puts together those whose tiles, [size] wide, would cover one another, each pack told by its heaviest. */
export function packed<T>(spots: Spot<T>[], size: number): Pack<T>[] {
  const packs: Pack<T>[] = []
  for (const spot of spots.toSorted((a, b) => b.weight - a.weight)) {
    const under = packs.find(({ x, y }) => Math.abs(x - spot.x) < size && Math.abs(y - spot.y) < size)
    if (under) under.all.push(spot.of)
    else packs.push({ ...spot, all: [spot.of] })
  }
  return packs
}
