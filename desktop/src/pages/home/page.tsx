import { Plus } from 'lucide-react'
import { addDays, parseISO, startOfWeek } from 'date-fns'
import { Budget } from '@/components/budget'
import { Amount, IconTile, NO_COLOR } from '@/components/cells'
import { ValueColumns } from '@/components/charts'
import { currentMonth } from '@/components/month-nav'
import { EmptyState, PageHeader } from '@/components/page'
import { Button } from '@/components/ui/button'
import { useAccounts, useBudgetMonth, useGoals, useHome, useLedger, usePeople, useRecurring, useTrips, type AccountRow, type AccountsView, type BudgetMonth, type GoalRow, type HomeView, type Ledger, type Movement, type PeopleView, type RecurringView, type TripRow } from '@/data/api'
import { dayName, isoDate, longDate, money, monthName, todayDate, weekDay } from '@/lib/format'
import { accountIconOf, iconOf } from '@/lib/icons'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { Card } from '@/pages/analysis/parts'
import { MonthBar, Spent } from '@/pages/budgets/month-bar'
import { figureColor, kinds, titleOf } from '@/pages/movements/columns'
import { useMovements } from '@/pages/movements/use-movements'
import { tintOf, TripTile, whenOf } from '@/pages/trips/parts'
import { t } from '@/strings'
import { MoneyCard } from './money'
import { nearDate, Row, useHomeLook } from './parts'
import { Pending, useWarnings } from './pending'

/** Today and the weeks to come; what is behind is told by Anàlisi. */
export function HomePage() {
  const accountId = useHomeLook((state) => state.accountId)
  const asked = [useLedger(), useHome(accountId), useAccounts(), useBudgetMonth(currentMonth()), useRecurring(), usePeople(), useTrips(), useGoals()] as const
  const [{ data: ledger }, { data: home }, { data: accounts }, { data: month }, { data: recurring }, { data: people }, { data: trips }, { data: goals }] = asked
  if (ledger && home && accounts && month && recurring && people && trips && goals) return <Home ledger={ledger} home={home} accounts={accounts} month={month} recurring={recurring} people={people} trips={trips.trips} goals={goals.goals} />
  return (
    <>
      <PageHeader title={t.nav.home} />
      {asked.some(({ isError }) => isError) && <EmptyState title={t.failure.loadTitle} body={t.failure.loadBody} />}
    </>
  )
}

/** Days before it starts that a trip is told. */
const SOON = 7

function Home({ ledger, home, accounts, month, recurring, people, trips, goals }: { ledger: Ledger; home: HomeView; accounts: AccountsView; month: BudgetMonth; recurring: RecurringView; people: PeopleView; trips: TripRow[]; goals: GoalRow[] }) {
  const { record, recordWith, moveInto, correct, dialogs } = useMovements(ledger)
  const warnings = useWarnings(home.warnings)
  const due = recurring.items.filter((item) => item.due > 0)
  const owing = people.people.filter(({ balanceCents }) => balanceCents !== 0)
  const calm = due.length + warnings.length + owing.length === 0
  const today = todayDate()
  // Beside the month alone, no more than it is tall.
  const latest = ledger.movements.filter(({ date }) => date <= today).slice(0, calm && !month.daily.weeks.some(({ current, spending }) => current && spending.length > 0) ? 3 : 5)
  const pending = <Pending ledger={ledger} due={due} warnings={warnings} accounts={accounts.accounts} people={owing} className={cn(!calm && 'order-first @4xl:order-none')} />
  const card = <MonthCard ledger={ledger} view={month} />
  const last = <Latest ledger={ledger} movements={latest} onOpen={correct} />
  const column = 'contents @4xl:grid @4xl:content-start @4xl:gap-3'
  return (
    <>
      <PageHeader title={t.nav.home} tabs={<span className="truncate text-muted-foreground">{longDate(today)}</span>}>
        <Button onClick={record}><Plus />{t.home.movement}</Button>
      </PageHeader>
      <div className="@container min-h-0 flex-1 overflow-y-auto p-4">
        {home.account === null ? <EmptyState title={t.account.emptyTitle} body={t.account.emptyBody}><Button onClick={() => go('accounts')}><Plus />{t.account.new}</Button></EmptyState> : (
          <div className="grid gap-3">
            {trips.filter(({ day, startsIn, status }) => status !== 'FINISHED' && (day !== null || (startsIn !== null && startsIn <= SOON))).map((trip) => <TripCard key={trip.id} trip={trip} onSpend={() => recordWith({ tripId: trip.id })} />)}
            <MoneyCard ledger={ledger} accounts={accounts} recurring={recurring} goals={goals} home={home} account={home.account} onOpen={correct} onSpend={(accountId) => recordWith({ accountId })} onPutIn={moveInto} />
            {calm ? (
              <>
                <div className="grid grid-cols-1 gap-3 @4xl:grid-cols-[minmax(0,1.25fr)_minmax(0,1fr)]">{card}{last}</div>
                <Accounts accounts={accounts.accounts} strip />
                {pending}
              </>
            ) : (
              <div className="grid grid-cols-1 gap-3 @4xl:grid-cols-[minmax(0,1.25fr)_minmax(0,1fr)]">
                <div className={column}>{card}{last}</div>
                <div className={column}>{pending}<Accounts accounts={accounts.accounts} /></div>
              </div>
            )}
          </div>
        )}
      </div>
      {dialogs}
    </>
  )
}

function TripCard({ trip, onSpend }: { trip: TripRow; onSpend: () => void }) {
  const { name, day, days, budget, totalCents, color } = trip
  return (
    <section className="flex flex-wrap items-center gap-x-6 gap-y-3 rounded-xl border p-4 tabular-nums" style={{ background: tintOf(trip) }}>
      <button type="button" onClick={() => go('trips', trip.id)} className="flex min-w-0 items-center gap-3 rounded-lg text-left outline-none focus-visible:ring-2 focus-visible:ring-ring">
        <TripTile trip={trip} medium /><span className="min-w-0 leading-snug"><span className="block truncate font-semibold hover:underline">{name}</span><span className="block text-xs text-foreground/75">{whenOf(trip)}</span></span>
      </button>
      {day !== null && days !== null && <span aria-hidden className="flex h-2 w-52 gap-1">{Array.from({ length: days }, (_, at) => <span key={at} className={cn('flex-1 rounded-full', at >= day && 'opacity-25')} style={{ background: color ?? NO_COLOR }} />)}</span>}
      <span className="flex min-w-60 flex-1">{budget ? <Budget budget={budget} color={color ?? NO_COLOR} /> : totalCents > 0 && <span className="ml-auto"><Amount cents={totalCents} className="font-semibold" /> <span className="text-foreground/75">{t.trip.soFar.toLowerCase()}</span></span>}</span>
      <Button variant="ghost" className="bg-foreground/10 hover:bg-foreground/20 dark:hover:bg-foreground/20" onClick={onSpend}><Plus />{t.home.addToTrip}</Button>
    </section>
  )
}

/** This month against its limit and, within it, what the week has taken day by day. */
function MonthCard({ ledger, view }: { ledger: Ledger; view: BudgetMonth }) {
  const { spentCents, limitCents, daily } = view
  const week = daily.weeks.find(({ current }) => current)
  const today = todayDate()
  const days = Array.from({ length: 7 }, (_, at) => isoDate(addDays(startOfWeek(parseISO(today), { weekStartsOn: 1 }), at)))
  return (
    <Card title={monthName(today)} onOpen={() => go('budgets')} aside={limitCents === null
      ? <Button variant="outline" size="sm" onClick={() => go('budgets')}><Plus />{t.budget.createPlan}</Button>
      : <Spent cents={spentCents} of={limitCents} over={spentCents > limitCents} className="text-base" />}>
      <div className="mt-3"><MonthBar ledger={ledger} view={view} /></div>
      {week && (
        <>
          <div className="mt-4 flex items-baseline justify-between gap-3"><h3 className="font-medium">{t.budget.thisWeek}</h3><Spent cents={week.spentCents} of={week.budgetCents} over={week.over} /></div>
          {week.spending.length > 0 && <div className="mt-1 flex h-28">
            {/* A week cut by the end of the month tells only its days of this one. */}
            <ValueColumns label={t.budget.spent} of={t.field.date} color="var(--chart-1)" asTable={false} columns={days.map((date) => {
              const cents = week.spending.filter((one) => one.date === date).reduce((sum, one) => sum + one.cents, 0)
              return { key: date, name: dayName(date), label: date >= week.first && date <= week.last ? weekDay(date) : '', cents, note: cents === 0 ? '' : money(cents), strong: date === today }
            })} />
          </div>}
        </>
      )}
    </Card>
  )
}

function Latest({ ledger, movements, onOpen }: { ledger: Ledger; movements: Movement[]; onOpen: (movement: Movement) => void }) {
  return (
    <Card title={t.home.latest} onOpen={() => go('movements')}>
      {movements.length === 0 && <p className="mt-2 text-muted-foreground">{t.home.noLatest}</p>}
      <ul className="mt-1">
        {movements.map((movement) => {
          const category = ledger.categoryOf.get(movement.categoryId)
          const kind = kinds[movement.type]
          return (
            <Row
              key={movement.id} title={titleOf(movement, ledger)} onOpen={() => onOpen(movement)}
              tile={<IconTile medium icon={kind?.icon ?? iconOf(category?.icon)} color={kind?.color ?? category?.color ?? NO_COLOR} />}
              note={[nearDate(movement.date), kind ? t.type[movement.type] : category?.name ?? t.noCategory].join(' · ')}
              end={<Amount cents={movement.figureCents} signed={movement.type === 'income'} className={cn('font-medium', figureColor(movement))} />}
            />
          )
        })}
      </ul>
    </Card>
  )
}

/** Each account with what it has changed this month; in a [strip] when there is nothing beside them. */
function Accounts({ accounts, strip }: { accounts: AccountRow[]; strip?: boolean }) {
  return (
    <Card title={t.nav.accounts} onOpen={() => go('accounts')} aside={<span className={cn('text-xs text-muted-foreground', !strip && 'mr-27')}>{t.home.change}</span>}>
      <ul className={cn('mt-1', strip && 'grid grid-cols-[repeat(auto-fit,minmax(15rem,1fr))] gap-x-8')}>
        {accounts.map(({ id, name, icon, color, monthCents, balanceCents }) => {
          const change = <Amount cents={monthCents} signed className={cn('shrink-0 text-xs', monthCents > 0 ? 'text-income' : 'text-muted-foreground')} />
          return (
            <Row
              key={id} title={name} onOpen={() => go('accounts', id)} tile={<IconTile medium icon={accountIconOf(icon)} color={color ?? NO_COLOR} />}
              note={strip && <Amount cents={balanceCents} className={cn('text-[13px] font-medium', balanceCents < 0 ? 'text-destructive' : 'text-foreground')} />}
              end={strip ? monthCents !== 0 && change : <>{monthCents !== 0 && change}<Amount cents={balanceCents} className={cn('min-w-24 shrink-0 text-right font-medium', balanceCents < 0 && 'text-destructive')} /></>}
            />
          )
        })}
      </ul>
    </Card>
  )
}
