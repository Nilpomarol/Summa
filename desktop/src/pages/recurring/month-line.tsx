import { useCallback, useState, type CSSProperties, type ReactNode } from 'react'
import { getDaysInMonth, parseISO } from 'date-fns'
import { Check, Pencil } from 'lucide-react'
import { Amount } from '@/components/cells'
import { ItemCard } from '@/components/item-card'
import type { RowAction } from '@/components/data-table'
import { Button } from '@/components/ui/button'
import type { Ledger, MonthEntry, RecurringMonth, RecurringRow } from '@/data/api'
import { shortDate, todayDate, weekDay } from '@/lib/format'
import { cn } from '@/lib/utils'
import { t } from '@/strings'
import { pack, type Placed } from './pack'
import { distanceOf, Expected, lookOf, nameOf, RecurringTile } from './parts'

type Mark = Pick<MonthEntry, 'date' | 'cents' | 'movementId' | 'due'> & { key: string; item: RecurringRow; day: number; /** It is the one to record now. */ first: boolean }

type Shown = {
  ledger: Ledger
  onOpen: (item: RecurringRow) => void
  onRecord: (item: RecurringRow) => void
  onChange: (item: RecurringRow) => void
  actionsOf: (item: RecurringRow) => RowAction<RecurringRow>[]
}

/** The cards, in pixels: the small ones wider when there is room for longer names. */
const cardFor = (line: number) => ({ width: Math.min(172, Math.max(135, line * 0.14)), height: 52 })
const DUE = { width: 232, height: 70 }
const BETWEEN = 8
/** With more cards than this over one day, the month is told as a list. */
const MOST_LANES = 8

/** Everything of a month on its day: over the line what is recorded or still to come, and under it what is to be recorded now. A list, day by day, where there is no room for it. */
export function MonthLine({ month: { month, entries }, items, ...shown }: { month: RecurringMonth; items: RecurringRow[] } & Shown) {
  const [width, setWidth] = useState(1000)
  const measured = useCallback((line: HTMLElement | null) => {
    if (!line) return
    const watch = new ResizeObserver(([{ contentRect }]) => { if (contentRect.width > 0) setWidth(contentRect.width) })
    watch.observe(line)
    return () => watch.disconnect()
  }, [])
  const today = todayDate()
  const now = today.startsWith(month) ? Number(today.slice(8)) : null
  const days = getDaysInMonth(parseISO(`${month}-01`))
  const itemOf = new Map(items.map((item) => [item.id, item]))
  const dayOf = (date: string) => (date < month ? 1 : date.startsWith(month) ? Number(date.slice(8)) : days)
  const above = entries.flatMap((entry): Mark[] => {
    const item = itemOf.get(entry.id)
    return item ? [{ ...entry, item, first: false, key: entry.movementId ?? entry.id + entry.date, day: dayOf(entry.date) }] : []
  })
  // What waits to be recorded is always in sight in this month, whenever it was for.
  const below = items.filter((item) => item.due > 0 && (now !== null || item.nextDate.startsWith(month)))
    .map((item): Mark => ({ key: item.id, item, date: item.nextDate, day: dayOf(item.nextDate), cents: item.amountCents, movementId: null, due: true, first: true }))
  const card = cardFor(width)
  const over = pack(above, (card.width / width) * days, days)
  const under = pack(below, (DUE.width / width) * days, days)
  const marked = new Set([...above, ...below].map(({ day }) => day))
  const at = (day: number) => `${(day / days) * 100}%`
  const lined = [...over, ...under].every(({ lane }) => lane < MOST_LANES)
  return (
    <>
      <div ref={measured} />
      <div className={lined ? '@max-4xl:hidden' : 'hidden'}>
        <Lanes marks={over} size={card} at={at} up {...shown}>{(mark) => <Small mark={mark} ledger={shown.ledger} />}</Lanes>
        <div className="relative h-8" aria-hidden>
          <span className="absolute inset-x-0 top-0 h-1 rounded-full bg-foreground/12" />
          {(now !== null || month < today) && <span className="absolute top-0 left-0 h-1 rounded-full bg-primary" style={{ width: now === null ? '100%' : at(now - 0.5) }} />}
          {now !== null && <span className="absolute -top-2 z-1 -translate-x-1/2 rounded-full bg-foreground px-2 py-0.5 text-[11px] leading-4 font-semibold text-background" style={{ left: at(now - 0.5) }}>{t.recurring.now}</span>}
          {Array.from({ length: days }, (_, index) => index + 1).map((day) => (
            <span key={day} className={cn('absolute top-3 -translate-x-1/2 text-xs tabular-nums', marked.has(day) ? 'font-semibold' : 'text-muted-foreground', day === now && 'hidden')} style={{ left: at(day - 0.5) }}>{day}</span>
          ))}
        </div>
        {under.length > 0 && <Lanes marks={under} size={DUE} at={at} {...shown}>{(mark) => <Due mark={mark} {...shown} />}</Lanes>}
      </div>
      <ol className={cn('grid max-w-3xl', lined && '@4xl:hidden')}>
        <DayList marks={[...above, ...below].toSorted((a, b) => a.date.localeCompare(b.date))} today={now === null ? null : today} {...shown} />
      </ol>
      {marked.size === 0 && <p className="py-3 text-muted-foreground">{t.recurring.nothing}</p>}
    </>
  )
}

/** Cards on one side of the line, each hanging from its day. */
function Lanes({ marks, size: { width, height }, at, up, ledger, onOpen, actionsOf, children }: { marks: Placed<Mark>[]; size: typeof DUE; at: (day: number) => string; up?: boolean; children: (mark: Mark) => ReactNode } & Shown) {
  const side = up ? 'bottom' : 'top'
  const away = (lane: number) => 8 + lane * (height + BETWEEN)
  const lanes = Math.max(0, ...marks.map(({ lane }) => lane + 1))
  return (
    <div className="relative" style={{ height: Math.max(12, away(lanes)) }}>
      {marks.map(({ key, item, day, lane }) => <span key={key} aria-hidden className="absolute w-0.5 opacity-55" style={{ background: lookOf(item, ledger).color, left: `calc(${at(day - 0.5)} - 1px)`, [side]: 0, height: away(lane) + 6 }} />)}
      {marks.map((mark) => (
        <div key={mark.key} className="absolute" style={{ '--tint': lookOf(mark.item, ledger).color, left: `calc(${at(mark.left)} - 1px)`, width, height, [side]: away(mark.lane) } as CSSProperties}>
          <ItemCard
            of={mark.item}
            label={nameOf(mark.item, ledger)}
            actions={actionsOf(mark.item)}
            onOpen={() => onOpen(mark.item)}
            className={cn('h-full justify-between rounded-[10px] px-2 py-1.5 tabular-nums [&>button]:top-1 [&>button]:right-1', mark.movementId || mark.first ? 'bg-[color-mix(in_oklab,var(--tint)_20%,var(--card))]' : 'border-dashed border-[color-mix(in_oklab,var(--tint)_65%,var(--border))]')}
          >
            {children(mark)}
          </ItemCard>
        </div>
      ))}
    </div>
  )
}

/** Makes room for the card's menu while it shows. */
const roomy = 'transition-[padding] group-focus-within:pr-6 group-hover:pr-6 group-has-[[data-state=open]]:pr-6'

const Name = ({ item, ledger }: { item: RecurringRow; ledger: Ledger }) => (
  <span className="flex min-w-0 flex-1 basis-28 items-center gap-2"><RecurringTile item={item} ledger={ledger} /><span className="truncate font-medium" title={nameOf(item, ledger)}>{nameOf(item, ledger)}</span></span>
)

/** What it came to, or is expected to. */
const Figure = ({ mark: { item, cents, movementId } }: { mark: Mark }) =>
  movementId && cents !== null ? <Amount cents={cents} signed={item.type === 'income'} className={cn('whitespace-nowrap', item.type === 'income' && 'text-income')} />
    : cents === null ? <span className="text-muted-foreground">—</span> : <Expected item={item} cents={cents} />

/** That it is recorded, or that it should be. */
const State = ({ mark: { item, date, movementId, due } }: { mark: Mark }) =>
  movementId ? <Check role="img" className="size-4 shrink-0 text-income" aria-label={(item.type === 'income' ? t.recurring.receivedOn : t.recurring.paidOn)(shortDate(date))} />
    : due ? <span className="truncate text-xs text-alert">{t.recurring.isPending}</span> : null

const Small = ({ mark, ledger }: { mark: Mark; ledger: Ledger }) => (
  <>
    <span className={cn('flex', roomy)}><Name item={mark.item} ledger={ledger} /></span>
    <span className="flex items-center justify-between gap-2 font-semibold"><Figure mark={mark} /><State mark={mark} /></span>
  </>
)

/** How long it has waited, and how many more wait behind it. */
const Waits = ({ item }: { item: RecurringRow }) => (
  <span className={cn('shrink-0 text-xs', item.late ? 'text-destructive' : 'text-alert')} title={shortDate(item.nextDate)}>{item.due > 1 ? t.recurring.pending(item.due) : distanceOf(item)}</span>
)

const stop = (run: () => void) => (event: { stopPropagation: () => void }) => { event.stopPropagation(); run() }

const Record = ({ item, onRecord, onChange }: { item: RecurringRow } & Pick<Shown, 'onRecord' | 'onChange'>) => (
  <span className="flex shrink-0 gap-1">
    <Button size="icon-sm" variant="ghost" className="hover:bg-foreground/10 dark:hover:bg-foreground/10" title={t.recurring.change} aria-label={t.recurring.change} onClick={stop(() => onChange(item))}><Pencil /></Button>
    <Button size="sm" onClick={stop(() => onRecord(item))}>{t.recurring.register}</Button>
  </span>
)

const Due = ({ mark, ledger, onRecord, onChange }: { mark: Mark } & Shown) => (
  <>
    <span className={cn('flex items-center gap-2', roomy)}><Name item={mark.item} ledger={ledger} /><Waits item={mark.item} /></span>
    <span className="flex items-center justify-between gap-2"><span className="text-base font-semibold"><Figure mark={mark} /></span><Record item={mark.item} onRecord={onRecord} onChange={onChange} /></span>
  </>
)

/** The month day by day, with a line at today. */
function DayList({ marks, today, ledger, onOpen, onRecord, onChange, actionsOf }: { marks: Mark[]; today: string | null } & Shown) {
  const past = today === null ? marks.length : marks.filter(({ date }) => date <= today).length
  const row = (mark: Mark) => (
    <li key={mark.key} className="grid grid-cols-[2.25rem_minmax(0,1fr)] items-center gap-3 py-0.5">
      <span className="text-right leading-tight"><span className="block text-base font-semibold tabular-nums">{Number(mark.date.slice(8))}</span><span className="block text-[11px] text-muted-foreground">{weekDay(mark.date)}</span></span>
      <div style={{ '--tint': lookOf(mark.item, ledger).color } as CSSProperties}>
        <ItemCard
          of={mark.item}
          label={nameOf(mark.item, ledger)}
          actions={actionsOf(mark.item)}
          onOpen={() => onOpen(mark.item)}
          className={cn('min-h-11 flex-row items-center gap-3 rounded-lg py-1.5 pr-10 pl-3 tabular-nums [&>button:last-child]:top-2 [&>button:last-child]:right-1.5', mark.first ? 'flex-wrap justify-end gap-y-1 bg-[color-mix(in_oklab,var(--tint)_20%,var(--card))]' : 'border-transparent bg-transparent hover:bg-muted/50')}
        >
          <Name item={mark.item} ledger={ledger} />
          {mark.first ? <Waits item={mark.item} /> : <State mark={mark} />}
          <span className="font-semibold"><Figure mark={mark} /></span>
          {mark.first && <Record item={mark.item} onRecord={onRecord} onChange={onChange} />}
        </ItemCard>
      </div>
    </li>
  )
  return (
    <>
      {marks.slice(0, past).map(row)}
      {today !== null && <li className="flex items-center gap-3 py-1.5 text-xs font-semibold"><span className="w-9 text-right">{t.recurring.now}</span><span className="h-0.5 flex-1 bg-foreground" /></li>}
      {marks.slice(past).map(row)}
    </>
  )
}
