import type { ReactNode } from 'react'
import { create as createStore } from 'zustand'
import { persist } from 'zustand/middleware'
import { shortDate, todayDate, isoDate } from '@/lib/format'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

/** The account it was left leading with, and the warnings put away, each until it passes. */
export const useHomeLook = createStore<{ accountId: string | null; dismissed: string[] }>()(persist(() => ({ accountId: null as string | null, dismissed: [] as string[] }), { name: 'summa-home' }))

export function nearDate(date: string) {
  const yesterday = new Date()
  yesterday.setDate(yesterday.getDate() - 1)
  return date === todayDate() ? t.recurring.today : date === isoDate(yesterday) ? t.recurring.yesterday : shortDate(date)
}

/** A line of a list: what it is, which opens it, and at its end its figures and what can be done with it. One that [warns] stands out from the others. */
export function Row({ tile, title, mark, note, onOpen, end, action, warns }: { warns?: boolean; tile: ReactNode; title: string; mark?: ReactNode; note?: ReactNode; onOpen: () => void; end?: ReactNode; action?: ReactNode }) {
  return (
    <li className={cn('-mx-2 flex min-h-12 items-center rounded-lg tabular-nums', warns ? 'my-1 bg-chart-4/20 hover:bg-chart-4/28' : 'hover:bg-foreground/6', action && 'pr-2')}>
      <button type="button" onClick={onOpen} className="flex min-w-0 flex-1 items-center gap-3 self-stretch rounded-lg px-2 text-left outline-none focus-visible:ring-2 focus-visible:ring-ring">
        <span className="flex w-9 shrink-0 justify-center">{tile}</span>
        <span className="min-w-0 flex-1 leading-snug">
          <span className="flex items-center gap-1.5"><span className="truncate font-medium" title={title}>{title}</span>{mark}</span>
          {note && <span className={cn('block truncate text-xs', warns ? 'text-foreground/75' : 'text-muted-foreground')}>{note}</span>}
        </span>
        {end}
      </button>
      {action}
    </li>
  )
}
