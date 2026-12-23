import { useMemo } from 'react'
import { Check, Clock } from 'lucide-react'
import { Amount, TextCell } from '@/components/cells'
import { columnsFor, DataTable, type Columns, type RowAction } from '@/components/data-table'
import { useTablePrefs } from '@/components/data-table-prefs'
import { KeyFigures } from '@/components/key-figures'
import { Segmented } from '@/components/segmented'
import { Button } from '@/components/ui/button'
import type { Ledger, RecurringRow, RecurringView } from '@/data/api'
import { shortDate } from '@/lib/format'
import { cn } from '@/lib/utils'
import { t } from '@/strings'
import { cadenceOf, distanceOf, Expected, nameOf, RecurringTile } from './parts'

/** What it is listed under: its category or, for what can have none, its type; and once it does not go on, that. */
const groupOf = ({ status, type, categoryId }: RecurringRow) => (status === 'ACTIVE' ? `${type} ${categoryId ?? ''}` : status)
/** By date: what waits to be recorded, then what comes, then what does not go on. */
const stageOf = ({ status, due }: RecurringRow) => (status === 'PAUSED' ? 'paused' : status === 'ENDED' ? 'ended' : due > 0 ? 'due' : 'coming')
const stages = ['due', 'coming', 'paused', 'ended']

type Order = 'category' | 'next'
const TABLE = 'recurring'

/** All of them, under their categories, with what each comes to a month, or by their next date. */
export function RecurringTable({ ledger, view, onOpen, onRecord, actionsOf }: {
  ledger: Ledger
  view: RecurringView
  onOpen: (item: RecurringRow) => void
  onRecord: (item: RecurringRow) => void
  actionsOf: (item: RecurringRow) => RowAction<RecurringRow>[]
}) {
  const sorted = useTablePrefs((state) => state.tables[TABLE]?.sorting?.[0]?.id) ?? 'category'
  const save = useTablePrefs((state) => state.save)
  // As the service has them: what costs the most first, then what comes in, then what only moves.
  const groups = useMemo(() => new Map(view.groups.map((group, rank) => [`${group.type} ${group.categoryId ?? ''}`, { ...group, rank }])), [view.groups])
  const byCategory = useMemo(() => ({
    by: 'category',
    of: (item: RecurringRow) => ({ key: groupOf(item), label: item.status === 'PAUSED' ? t.recurring.section.paused : item.status === 'ENDED' ? t.recurring.section.ended : categoryName(item, ledger) }),
    aside: (key: string) => {
      const group = groups.get(key)
      return group && <Amount cents={group.monthlyCents} signed={group.type === 'income'} className={group.type === 'income' ? 'font-medium text-income' : 'font-medium'} />
    },
  }), [groups, ledger])
  const columns = useMemo(() => columnsOf(ledger, (item) => groups.get(groupOf(item))?.rank ?? groups.size + (item.status === 'ENDED' ? 1 : 0), onRecord), [ledger, groups, onRecord])
  return (
    <DataTable
      id={TABLE}
      data={view.items}
      columns={columns}
      rowId={({ id }) => id}
      section={sorted === 'next' ? byDate : byCategory}
      defaultSort={byDefault}
      pages
      tall
      faded={({ status }) => status !== 'ACTIVE'}
      onOpen={onOpen}
      actions={([item]) => actionsOf(item)}
      toolbar={(
        <div className="flex">
          <Segmented<Order>
            tabs
            label={t.recurring.order}
            value={sorted === 'category' || sorted === 'next' ? sorted : null}
            onChange={(id) => save(TABLE, { sorting: [{ id, desc: false }] })}
            options={[{ value: 'category', label: t.recurring.orders.category }, { value: 'next', label: t.recurring.orders.next }]}
          />
        </div>
      )}
      summary={<KeyFigures plain figures={[{ label: t.recurring.costMonthly, cents: view.monthlyCents }, { label: t.recurring.costYearly, cents: view.yearlyCents }]} />}
      empty={null}
    />
  )
}

const byDefault = [{ id: 'category', desc: false }]
const byDate = { by: 'next', of: (item: RecurringRow) => ({ key: stageOf(item), label: t.recurring.section[stageOf(item)] }) }
const categoryName = ({ type, categoryId }: RecurringRow, { categoryOf }: Ledger) =>
  categoryOf.get(categoryId)?.name ?? (type === 'transfer' || type === 'settlement' ? t.type[type] : t.noCategory)

/** How this month's stands: recorded or not yet; what is due already is recorded from here. */
function ThisMonth({ item, onRecord }: { item: RecurringRow; onRecord: (item: RecurringRow) => void }) {
  if (item.due > 0) return <Button size="sm" onClick={(event) => { event.stopPropagation(); onRecord(item) }}>{t.recurring.register}</Button>
  if (item.status !== 'ACTIVE' || item.thisMonth === 'NONE') return null
  const paid = item.thisMonth === 'PAID'
  const Icon = paid ? Check : Clock
  return (
    <span className={cn('flex items-center gap-1 rounded-md px-1.5 py-0.5 text-xs font-medium', paid ? 'bg-income/12 text-income' : 'bg-foreground/8 text-muted-foreground')}>
      <Icon className="size-3.5" />{item.thisMonth === 'PAID' ? (item.type === 'income' ? t.recurring.received : t.recurring.paid) : t.recurring.state[item.thisMonth]}
    </span>
  )
}

/** How near its date is, as its colour. */
const nearness = ({ late, days }: RecurringRow) => (late ? 'text-destructive' : days <= 3 ? 'text-alert' : days <= 30 ? 'text-income' : 'text-muted-foreground')

const column = columnsFor<RecurringRow>()
const part = (item: RecurringRow, cents: number | null | undefined) => <Expected item={item} cents={cents ?? null} className={item.type === 'income' ? undefined : 'text-muted-foreground'} />
const columnsOf = (ledger: Ledger, rankOf: (item: RecurringRow) => number, onRecord: (item: RecurringRow) => void): Columns<RecurringRow> => [
  column.accessor((item) => nameOf(item, ledger), {
    id: 'name', header: t.field.name, size: 210, enableHiding: false, meta: { pin: 'start', grow: true },
    cell: ({ row: { original: item }, getValue }) => {
      const where = [categoryName(item, ledger), ledger.personOf.get(item.personId)?.name, ledger.accountOf.get(item.accountId)?.name].filter(Boolean).join(' · ')
      return (
        <span className="flex min-w-0 items-center gap-3">
          <RecurringTile item={item} ledger={ledger} medium />
          <span className="min-w-0 leading-tight"><span className="block truncate font-medium" title={getValue()}>{getValue()}</span><span className="block truncate text-xs text-muted-foreground" title={where}>{where}</span></span>
        </span>
      )
    },
  }),
  column.accessor((item) => item.yearlyCents === null ? undefined : item.yearlyCents / Math.max(1, item.amountCents ?? 1), {
    id: 'frequency', header: t.recurring.frequency, size: 116, sortDescFirst: true, cell: ({ row: { original: item } }) => <TextCell>{item.frequency === 'MONTHLY' ? t.repeat.every.MONTHLY : cadenceOf(item)}</TextCell>,
  }),
  column.accessor(({ due, thisMonth }) => (due > 0 ? 0 : ['PENDING', 'PARTIALLY_PAID', 'PAID', 'NONE'].indexOf(thisMonth) + 1), { id: 'thisMonth', header: t.recurring.thisMonth, size: 112, sortDescFirst: false, cell: ({ row }) => <ThisMonth item={row.original} onRecord={onRecord} /> }),
  column.accessor((item) => `${stages.indexOf(stageOf(item))} ${item.nextDate}`, {
    id: 'next', header: t.recurring.next, size: 128,
    cell: ({ row: { original: item } }) => item.status === 'ACTIVE' && (
      <span className="min-w-0 leading-tight"><span className="block truncate">{shortDate(item.nextDate)}</span><span className={cn('block truncate text-xs font-medium', nearness(item))}>{item.due > 1 ? t.recurring.pending(item.due) : distanceOf(item)}</span></span>
    ),
  }),
  column.accessor(({ amountCents }) => amountCents ?? undefined, { id: 'amount', header: t.field.amount, size: 112, sortDescFirst: true, meta: { align: 'end' }, cell: ({ row: { original: item } }) => <Expected item={item} cents={item.amountCents} className="font-medium" /> }),
  column.accessor(({ yearlyCents }) => yearlyCents ?? undefined, { id: 'yearly', header: t.recurring.yearly, size: 112, sortDescFirst: true, meta: { align: 'end' }, cell: ({ row: { original: item } }) => part(item, item.yearlyCents) }),
  column.accessor(rankOf, { id: 'category', header: t.field.category, size: 140, sortDescFirst: false, meta: { optional: true }, cell: ({ row }) => <TextCell>{categoryName(row.original, ledger)}</TextCell> }),
  column.accessor(({ monthlyCents }) => monthlyCents ?? undefined, { id: 'monthly', header: t.recurring.monthly, size: 108, sortDescFirst: true, enableHiding: false, meta: { align: 'end', pin: 'end' }, cell: ({ row: { original: item } }) => part(item, item.monthlyCents) }),
]
