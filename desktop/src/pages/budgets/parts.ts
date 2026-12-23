import { create as createStore } from 'zustand'
import { persist } from 'zustand/middleware'
import { t } from '@/strings'

export type View = 'month' | 'months'
/** The view it was left in, and whether the categories without a limit were folded. */
export const useView = createStore<{ view: View; folded: boolean }>()(persist(() => ({ view: 'month' as View, folded: false as boolean }), { name: 'summa-budgets' }))

/** The three parts of a month, each in its colour wherever it shows. */
export const PARTS = {
  fixed: { key: 'fixed', name: t.budget.fixed, color: '#5F86A6' },
  daily: { key: 'daily', name: t.budget.daily, color: '#4F9A6B' },
  saving: { key: 'saving', name: t.budget.saving, color: '#B08A3E' },
}
