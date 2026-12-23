import { useState, type CSSProperties, type ReactNode } from 'react'
import { ArrowLeftRight, ChartColumn, ChevronDown, CircleDollarSign, HandCoins, Plus, Table2 } from 'lucide-react'
import { differenceInCalendarDays, parseISO } from 'date-fns'
import { Amount, IconTile, Meter, NO_COLOR } from '@/components/cells'
import { Ahead, type Coming } from '@/components/charts'
import { ItemCard } from '@/components/item-card'
import { OptionPicker } from '@/components/option-picker'
import { Button } from '@/components/ui/button'
import { useStatement, type AccountRow, type AccountsView, type AheadItem, type GoalRow, type HomeView, type Ledger, type Movement, type RecurringView, type Statement } from '@/data/api'
import { dayMonth, percent, todayDate } from '@/lib/format'
import { accountIconOf, iconOf } from '@/lib/icons'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { useAccountActions } from '@/pages/accounts/use-account-actions'
import { inkOf } from '@/pages/analysis/parts'
import { byDate, GoalFill, GoalName, Next } from '@/pages/goals/parts'
import { useGoalActions } from '@/pages/goals/use-goal-actions'
import { kinds, titleOf } from '@/pages/movements/columns'
import { lookOf, nameOf } from '@/pages/recurring/parts'
import { t } from '@/strings'
import { nearDate, Row, useHomeLook } from './parts'

type Led = NonNullable<HomeView['account']>

/** The kinds' own colours are already made for the page they are on. */
const seen = (color: string) => (color.startsWith('var(') ? color : inkOf({ color }))

/** What something to come is called and how it is drawn. */
function lookAhead({ templateId, movementId, name }: AheadItem, ledger: Ledger, recurring: RecurringView) {
  const item = recurring.items.find(({ id }) => id === templateId)
  if (item) { const { icon, color } = lookOf(item, ledger); return { icon, color: seen(color), name: nameOf(item, ledger) } }
  const movement = ledger.movements.find(({ id }) => id === movementId)
  if (!movement) return { icon: CircleDollarSign, color: NO_COLOR, name: name ?? t.home.movement }
  const category = ledger.categoryOf.get(movement.categoryId)
  return { icon: kinds[movement.type]?.icon ?? iconOf(category?.icon), color: kinds[movement.type]?.color ?? seen(category?.color ?? NO_COLOR), name: titleOf(movement, ledger) }
}

/** The account that leads the page, in its colour: what is in it and, by what it is for, its days before and after today, the goals it keeps money for, or its last movements when it hardly moves. */
export function MoneyCard({ ledger, accounts, recurring, goals, home, account, onOpen, onSpend, onPutIn }: { ledger: Ledger; accounts: AccountsView; recurring: RecurringView; goals: GoalRow[]; home: HomeView; account: Led; onOpen: (movement: Movement) => void; onSpend: (accountId: string) => void; onPutIn: (accountId: string) => void }) {
  const { data: statement } = useStatement(account.id)
  const row = accounts.accounts.find(({ id }) => id === account.id)
  if (!row) return null
  const color = row.color ?? NO_COLOR
  const held = goals.filter(({ status, accountIds }) => status === 'ACTIVE' && accountIds.includes(row.id)).sort(byDate)
  const waits = account.ahead.length === 0
  const still = waits && (row.type === 'CASH' || account.past.every((cents) => cents === account.past[0]))
  const shows = row.shared ? 'days' : held.length > 0 && (row.type !== 'BANK' || still) ? 'goals' : still ? 'latest' : 'days'
  const { income, lowest } = account
  const [arriving, when] = income ? [lookAhead(income, ledger, recurring).name, dayMonth(income.date)] : ['', '']
  return (
    <section className="@container rounded-xl border border-transparent bg-(--tint) p-4" style={{ '--tint': `color-mix(in oklab, ${seen(color)} 26%, var(--card))` } as CSSProperties}>
      {/* All in it, the chart too, is drawn with the account's colour and over it. */}
      <div
        className="grid gap-x-6 gap-y-4 @3xl:grid-cols-[15rem_minmax(0,1fr)]"
        style={{ '--card': 'var(--tint)', '--chart-1': `color-mix(in oklab, ${color} 62%, var(--foreground))`, '--muted-foreground': 'color-mix(in oklab, var(--foreground) 75%, transparent)', '--border': 'color-mix(in oklab, var(--foreground) 16%, transparent)' } as CSSProperties}
      >
        <div className="flex min-w-0 flex-wrap justify-between gap-x-6 gap-y-3 @3xl:flex-col">
          <div className="min-w-0">
            <OptionPicker
              options={accounts.accounts.map(({ id, name, icon, color }) => ({ value: id, label: name, mark: <IconTile icon={accountIconOf(icon)} color={color ?? NO_COLOR} /> }))}
              selected={[account.id]} onSelect={(accountId) => useHomeLook.setState({ accountId })}
            >
              <Button variant="ghost" className="-ml-2 max-w-full px-2 text-sm font-semibold hover:bg-foreground/10 dark:hover:bg-foreground/10" title={t.home.account}>
                <IconTile icon={accountIconOf(row.icon)} color={color} /><span className="truncate">{row.name}</span><ChevronDown className="text-muted-foreground" />
              </Button>
            </OptionPicker>
            <Amount cents={account.balanceCents} className={cn('mt-1 block text-4xl leading-tight font-semibold tracking-tight whitespace-nowrap tabular-nums', account.balanceCents < 0 && 'text-destructive')} />
            <div className="mt-1 max-w-80 text-muted-foreground tabular-nums">
              {row.shared && <p>{t.account.yourShare} <Strong cents={row.ownerCents} /></p>}
              {shows === 'goals' && !held.some(({ dedicated }) => dedicated) && <p>{t.account.free} <Strong cents={row.freeCents ?? row.ownerCents} /></p>}
              {shows === 'latest' && row.lastDate && <p>{t.account.lastDate}: {nearDate(row.lastDate)}</p>}
              {shows === 'days' && (
                <p>
                  {lowest ? <>{t.home.falls} <Strong cents={lowest.cents} /> {income ? t.home.before(arriving, when) : t.home.on(dayMonth(lowest.date))}</>
                    : income ? t.home.holds(arriving, when) : t.home.nothing(account.days)}
                </p>
              )}
            </div>
          </div>
          {row.type !== 'CASH' && <div className="tabular-nums"><p className="text-xs text-muted-foreground">{t.account.netWorth}</p><Amount cents={accounts.netWorthCents} className="text-lg leading-tight font-semibold" /></div>}
        </div>
        {shows === 'goals' ? <Goals ledger={ledger} goals={goals} held={held} income={income} />
          : shows === 'latest' ? <Latest ledger={ledger} statement={statement} onOpen={onOpen} onSpend={() => onSpend(row.id)} onPutIn={() => onPutIn(row.id)} />
            : (
              <div className={cn('grid min-w-0 gap-x-6 gap-y-4', row.shared && '@3xl:grid-cols-[minmax(0,1fr)_13rem]')}>
                <Days ledger={ledger} recurring={recurring} account={account} />
                {row.shared && <Sharing ledger={ledger} account={row} members={statement?.members ?? []} short={home.warnings.find(({ kind, id }) => kind === 'SHORT' && id === row.id)} />}
              </div>
            )}
      </div>
    </section>
  )
}

const Strong = ({ cents }: { cents: number }) => <Amount cents={cents} className={cn('font-semibold', cents < 0 ? 'text-destructive' : 'text-foreground')} />

/** Its days before today, and those to come only with what is known. */
function Days({ ledger, recurring, account }: { ledger: Ledger; recurring: RecurringView; account: Led }) {
  const [asTable, setAsTable] = useState(false)
  const other = asTable ? t.chart.asChart : t.chart.asTable
  const today = parseISO(todayDate())
  const coming = account.ahead.map((item, index): Coming => ({
    ...lookAhead(item, ledger, recurring), key: String(index), at: differenceInCalendarDays(parseISO(item.date), today), cents: item.cents, leftCents: item.leftCents, approximate: item.approximate,
  }))
  const unknown = coming.filter(({ cents }) => cents === null).map(({ name }) => name)
  return (
    <div className="min-w-0">
      <div className="flex h-52"><Ahead past={account.past} days={account.days} coming={coming} asTable={asTable} /></div>
      <p className="mt-1 flex items-center justify-end gap-1 text-xs text-muted-foreground">
        {[t.home.only, ...(unknown.length > 0 ? [t.home.unknown(unknown.join(', '))] : [])].join(', ')}
        <Button variant="ghost" size="icon-xs" aria-label={`${t.home.ahead}: ${other}`} title={other} onClick={() => setAsTable(!asTable)}>{asTable ? <ChartColumn /> : <Table2 />}</Button>
      </p>
    </div>
  )
}

/** Whose a shared account is, and what is to be put in it so that it does not run short. */
function Sharing({ ledger, account, members, short }: { ledger: Ledger; account: AccountRow; members: Statement['members']; short?: HomeView['warnings'][number] }) {
  const { contribute, dialogs } = useAccountActions(ledger)
  return (
    <div className="flex min-w-0 flex-col justify-between gap-4 border-t pt-3 tabular-nums @3xl:border-t-0 @3xl:border-l @3xl:pt-0 @3xl:pl-5">
      {short && <div><p className="text-xs font-medium text-alert">{t.home.putIn(dayMonth(short.date!))}</p><Amount cents={short.cents} className="text-2xl leading-tight font-semibold tracking-tight" /></div>}
      <ul className="grid gap-1.5">
        {members.map(({ name, ownershipBasisPoints }) => (
          <li key={name}>
            <span className="flex justify-between gap-3"><span className="truncate">{name ?? t.account.you}</span><span className="font-medium">{percent(ownershipBasisPoints)}</span></span>
            {name === null && <span className="mt-1.5 flex"><Meter basisPoints={ownershipBasisPoints} color="var(--chart-1)" /></span>}
          </li>
        ))}
      </ul>
      <Button variant={short ? 'default' : 'ghost'} className={cn(!short && over)} onClick={() => contribute(account)}><HandCoins />{t.contribution.run}</Button>
      {dialogs}
    </div>
  )
}

/** A button on a card of a colour. */
const over = 'bg-foreground/10 hover:bg-foreground/20 dark:hover:bg-foreground/20'

/** What the account keeps money for, each as it is told in Objectius, and what is to come in next. */
function Goals({ ledger, goals, held, income }: { ledger: Ledger; goals: GoalRow[]; held: GoalRow[]; income: AheadItem | null }) {
  const { reserve, complete, actions, dialogs } = useGoalActions(ledger, goals)
  return (
    <div className="flex min-w-0 flex-wrap gap-3">
      <div className="grid min-w-0 flex-1 basis-96 grid-cols-[repeat(auto-fit,minmax(min(18rem,100%),1fr))] gap-3">
        {held.map((goal) => (
          <ItemCard key={goal.id} of={goal} label={goal.name} onOpen={() => go('goals', goal.id)} actions={actions(goal)} className="overflow-hidden border-transparent p-0">
            <GoalFill goal={goal} head={<GoalName goal={goal} />} action={(goal.reached || !goal.dedicated) && <Next goal={goal} onReserve={reserve} onComplete={complete} />} className="justify-between" />
          </ItemCard>
        ))}
      </div>
      {income && income.cents !== null && (
        <div className="w-36 tabular-nums">
          <p className="text-xs text-muted-foreground">{t.home.nextIn}</p>
          <Amount cents={income.cents} signed className="text-lg leading-tight font-semibold" />
          <p className="text-xs text-muted-foreground">{dayMonth(income.date)}</p>
        </div>
      )}
      {dialogs}
    </div>
  )
}

/** The last movements of an account whose line would say nothing. */
function Latest({ ledger, statement, onOpen, onSpend, onPutIn }: { ledger: Ledger; statement?: Statement; onOpen: (movement: Movement) => void; onSpend: () => void; onPutIn: () => void }) {
  const today = todayDate()
  const deltas = new Map(statement?.entries.map(({ id, deltaCents }) => [id, deltaCents]))
  const last = ledger.movements.filter(({ id, date }) => deltas.has(id) && date <= today).slice(0, 3)
  const tile = (movement: Movement): ReactNode => {
    const [kind, category] = [kinds[movement.type], ledger.categoryOf.get(movement.categoryId)]
    return <IconTile medium icon={kind?.icon ?? iconOf(category?.icon)} color={kind?.color ?? category?.color ?? NO_COLOR} />
  }
  return (
    <div className="flex min-w-0 flex-wrap items-center gap-x-6 gap-y-3">
      <ul className="min-h-36 min-w-0 flex-1 basis-72 px-2">
        {statement && last.length === 0 && <li className="text-muted-foreground">{t.account.noMovements}</li>}
        {last.map((movement) => (
          <Row key={movement.id} tile={tile(movement)} title={titleOf(movement, ledger)} note={nearDate(movement.date)} onOpen={() => onOpen(movement)} end={<Amount cents={deltas.get(movement.id)!} signed={deltas.get(movement.id)! > 0} className={cn('font-medium', deltas.get(movement.id)! > 0 && 'text-income')} />} />
        ))}
      </ul>
      <div className="flex flex-wrap gap-2 @3xl:grid">
        <Button variant="ghost" className={over} onClick={onPutIn}><ArrowLeftRight />{t.home.put}</Button>
        <Button variant="ghost" className={over} onClick={onSpend}><Plus />{t.home.spend}</Button>
      </div>
    </div>
  )
}
