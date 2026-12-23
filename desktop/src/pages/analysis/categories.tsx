import { useState } from 'react'
import { ChevronDown, ListTree } from 'lucide-react'
import { Amount } from '@/components/cells'
import { MonthStacks } from '@/components/charts'
import { Button } from '@/components/ui/button'
import { money, monthYear } from '@/lib/format'
import { cn } from '@/lib/utils'
import { t } from '@/strings'
import { oneMonth } from './lists'
import { Away, Card, colorOf, Figure, inkOf, insideName, Legend, Line, nameOf, Named, Nothing, OwnBar, RowTile, share, tone, Unfold, type Shown } from './parts'

const sum = (cents: number[]) => cents.reduce((all, one) => all + one, 0)

/** Every category and trip: against what it is compared with, one of them in full, and all of them month by month. */
export function CategoriesTab(shown: Shown) {
  const { view, lit, against, picked, onTab, onMonth } = shown
  const { rows, before, months } = view
  const now = rows.filter(({ cents, beforeCents }) => cents !== 0 || (beforeCents ?? 0) !== 0)
  // Those with nothing now would be most of the list.
  const spent = now.filter(({ cents }) => cents !== 0)
  const [all, setAll] = useState(false)
  const one = rows.flatMap((row) => [row, ...row.inside]).find(({ key }) => key === picked) ?? now[0]
  // The one it is inside of, which is what the months are parted by.
  const lead = rows.find((row) => row === one || row.inside.includes(one))
  const aligned = now.some(({ inside }) => inside.length > 0)
  const most = Math.max(1, ...now.flatMap(({ cents, beforeCents }) => [cents, beforeCents ?? 0]))
  // The ones that weigh the most at the foot, where they are easiest to compare.
  const stacked = rows.toSorted((a, b) => sum(b.months) - sum(a.months))
  return (
    <>
      <div className="grid grid-cols-1 gap-3 @4xl:grid-cols-[minmax(0,1.25fr)_minmax(0,1fr)]">
        <Card title={t.analysis.where} note={t.analysis.whereHelp} keys={before && against ? [{ name: against.name, color: 'var(--foreground)', line: 'mark' }] : undefined}>
          <div className="mt-2">
            {spent.length === 0 && <Nothing>{t.analysis.nothingSpent}</Nothing>}
            {(all ? now : spent).map((parent) => <Unfold key={parent.key} row={parent} aligned={aligned} picked={picked} line={(row, inside) => {
              const difference = row.cents - (row.beforeCents ?? 0)
              return (
                <Line on={row.key === one?.key} onOpen={() => onTab('categories', row.key)}>
                  <Named className={cn(inside && 'w-29')} mark={<RowTile row={row} />} name={inside ? insideName(parent, row) : nameOf(row)} />
                  <OwnBar cents={row.cents} most={most} color={inkOf(row)} usual={row.beforeCents ?? undefined} />
                  <span className="w-9 shrink-0 text-right text-xs text-muted-foreground">{share(row.shareBasisPoints)}</span>
                  <Figure cents={row.cents} />
                  {before && <Figure cents={difference} signed className={cn('font-normal @max-2xl:hidden', difference > 0 ? tone(difference) : 'text-muted-foreground')} />}
                </Line>
              )
            }} />)}
            {spent.length < now.length && <Button variant="ghost" size="sm" className="mt-1 -ml-1.5 text-muted-foreground" aria-expanded={all} onClick={() => setAll(!all)}><ChevronDown className={cn('transition-transform motion-reduce:transition-none', all && 'rotate-180')} />{all ? t.analysis.fewer : t.analysis.noneNow(now.length - spent.length)}</Button>}
          </div>
        </Card>
        {one && <One {...shown} row={one} key={one.key} />}
      </div>
      <Card title={t.analysis.eachMonth} height="h-60" chart={(asTable) => (
        <MonthStacks label={t.analysis.spent} months={months.map(({ month }) => month)} parts={stacked.map((row) => ({ key: row.key, name: nameOf(row), color: inkOf(row), cents: row.months, faint: picked !== null && row !== lead }))} picked={lit} onPick={onMonth} asTable={asTable} />
      )} />
      <Months {...shown} />
    </>
  )
}

/** One of them: its months, and what the most of it went on. */
function One({ view, lit, against, row, onMonth, onMovements }: Shown & { row: Shown['view']['rows'][number] }) {
  const most = Math.max(1, ...row.concepts.map(({ cents }) => cents))
  return (
    <section className="flex min-w-0 flex-col rounded-xl border bg-card p-4">
      <header className="flex items-start gap-3 tabular-nums">
        <RowTile medium row={row} />
        <div className="min-w-0 flex-1 leading-tight">
          <h2 className="truncate font-semibold" title={nameOf(row)}>{nameOf(row)}</h2>
          {row.beforeCents !== null && against && <Away difference={row.cents - row.beforeCents} than={view.running ? t.analysis.sameDay(against.than) : against.than} className="mt-0.5" />}
        </div>
        <Amount cents={row.cents} className="text-xl leading-tight font-semibold" />
      </header>
      <div className="mt-3"><Legend keys={[{ name: `${t.analysis.average}: ${money(row.averageCents)}`, color: 'var(--foreground)', line: 'dashed' }]} /></div>
      <div className="mt-1 flex h-44 shrink-0"><MonthStacks label={nameOf(row)} months={view.months.map(({ month }) => month)} parts={[{ key: 'own', name: nameOf(row), color: inkOf(row), cents: row.months }]} line={{ cents: row.averageCents, label: '' }} picked={lit} onPick={onMonth} asTable={false} /></div>
      <div className="mt-3 flex items-center justify-between">
        <h3 className="text-xs text-muted-foreground">{t.analysis.on}</h3>
        <Button variant="ghost" size="sm" disabled={row.cents === 0 && row.concepts.length === 0} onClick={() => onMovements({ key: row.key, title: nameOf(row) })}><ListTree />{t.analysis.movements}</Button>
      </div>
      {row.concepts.length === 0 && <Nothing>{t.analysis.nothingSpent}</Nothing>}
      {row.concepts.map(({ name, movements, cents }) => (
        <Line key={name} className="h-[30px]"><Named className="w-40" mark={null} name={`${name ?? t.category.noConcept}${movements > 1 ? ` × ${movements}` : ''}`} /><OwnBar cents={cents} most={most} color={inkOf(row)} /><Figure cents={cents} /></Line>
      ))}
    </section>
  )
}

/** Where not all the months fit, the latest ones and their average are what shows first. */
const toTheEnd = (box: HTMLElement | null) => { if (box) box.scrollLeft = box.scrollWidth }

/** Each of them in each month, as strong as it is for it, and what it is made of behind each figure. */
function Months({ view: { rows, months, averageCents }, lit, onMovements }: Shown) {
  // One strip from the month's name to its total: the shadow fills the gaps between the cells.
  const band = 'bg-foreground/12 shadow-[0_0_0_1px_color-mix(in_oklab,var(--foreground)_12%,transparent)]'
  // In sight however many months there are.
  const last = 'sticky right-0 bg-card'
  const cell = 'h-[30px] px-1 text-right whitespace-nowrap'
  return (
    <Card title={t.analysis.table} note={t.analysis.tableHelp}>
      <div ref={toTheEnd} className="mt-3 overflow-x-auto" tabIndex={0} role="region" aria-label={t.analysis.table}>
        <table className="w-full border-separate border-spacing-0.5 tabular-nums">
          <thead className="text-xs text-muted-foreground">
            <tr><th className="sticky left-0 bg-card" />{months.map(({ month }) => <th key={month} aria-current={month === lit || undefined} className={cn('px-1 py-1 text-right font-normal whitespace-nowrap', month === lit && [band, 'rounded-t-md font-semibold text-foreground'])}>{monthYear(month)}</th>)}<th className="px-1 py-1 text-right font-normal">{t.analysis.average}</th><th className={cn(last, 'px-1 py-1 text-right font-normal')}>{t.analysis.total}</th></tr>
          </thead>
          <tbody>
            {rows.map((row) => {
              const most = Math.max(1, ...row.months)
              return (
                <tr key={row.key}>
                  <th className="sticky left-0 bg-card pr-2 text-left font-normal"><Named mark={<RowTile row={row} />} name={nameOf(row)} /></th>
                  {row.months.map((cents, at) => {
                    const { month } = months[at]
                    return (
                      <td key={month} className={cn('p-0', month === lit && band)}>
                        {cents === 0 ? <span className={cn(cell, 'block leading-[30px] text-muted-foreground')}>–</span> : (
                          <button type="button" title={`${nameOf(row)}, ${oneMonth(month)}`} onClick={() => onMovements({ key: row.key, title: nameOf(row), period: month })} className={cn(cell, 'w-full rounded-md outline-none hover:ring-2 hover:ring-ring focus-visible:ring-2 focus-visible:ring-ring')} style={{ background: `color-mix(in oklab, ${colorOf(row)} ${Math.round(8 + (Math.max(0, cents) / most) * 34)}%, var(--card))` }}><Amount cents={cents} /></button>
                        )}
                      </td>
                    )
                  })}
                  <td className={cn(cell, 'text-muted-foreground')}>{money(row.averageCents)}</td>
                  <td className={cn(cell, last, 'font-medium')}><Amount cents={sum(row.months)} /></td>
                </tr>
              )
            })}
            <tr className="font-semibold"><th className="sticky left-0 bg-card text-left">{t.analysis.whole}</th>{months.map(({ month, spentCents }) => <td key={month} className={cn(cell, month === lit && [band, 'rounded-b-md'])}><Amount cents={spentCents} /></td>)}<td className={cell}><Amount cents={averageCents} /></td><td className={cn(cell, last)}><Amount cents={sum(months.map(({ spentCents }) => spentCents))} /></td></tr>
          </tbody>
        </table>
      </div>
    </Card>
  )
}
