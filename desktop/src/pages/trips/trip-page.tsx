import { useCallback, useMemo, useState, type ReactNode } from 'react'
import { ChartColumn, Pencil, PiggyBank, Plus, Table2 } from 'lucide-react'
import { Budget } from '@/components/budget'
import { Amount, IconTile, NO_COLOR } from '@/components/cells'
import { Bars, Columns } from '@/components/charts'
import { FilterBar } from '@/components/filter-bar'
import { CheckField } from '@/components/form-parts'
import { EmptyState, PageHeader, PageTabs } from '@/components/page'
import { PageMenu } from '@/components/page-menu'
import { Segmented } from '@/components/segmented'
import { Button } from '@/components/ui/button'
import { useTrip, type Ledger, type TripDetail, type TripRow, type TripSlot } from '@/data/api'
import { dayMonth, dayName, money, shortMonth, todayDate, weekDay } from '@/lib/format'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { NONE } from '@/pages/movements/finding'
import { useMovements } from '@/pages/movements/use-movements'
import { useMovementsTable } from '@/pages/movements/use-movements-table'
import { t } from '@/strings'
import { datesOf, partsOf, tintOf, TripTile, useTripLook, ways, whenOf, type By } from './parts'
import { Timeline } from './timeline'
import { useTripActions } from './use-trip-actions'

const list = { label: t.nav.trips, onOpen: () => go('trips') }
const looks = [{ value: 'days', label: t.trip.looks.days }, { value: 'table', label: t.trip.looks.table }] as const

/** A trip: what it cost, on which days and on what, and its movements, day by day or in a table. A day picked on the chart narrows them to it. */
export function TripPage({ ledger, trip }: { ledger: Ledger; trip: TripRow }) {
  const [withoutOneTime, setWithoutOneTime] = useState(false)
  const { data: detail, isError } = useTrip(trip.id, withoutOneTime)
  const { by: chosen, look } = useTripLook()
  const { actions, budget, dialogs } = useTripActions(ledger)
  const movements = useMovements(ledger, { tripId: trip.id })
  // A refund is told on its expense.
  const entries = useMemo(() => ledger.movements.filter(({ tripId, type, oneTime }) => tripId === trip.id && type !== 'refund' && !(withoutOneTime && oneTime)), [ledger, trip.id, withoutOneTime])
  const slots = detail?.slots
  const named = useCallback((day: string) => {
    const slot = slots?.find(({ moment, from }) => moment === 'DAY' && from === day)
    return slot ? nameOf(slot) : dayName(day)
  }, [slots])
  const { found, totals, bar, table } = useMovementsTable(ledger, { id: 'trip', entries, without: 'trip', dayName: named, movements, empty: t.trip.noMovements })

  const by = detail?.tags.some(({ id }) => id !== null) ? chosen : 'categories'
  const { date, ...others } = bar.filters
  const picked = slots?.find(({ from, to }) => from === date?.from && to === date?.to)
  const pick = (key: string) => {
    const { from, to } = slots!.find((slot) => keyOf(slot) === key)!
    bar.onChange(picked && keyOf(picked) === key ? others : { ...others, date: { from, to } })
  }
  const spent = detail?.slots.some(({ cents }) => cents !== 0)
  return (
    <>
      <PageHeader title={trip.name} icon={<TripTile trip={trip} />} within={[list]} tabs={entries.length > 0 && <PageTabs label={t.trip.look} options={looks} value={look} onChange={(look) => useTripLook.setState({ look })} />}>
        <PageMenu of={trip} actions={actions(trip)} />
        <Button onClick={movements.record}><Plus />{t.common.new}</Button>
      </PageHeader>
      {isError && <EmptyState title={t.failure.loadTitle} body={t.failure.loadBody} />}
      {detail && (
        <>
          <div className="@container max-h-3/5 shrink-0 overflow-y-auto border-b px-4 py-3">
            <div className={cn('grid gap-x-7 gap-y-4 @xl:grid-cols-[17rem_minmax(0,1fr)] @2xl:grid-cols-[18rem_minmax(0,1fr)]', look === 'table' ? '@6xl:grid-cols-[minmax(0,1fr)_minmax(0,1.3fr)_minmax(0,1.1fr)]' : '@5xl:grid-cols-[minmax(0,1fr)_minmax(0,2fr)]')}>
              <Summary trip={trip} detail={detail} onBudget={() => budget(trip)}>
                {detail.hasOneTime && <CheckField id="without-one-time" label={t.trip.withoutOneTime} checked={withoutOneTime} onChange={setWithoutOneTime} />}
              </Summary>
              {spent && <Days detail={detail} by={by} picked={picked ? keyOf(picked) : null} onPick={pick} />}
              {/* A table takes the whole width, so it goes over it. */}
              {spent && look === 'table' && <div className="min-w-0 @max-6xl:col-span-full"><MadeOf detail={detail} by={by} /></div>}
            </div>
          </div>
          {entries.length === 0 ? <EmptyState title={t.trip.noMovements}><Button onClick={movements.record}><Plus />{t.movement.new}</Button></EmptyState> : look === 'table' ? table : (
            <div className="@container min-h-0 flex-1 overflow-y-auto px-4 pb-6">
              <div className="flex items-center py-2"><FilterBar {...bar} /></div>
              <div className="grid gap-x-4 gap-y-5 @5xl:gap-x-8 @xl:grid-cols-[minmax(0,1fr)_14.5rem] @3xl:grid-cols-[minmax(0,1fr)_17rem] @5xl:grid-cols-[minmax(0,64rem)_minmax(22rem,1fr)]">
                {spent && <div className="self-start @xl:sticky @xl:top-0 @xl:order-last"><MadeOf detail={detail} by={by} /></div>}
                <div className="@container min-w-0">
                  {found.length === 0
                    ? <EmptyState title={t.filter.emptyTitle} body={t.filter.emptyBody} />
                    : <Timeline ledger={ledger} trip={trip} slots={detail.slots} entries={found} whole={found.length === entries.length} totals={totals?.days} movements={movements} />}
                </div>
              </div>
            </div>
          )}
        </>
      )}
      {movements.dialogs}
      {dialogs}
    </>
  )
}

const keyOf = ({ moment, from }: TripSlot) => `${moment} ${from}`
const nameOf = ({ moment, from, ordinal }: TripSlot) =>
  moment === 'BEFORE' ? t.trip.beforeTrip : moment === 'AFTER' ? t.trip.afterTrip : ordinal === null ? dayName(from) : `${t.trip.day(ordinal)} · ${dayName(from)}`

/** What it has cost of its budget, and what that is a day. */
function Summary({ trip, detail, onBudget, children }: { trip: TripRow; detail: TripDetail; onBudget: () => void; children: ReactNode }) {
  const { budget, status } = trip
  const facts = [
    detail.soFarPerDayCents !== null ? { label: t.trip.perDaySoFar, cents: detail.soFarPerDayCents } : { label: t.trip.perDay, cents: detail.perDayCents },
    { label: t.trip.beforeLeaving, cents: detail.beforeCents },
    { label: t.trip.afterComing, cents: detail.afterCents },
    ...(budget?.daysLeft && budget.leftPerDayCents ? [{ label: t.trip.leftPerDay(budget.daysLeft), cents: budget.leftPerDayCents }] : []),
  ].filter(({ cents }) => cents !== 0)
  return (
    <section className="@container rounded-xl border p-4 @md:p-5" style={{ background: tintOf(trip) }}>
      <div className="flex h-full flex-col justify-between gap-3">
        <div className="flex flex-col justify-between gap-3 @md:flex-row @md:items-start">
          <div className="flex min-w-0 items-center gap-3">
            <TripTile trip={trip} medium />
            <div className="min-w-0 leading-tight">
              <h2 className="truncate font-semibold @md:text-lg" title={trip.name}>{trip.name}</h2>
              <p className="mt-0.5 truncate text-xs text-foreground/75 @md:text-sm">{datesOf(trip) || t.trip.noDates}</p>
            </div>
          </div>
          <div className="shrink-0 tabular-nums @md:text-right">
            <p className="text-xs text-foreground/75 @md:text-sm">{status === 'FINISHED' ? t.trip.cost : `${whenOf(trip)} · ${t.trip.soFar.toLowerCase()}`}</p>
            <Amount cents={detail.totalCents} className="text-3xl leading-tight font-semibold tracking-tight whitespace-nowrap @md:text-4xl" />
          </div>
        </div>
        {budget
          ? <div><p className="mb-0.5 flex items-center gap-1 text-xs text-foreground/75">{t.trip.budget}<Button variant="ghost" size="icon-xs" aria-label={t.trip.budgetForm.change} title={t.trip.budgetForm.change} onClick={onBudget}><Pencil /></Button></p><Budget budget={budget} stacked color={trip.color ?? NO_COLOR} /></div>
          : status !== 'FINISHED' && <Button variant="outline" size="sm" className="self-start bg-transparent" onClick={onBudget}><PiggyBank />{t.trip.budgetForm.set}</Button>}
        {facts.length > 0 && (
          <dl className="grid gap-1 border-t border-foreground/15 pt-2.5 tabular-nums @md:auto-cols-fr @md:grid-flow-col @md:gap-4">
            {facts.map(({ label, cents }) => <div key={label} className="flex justify-between gap-3 @md:flex-col @md:justify-start @md:gap-0.5"><dt className="text-foreground/75 @md:text-xs">{label}</dt><dd className="font-medium @md:text-lg"><Amount cents={cents} /></dd></div>)}
          </dl>
        )}
        {children}
      </div>
    </section>
  )
}

/** Each of its days, and what was before and after, parted by what it went on. */
function Days({ detail, by, picked, onPick }: { detail: TripDetail; by: By; picked: string | null; onPick: (key: string) => void }) {
  const [asTable, setAsTable] = useState(false)
  const other = asTable ? t.chart.asChart : t.chart.asTable
  const today = todayDate()
  return (
    <section className="flex h-60 min-w-0 flex-col">
      <div className="flex min-h-7 items-center gap-1">
        <h2 className="font-medium whitespace-nowrap">{t.trip.eachDay}</h2>
        <Button variant="ghost" size="icon-xs" className="text-muted-foreground" aria-label={`${t.trip.eachDay}: ${other}`} title={other} onClick={() => setAsTable(!asTable)}>{asTable ? <ChartColumn /> : <Table2 />}</Button>
        {detail.lineCents > 0 && !asTable && <span className="ml-auto flex min-w-0 items-center gap-2 text-xs text-muted-foreground tabular-nums"><span className="w-5 shrink-0 border-t-2 border-dashed border-current" /><span className="truncate">{(detail.lineIsBudget ? t.trip.lineBudget : t.trip.lineAverage)(money(detail.lineCents))}</span></span>}
      </div>
      <div className="flex min-h-0 flex-1">
        <Columns
          label={t.trip.cost}
          of={t.trip.days}
          columns={detail.slots.map((slot) => ({
            key: keyOf(slot), name: nameOf(slot), cents: slot.cents, outside: slot.moment !== 'DAY',
            label: slot.moment === 'BEFORE' ? t.trip.before : slot.moment === 'AFTER' ? t.trip.after : slot.from === today ? t.trip.today : slot.ordinal === null ? weekDay(slot.from) : t.trip.day(slot.ordinal),
            note: slot.moment === 'DAY' && slot.ordinal !== null ? `${weekDay(slot.from)} ${Number(slot.from.slice(8))}` : slot.from === slot.to ? dayMonth(slot.from) : [...new Set([shortMonth(slot.from), shortMonth(slot.to)])].join(' – '),
          }))}
          parts={partsOf(detail[by], by).map(({ slotCents, ...part }) => ({ ...part, cents: slotCents }))}
          line={detail.lineCents}
          picked={picked}
          onPick={onPick}
          asTable={asTable}
        />
      </div>
    </section>
  )
}

/** What the money went on, each as its part of the whole, with what that is a day; one opens its page. */
function MadeOf({ detail, by }: { detail: TripDetail; by: By }) {
  const tagged = detail.tags.some(({ id }) => id !== null)
  return (
    <section className="min-w-0">
      <div className="mb-1.5 flex min-h-7 items-center justify-between gap-3">
        <h2 className="font-medium whitespace-nowrap">{t.trip.madeOf}</h2>
        {tagged && <Segmented tabs label={t.trip.by} options={ways} value={by} onChange={(by) => useTripLook.setState({ by })} />}
      </div>
      <Bars
        small
        label={t.trip.madeOf}
        of={{ done: t.trip.cost, toCome: '' }}
        whole={detail.totalCents}
        rows={partsOf(detail[by], by).map(({ key, name, icon, color, cents, perDayCents }) => ({ key, name, color, aside: perDayCents > 0 ? t.trip.perDayOf(money(perDayCents)) : undefined, done: Math.max(0, cents), toCome: 0, mark: icon ? <IconTile icon={icon} color={color} /> : <span className="size-5 shrink-0 rounded-[5px]" style={{ background: color }} /> }))}
        onOpen={(key) => { if (key !== NONE || by === 'categories') go(by, key) }}
      />
    </section>
  )
}
