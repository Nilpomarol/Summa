import { useState, type ReactNode } from 'react'
import { toast } from 'sonner'
import { Amount } from '@/components/cells'
import { FormDialog } from '@/components/form-parts'
import { PickList, type Pick } from '@/components/pick-list'
import { useFollow, useLink, type DetectedRow, type Ledger, type Movement, type RecurringRow } from '@/data/api'
import { shortDate } from '@/lib/format'
import { sameForm } from '@/lib/same-form'
import { titleOf } from '@/pages/movements/columns'
import { t } from '@/strings'
import { Expected, lookOf, nameOf, RecurringTile } from './parts'

const Head = ({ tile, title, note }: { tile?: ReactNode; title: string; note: ReactNode }) => (
  <div className="flex items-center gap-3 pr-8">{tile}<div className="min-w-0"><p className="text-base font-semibold">{title}</p><p className="text-foreground/75">{note}</p></div></div>
)

/** Whether others are ticked than those that were, in whatever order. */
const repicked = (was: string[], now: string[]) => !sameForm({ ids: was.toSorted() }, { ids: now.toSorted() })

/** Says which of some movements are payments of [item], all of them at once or only the [next] it waits for. */
export function LinkDialog({ ledger, item, movements, suggested, next, onClose }: { ledger: Ledger; item: RecurringRow; movements: Movement[]; suggested: string[]; next: boolean; onClose: () => void }) {
  const [picked, setPicked] = useState(suggested)
  const link = useLink()
  const name = nameOf(item, ledger)
  const none = movements.length === 0
  const title = next ? t.recurring.linkNext : t.recurring.link
  const submit = () => {
    if (picked.length === 0) return onClose()
    link.mutate({ id: item.id, movementIds: picked, asNext: next }, { onSuccess: () => { toast(t.recurring.linked); onClose() } })
  }
  return (
    <FormDialog
      title={title}
      tint={lookOf(item, ledger).color}
      head={<Head tile={<RecurringTile large item={item} ledger={ledger} />} title={title} note={next ? <>{t.recurring.linkNextHelp(name, shortDate(item.nextDate))}{item.amountCents !== null && <> · <Expected item={item} cents={item.amountCents} /></>}</> : t.recurring.linkHelp(name)} />}
      submitLabel={none ? t.common.close : next ? t.recurring.linkNextRun : t.recurring.linkRun(picked.length)}
      saving={link.isPending}
      changed={repicked(suggested, picked)}
      onSubmit={submit}
      onClose={onClose}
    >
      {none ? <p className="text-muted-foreground">{next ? t.recurring.linkNextEmpty : t.recurring.linkEmpty}</p> : (
        <PickList
          single={next}
          picked={picked}
          onPick={setPicked}
          rows={movements.map((m) => ({
            id: m.id,
            title: titleOf(m, ledger),
            note: [shortDate(m.date), ledger.accountOf.get(m.accountId)?.name].filter(Boolean).join(' · '),
            figure: <span className="flex items-center gap-2">{next && movements.length > 1 && suggested.includes(m.id) && <span className="rounded-full bg-income/15 px-2 py-0.5 text-xs text-income">{t.recurring.nearest}</span>}<Amount cents={m.amountCents} /></span>,
          }))}
        />
      )}
    </FormDialog>
  )
}

/** What the history repeats and nothing follows yet, or follows as it no longer is, all ticked to follow it. */
export function DetectedDialog({ ledger, detected, onClose }: { ledger: Ledger; detected: DetectedRow[]; onClose: () => void }) {
  const [picked, setPicked] = useState(() => detected.map((_, index) => String(index)))
  const follow = useFollow()
  const none = detected.length === 0
  const title = none ? t.recurring.detected : t.recurring.detectTitle(detected.length)
  const submit = () => {
    if (picked.length === 0) return onClose()
    follow.mutate({ picked: picked.map(Number) }, { onSuccess: () => { toast(t.recurring.followed); onClose() } })
  }
  const rowOf = (item: DetectedRow, index: number): Pick => ({
    id: String(index),
    mark: <RecurringTile item={item} ledger={ledger} />,
    title: nameOf(item, ledger),
    note: [t.repeat.every[item.frequency], t.recurring.occurrences(item.occurrences), item.ended && t.repeat.ended, ledger.accountOf.get(item.accountId)?.name].filter(Boolean).join(' · '),
    figure: <>{item.beforeCents !== null && item.beforeCents !== item.amountCents && <span className="text-muted-foreground"><Amount cents={item.beforeCents} className="line-through" /> → </span>}<Expected item={item} cents={item.amountCents} className="font-medium" /></>,
  })
  const groups = ([[t.recurring.isNew, false], [t.recurring.changed, true]] as const)
    .map(([label, update]) => ({ label, rows: detected.flatMap((item, index) => (item.update === update ? [rowOf(item, index)] : [])) }))
    .filter(({ rows }) => rows.length > 0)
  return (
    <FormDialog title={title} tint="var(--primary)" head={<Head title={title} note={none ? t.recurring.detectEmpty : t.recurring.detectHelp} />} submitLabel={none ? t.common.close : t.recurring.follow(picked.length)} saving={follow.isPending} changed={picked.length !== detected.length} onSubmit={submit} onClose={onClose}>
      {groups.map(({ label, rows }) => {
        const own = (id: string) => rows.some((row) => row.id === id)
        return (
          <section key={label}>
            <h3 className="mb-1 text-xs text-muted-foreground">{label}</h3>
            <PickList picked={picked.filter(own)} onPick={(next) => setPicked([...picked.filter((id) => !own(id)), ...next])} rows={rows} />
          </section>
        )
      })}
    </FormDialog>
  )
}
