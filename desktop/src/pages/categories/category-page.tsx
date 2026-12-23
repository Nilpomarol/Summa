import { useMemo, useState, type ReactNode } from 'react'
import { ChartColumn, Gauge, Pencil, Plus, Table2 } from 'lucide-react'
import { Budget } from '@/components/budget'
import { Amount, NO_COLOR } from '@/components/cells'
import { Bars, MonthStacks } from '@/components/charts'
import { currentMonth } from '@/components/month-nav'
import { PageHeader } from '@/components/page'
import { PageMenu } from '@/components/page-menu'
import { Button } from '@/components/ui/button'
import { useConcepts, type CategoryRow, type CategorySection, type Ledger, type Movement } from '@/data/api'
import { money, monthName, percent } from '@/lib/format'
import { openInAnalysis } from '@/pages/analysis/period'
import { go } from '@/lib/place'
import { NONE } from '@/pages/movements/finding'
import { useMovements } from '@/pages/movements/use-movements'
import { useMovementsTable } from '@/pages/movements/use-movements-table'
import { t } from '@/strings'
import { awayTone, CategoryTile, insideOf, nameOf, partsOf, type Side } from './parts'
import { useCategoryActions } from './use-category-actions'

const list = { label: t.nav.categories, onOpen: () => go('categories') }

/**
 * One category, or what has none: what it came to in a month, with the categories inside it, what the
 * most of it goes on, each of its months, and its movements, theirs too. One used for both sides shows
 * those of [movementsOf].
 */
export function CategoryPage({ ledger, section, id, month, onMonth, side, tabs, movementsOf }: { ledger: Ledger; section: CategorySection; id: string; month: string; onMonth: (month: string) => void; side: Side; tabs: ReactNode; movementsOf: Side | null }) {
  const own = id === NONE ? null : id
  const category = section.rows.find((row) => row.id === own)!
  const inside = insideOf(section, category)
  const parent = section.rows.find((row) => row.id !== null && row.id === category.parentId)
  // As on the phone, one with others inside only heads them, so a new movement goes in one of those.
  const movements = useMovements(ledger, { categoryId: own !== null && inside.length === 0 ? own : undefined })
  const { actions, limit, dialogs } = useCategoryActions(ledger, section, side)

  const entries = useMemo(() => {
    const ids = new Set(ledger.categories.filter(({ id, parentId, archived }) => !archived && own !== null && (id === own || parentId === own)).map(({ id }) => id))
    const belongs = ({ categoryId, type }: Movement) => {
      if (type !== 'expense' && type !== 'income') return false
      if (own !== null) return categoryId !== null && ids.has(categoryId)
      return ledger.categoryOf.get(categoryId)?.archived ?? true
    }
    return ledger.movements.filter((m) => belongs(m) && (movementsOf === null || m.type === movementsOf))
  }, [ledger, own, movementsOf])
  const several = own === null || inside.length > 0
  const { search, table } = useMovementsTable(ledger, { id: several ? 'category-group' : 'category', entries, without: several ? undefined : 'category', side, movements, empty: t.category.noMovements })
  return (
    <>
      <PageHeader
        title={nameOf(category)}
        icon={<CategoryTile row={category} />}
        within={parent ? [list, { label: nameOf(parent), onOpen: () => go('categories', parent.id!) }] : [list]}
        tabs={tabs}
      >
        {/* There the ones inside another are counted with it. */}
        {side === 'expense' && <Button variant="outline" size="icon" aria-label={t.analysis.open} title={t.analysis.open} onClick={() => openInAnalysis(parent?.id ?? own, month)}><ChartColumn /></Button>}
        {own !== null && <PageMenu of={category} actions={actions(category, month)} />}
        <Button onClick={movements.record}><Plus />{t.common.new}</Button>
      </PageHeader>
      <div className="@container shrink-0 overflow-y-auto border-b px-4 py-3 max-h-3/5">
        <div className="grid gap-x-7 gap-y-4 @2xl:grid-cols-[18rem_minmax(0,1fr)] @6xl:grid-cols-[19rem_minmax(0,1fr)_minmax(0,1fr)]">
          <Summary category={category} inside={inside} month={month} side={side} onLimit={limit && own !== null ? () => limit(category) : undefined} />
          <Concepts category={category} side={side} month={month} onFind={search.onChange} />
          <Months category={category} inside={inside} month={month} onMonth={onMonth} />
        </div>
      </div>
      {table}
      {movements.dialogs}
      {dialogs}
    </>
  )
}

/** What it came to in the month, beside what it usually does and its limit, and each one inside it. */
function Summary({ category, inside, month, side, onLimit }: { category: CategoryRow; inside: CategoryRow[]; month: string; side: Side; /** With none, it cannot have a limit. */ onLimit?: () => void }) {
  const { figures: { monthCents, averageCents }, budget, shareBasisPoints } = category
  const away = monthCents - averageCents
  const running = month === currentMonth()
  return (
    <section className="flex flex-col gap-3 rounded-xl border p-4" style={{ background: `color-mix(in oklab, ${category.color ?? NO_COLOR} 16%, var(--card))` }}>
      <div className="flex items-center gap-3">
        <CategoryTile row={category} medium />
        <div className="min-w-0 leading-tight">
          <h2 className="truncate font-semibold" title={nameOf(category)}>{nameOf(category)}</h2>
          {shareBasisPoints > 0 && <p className="mt-0.5 text-xs text-foreground/75">{t.category.ofYear[side](percent(shareBasisPoints), month.slice(0, 4))}</p>}
        </div>
      </div>
      <div className="tabular-nums">
        <p className="text-xs text-foreground/75">{monthName(`${month}-01`)}</p>
        <Amount cents={monthCents} className="text-3xl leading-tight font-semibold tracking-tight whitespace-nowrap" />
        {averageCents !== 0 && (running && away < 0
          ? <p className="text-foreground/75">{t.category.averageOf(money(averageCents))}</p>
          : <p className={awayTone(away, side, running)}>{away === 0 ? t.category.same : away > 0 ? t.category.more(money(away)) : t.category.less(money(-away))}</p>)}
      </div>
      {/* The limit is the one of now, so a month gone by tells none. */}
      {!budget && running && onLimit && <Button variant="outline" size="sm" className="self-start bg-transparent" onClick={onLimit}><Gauge />{t.category.limit.set}</Button>}
      {budget && <div><p className="mb-0.5 flex items-center gap-1 text-xs text-foreground/75">{t.category.budget}<Button variant="ghost" size="icon-xs" aria-label={t.category.limit.change} title={t.category.limit.change} onClick={onLimit}><Pencil /></Button></p><Budget budget={budget} stacked color={category.color ?? NO_COLOR} /></div>}
      {inside.length > 0 && (
        <ul className="-mx-1 -mb-1 border-t border-foreground/15 pt-2 tabular-nums">
          {inside.toSorted((a, b) => b.figures.monthCents - a.figures.monthCents).map((row) => (
            <li key={row.id}>
              <button type="button" onClick={() => go('categories', row.id!)} className="flex w-full items-center gap-2 rounded-md p-1 text-left outline-none hover:bg-foreground/8 focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset">
                <CategoryTile row={row} />
                <span className="flex-1 truncate" title={nameOf(row)}>{nameOf(row)}</span>
                <Amount cents={row.figures.monthCents} className="font-medium" />
              </button>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

/** What the most of it went on over the year, each as its part of the whole of it; one finds its movements. */
function Concepts({ category, side, month, onFind }: { category: CategoryRow; side: Side; month: string; onFind: (text: string) => void }) {
  const { data: concepts } = useConcepts(category.id, side === 'income', month)
  const year = month.slice(0, 4)
  return (
    <section className="min-w-0">
      <h2 className="mb-1.5 flex justify-between gap-3 font-medium">{t.category.concepts[side]}<span className="font-normal text-muted-foreground tabular-nums">{year}</span></h2>
      {concepts?.length === 0 && <p className="text-muted-foreground">{t.category.noConcepts(year)}</p>}
      {concepts && concepts.length > 0 && (
        <Bars
          small
          label={t.category.concepts[side]}
          of={{ done: year, toCome: '' }}
          whole={category.figures.yearCents}
          rows={concepts.map(({ name, movements, cents }) => ({ key: name ?? '', name: name ?? t.category.noConcept, note: t.category.times(movements, money(Math.round(cents / movements))), color: category.color ?? NO_COLOR, done: Math.max(0, cents), toCome: 0 }))}
          onOpen={onFind}
        />
      )}
    </section>
  )
}

/** Each of its months by the ones inside it; one of them is the month to look at. */
function Months({ category, inside, month, onMonth }: { category: CategoryRow; inside: CategoryRow[]; month: string; onMonth: (month: string) => void }) {
  const [asTable, setAsTable] = useState(false)
  const other = asTable ? t.chart.asChart : t.chart.asTable
  const { history, averageCents } = category.figures
  const parts = partsOf(category, inside, (figures) => figures.history.map(({ cents }) => cents), (whole, part) => whole.map((cents, at) => cents - part[at])).filter(({ cents }) => inside.length === 0 || cents.some((one) => one > 0))
  return (
    <section className="flex h-60 min-w-0 flex-col @max-6xl:col-span-full @max-6xl:h-40">
      <div className="mb-1.5 flex items-center gap-1">
        <h2 className="font-medium">{t.category.eachMonth}</h2>
        <Button variant="ghost" size="icon-xs" className="text-muted-foreground" aria-label={`${t.category.eachMonth}: ${other}`} title={other} onClick={() => setAsTable(!asTable)}>{asTable ? <ChartColumn /> : <Table2 />}</Button>
        {parts.length > 1 && (
          <ul className="ml-auto flex min-w-0 flex-wrap justify-end gap-x-3 text-xs text-muted-foreground">
            {parts.map(({ key, name, color }) => <li key={key} className="flex items-center gap-1.5"><span className="size-2.5 rounded-[3px]" style={{ background: color }} />{name}</li>)}
          </ul>
        )}
      </div>
      <div className="flex min-h-0 flex-1"><MonthStacks label={nameOf(category)} months={history.map((point) => point.month)} parts={parts} line={{ cents: averageCents, label: t.category.averageOf(money(averageCents)) }} picked={month} onPick={onMonth} asTable={asTable} /></div>
    </section>
  )
}
