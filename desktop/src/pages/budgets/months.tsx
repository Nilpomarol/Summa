import { useMemo } from 'react'
import { Ellipsis, ExternalLink, type LucideIcon } from 'lucide-react'
import { Amount, IconTile, NO_COLOR } from '@/components/cells'
import { MonthStacks } from '@/components/charts'
import { columnsFor, DataTable, type Columns } from '@/components/data-table'
import type { BudgetMonths, Ledger, MonthsRow } from '@/data/api'
import { money, monthYear } from '@/lib/format'
import { iconOf } from '@/lib/icons'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { t } from '@/strings'
import { PARTS } from './parts'

type Line = { key: string; name: string; color: string; icon: LucideIcon; row: MonthsRow; open: () => void }

/** The last months against their limits: what each came to, and by what. */
export function Months({ ledger, view, month, onMonth }: { ledger: Ledger; view: BudgetMonths; month: string; onMonth: (month: string) => void }) {
  const { months, averageCents, limitCents, total, fixed, rest } = view
  const lines = useMemo((): Line[] => [
    ...view.limits.map((row) => {
      const category = ledger.categoryOf.get(row.categoryId)
      return { key: row.categoryId!, name: category?.name ?? t.noCategory, color: category?.color ?? NO_COLOR, icon: iconOf(category?.icon), row, open: () => go('categories', row.categoryId!) }
    }),
    { key: 'rest', name: t.budget.rest, color: NO_COLOR, icon: Ellipsis, row: rest, open: () => go('categories') },
  ], [view, ledger, rest])
  const columns = useMemo(() => columnsOf(months), [months])
  const parts = [
    { ...PARTS.fixed, cents: fixed.cells.map(({ cents }) => cents) },
    { ...PARTS.daily, cents: total.cells.map(({ cents }, at) => cents - fixed.cells[at].cents) },
  ]
  return (
    <>
      <div className="@container shrink-0 border-b px-4 py-3">
        <div className="flex gap-x-8 gap-y-3 @max-xl:flex-col">
          <div className="shrink-0 tabular-nums">
            <p className="text-xs text-muted-foreground">{t.budget.averageMonth}</p>
            <Amount cents={averageCents} className={cn('text-3xl leading-tight font-semibold tracking-tight whitespace-nowrap', limitCents !== null && averageCents > limitCents && 'text-destructive')} />
            {limitCents !== null && <p className="text-muted-foreground">{t.budget.of(money(limitCents))}</p>}
            <ul className="mt-3 grid gap-1 text-xs @max-xl:flex @max-xl:gap-4">{[PARTS.daily, PARTS.fixed].map(({ key, name, color }) => <li key={key} className="flex items-center gap-1.5"><span className="size-2 rounded-full" style={{ background: color }} />{name}</li>)}</ul>
          </div>
          <div className="flex h-40 min-w-0 flex-1 @max-xl:flex-none"><MonthStacks label={t.budget.whole} months={months} parts={parts} line={limitCents === null ? undefined : { cents: limitCents, label: `${t.budget.limitNow}: ${money(limitCents)}` }} picked={month} onPick={onMonth} asTable={false} /></div>
        </div>
      </div>
      <DataTable
        id="budget-months"
        data={lines}
        columns={columns}
        rowId={({ key }) => key}
        defaultSort={[]}
        pages
        sheet
        totals={[{ key: 'whole', strong: true, cells: { name: t.budget.whole, ...Object.fromEntries(total.cells.map(({ cents, over }, at) => [months[at], <Amount key={months[at]} cents={cents} className={cn(over && 'text-destructive')} />])), average: <Amount cents={total.averageCents} />, limit: limitCents !== null && <Amount cents={limitCents} /> } }]}
        onOpen={({ open }) => open()}
        actions={([{ open }]) => [{ label: t.account.open, icon: ExternalLink, keys: { label: t.key.enter, key: 'Enter' }, run: open }]}
        toolbar={<span className="text-muted-foreground">{t.budget.overs}</span>}
        empty={null}
      />
    </>
  )
}

const column = columnsFor<Line>()
const columnsOf = (months: string[]): Columns<Line> => [
  column.accessor('name', {
    id: 'name', header: t.field.category, size: 190, enableHiding: false, meta: { pin: 'start' },
    cell: ({ row: { original: { name, icon, color } } }) => <span className="flex min-w-0 items-center gap-2"><IconTile icon={icon} color={color} /><span className="truncate font-medium" title={name}>{name}</span></span>,
  }),
  ...months.map((month, at) => column.accessor(({ row }) => row.cells[at].cents, {
    id: month, header: monthYear(month), size: 98, sortDescFirst: true,
    meta: {
      align: 'end', grow: true, note: at === months.length - 1 ? t.budget.running : ' ',
      fill: ({ row, color }: Line) => (row.cells[at].over ? 'color-mix(in oklab, var(--destructive) 24%, var(--background))' : `color-mix(in oklab, ${color} 14%, var(--background))`),
    },
    cell: ({ getValue, row: { original } }) => <Amount cents={getValue()} className={cn(original.row.cells[at].over && 'font-medium text-destructive', getValue() === 0 && 'text-muted-foreground')} />,
  })),
  column.accessor(({ row }) => row.averageCents, { id: 'average', header: t.budget.average, size: 108, sortDescFirst: true, meta: { align: 'end' }, cell: ({ getValue }) => <Amount cents={getValue()} className="font-medium" /> }),
  column.accessor(({ row }) => row.limitCents ?? undefined, { id: 'limit', header: t.budget.limitNow, size: 108, sortDescFirst: true, meta: { align: 'end' }, cell: ({ getValue }) => getValue() !== undefined && <Amount cents={getValue()!} className="text-muted-foreground" /> }),
]
