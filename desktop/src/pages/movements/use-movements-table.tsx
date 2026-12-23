import { useMemo } from 'react'
import { Amount, TextCell } from '@/components/cells'
import { columnsFor, DataTable } from '@/components/data-table'
import { FilterBar } from '@/components/filter-bar'
import { KeyFigures, MonthTotal } from '@/components/key-figures'
import { EmptyState } from '@/components/page'
import { useTotals, type Ledger, type Movement } from '@/data/api'
import { monthName } from '@/lib/format'
import { t } from '@/strings'
import { movementColumns } from './columns'
import { movementFields, useFinding } from './finding'
import type { useMovements } from './use-movements'

const movementId = ({ id }: Movement) => id
const newestFirst = [{ id: 'date', desc: true }]
const tripsFirst = [{ id: 'trip', desc: false }, ...newestFirst]

/** The place of its trip among [trips]; one that is gone, with those that are. */
const placeIn = (trips: { id: string | null }[], { tripId }: Movement) => { const at = trips.findIndex(({ id }) => id === tripId); return at < 0 ? trips.length - (trips.at(-1)?.id === null ? 1 : 0) : at }

/** What some movements come to, and the headings of their months, or of their days when it says what they are called, each with its own. */
export function useMonths(movements: Movement[], dayName?: (day: string) => string) {
  const { data: totals } = useTotals(useMemo(() => movements.map(movementId), [movements]))
  const byMonth = useMemo(() => ({
    by: 'date',
    of: ({ date }: Movement) => (dayName ? { key: date, label: dayName(date) } : { key: date.slice(0, 7), label: monthName(date) }),
    aside: (key: string) => {
      const { incomeCents = 0, expenseCents = 0 } = (dayName ? totals?.days : totals?.months)?.[key] ?? {}
      return <><MonthTotal label={t.type.incomes} cents={incomeCents} /><MonthTotal label={t.type.expenses} cents={-expenseCents} /></>
    },
  }), [totals, dayName])
  return { totals, byMonth }
}

/**
 * The movements of one thing, as its page lists them under what it says of it, and the search for its
 * header. [without] is the column and the filter that would say the same in every row, and
 * [dayName] parts them by day, and [trips] by trip.
 */
export function useMovementsTable(ledger: Ledger, { id, entries, without, side = 'expense', dayName, trips, flat, movements, empty }: {
  id: string
  entries: Movement[]
  without?: string
  side?: 'expense' | 'income'
  dayName?: (day: string) => string
  /** Parts them by these trips, in this order, with what each comes to. */
  trips?: { id: string | null; name: string; cents: number }[]
  /** With so few a month that its heading would say what its row does. */
  flat?: boolean
  movements: ReturnType<typeof useMovements>
  empty: string
}) {
  const columns = useMemo(() => {
    const all = movementColumns(ledger).filter((column) => column.id !== without)
    if (!trips) return all
    const byTrip = columnsFor<Movement>().accessor((m) => placeIn(trips, m), { id: 'trip', header: t.field.trip, size: 140, meta: { told: (m: Movement) => trips[placeIn(trips, m)]?.name ?? '' }, cell: ({ getValue }) => <TextCell>{trips[getValue()]?.name}</TextCell> })
    return all.map((column) => (column.id === 'trip' ? byTrip : column))
  }, [ledger, without, trips])
  const fields = useMemo(() => movementFields(ledger).filter((field) => field.id !== without), [ledger, without])
  const { found, search, bar } = useFinding(ledger, entries, fields)
  const { totals, byMonth } = useMonths(found, dayName)
  const whole = found.length === entries.length
  const byTrip = useMemo(() => trips && ({
    by: 'trip',
    of: (m: Movement) => { const at = placeIn(trips, m); return { key: String(at), label: trips[at]?.name ?? t.tag.deletedTrip } },
    // What some of them come to is told over the table; a heading tells the whole of its trip.
    aside: (key: string) => whole && trips[Number(key)] && <Amount cents={-trips[Number(key)].cents} signed className="font-medium" />,
  }), [trips, whole])
  const table = (
    <DataTable
      id={id}
      data={found}
      columns={columns}
      rowId={movementId}
      section={flat ? undefined : byTrip ?? byMonth}
      defaultSort={trips ? tripsFirst : newestFirst}
      actions={movements.actions}
      onOpen={movements.correct}
      toolbar={<FilterBar {...bar} />}
      summary={<KeyFigures figures={[side === 'income' ? { label: t.type.incomes, cents: totals?.all.incomeCents, className: 'text-income' } : { label: t.type.expenses, cents: totals && 0 - totals.all.expenseCents }]} />}
      empty={entries.length === 0 ? <EmptyState title={empty} /> : <EmptyState title={t.filter.emptyTitle} body={t.filter.emptyBody} />}
    />
  )
  return { found, totals, search, bar, table }
}
