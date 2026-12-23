import { useMemo } from 'react'
import { differenceInCalendarDays, parseISO } from 'date-fns'
import { Amount, TintTag, NO_COLOR } from '@/components/cells'
import { ItemCard } from '@/components/item-card'
import type { Ledger, Movement, TripRow, TripSlot } from '@/data/api'
import { dayMonth, todayDate, weekDay } from '@/lib/format'
import { cn } from '@/lib/utils'
import { Accounts, figureColor, MovementName, titleOf } from '@/pages/movements/columns'
import type { useMovements } from '@/pages/movements/use-movements'
import { t } from '@/strings'

type Day = { date: string; movements: Movement[] }

/**
 * A trip from its first booking down to its last day, along a line: broken before it starts and after
 * it ends, and in its colour while it lasts. Its days with nothing are told too, up to today, while [entries] are all there are ([whole]).
 */
export function Timeline({ ledger, trip, slots, entries, whole, totals, movements }: {
  ledger: Ledger
  trip: TripRow
  slots: TripSlot[]
  entries: Movement[]
  whole: boolean
  totals: Record<string, { incomeCents: number; expenseCents: number }> | undefined
  movements: ReturnType<typeof useMovements>
}) {
  const today = todayDate()
  const days = useMemo(() => {
    const byDate = new Map<string, Movement[]>()
    if (whole) for (const { moment, from } of slots) if (moment === 'DAY' && from <= today) byDate.set(from, [])
    // They come with the last one first.
    for (const movement of entries.toReversed()) byDate.set(movement.date, [...(byDate.get(movement.date) ?? []), movement])
    return [...byDate].map(([date, movements]): Day => ({ date, movements })).sort((a, b) => a.date.localeCompare(b.date))
  }, [entries, slots, whole, today])
  const { startDate, endDate, startsIn, day, days: lasts } = trip
  const outside = (date: string) => (startDate !== null && date < startDate) || (endDate !== null && date > endDate)
  const called = (date: string) => {
    if (startDate === null) return null
    const from = differenceInCalendarDays(parseISO(date), parseISO(startDate))
    if (from < 0) return t.trip.daysBefore(-from)
    return endDate !== null && date > endDate ? t.trip.daysAfter(differenceInCalendarDays(parseISO(date), parseISO(endDate))) : t.trip.day(from + 1)
  }
  /** What is still to come of it, at the end of the line. */
  const ahead = !whole ? null
    : startsIn !== null && startDate ? { title: startsIn === 1 ? t.trip.tomorrow : t.trip.startsIn(startsIn), body: t.trip.starts(dayMonth(startDate)) }
      : day !== null && lasts !== null && endDate && lasts > day ? { title: t.trip.left(lasts - day), body: t.trip.ends(dayMonth(endDate)) } : null
  return (
    <ol className="max-w-5xl">
      {days.map(({ date, movements: ofDay }, at) => {
        const away = outside(date)
        const last = at === days.length - 1 && !ahead
        const next = days[at + 1]
        // The line is the trip's only from one of its days to another.
        const broken = away || !next || outside(next.date)
        const { incomeCents = 0, expenseCents = 0 } = totals?.[date] ?? {}
        const quiet = ofDay.length === 0
        return (
          <li key={date} className="grid grid-cols-[5.75rem_1.25rem_minmax(0,1fr)] gap-x-2 @2xl:gap-x-3 @2xl:grid-cols-[8.5rem_1.25rem_minmax(0,1fr)]">
            <div className={cn('pt-1.5 text-right leading-tight', quiet && 'text-muted-foreground')}>
              <p className={cn('truncate', !quiet && 'font-semibold')}>{date === today ? t.trip.today : called(date) ?? weekDay(date)}</p>
              <p className="mt-0.5 truncate text-xs text-muted-foreground">{startDate === null ? dayMonth(date) : `${weekDay(date)} ${dayMonth(date)}`}</p>
              {ofDay.length > 1 && totals && <p className="mt-1.5 truncate font-medium tabular-nums"><Amount cents={expenseCents - incomeCents} /></p>}
            </div>
            <Rail color={trip.color ?? NO_COLOR} hollow={away || quiet} last={last} broken={broken} today={date === today} />
            <div className={cn('min-w-0', last ? 'pb-1' : 'pb-4')}>
              {quiet ? <p className="py-1.5 text-muted-foreground">{t.trip.nothing}</p> : ofDay.map((movement) => <Entry key={movement.id} movement={movement} ledger={ledger} movements={movements} />)}
            </div>
          </li>
        )
      })}
      {ahead && (
        <li className="grid grid-cols-[5.75rem_1.25rem_minmax(0,1fr)] gap-x-2 @2xl:gap-x-3 @2xl:grid-cols-[8.5rem_1.25rem_minmax(0,1fr)]">
          <span />
          <Rail color={trip.color ?? NO_COLOR} hollow last broken />
          <p className="py-1.5"><span className="font-medium">{ahead.title}</span> <span className="text-muted-foreground">· {ahead.body}</span></p>
        </li>
      )}
    </ol>
  )
}

/** The dot of a day and the line down to the next. */
const Rail = ({ color, hollow, last, broken, today }: { color: string; hollow?: boolean; last?: boolean; broken?: boolean; today?: boolean }) => (
  <span aria-hidden className="relative flex justify-center">
    {!last && <span className={cn('absolute top-5 bottom-[-0.625rem] w-0 border-l-2', broken && 'border-dashed border-muted-foreground/50')} style={broken ? undefined : { borderColor: color }} />}
    <span className={cn('relative mt-2 size-3 rounded-full border-2 bg-background', today && 'outline-2 outline-offset-2')} style={{ borderColor: color, outlineColor: color, backgroundColor: hollow ? undefined : color }} />
  </span>
)

function Entry({ movement, ledger, movements }: { movement: Movement; ledger: Ledger; movements: ReturnType<typeof useMovements> }) {
  const { type, figureCents } = movement
  const tag = ledger.tagOf.get(movement.tagId)
  // What asks which one, such as its category, is chosen in the table.
  const actions = movements.actions([movement]).filter(({ run }) => run)
  return (
    <ItemCard of={movement} label={titleOf(movement, ledger)} actions={actions} onOpen={() => movements.correct(movement)} row className="rounded-lg border-b-0 px-2 py-1.5">
      <span className="flex min-w-0 flex-1"><MovementName movement={movement} ledger={ledger} /></span>
      <span className="flex w-28 min-w-0 @max-2xl:hidden">{tag && <TintTag color={NO_COLOR}>{tag.name}</TintTag>}</span>
      <span className="flex w-36 min-w-0 text-muted-foreground @max-3xl:hidden"><Accounts movement={movement} ledger={ledger} /></span>
      <Amount cents={type === 'expense' ? Math.abs(figureCents) : figureCents} signed={type === 'income'} className={cn('order-last w-18 shrink-0 @2xl:w-24 text-right tabular-nums', figureColor(movement))} />
    </ItemCard>
  )
}
