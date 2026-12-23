import { useEffect, useState } from 'react'

/** What was on each page, by its place in the history: going back finds it as it was, and opening it anew starts afresh. */
const kept = new Map<string, unknown>()
export const placeOf = (name: string) => `${window.navigation?.currentEntry?.key}/${name}`
export const keep = (name: string, value: unknown) => { kept.set(placeOf(name), value) }
export const keptAt = <T,>(name: string) => kept.get(placeOf(name)) as T | undefined

/** A state that is still there on coming back to the page. */
export function useKept<T>(name: string, initial: T | (() => T)) {
  const [value, setValue] = useState<T>(() => keptAt<T>(name) ?? (initial instanceof Function ? initial() : initial))
  // Also when only the address changes, as from a list to one of its things.
  useEffect(() => keep(name, value))
  return [value, setValue] as const
}
