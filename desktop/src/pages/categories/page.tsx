import { useMemo } from 'react'
import { ExternalLink, Plus } from 'lucide-react'
import { useHotkeys } from 'react-hotkeys-hook'
import { BudgetCell } from '@/components/budget'
import { Amount } from '@/components/cells'
import { ShareBar } from '@/components/charts'
import { columnsFor, DataTable, type Columns } from '@/components/data-table'
import { KeyFigures } from '@/components/key-figures'
import { currentMonth, MonthNav } from '@/components/month-nav'
import { EmptyState, PageHeader, PageSearch, PageTabs } from '@/components/page'
import { Button } from '@/components/ui/button'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { useCategories, useLedger, type CategoryRow, type CategorySection, type Ledger } from '@/data/api'
import { noDialog } from '@/hooks/use-undoing'
import { useKept } from '@/hooks/use-kept'
import { money, plainText } from '@/lib/format'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { NONE } from '@/pages/movements/finding'
import { t } from '@/strings'
import { CategoryPage } from './category-page'
import { awayTone, CategoryTile, insideOf, nameOf, partsOf, type Side } from './parts'
import { useCategoryActions } from './use-category-actions'

const SideTabs = ({ side, onChange }: { side: Side; onChange: (side: Side) => void }) => (
  <PageTabs label={t.field.type} value={side} onChange={onChange} options={[
    { value: 'expense', label: t.type.expenses, color: 'var(--expense)' },
    { value: 'income', label: t.type.incomes, color: 'var(--income)' },
  ]} />
)

/** The categories, or one of them, or what has none. One that is gone leaves the list in its place. */
export function CategoriesPage({ id }: { id?: string }) {
  const { data: ledger, isError: noLedger } = useLedger()
  // Kept from the list to a category's page and back.
  const [month, setMonth] = useKept('month', currentMonth)
  const { data: view, isError: noCategories } = useCategories(month)
  const [side, setSide] = useKept<Side>('side', 'expense')
  if (ledger && view) {
    const on = (['expense', 'income'] as const).filter((one) => view[one].rows.some((row) => rowId(row) === id))
    const shown = on.includes(side) ? side : on[0]
    return shown
      ? <CategoryPage key={id} ledger={ledger} section={view[shown]} id={id!} month={month} onMonth={setMonth} side={shown} tabs={on.length > 1 && <SideTabs side={shown} onChange={setSide} />} movementsOf={on.length > 1 ? shown : null} />
      : <Categories ledger={ledger} section={view[side]} month={month} onMonth={setMonth} side={side} onSide={setSide} />
  }
  return (
    <>
      <PageHeader title={t.nav.categories} />
      {(noLedger || noCategories) && <EmptyState title={t.failure.loadTitle} body={t.failure.loadBody} />}
    </>
  )
}

const rowId = ({ id }: CategoryRow) => id ?? NONE
const open = (row: CategoryRow) => go('categories', rowId(row))

/** What each category came to in a month, as its part of it all and against what it usually comes to. */
function Categories({ ledger, section, month, onMonth, side, onSide }: { ledger: Ledger; section: CategorySection; month: string; onMonth: (month: string) => void; side: Side; onSide: (side: Side) => void }) {
  const { create, actions, dialogs } = useCategoryActions(ledger, section, side)
  useHotkeys('ctrl+n', create, { preventDefault: true, enabled: noDialog })
  const [query, setQuery] = useKept('query', '')
  const { tops, inside } = useMemo(() => {
    const ids = new Set(section.rows.map(({ id }) => id))
    const found = (row: CategoryRow) => plainText(nameOf(row)).includes(plainText(query.trim()))
    return {
      tops: section.rows.filter((row) => (row.parentId === null || !ids.has(row.parentId)) && (found(row) || insideOf(section, row).some(found))),
      // One that is found brings all there is in it.
      inside: (top: CategoryRow) => (found(top) ? insideOf(section, top) : insideOf(section, top).filter(found)),
    }
  }, [section, query])
  const columns = useMemo(() => columnsOf(section, side, month === currentMonth()), [section, side, month])
  const { monthCents, averageCents, yearCents } = section.total
  return (
    <>
      <PageHeader title={t.nav.categories} tabs={<SideTabs side={side} onChange={onSide} />}>
        <PageSearch value={query} onChange={setQuery} />
        <Button onClick={create}><Plus />{t.common.new}</Button>
      </PageHeader>
      <DataTable
        id={`category-bars-${side}`}
        data={tops}
        inside={inside}
        foldedFirst
        unfolded={query.trim() !== ''}
        columns={columns}
        rowId={rowId}
        defaultSort={mostFirst}
        pages
        onOpen={open}
        actions={([row]) => [{ label: t.account.open, icon: ExternalLink, keys: { label: t.key.enter, key: 'Enter' }, run: () => open(row) }, ...actions(row, month)]}
        toolbar={<MonthNav small past month={month} onChange={onMonth} />}
        summary={<KeyFigures plain figures={[{ label: side === 'income' ? t.type.incomes : t.type.expenses, cents: monthCents }, { label: t.category.average, cents: averageCents }, { label: month.slice(0, 4), cents: yearCents }]} />}
        empty={query ? <EmptyState title={t.category.notFound} /> : <EmptyState title={t.category.emptyTitle}><Button onClick={create}><Plus />{t.create.category}</Button></EmptyState>}
      />
      {dialogs}
    </>
  )
}

/** Its part of the month, by the ones inside it, which are told under the pointer. */
function Share({ row, inside, whole }: { row: CategoryRow; inside: CategoryRow[]; whole: number }) {
  const parts = partsOf(row, inside, ({ monthCents }) => monthCents, (all, part) => all - part)
  const { averageCents } = row.figures
  return (
    <Tooltip>
      <TooltipTrigger asChild><span className="flex-1"><ShareBar parts={parts} whole={whole} usual={averageCents} /></span></TooltipTrigger>
      <TooltipContent className="grid grid-cols-[auto_auto] gap-x-4 gap-y-0.5 tabular-nums">
        {parts.filter(({ cents }) => cents !== 0).map(({ key, name, cents }) => <span key={key} className="contents"><span>{name}</span><span className="text-right font-medium">{money(cents)}</span></span>)}
        <span className="opacity-75">{t.category.average}</span><span className="text-right opacity-75">{money(averageCents)}</span>
      </TooltipContent>
    </Tooltip>
  )
}

const mostFirst = [{ id: 'month', desc: true }]
const column = columnsFor<CategoryRow>()
const amount = (cents: number | undefined) => cents !== undefined && <Amount cents={cents} className="text-muted-foreground" />
/** [running] is a month that is not over, which cannot be told yet to come to less than usual. */
function columnsOf(section: CategorySection, side: Side, running: boolean): Columns<CategoryRow> {
  const whole = Math.max(section.total.monthCents, ...section.rows.map(({ figures }) => figures.averageCents))
  return [
    column.accessor(nameOf, {
      id: 'name', header: t.field.category, size: 210, enableHiding: false, meta: { pin: 'start' },
      cell: ({ row, getValue }) => (
        <span className="flex min-w-0 items-center gap-2">
          <CategoryTile row={row.original} />
          <span className={cn('truncate', row.depth === 0 && 'font-medium')} title={getValue()}>{getValue()}</span>
        </span>
      ),
    }),
    column.accessor(({ figures }) => figures.monthCents, {
      id: 'share', header: t.category.ofMonth, size: 200, sortDescFirst: true, enableHiding: false, meta: { grow: true },
      cell: ({ row: { original } }) => <Share row={original} inside={insideOf(section, original)} whole={whole} />,
    }),
    column.accessor(({ figures }) => figures.monthCents - figures.averageCents, {
      id: 'against', header: t.category.against, size: 112, sortDescFirst: true, meta: { align: 'end' },
      cell: ({ getValue }) => getValue() !== 0 && <Amount cents={getValue()} signed className={awayTone(getValue(), side, running)} />,
    }),
    ...(side === 'expense' && section.rows.some(({ budget }) => budget) ? [column.accessor(({ budget }) => (budget ? budget.spentCents / Math.max(1, budget.limitCents) : undefined), {
      id: 'budget', header: t.category.budget, size: 190, sortDescFirst: true, meta: { align: 'end' as const },
      cell: ({ row: { original: { budget } } }) => budget && <BudgetCell budget={budget} />,
    })] : []),
    column.accessor(({ figures }) => figures.averageCents || undefined, { id: 'average', header: t.category.average, size: 112, sortDescFirst: true, meta: { align: 'end', optional: true }, cell: ({ getValue }) => amount(getValue()) }),
    column.accessor(({ figures }) => figures.yearCents || undefined, { id: 'year', header: t.category.inYear, size: 112, sortDescFirst: true, meta: { align: 'end', optional: true }, cell: ({ getValue }) => amount(getValue()) }),
    column.accessor(({ figures }) => figures.monthCents, { id: 'month', header: t.category.month, size: 112, sortDescFirst: true, enableHiding: false, meta: { align: 'end', pin: 'end' }, cell: ({ getValue }) => <Amount cents={getValue()} className={cn('font-medium', getValue() === 0 && 'text-muted-foreground')} /> }),
  ]
}
