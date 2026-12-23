import { Lines, ValueColumns } from '@/components/charts'
import { monthName, shortMonth } from '@/lib/format'
import { t } from '@/strings'
import { Held, Income, Worth } from './lists'
import { Card, share, type Shown } from './parts'

/** What is kept of what comes in, and what there is. Of one account only what is in it is told: what is saved is of them all. */
export function SavingTab(shown: Shown) {
  const { view, period, lit, accountId, onMonth } = shown
  const lists = <div className="grid grid-cols-1 gap-3 @3xl:grid-cols-2"><Income {...shown} /><Held {...shown} /></div>
  if (accountId !== null) return <><Worth {...shown} height="h-60" />{lists}</>
  const year = Number(period.slice(0, 4))
  const { yearSaved, yearSavedBefore } = view
  const months = Array.from({ length: 12 }, (_, at) => `${year}-${String(at + 1).padStart(2, '0')}`)
  return (
    <>
      <Card title={t.analysis.eachSaved} note={t.analysis.eachSavedHelp} height="h-52" chart={(asTable) => (
        <ValueColumns
          label={t.analysis.saved} of={t.chart.month} color="var(--chart-3)" onPick={onMonth} asTable={asTable}
          columns={view.months.map(({ month, savedCents, savedBasisPoints }) => ({ key: month, label: shortMonth(month), name: monthName(month), cents: savedCents, note: savedBasisPoints === null ? '' : share(savedBasisPoints).replace('-', '−'), strong: lit === null || month === lit }))}
        />
      )} />
      <div className="grid grid-cols-1 gap-3 @3xl:grid-cols-2">
        <Worth {...shown} height="h-52" />
        <Card
          title={t.analysis.yearSaved} note={t.analysis.yearSavedHelp} height="h-52"
          keys={[{ name: String(year), color: 'var(--chart-1)', line: 'solid' }, ...(yearSavedBefore ? [{ name: String(year - 1), color: 'var(--muted-foreground)', line: 'dashed' as const }] : [])]}
          chart={(asTable) => <Lines of={t.chart.month} asTable={asTable} points={months.map((month) => monthName(`${month}-01`))} ticks={months.map((month) => shortMonth(`${month}-01`))} series={[{ name: String(year), color: 'var(--chart-1)', cents: yearSaved }, ...(yearSavedBefore ? [{ name: String(year - 1), color: 'var(--muted-foreground)', cents: yearSavedBefore }] : [])]} />}
        />
      </div>
      {lists}
    </>
  )
}
