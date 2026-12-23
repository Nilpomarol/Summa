import type { Movement, MovementType } from '@/data/api'
import { plainText } from '@/lib/format'

/** A name already used, as it is written most often, with the category it last had. */
export type UsedName = { name: string; categoryId: string | null }

const MOST = 6

/** The names of movements of a [type] that go on from what is [typed], or have it inside: the ones used most first. Written in several ways, one is offered only once. */
export function usedNames(movements: Pick<Movement, 'type' | 'name' | 'date' | 'categoryId'>[], type: MovementType, typed: string): UsedName[] {
  const start = plainText(typed.trim())
  if (!start) return []
  const found = new Map<string, { times: number; spellings: Map<string, number>; date: string; categoryId: string | null }>()
  for (const { type: kind, name, date, categoryId } of movements) {
    const written = name?.trim()
    if (kind !== type || !written) continue
    const plain = plainText(written)
    if (!plain.includes(start)) continue
    const one = found.get(plain) ?? { times: 0, spellings: new Map<string, number>(), date: '', categoryId: null }
    one.times++
    one.spellings.set(written, (one.spellings.get(written) ?? 0) + 1)
    if (categoryId && date >= one.date) Object.assign(one, { date, categoryId })
    found.set(plain, one)
  }
  const later = (plain: string) => (plain.startsWith(start) ? 0 : 1)
  return [...found]
    .sort(([a, x], [b, y]) => later(a) - later(b) || y.times - x.times)
    .map(([, { spellings, categoryId }]) => ({ name: [...spellings].reduce((most, next) => (next[1] > most[1] ? next : most))[0], categoryId }))
    // Nothing to offer once it is written so.
    .filter(({ name }) => name !== typed.trim())
    .slice(0, MOST)
}
