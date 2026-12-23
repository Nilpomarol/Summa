import { useState, type ReactNode } from 'react'
import { CalendarDays, CalendarRange, Ellipsis, ExternalLink, Gauge, PiggyBank, Plus, type LucideIcon } from 'lucide-react'
import { Amount, IconTile, Marker, Meter, NO_COLOR } from '@/components/cells'
import { Fold } from '@/components/fold'
import { ItemCard } from '@/components/item-card'
import { MonthNav } from '@/components/month-nav'
import { EmptyState } from '@/components/page'
import { Button } from '@/components/ui/button'
import type { Bill, BudgetLimit, BudgetMonth, Ledger } from '@/data/api'
import { money, shortDate } from '@/lib/format'
import { iconOf } from '@/lib/icons'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { useMovements } from '@/pages/movements/use-movements'
import { nameOf, RecurringTile } from '@/pages/recurring/parts'
import { t } from '@/strings'
import { MonthBar, Spent } from './month-bar'
import { PARTS, useView } from './parts'

/** A month against its plan: what each category has taken of the limit, and beside them its weeks and what is kept. */
export function Month({ ledger, view, month, onMonth, onLimit, onPlan }: { ledger: Ledger; view: BudgetMonth; month: string; onMonth: (month: string) => void; onLimit: (categoryId: string) => void; onPlan: () => void }) {
  const { limits, spentCents, limitCents } = view
  const list = <Limits ledger={ledger} view={view} onLimit={onLimit} />
  return (
    <div className="@container min-h-0 flex-1 overflow-y-auto p-4">
      <div className="mb-4 flex flex-wrap items-end justify-between gap-x-6 gap-y-3">
        <MonthNav month={month} onChange={onMonth} />
        {limitCents !== null && (
          <div className="tabular-nums">
            <p className="text-xs text-muted-foreground">{t.budget.spent}</p>
            <p className="whitespace-nowrap"><Amount cents={spentCents} className={cn('text-2xl leading-tight font-semibold tracking-tight', spentCents > limitCents && 'text-destructive')} /> <span className="text-muted-foreground">{t.budget.of(money(limitCents))}</span></p>
          </div>
        )}
      </div>
      {limitCents === null ? (
        <>
          <EmptyState title={t.budget.emptyTitle} body={t.budget.emptyBody}><Button onClick={onPlan}><Plus />{t.budget.createPlan}</Button></EmptyState>
          {limits.length > 0 && <div className="mx-auto max-w-3xl">{list}</div>}
        </>
      ) : (
        <>
          <MonthBar ledger={ledger} view={view} />
          <div className="mt-3 grid grid-cols-1 items-start gap-3 @4xl:grid-cols-[minmax(0,2fr)_minmax(21rem,1fr)]">
            {list}
            <div className="grid grid-cols-1 items-start gap-3 @xl:grid-cols-2 @4xl:grid-cols-1"><Weeks ledger={ledger} view={view} /><Saving view={view} /></div>
          </div>
        </>
      )}
    </div>
  )
}

function Limits({ ledger, view: { limits, rest }, onLimit }: { ledger: Ledger; view: BudgetMonth; onLimit: (categoryId: string) => void }) {
  return (
    <section className="@container min-w-0 rounded-xl border bg-card p-4">
      <header className="mb-1 flex items-center justify-between gap-3">
        <h2 className="font-semibold">{t.budget.limits}</h2>
        {[rest, ...limits].some(({ dueCents }) => dueCents > 0) && (
          <ul className="flex gap-4 text-xs text-muted-foreground">{[t.budget.spent, t.budget.due].map((name, at) => <li key={name} className="flex items-center gap-1.5"><span className={cn('size-2 rounded-full bg-foreground', at === 1 && 'opacity-40')} />{name}</li>)}</ul>
        )}
      </header>
      {limits.length === 0 && <p className="py-2 text-muted-foreground">{t.budget.noLimits}</p>}
      {limits.map((limit) => <Limit key={`${limit.categoryId} ${limit.yearly}`} ledger={ledger} limit={limit} onChange={() => onLimit(limit.categoryId)} />)}
      {(rest.spentCents !== 0 || rest.dueCents !== 0 || rest.limitCents !== null) && <Rest ledger={ledger} rest={rest} yearly={limits.filter((limit) => limit.yearly).map((limit) => limit.categoryId)} />}
    </section>
  )
}

const line = '-mx-2 flex w-[calc(100%+1rem)] flex-col justify-center rounded-lg px-2 text-left outline-none hover:bg-foreground/6 focus-visible:ring-2 focus-visible:ring-ring'

/** The categories without a limit in the month, together against what the others leave, and each one inside. */
function Rest({ ledger, rest: { categories, ...rest }, yearly }: { ledger: Ledger; rest: BudgetMonth['rest']; yearly: string[] }) {
  const folded = useView((state) => state.folded)
  return (
    <Fold
      open={!folded} onOpenChange={(open) => useView.setState({ folded: !open })} title={rest.limitCents === null ? undefined : t.budget.restHelp}
      className="-mx-2 mt-1 rounded-lg bg-foreground/4 px-2" headClassName={cn(line, 'py-2 @lg:min-h-12 @lg:py-1')}
      head={(arrow) => <Took {...rest} icon={Ellipsis} color={NO_COLOR} name={t.budget.rest} mark={categories.length > 0 && arrow} />}
    >
      <ul className={cn(categories.length > 0 && 'pb-2')}>
        {categories.map(({ categoryId, spentCents, dueCents }) => {
          const category = ledger.categoryOf.get(categoryId)
          return (
            <li key={categoryId}>
              <button type="button" onClick={() => go('categories', categoryId ?? undefined)} className={cn(line, 'py-1.5 @lg:min-h-9 @lg:py-0.5')}>
                <Took inside icon={iconOf(category?.icon)} color={category?.color ?? NO_COLOR} name={category?.name ?? t.noCategory} mark={categoryId !== null && yearly.includes(categoryId) && <Yearly />} spentCents={spentCents} dueCents={dueCents} limitCents={rest.limitCents} />
              </button>
            </li>
          )
        })}
      </ul>
    </Fold>
  )
}

const Yearly = () => <Marker icon={CalendarRange} label={t.category.limit.year} className="text-muted-foreground" />

/** What was spent of a limit, and paler what is still to be paid; one [inside] others tells its part of their limit. */
function Took({ icon, color, name, mark, inside, spentCents, limitCents, dueCents }: { icon: LucideIcon; color: string; name: string; mark?: ReactNode; inside?: boolean; spentCents: number; limitCents: number | null; dueCents: number }) {
  const over = !inside && limitCents !== null && spentCents > limitCents
  const part = (cents: number) => (cents / Math.max(1, limitCents ?? 0)) * 10_000
  return (
    <span className="flex w-full flex-wrap items-center gap-x-3 gap-y-1.5 transition-[padding] group-focus-within:pr-8 group-hover:pr-8 group-has-[[data-state=open]]:pr-8">
      <span className="flex w-8 shrink-0 justify-center"><IconTile icon={icon} color={color} medium={!inside} /></span>
      <span className="flex min-w-0 flex-1 items-center gap-1.5 @lg:w-40 @lg:flex-none"><span className={cn('truncate', !inside && 'font-medium')} title={name}>{name}</span>{mark}</span>
      {limitCents !== null && (
        <span className="order-last flex basis-full @lg:order-none @lg:min-w-0 @lg:flex-1 @lg:basis-0" title={dueCents > 0 ? t.budget.dueOf(money(dueCents)) : undefined}>
          <Meter basisPoints={part(spentCents)} toCome={part(dueCents)} over={over} color={color} className={inside ? 'h-1' : 'h-2'} />
        </span>
      )}
      <Spent cents={spentCents} of={inside ? null : limitCents} over={over} className="ml-auto @lg:min-w-42" />
    </span>
  )
}

function Limit({ ledger, limit: { categoryId, spentCents, limitCents, dueCents, yearly, overlaps }, onChange }: { ledger: Ledger; limit: BudgetLimit; onChange: () => void }) {
  const category = ledger.categoryOf.get(categoryId)
  const name = category?.name ?? t.noCategory
  const open = () => go('categories', categoryId)
  return (
    <ItemCard
      of={categoryId} label={name} onOpen={open} className="-mx-2 justify-center rounded-lg border-0 bg-transparent px-2 py-2 hover:bg-foreground/6 @lg:min-h-12 @lg:py-1 [&>button]:top-1/2 [&>button]:right-1 [&>button]:-translate-y-1/2"
      actions={[{ label: t.account.open, icon: ExternalLink, keys: { label: t.key.enter, key: 'Enter' }, run: open }, { label: t.category.limit.change, icon: Gauge, run: onChange }]}
    >
      <Took icon={iconOf(category?.icon)} color={category?.color ?? NO_COLOR} name={name} mark={yearly && <Yearly />} spentCents={spentCents} limitCents={limitCents} dueCents={dueCents} />
      {overlaps && <span className="text-xs text-alert">{t.budget.overlaps}</span>}
    </ItemCard>
  )
}

function Card({ part, icon, title, cents, planned, over, note, children }: { part: { color: string }; icon: LucideIcon; title: string; cents: number; planned: number | null; over: boolean; note?: string; children?: ReactNode }) {
  return (
    <section className="min-w-0 rounded-xl border p-4" style={{ background: `color-mix(in oklab, ${part.color} 14%, var(--card))` }}>
      <h2 className="flex items-center gap-2.5 font-semibold"><IconTile icon={icon} color={part.color} medium />{title}</h2>
      <p className="mt-2.5 truncate tabular-nums"><Amount cents={cents} className={cn('text-2xl leading-tight font-semibold tracking-tight', over && 'text-destructive')} />{planned !== null && <span className="text-foreground/75"> {t.budget.of(money(planned))}</span>}</p>
      {note && <p className="text-xs text-foreground/75">{note}</p>}
      {children}
    </section>
  )
}

const Heading = ({ children }: { children: ReactNode }) => <h3 className="mt-4 mb-1 text-xs font-medium text-foreground/75">{children}</h3>

/** This week or the one picked, or all of a month it is not in, with the others and what is still to be paid. */
function Weeks({ ledger, view: { daily: { spentCents, plannedCents, weeks }, due, later } }: { ledger: Ledger; view: BudgetMonth }) {
  const { color } = PARTS.daily
  const [picked, setPicked] = useState<string | null>(null)
  const movements = useMovements(ledger, null)
  const now = weeks.find(({ first }) => first === picked) ?? weeks.find(({ current }) => current)
  const planned = now ? now.budgetCents : plannedCents
  const daysOf = ({ first, last }: { first: string; last: string }) => t.budget.aWeek(String(Number(first.slice(8))), String(Number(last.slice(8))))
  return (
    <Card part={PARTS.daily} icon={CalendarDays} title={!now ? t.budget.daily : now.current ? t.budget.thisWeek : daysOf(now)} cents={now ? now.spentCents : spentCents} planned={planned} over={now ? now.over : planned !== null && spentCents > planned} note={t.budget.afterBills}>
      <ul className="mt-2">
        {weeks.map((week) => {
          const { first, last, spentCents: spent, budgetCents, over, current, toCome, spending } = week
          const open = first === picked
          return (
            <li key={first} className={cn(toCome && 'opacity-65')}>
              <Fold
                open={open} onOpenChange={(next) => setPicked(next ? first : null)} title={`${shortDate(first)} – ${shortDate(last)}`}
                headClassName="-mx-2 flex h-9 w-[calc(100%+1rem)] items-center gap-2.5 rounded-lg px-2 text-left outline-none hover:bg-foreground/6 focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset"
                head={(arrow) => (
                  <>
                    {arrow}
                    <span className={cn('w-14 shrink-0 tabular-nums', (open || current) && 'font-medium')}>{`${Number(first.slice(8))} – ${Number(last.slice(8))}`}</span>
                    {/* Without a plan for each, as long as its part of the month. */}
                    <Meter basisPoints={(spent / Math.max(1, budgetCents ?? spentCents)) * 10_000} over={over} color={color} />
                    <Spent cents={spent} of={budgetCents} over={over} className={budgetCents === null ? 'min-w-18' : 'min-w-37'} />
                  </>
                )}
              >
                {spending.length === 0 ? <p className="pb-2 pl-6 text-foreground/70">{t.budget.nothingSpent}</p> : (
                  <ul className="mb-2 pl-6">
                    {spending.map(({ id, date, cents }) => {
                      const movement = ledger.movements.find((one) => one.id === id)
                      return movement && <Line key={id} ledger={ledger} told={{ ...movement, type: 'expense' }} note={shortDate(date)} onOpen={() => movements.correct(movement)}><Amount cents={cents} /></Line>
                    })}
                  </ul>
                )}
              </Fold>
            </li>
          )
        })}
      </ul>
      {due.length > 0 && <><Heading>{t.budget.toPay}</Heading><ul>{due.map((bill) => <BillLine key={`${bill.id} ${bill.date}`} ledger={ledger} bill={bill} note={shortDate(bill.date)} cents={bill.cents} />)}</ul></>}
      {later.length > 0 && <><Heading>{t.budget.later}</Heading><ul>{later.map((bill) => <BillLine key={bill.id} ledger={ledger} bill={bill} note={bill.cents === null ? shortDate(bill.date) : t.budget.laterOn(money(bill.cents), shortDate(bill.date))} cents={bill.cents === null ? null : bill.asideCents} />)}</ul></>}
      {movements.dialogs}
    </Card>
  )
}

function Line({ ledger, told, note, onOpen, children }: { ledger: Ledger; told: Pick<Bill, 'name' | 'payee' | 'categoryId'> & { type: 'expense' }; note: string; onOpen: () => void; children: ReactNode }) {
  return (
    <li>
      <button type="button" onClick={onOpen} className="-mx-2 flex h-11 w-[calc(100%+1rem)] items-center gap-2.5 rounded-lg px-2 text-left tabular-nums outline-none hover:bg-foreground/6 focus-visible:ring-2 focus-visible:ring-ring">
        <RecurringTile item={told} ledger={ledger} />
        <span className="flex min-w-0 flex-col leading-tight"><span className="truncate" title={nameOf(told, ledger)}>{nameOf(told, ledger)}</span><span className="truncate text-xs text-foreground/70">{note}</span></span>
        <span className="ml-auto shrink-0 font-medium">{children}</span>
      </button>
    </li>
  )
}

const BillLine = ({ ledger, bill, note, cents }: { ledger: Ledger; bill: Bill; note: string; cents: number | null }) => (
  <Line ledger={ledger} told={{ ...bill, type: 'expense' }} note={note} onOpen={() => go('recurring', bill.id)}>{cents === null ? <span className="text-alert">{t.budget.noAmount}</span> : <>{bill.approximate && '~'}<Amount cents={cents} /></>}</Line>
)

function Saving({ view: { open, daily, saving: { cents, plannedCents, outsideCents, tripsCents } } }: { view: BudgetMonth }) {
  const over = open && daily.spentCents > (daily.plannedCents ?? 0)
  const lines = [{ label: t.budget.outside, cents: outsideCents }, { label: t.budget.tripsToCome, cents: tripsCents }].filter((line) => line.cents !== 0)
  return (
    <Card part={PARTS.saving} icon={PiggyBank} title={t.budget.saving} cents={cents} planned={plannedCents} over={cents < 0} note={!open ? t.budget.saved : over ? t.budget.ifNoMore : t.budget.ifAllSpent}>
      {plannedCents !== null && plannedCents > 0 && <span className="mt-2.5 flex"><Meter basisPoints={(cents / plannedCents) * 10_000} color={PARTS.saving.color} className="h-2" /></span>}
      {lines.length > 0 && <div className="mt-2">{lines.map((line) => <p key={line.label} className="flex h-8 items-center justify-between gap-3 tabular-nums"><span className="truncate">{line.label}</span><Amount cents={line.cents} className="shrink-0 font-medium" /></p>)}</div>}
    </Card>
  )
}
