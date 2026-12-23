import type { CSSProperties } from 'react'
import { ExternalLink, Plus, ScanSearch } from 'lucide-react'
import { useHotkeys } from 'react-hotkeys-hook'
import { create as createStore } from 'zustand'
import { persist } from 'zustand/middleware'
import { Amount } from '@/components/cells'
import { ItemCard } from '@/components/item-card'
import { currentMonth, MonthNav } from '@/components/month-nav'
import { EmptyState, PageHeader, PageTabs } from '@/components/page'
import { Button } from '@/components/ui/button'
import { useLedger, useRecurring, useRecurringMonth, type Ledger, type RecurringMonth, type RecurringRow, type RecurringView } from '@/data/api'
import { noDialog } from '@/hooks/use-undoing'
import { useKept } from '@/hooks/use-kept'
import { money, shortDate } from '@/lib/format'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { t } from '@/strings'
import { ItemPage } from './item-page'
import { CategoryBars } from './category-bars'
import { MonthLine } from './month-line'
import { cadenceOf, distanceOf, Expected, lookOf, nameOf, RecurringTile } from './parts'
import { RecurringTable } from './table'
import { useRecurringActions } from './use-recurring-actions'

/** What repeats, or one of it. One that is gone leaves the list in its place. */
export function RecurringPage({ id }: { id?: string }) {
  const { data: ledger, isError: noLedger } = useLedger()
  const { data: view, isError: noItems } = useRecurring()
  if (ledger && view) {
    const item = view.items.find((row) => row.id === id)
    return item ? <ItemPage key={item.id} ledger={ledger} item={item} /> : <Items ledger={ledger} view={view} />
  }
  return (
    <>
      <PageHeader title={t.nav.recurring} />
      {(noLedger || noItems) && <EmptyState title={t.failure.loadTitle} body={t.failure.loadBody} />}
    </>
  )
}

const open = ({ id }: RecurringRow) => go('recurring', id)

type View = 'month' | 'list'
/** The view it was left in. */
const useView = createStore<{ view: View }>()(persist(() => ({ view: 'month' as View }), { name: 'summa-recurring' }))

/** As a list by category or one month at a time, on a line; under it what does not come this month, or no longer comes. */
function Items({ ledger, view }: { ledger: Ledger; view: RecurringView }) {
  const { create, record, register, detect, actions, dialogs } = useRecurringActions(ledger)
  useHotkeys('ctrl+n', create, { preventDefault: true, enabled: noDialog })
  const shownAs = useView((state) => state.view)
  const [month, setMonth] = useKept('month', currentMonth)
  const { data: shown, isError } = useRecurringMonth(month)
  const actionsOf = (item: RecurringRow) => [{ label: t.account.open, icon: ExternalLink, keys: { label: t.key.enter, key: 'Enter' }, run: () => open(item) }, ...actions(item)]
  const later = view.items.filter(({ status, due, nextDate }) => status === 'ACTIVE' && due === 0 && nextDate.slice(0, 7) > month).toSorted((a, b) => a.nextDate.localeCompare(b.nextDate))
    .filter(({ id }) => !shown?.entries.some((entry) => entry.id === id))
  const sections = [
    { name: 'later', items: later },
    { name: 'paused', items: view.items.filter(({ status }) => status === 'PAUSED') },
    { name: 'ended', items: view.items.filter(({ status }) => status === 'ENDED') },
  ] as const
  return (
    <>
      <PageHeader title={t.nav.recurring} tabs={<PageTabs label={t.recurring.view} value={shownAs} onChange={(next) => useView.setState({ view: next })} options={[{ value: 'month', label: t.recurring.views.month }, { value: 'list', label: t.recurring.views.list }]} />}>
        <Button variant="outline" onClick={detect}><ScanSearch />{t.recurring.detect}</Button>
        <Button onClick={create}><Plus />{t.common.new}</Button>
      </PageHeader>
      {view.items.length === 0 ? (
        <EmptyState title={t.recurring.emptyTitle} body={t.recurring.emptyBody}><Button onClick={create}><Plus />{t.recurring.new}</Button></EmptyState>
      ) : shownAs === 'list' ? (
        <RecurringTable ledger={ledger} view={view} onOpen={open} onRecord={record} actionsOf={actionsOf} />
      ) : (
        <div className="@container min-h-0 flex-1 overflow-y-auto p-4">
          <div className="mb-5 flex flex-wrap items-end justify-between gap-x-6 gap-y-3">
            <MonthNav month={month} onChange={setMonth} />
            {shown && <Sums month={shown} items={view.items} />}
          </div>
          {shown ? <MonthLine month={shown} items={view.items} ledger={ledger} onOpen={open} onRecord={record} onChange={register} actionsOf={actionsOf} /> : isError && <p className="text-muted-foreground">{t.failure.loadBody}</p>}
          <div className="mt-6 grid items-start gap-x-8 gap-y-5 @4xl:grid-cols-2">
            {shown && shown.categories.length > 0 && <CategoryBars categories={shown.categories} ledger={ledger} />}
            <div className="@container grid gap-5">
              {sections.map(({ name, items }) => items.length > 0 && (
                <section key={name}>
                  <h2 className="mb-2 font-medium">{t.recurring.section[name]} <span className="font-normal text-muted-foreground tabular-nums">{items.length}</span></h2>
                  <div className="grid gap-3 @md:grid-cols-2">
                    {items.map((item) => (
                      <div key={item.id} className="grid" style={{ '--tint': lookOf(item, ledger).color } as CSSProperties}>
                        <ItemCard of={item} label={nameOf(item, ledger)} actions={actionsOf(item)} onOpen={() => open(item)} className={cn('px-3.5 py-2.5', name === 'later' ? 'bg-[color-mix(in_oklab,var(--tint)_12%,var(--card))]' : 'border-transparent bg-foreground/4')}>
                          <Waiting item={item} ledger={ledger} />
                        </ItemCard>
                      </div>
                    ))}
                  </div>
                </section>
              ))}
            </div>
          </div>
          {view.yearlyCents > 0 && <p className="mt-5 text-muted-foreground tabular-nums">{t.recurring.average(money(view.monthlyCents), money(view.yearlyCents))}</p>}
        </div>
      )}
      {dialogs}
    </>
  )
}

/** What the month comes to so far, and what it still will. */
function Sums({ month: { paidCents, dueCents, receivedCents, dueIncomeCents, entries }, items }: { month: RecurringMonth; items: RecurringRow[] }) {
  const about = (type: RecurringRow['type']) => items.some((item) => item.type === type && item.approximate && (item.due > 0 || entries.some(({ id, movementId }) => id === item.id && !movementId))) && '~'
  const sum = (label: string, cents: number, { income, near }: { income?: boolean; near?: string | false } = {}) => (
    <div><dt className="text-xs text-muted-foreground">{label}</dt><dd className={cn('text-lg leading-tight font-semibold', income && 'text-income')}>{near}<Amount cents={cents} signed={income} /></dd></div>
  )
  return (
    <dl className="flex flex-wrap gap-x-7 gap-y-2 tabular-nums">
      {(paidCents > 0 || dueCents === 0) && sum(t.recurring.paid, paidCents)}
      {dueCents > 0 && sum(t.recurring.toPay, dueCents, { near: about('expense') })}
      {receivedCents > 0 && sum(t.recurring.received, receivedCents, { income: true })}
      {dueIncomeCents > 0 && sum(t.recurring.expected, dueIncomeCents, { income: true, near: about('income') })}
    </dl>
  )
}

/** One that does not come this month: when it will, if it will. */
const Waiting = ({ item, ledger }: { item: RecurringRow; ledger: Ledger }) => (
  <>
    <div className="flex min-h-6 items-center justify-between gap-3 tabular-nums transition-[padding] group-focus-within:pr-7 group-hover:pr-7 group-has-[[data-state=open]]:pr-7">
      <span className="flex min-w-0 items-center gap-2"><RecurringTile item={item} ledger={ledger} /><span className="truncate font-medium" title={nameOf(item, ledger)}>{nameOf(item, ledger)}</span></span>
      <span className="font-semibold"><Expected item={item} cents={item.amountCents} /></span>
    </div>
    <p className="mt-0.5 truncate text-xs text-muted-foreground">{[cadenceOf(item), item.status === 'ACTIVE' && `${shortDate(item.nextDate)}, ${distanceOf(item)}`].filter(Boolean).join(' · ')}</p>
  </>
)
