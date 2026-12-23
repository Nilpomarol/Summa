import { Amount, IconTile, Meter, NO_COLOR } from '@/components/cells'
import { Lines } from '@/components/charts'
import { capitalized, money, monthName, shortDate, shortMonth } from '@/lib/format'
import { accountIconOf, iconOf } from '@/lib/icons'
import { cn } from '@/lib/utils'
import { titleOf } from '@/pages/movements/columns'
import { t } from '@/strings'
import { Card, differencesOf, Difference, Figure, inkOf, insideName, Legend, Line, Named, nameOf, NoBefore, Nothing, OthersTile, OwnBar, RowTile, share, tone, Unfold, type Shown } from './parts'
import { nameOfPeriod, reasonsFor } from './period'

/** The most it is told of in the summary; what is left goes together. */
const TOP = 6

/** What the most of it went on. */
export function Where({ view: { rows }, onTab }: Shown) {
  const spent = rows.filter(({ cents }) => cents > 0)
  // What more came back to than went out of, as one account can have; by name, or the rest would tell nothing.
  const back = rows.filter(({ cents }) => cents < 0)
  // With one left over there is room for it by itself.
  const top = spent.length <= TOP + 1 ? spent : spent.slice(0, TOP)
  const rest = spent.slice(top.length).reduce((sum, { cents }) => sum + cents, 0)
  const aligned = [...top, ...back].some(({ inside }) => inside.length > 0)
  const most = Math.max(rest, ...top.map(({ cents }) => cents))
  return (
    <Card title={t.analysis.where} onOpen={() => onTab('categories')}>
      <div className="mt-2">
        {spent.length + back.length === 0 && <Nothing>{t.analysis.nothingSpent}</Nothing>}
        {[...top, ...back].map((row) => <Unfold key={row.key} row={row} aligned={aligned} line={(one, inside) => <Line onOpen={() => onTab('categories', one.key)}><Named className={cn(inside && 'w-29')} mark={<RowTile row={one} />} name={inside ? insideName(row, one) : nameOf(one)} /><OwnBar cents={one.cents} most={most} color={inkOf(one)} /><Figure cents={one.cents} className={cn(inside && 'font-normal')} /></Line>} />)}
        {rest !== 0 && <div className={cn(aligned && 'pl-5')}><Line onOpen={() => onTab('categories')}><Named mark={<OthersTile />} name={t.analysis.others} /><OwnBar cents={rest} most={most} color={NO_COLOR} /><Figure cents={rest} /></Line></div>}
      </div>
    </Card>
  )
}

/** What was spent as the period went on, beside what it is compared with, and how far apart they are. [full] tells the figures at its side too. */
export function Pace({ view, period, yearly, against, full, className, height }: Shown & { full?: boolean; className?: string; height: string }) {
  const { before, pace, spentCents, running } = view
  const { pace: words } = t.analysis
  const difference = before && against ? spentCents - before.spentCents : null
  const points = Array.from({ length: pace.steps }, (_, at) => (yearly ? monthName(`${period}-${String(at + 1).padStart(2, '0')}-01`) : `${words.day} ${at + 1}`))
  const marks = full ? [1, 8, 15, 22, pace.steps] : [1, Math.ceil(pace.steps / 2), pace.steps]
  const ticks = yearly ? Object.fromEntries(points.map((_, at) => [at, shortMonth(`${period}-${String(at + 1).padStart(2, '0')}-01`)])) : Object.fromEntries(marks.map((day) => [day - 1, String(day)]))
  const compared = pace.before && against ? [{ name: against.name, color: 'var(--muted-foreground)', cents: pace.before }] : []
  const keys = [{ name: nameOfPeriod(period), color: 'var(--chart-1)', line: 'solid' as const }, ...compared.map(({ name, color }) => ({ name, color, line: 'dashed' as const }))]
  return (
    <Card
      title={words[yearly ? 'yearly' : 'monthly']} height={height} className={className} keys={full ? keys : undefined}
      note={difference === null || !against ? words[yearly ? 'yearHelp' : 'monthHelp'] : <span className={cn('text-sm tabular-nums', tone(difference))}>{difference === 0 ? words.even(running, against.of) : words.away(running, money(Math.abs(difference)), difference > 0, against.of)}</span>}
      chart={(asTable) => <Lines of={yearly ? t.chart.month : words.day} points={points} ticks={ticks} bare={!full} asTable={asTable} series={[{ name: nameOfPeriod(period), color: 'var(--chart-1)', cents: pace.now }, ...compared]} />}
    >
      {!full && <Legend keys={keys} className="mt-2 justify-start" />}
    </Card>
  )
}

/** One sentence for why it came to more or less than what it is compared with. */
export function whyOf({ view, against }: Shown) {
  if (!view.before || !against) return null
  const difference = view.spentCents - view.before.spentCents
  if (difference === 0) return t.analysis.same(against.than)
  return t.analysis.why(difference > 0, against.than, reasonsFor(difference, differencesOf(view)))
}

/** What changed the most, from what went up to what went down. */
export function Changed(shown: Shown) {
  const { view, against, onTab } = shown
  const all = differencesOf(view)
  const most = Math.abs(all[0]?.difference ?? 0)
  return (
    <Card title={t.analysis.tabs.changed} note={whyOf(shown) ?? undefined} onOpen={() => onTab('changed')}>
      {view.before ? <div className="mt-2">{all.slice(0, TOP).toSorted((a, b) => b.difference - a.difference).map(({ row, name, difference }) => <Line key={row.key} onOpen={() => onTab('categories', row.key)}><Named mark={<RowTile row={row} />} name={name} /><Difference cents={difference} most={most} /></Line>)}</div> : <NoBefore against={against} />}
    </Card>
  )
}

export function Biggest({ ledger, view, onMovement }: Shown) {
  const most = view.biggest[0]?.cents ?? 1
  return (
    <Card title={t.analysis.biggest} note={view.biggest.length > 0 ? t.analysis.biggestHelp(view.biggestBasisPoints > 0 && view.biggestBasisPoints <= 10_000 ? share(view.biggestBasisPoints) : null) : undefined}>
      <div className="mt-2">
        {view.biggest.length === 0 && <Nothing>{t.analysis.nothingSpent}</Nothing>}
        {view.biggest.map(({ id, cents }) => {
          const movement = ledger.movements.find((one) => one.id === id)
          if (!movement) return null
          const category = ledger.categoryOf.get(movement.categoryId)
          const color = category?.color ?? NO_COLOR
          return (
            <Line key={id} onOpen={() => onMovement(id)} className="h-10">
              <IconTile icon={iconOf(category?.icon)} color={color} />
              <span className="grid min-w-0 flex-1 grid-cols-[minmax(0,1fr)] gap-1">
                <span className="flex items-baseline gap-1.5 leading-tight"><span className="truncate">{titleOf(movement, ledger)}</span><span className="shrink-0 text-xs text-muted-foreground">{shortDate(movement.date)}</span></span>
                <Meter basisPoints={(cents / most) * 10_000} color={color} className="h-1 flex-none bg-transparent" />
              </span>
              <Figure cents={cents} />
            </Line>
          )
        })}
      </div>
    </Card>
  )
}

/** The page's word for what there is: all of it, one account, or the owner's part of a shared one. */
export const worthName = ({ ledger, accountId }: Shown) => (accountId === null ? t.analysis.worth : ledger.accountOf.get(accountId)?.shared ? t.account.yourShare : t.account.balance)

export function Worth({ height, onOpen, className, ...shown }: Shown & { height: string; onOpen?: () => void; className?: string }) {
  const { view, yearly, period, onMonth, lit } = shown
  const name = worthName(shown)
  const { months } = view
  return (
    <Card
      title={name} note={t.analysis.atEnd} onOpen={onOpen} height={height} className={className}
      aside={<div className="text-right tabular-nums"><Amount cents={view.worthCents} className="text-base leading-5 font-semibold" /><p className="text-xs text-muted-foreground"><Amount cents={view.worthChangeCents} signed className={cn('font-medium', view.worthChangeCents < 0 ? 'text-expense' : 'text-income')} /> {view.running ? (yearly ? t.analysis.thisYear : t.analysis.thisMonth) : t.analysis.inPeriod(yearly ? period : monthName(`${period}-01`).toLowerCase())}</p></div>}
      chart={(asTable) => (
        <Lines
          of={t.chart.month} fit asTable={asTable} onPick={(at) => onMonth(months[at].month)}
          points={months.map(({ month }) => monthName(month))}
          ticks={Object.fromEntries(months.map(({ month }, at) => [at, shortMonth(month)]))}
          series={[{ name, color: 'var(--chart-1)', cents: months.slice(0, lit === null ? undefined : months.findIndex(({ month }) => month === lit) + 1).map(({ worthCents }) => worthCents) }]}
        />
      )}
    />
  )
}

/** Where the money was, at the end of the period. */
export function Held({ ledger, view }: Shown) {
  const most = Math.max(1, ...view.accounts.map(({ cents }) => cents))
  return (
    <Card title={t.analysis.held} note={t.analysis.heldHelp}>
      <div className="mt-2">
        {view.accounts.toSorted((a, b) => b.cents - a.cents).map(({ id, cents }) => {
          const account = ledger.accountOf.get(id)
          const color = account?.color ?? NO_COLOR
          return <Line key={id}><Named className="w-44" mark={<IconTile icon={accountIconOf(null)} color={color} />} name={account?.name ?? ''} /><OwnBar cents={cents} most={most} color={color} /><Figure cents={cents} className="w-24" /></Line>
        })}
      </div>
    </Card>
  )
}

export function Income({ view: { income }, onMovements }: Shown) {
  const rows = income.filter(({ cents }) => cents !== 0)
  const most = Math.max(1, ...rows.map(({ cents }) => cents))
  return (
    <Card title={t.analysis.from}>
      <div className="mt-2">
        {rows.length === 0 && <Nothing>{t.analysis.noIncome}</Nothing>}
        {rows.map((row) => <Line key={row.key} onOpen={() => onMovements({ key: row.key, title: row.name ?? t.noCategory, income: true })}><Named className="w-44" mark={<RowTile row={row} />} name={row.name ?? t.noCategory} /><OwnBar cents={row.cents} most={most} color="var(--chart-3)" /><Figure cents={row.cents} signed className="w-24 text-income" /></Line>)}
      </div>
    </Card>
  )
}

export const oneMonth = (month: string) => capitalized(monthName(`${month}-01`))
