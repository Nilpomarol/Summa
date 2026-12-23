import { useSyncExternalStore } from 'react'

// Where the app is, kept in the address, so that Alt+← and the mouse's own buttons go back and forward.

const onChange = (changed: () => void) => {
  window.addEventListener('hashchange', changed)
  return () => window.removeEventListener('hashchange', changed)
}

/** Opens a page, or the one thing on it that [item] names. */
export const go = (page: string, item?: string) => { location.hash = [page, ...(item ? [encodeURIComponent(item)] : [])].join('/') }

export function usePlace() {
  const [page, item] = useSyncExternalStore(onChange, () => location.hash).slice(1).split('/')
  return { page: page || 'home', item: item && decodeURIComponent(item) }
}
