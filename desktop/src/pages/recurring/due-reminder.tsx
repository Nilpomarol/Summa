import { useState } from 'react'
import { Pencil } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { useLedger, useRecurring, type Ledger, type RecurringRow } from '@/data/api'
import { go, usePlace } from '@/lib/place'
import { t } from '@/strings'
import { Expected, lookOf, nameOf, NextDate, RecurringTile } from './parts'
import { useRecurringActions } from './use-recurring-actions'

const SEEN = 'summa-due-seen'

/** Offers what is due once each time the app starts, until it is recorded or put off. The recurring items' page already says it. */
export function DueReminder() {
  const { page } = usePlace()
  const { data: ledger } = useLedger()
  const { data: view } = useRecurring()
  const [seen, setSeen] = useState(() => sessionStorage.getItem(SEEN) !== null)
  const due = view?.items.filter((item) => item.due > 0) ?? []
  const close = () => { sessionStorage.setItem(SEEN, ''); setSeen(true) }
  return !seen && page !== 'recurring' && ledger && due.length > 0 ? <Reminder ledger={ledger} due={due} onClose={close} /> : null
}

/** Recording one as expected takes one click, and so does recording them all; the pencil opens one to change first. */
function Reminder({ ledger, due, onClose }: { ledger: Ledger; due: RecurringRow[]; onClose: () => void }) {
  const { record, recordAll, recording, register, dialogs } = useRecurringActions(ledger)
  const busy = recording !== undefined
  // One with no amount yet has to be told it first.
  const known = due.filter(({ amountCents }) => amountCents !== null)
  const times = known.reduce((sum, item) => sum + item.due, 0)
  return (
    <Dialog open onOpenChange={(open) => { if (!open) onClose() }}>
      <DialogContent className="sm:max-w-xl">
        <DialogHeader><DialogTitle>{t.recurring.dueTitle(due.length)}</DialogTitle><DialogDescription>{t.recurring.dueBody}</DialogDescription></DialogHeader>
        <ul className="grid max-h-[55vh] gap-2 overflow-y-auto tabular-nums">
          {due.map((item) => (
            <li key={item.id} className="flex items-center gap-3 rounded-lg border px-3 py-2" style={{ background: `color-mix(in oklab, ${lookOf(item, ledger).color} 16%, var(--popover))` }}>
              <RecurringTile item={item} ledger={ledger} />
              <span className="min-w-0 flex-1"><span className="block truncate font-medium">{nameOf(item, ledger)}</span><span className="block truncate text-xs text-foreground/75"><NextDate item={item} /> · {ledger.accountOf.get(item.accountId)?.name}</span></span>
              <span className="text-base font-semibold"><Expected item={item} cents={item.amountCents} /></span>
              <span className="flex shrink-0 gap-1">
                <Button size="icon-sm" variant="ghost" className="hover:bg-foreground/10 dark:hover:bg-foreground/10" title={t.recurring.change} aria-label={t.recurring.change} disabled={busy} onClick={() => register(item)}><Pencil /></Button>
                <Button size="sm" variant="ghost" className="bg-foreground/10 hover:bg-foreground/20 dark:hover:bg-foreground/20" disabled={busy} onClick={() => record(item)}>{t.recurring.register}</Button>
              </span>
            </li>
          ))}
        </ul>
        <DialogFooter>
          <Button variant="ghost" className="sm:mr-auto" onClick={() => { onClose(); go('recurring') }}>{t.recurring.seeAll}</Button>
          <Button variant="outline" onClick={onClose}>{t.recurring.later}</Button>
          {times > 1 && <Button disabled={busy} onClick={() => void recordAll(known)}>{t.recurring.registerAll(times)}</Button>}
        </DialogFooter>
        {dialogs}
      </DialogContent>
    </Dialog>
  )
}
