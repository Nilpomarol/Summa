import { create } from 'zustand'
import { persist } from 'zustand/middleware'

type TablePrefs = { visibility: Record<string, boolean>; sizing: Record<string, number>; order: string[]; sorting: { id: string; desc: boolean }[]; /** What was folded, or unfolded where all starts folded. */ toggled: string[] }

/** How each table was left, by the table's id: its columns, their widths and places, what it is sorted by and what is folded. */
export const useTablePrefs = create<{ tables: Record<string, Partial<TablePrefs>>; save: (id: string, prefs: Partial<TablePrefs>) => void }>()(
  persist(
    (set) => ({
      tables: {},
      save: (id, prefs) => set(({ tables }) => ({ tables: { ...tables, [id]: { ...tables[id], ...prefs } } })),
    }),
    { name: 'summa-tables' },
  ),
)
