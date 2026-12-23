import type { ReactNode } from 'react'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { t } from '@/strings'

export type Pick = { id: string; mark?: ReactNode; title: string; note: string; figure?: ReactNode }

/** Things to tick in a form, several or [single]. */
export function PickList({ rows, picked, onPick, single }: { rows: Pick[]; picked: string[]; onPick: (picked: string[]) => void; single?: boolean }) {
  const all = picked.length === rows.length
  const toggle = (id: string) => onPick(picked.includes(id) ? picked.filter((other) => other !== id) : single ? [id] : [...picked, id])
  return (
    <div className="flex flex-col gap-1">
      {!single && rows.length > 1 && <Button type="button" variant="ghost" size="sm" className="self-end" onClick={() => onPick(all ? [] : rows.map(({ id }) => id))}>{all ? t.recurring.unmarkAll : t.recurring.markAll}</Button>}
      <ul className="max-h-[50vh] divide-y overflow-y-auto rounded-lg border bg-popover">
        {rows.map(({ id, mark, title, note, figure }) => (
          <li key={id}>
            <label className="flex cursor-pointer items-center gap-3 px-3 py-2 hover:bg-muted">
              <Checkbox checked={picked.includes(id)} onCheckedChange={() => toggle(id)} />
              {mark}
              <span className="min-w-0 flex-1"><span className="block truncate font-medium">{title}</span><span className="block truncate text-xs text-muted-foreground" title={note}>{note}</span></span>
              <span className="tabular-nums">{figure}</span>
            </label>
          </li>
        ))}
      </ul>
    </div>
  )
}
