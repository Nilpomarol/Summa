import { Fragment, useState, type CSSProperties, type ReactNode } from 'react'
import { ChevronRight, CirclePlay, Pencil, TrendingDown, TrendingUp } from 'lucide-react'
import { Amount } from '@/components/cells'
import { EmptyState, PageHeader } from '@/components/page'
import { PageMenu } from '@/components/page-menu'
import { Button } from '@/components/ui/button'
import { usePayments, type Ledger, type Payments, type PaymentStage, type RecurringRow } from '@/data/api'
import { dayMonth, dayName, money, shortDate, todayDate } from '@/lib/format'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { useMovements } from '@/pages/movements/use-movements'
import { t } from '@/strings'
import { cadenceOf, distanceOf, Expected, lookOf, nameOf, periodOf, RecurringTile } from './parts'
import { registerLabel, useRecurringActions } from './use-recurring-actions'

const list = [{ label: t.nav.recurring, onOpen: () => go('recurring') }]

/** One recurring item: what it is and when it comes next, beside all it has been. Time always goes forward, from left to right and from the top down. */
export function ItemPage({ ledger, item }: { ledger: Ledger; item: RecurringRow }) {
  const recurring = useRecurringActions(ledger)
  const movements = useMovements(ledger, null)
  const { data: payments, isError } = usePayments(item.id)
  const correct = (id: string) => { const movement = ledger.movements.find((one) => one.id === id); if (movement) movements.correct(movement) }
  return (
    <>
      <PageHeader title={nameOf(item, ledger)} icon={<RecurringTile item={item} ledger={ledger} />} within={list}><PageMenu of={item} actions={recurring.actions(item)} /></PageHeader>
      <div className="@container min-h-0 flex-1 overflow-y-auto p-4">
        <div className="grid items-start gap-x-8 gap-y-6 @3xl:grid-cols-[22rem_minmax(0,1fr)] @6xl:grid-cols-[26rem_minmax(0,44rem)]">
          <Ticket item={item} ledger={ledger} {...recurring} />
          {payments ? <History item={item} payments={payments} color={lookOf(item, ledger).color} onOpen={correct} /> : isError && <EmptyState title={t.failure.loadTitle} body={t.failure.loadBody} />}
        </div>
      </div>
      {movements.dialogs}
      {recurring.dialogs}
    </>
  )
}

/** What it is, what it comes to and when it is next, with what is done about that. */
function Ticket({ item, ledger, record, register, skip, resume }: { item: RecurringRow; ledger: Ledger } & Pick<ReturnType<typeof useRecurringActions>, 'record' | 'register' | 'skip' | 'resume'>) {
  const { status, due, late, approximate, amountCents, totalCents, yearlyCents, marginDays, payments, notes } = item
  const active = status === 'ACTIVE'
  const quiet = 'bg-foreground/10 hover:bg-foreground/20 dark:hover:bg-foreground/20'
  const about = approximate ? '~' : ''
  return (
    <section className="rounded-xl border p-4 tabular-nums" style={{ background: `color-mix(in oklab, ${lookOf(item, ledger).color} 16%, var(--card))` }}>
      <div className="flex items-center gap-3">
        <RecurringTile large item={item} ledger={ledger} />
        <div className="min-w-0">
          <h2 className="truncate text-base font-semibold">{nameOf(item, ledger)}</h2>
          <p className="text-foreground/75">{[cadenceOf(item), marginDays > 0 && t.recurring.margin(marginDays)].filter(Boolean).join(' · ')}</p>
          <p className="truncate text-foreground/75">{[ledger.accountOf.get(item.accountId)?.name, ledger.categoryOf.get(item.categoryId)?.name].filter(Boolean).join(' · ')}</p>
        </div>
      </div>
      {amountCents === null ? <p className="mt-4 text-foreground/75">{t.recurring.unknown}</p> : (
        <>
          <p className="mt-4 text-4xl leading-tight font-semibold tracking-tight"><Expected item={item} cents={amountCents} /></p>
          <p className="text-foreground/75">{[totalCents !== amountCents && t.recurring.ofTotal(money(totalCents!)), yearlyCents !== null && about + t.recurring.aYear(money(yearlyCents))].filter(Boolean).join(' · ')}</p>
          {approximate && <p className="text-foreground/75">{payments > 0 ? t.recurring.averageHelp : t.recurring.estimateHelp}</p>}
        </>
      )}
      {notes && <p className="mt-3 whitespace-pre-line text-foreground/75">{notes}</p>}
      <hr className="my-3.5 border-t border-dashed border-foreground/30" />
      {active ? (
        <>
          <div className="flex items-end justify-between gap-3">
            <p><span className="block text-foreground/75">{t.recurring.theNext}</span><span className="text-base font-semibold">{dayName(item.nextDate)}</span></p>
            <span className={cn('rounded-full px-2.5 py-0.5 text-xs font-medium', late ? 'bg-destructive/15 text-destructive' : due > 0 ? 'bg-alert/15 text-alert' : 'bg-foreground/8 text-foreground/75')}>{due > 1 ? t.recurring.pending(due) : distanceOf(item)}</span>
          </div>
          <div className="mt-4 flex flex-wrap justify-between gap-2">
            <Button variant="ghost" className={quiet} onClick={() => skip(item)}>{t.recurring.skip(periodOf(item))}</Button>
            <span className="flex gap-2">
              {due > 0 && <Button variant="ghost" size="icon" className={quiet} title={t.recurring.change} aria-label={t.recurring.change} onClick={() => register(item)}><Pencil /></Button>}
              <Button onClick={() => (due > 0 ? record(item) : register(item))}>{registerLabel(item)}</Button>
            </span>
          </div>
        </>
      ) : (
        <div className="flex items-center justify-between gap-3"><span className="font-medium">{t.recurring.section[status === 'PAUSED' ? 'paused' : 'ended']}</span><Button variant="ghost" className={quiet} onClick={() => resume(item)}><CirclePlay />{t.recurring.resume}</Button></div>
      )}
    </section>
  )
}

/** Older stages than these, and older payments of one than these, are out of the way until asked for. */
const STAGES = 3
const CHIPS = 24

/** Its payments parted by what they cost, or by year when each is different, then today, then the next ones. */
function History({ item, payments: { totalCents, stages }, color, onOpen }: { item: RecurringRow; payments: Payments; color: string; onOpen: (id: string) => void }) {
  const [whole, setWhole] = useState(false)
  const hidden = whole ? 0 : Math.max(0, stages.length - STAGES)
  const active = item.status === 'ACTIVE'
  const dates = active ? [item.nextDate, ...item.following] : []
  const pending = dates.slice(0, item.due)
  const coming = dates.slice(item.due)
  const count = item.type === 'income' ? t.recurring.incomes : t.recurring.payments
  const today = todayDate()
  return (
    <div className="tabular-nums" style={{ '--tint': color } as CSSProperties}>
      {hidden > 0 && <Stop dashed><Button variant="ghost" size="sm" className="-ml-2.5" onClick={() => setWhole(true)}><ChevronRight />{t.recurring.earlier(hidden)}</Button></Stop>}
      {stages.slice(hidden).map((stage) => (
        <Stop key={stage.payments[0].id} title={stage.year ?? <Amount cents={stage.priceCents!} />} mark={<Change cents={stage.changeCents} income={item.type === 'income'} />} note={[count(stage.payments.length), stage.year !== null && money(stage.totalCents)].filter(Boolean).join(' · ')}>
          <Paid stage={stage} onOpen={onOpen} />
        </Stop>
      ))}
      {stages.length === 0 && <p className="mb-4 text-muted-foreground">{t.recurring.noPayments}</p>}
      {pending.length > 0 && <Stop title={t.recurring.toRegister} tone="alert" note={item.due > 1 && t.recurring.pending(item.due)}><Chips dates={pending}>{(date) => <span className={cn(chip, 'text-alert ring-[1.5px] ring-alert ring-inset')}>{dayMonth(date)}</span>}</Chips></Stop>}
      {active && (
        <>
          {(stages.at(-1)?.payments.at(-1)?.date ?? '') <= today && <p className="relative mb-4 pl-7 text-xs font-semibold before:absolute before:top-1/2 before:left-0 before:h-0.5 before:w-4.5 before:bg-foreground">{t.recurring.todayIs(shortDate(today))}</p>}
          <Stop title={t.recurring.toCome} open note={item.amountCents !== null && t.recurring.eachTime(`${item.approximate ? '~' : ''}${money(item.amountCents)}`)}>
            <Chips dates={coming}>{(date) => <span className={cn(chip, 'border border-dashed border-foreground/30 text-muted-foreground')}>{dayMonth(date)}</span>}</Chips>
          </Stop>
        </>
      )}
      {stages.length > 0 && <p className="pl-7 text-muted-foreground">{count(item.payments)} · {t.recurring.inTotal(money(totalCents))}</p>}
    </div>
  )
}

const chip = 'inline-flex h-7 items-center rounded-md px-2.5 text-xs whitespace-nowrap'

/** A stop on the way down, which is time going by: [open] when it is still to come. */
const Stop = ({ title, mark, note, open, dashed, tone, children }: { title?: ReactNode; mark?: ReactNode; note?: ReactNode; open?: boolean; dashed?: boolean; tone?: 'alert'; children: ReactNode }) => (
  <section className="relative pb-5 pl-7">
    <span aria-hidden className={cn('absolute top-3 -bottom-3 left-2 border-l-2', open || dashed ? 'border-dashed border-foreground/25' : 'border-[color-mix(in_oklab,var(--tint)_45%,transparent)]', open && 'bottom-2')} />
    {!dashed && <span aria-hidden className={cn('absolute top-1.5 left-[3px] size-3 rounded-full ring-3 ring-background', open ? 'border-2 border-muted-foreground bg-background' : tone === 'alert' ? 'bg-alert' : 'bg-[var(--tint)]')} />}
    {title !== undefined && <h2 className="mb-2 flex flex-wrap items-baseline gap-x-2"><span className="text-base font-semibold">{title}</span>{mark}<span className="ml-auto text-muted-foreground">{note}</span></h2>}
    {children}
  </section>
)

/** Dates one after another, with their year where it changes. */
const Chips = <T extends string>({ dates, before, children }: { dates: T[]; before?: ReactNode; children: (date: T, place: number) => ReactNode }) => (
  <div className="flex flex-wrap items-center gap-1.5">
    {before}
    {dates.map((date, place) => (
      <Fragment key={place}>
        {(place === 0 || dates[place - 1].slice(0, 4) !== date.slice(0, 4)) && <span className="px-0.5 text-xs text-muted-foreground">{date.slice(0, 4)}</span>}
        {children(date, place)}
      </Fragment>
    ))}
  </div>
)

function Paid({ stage: { payments, priceCents, year }, onOpen }: { stage: PaymentStage; onOpen: (id: string) => void }) {
  const [whole, setWhole] = useState(false)
  const shown = whole ? payments : payments.slice(-CHIPS)
  const paid = ({ id, date, cents }: PaymentStage['payments'][number]) => (
    <button key={id} type="button" title={`${dayName(date)} · ${money(cents)}`} onClick={() => onOpen(id)} className={cn(chip, 'gap-1.5 bg-[color-mix(in_oklab,var(--tint)_26%,var(--card))] outline-none hover:bg-[color-mix(in_oklab,var(--tint)_40%,var(--card))] focus-visible:ring-2 focus-visible:ring-ring')}>
      {dayMonth(date)}{cents !== priceCents && <Amount cents={cents} className="font-semibold" />}
    </button>
  )
  const before = shown.length < payments.length && <Button variant="ghost" size="sm" onClick={() => setWhole(true)}>{t.recurring.earlierPayments(payments.length - shown.length)}</Button>
  // A stage that is a year has said it.
  return year !== null ? <div className="flex flex-wrap items-center gap-1.5">{before}{shown.map(paid)}</div> : <Chips dates={shown.map(({ date }) => date)} before={before}>{(_, place) => paid(shown[place])}</Chips>
}

/** How the price moved, good or bad by which way the money goes. */
function Change({ cents, income }: { cents: number | null; income: boolean }) {
  if (!cents) return null
  const Icon = cents > 0 ? TrendingUp : TrendingDown
  return <span className={cn('inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-xs font-medium', cents > 0 === income ? 'bg-income/15 text-income' : 'bg-alert/15 text-alert')}><Icon className="size-3.5" />{(cents > 0 ? t.recurring.wentUp : t.recurring.wentDown)(money(Math.abs(cents)))}</span>
}
