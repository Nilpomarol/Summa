import { useLayoutEffect, useRef, useState } from 'react'
import { endOfMonth, parseISO, startOfMonth, startOfYear, subMonths } from 'date-fns'
import { ca } from 'react-day-picker/locale'
import { ChevronDown, ListFilter, X, type LucideIcon } from 'lucide-react'
import { OptionList, type Option } from '@/components/option-picker'
import { PageSearch, type Search } from '@/components/page'
import { Button } from '@/components/ui/button'
import { Calendar } from '@/components/ui/calendar'
import { Input } from '@/components/ui/input'
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/popover'
import { inputCents, isoDate, money, parseCents, shortDate } from '@/lib/format'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

/** One thing a list can be narrowed by: among some values, between two dates, or between two amounts in cents. */
export type FilterField<T> = { id: string; label: string; icon: LucideIcon; } & (
  | { kind: 'options'; options: Option[]; of: (row: T) => string[] }
  | { kind: 'dates'; of: (row: T) => string }
  | { kind: 'amounts'; of: (row: T) => number }
)
type FilterValue = { values?: string[]; from?: string; to?: string; min?: number; max?: number }
export type Filters = Record<string, FilterValue>

export const applyFilters = <T,>(rows: T[], fields: FilterField<T>[], filters: Filters) =>
  rows.filter((row) => fields.every((field) => {
    const filter = filters[field.id]
    if (!filter) return true
    if (field.kind === 'options') return field.of(row).some((value) => filter.values?.includes(value))
    if (field.kind === 'dates') return (!filter.from || field.of(row) >= filter.from) && (!filter.to || field.of(row) <= filter.to)
    return (filter.min === undefined || field.of(row) >= filter.min) && (filter.max === undefined || field.of(row) <= filter.max)
  }))

function described<T>(field: FilterField<T>, { values = [], from, to, min, max }: FilterValue) {
  if (field.kind === 'options') {
    const names = values.map((value) => field.options.find((option) => option.value === value)?.label)
    return names.length > 2 ? `${names[0]} +${names.length - 1}` : names.join(', ')
  }
  const [low, high] = field.kind === 'dates'
    ? [from && shortDate(from), to && shortDate(to)]
    : [min !== undefined && money(min), max !== undefined && money(max)]
  return low && low === high ? low : low && high ? `${low} – ${high}` : low ? `≥ ${low}` : `≤ ${high}`
}

const isEmpty = ({ values, from, to, min, max }: FilterValue) => !values?.length && !from && !to && min === undefined && max === undefined

/** Which of [widths] to put away for the rest to fit in [room], from the last and never one in use; [more] is what the button that keeps them takes. */
export function putAway(widths: number[], used: boolean[], room: number, more: number) {
  const away = new Set<number>()
  let taken = widths.reduce((sum, width) => sum + width, 0)
  if (taken <= room) return away
  taken += more
  for (let index = widths.length - 1; index >= 0 && taken > room; index--) {
    if (used[index]) continue
    away.add(index)
    taken -= widths[index]
  }
  return away
}

const GAP = 6

/** A list's search and, after it, as many filters as fit in one line, each opening to be changed, the ones in use always; and a button that has the others. */
export function FilterBar<T>({ search, fields, filters, onChange }: { search: Search; fields: FilterField<T>[]; filters: Filters; onChange: (filters: Filters) => void }) {
  const bar = useRef<HTMLDivElement>(null)
  const copy = useRef<HTMLDivElement>(null)
  const [away, setAway] = useState<ReadonlySet<number>>(new Set())
  const [more, setMore] = useState(false)
  const [adding, setAdding] = useState<string | null>(null)
  const active = fields.some(({ id }) => filters[id])

  // Measured on a copy out of sight, where every filter is always drawn.
  useLayoutEffect(() => {
    const fit = () => {
      const widths = [...copy.current!.children].map((child) => (child as HTMLElement).offsetWidth + GAP)
      const [button, clear] = widths.splice(-2)
      const room = bar.current!.clientWidth + GAP - (active ? clear : 0)
      setAway((was) => {
        const next = putAway(widths, fields.map(({ id }) => Boolean(filters[id])), room, button)
        return next.size === was.size && [...next].every((index) => was.has(index)) ? was : next
      })
    }
    fit()
    const observer = new ResizeObserver(fit)
    observer.observe(bar.current!)
    observer.observe(copy.current!)
    return () => observer.disconnect()
  }, [fields, filters, active])

  const set = (id: string, value: FilterValue) => {
    const next = { ...filters }
    if (isEmpty(value)) delete next[id]
    else next[id] = value
    onChange(next)
  }
  const chip = (field: FilterField<T>) => <Chip key={field.id} field={field} value={filters[field.id]} onChange={(value) => set(field.id, value)} />
  const moreButton = <Button variant="ghost" size="sm" className="text-muted-foreground"><ListFilter />{t.filter.add}</Button>
  const clearButton = <Button variant="ghost" size="sm" className="text-muted-foreground" onClick={() => onChange({})}>{t.filter.clear}</Button>
  const others = fields.filter((_, index) => away.has(index))
  const added = fields.find(({ id }) => id === adding)
  return (
    <div className="flex w-full items-center gap-2">
      <PageSearch {...search} className="w-2/5 max-w-84 min-w-36 shrink-0" />
      <div ref={bar} className="relative flex min-w-0 flex-1 flex-wrap items-center gap-1.5">
        <div aria-hidden inert className="invisible absolute size-0 overflow-hidden"><div ref={copy} className="flex w-max">{fields.map(chip)}{moreButton}{clearButton}</div></div>
        {fields.filter((_, index) => !away.has(index)).map(chip)}
        {(others.length > 0 || more) && (
          <Popover open={more} onOpenChange={(open) => { setMore(open); if (open) setAdding(null) }}>
            <PopoverTrigger asChild>{moreButton}</PopoverTrigger>
            <PopoverContent align="start" className="w-auto min-w-56 p-0">
              {added ? (
                <Editor field={added} value={filters[added.id] ?? {}} onChange={(value) => set(added.id, value)} />
              ) : (
                <OptionList options={others.map(({ id, label, icon: Icon }) => ({ value: id, label, mark: <Icon className="text-muted-foreground" /> }))} selected={[]} onSelect={setAdding} />
              )}
            </PopoverContent>
          </Popover>
        )}
        {active && clearButton}
      </div>
    </div>
  )
}

/** One filter: what it narrows by and, in the brand's tint while in use, to what. */
function Chip<T>({ field, value, onChange }: { field: FilterField<T>; value?: FilterValue; onChange: (value: FilterValue) => void }) {
  return (
    <div className={cn('flex h-7 shrink-0 items-center rounded-md border bg-background whitespace-nowrap', value && 'border-ring/80 bg-ring/20')}>
      <Popover>
        <PopoverTrigger asChild>
          <button type="button" className={cn('flex h-full max-w-80 items-center gap-1.5 px-2 outline-none hover:bg-foreground/6 focus-visible:ring-2 focus-visible:ring-ring', value ? 'rounded-l-md' : 'rounded-md text-muted-foreground')}>
            <field.icon className={cn('size-3.5 shrink-0', value && 'text-primary dark:text-ring')} />
            <span>{field.label}</span>
            {value ? <span className="truncate font-semibold">{described(field, value)}</span> : <ChevronDown className="size-3" />}
          </button>
        </PopoverTrigger>
        <PopoverContent align="start" className="w-auto min-w-56 p-0">
          <Editor field={field} value={value ?? {}} onChange={onChange} />
        </PopoverContent>
      </Popover>
      {value && (
        <button
          type="button"
          aria-label={`${t.filter.remove}: ${field.label}`}
          onClick={() => onChange({})}
          className="flex h-full items-center rounded-r-md border-l border-ring/40 px-1.5 text-foreground/70 outline-none hover:bg-foreground/6 hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
        >
          <X className="size-3" />
        </button>
      )}
    </div>
  )
}

function Editor<T>({ field, value, onChange }: { field: FilterField<T>; value: FilterValue; onChange: (value: FilterValue) => void }) {
  if (field.kind === 'amounts') return <AmountRange value={value} onChange={onChange} />
  if (field.kind === 'options') {
    const values = value.values ?? []
    return (
      <OptionList
        options={field.options}
        selected={values}
        onSelect={(id) => onChange({ values: values.includes(id) ? values.filter((was) => was !== id) : [...values, id] })}
      />
    )
  }
  return <DateRange value={value} onChange={onChange} />
}

function DateRange({ value, onChange }: { value: FilterValue; onChange: (value: FilterValue) => void }) {
  const today = new Date()
  const [month, setMonth] = useState(value.from ? parseISO(value.from) : today)
  const last = subMonths(today, 1)
  const presets = [
    { label: t.filter.thisMonth, from: startOfMonth(today), to: endOfMonth(today) },
    { label: t.filter.previousMonth, from: startOfMonth(last), to: endOfMonth(last) },
    { label: t.filter.thisYear, from: startOfYear(today), to: today },
  ]
  return (
    <div className="flex">
      <div className="flex flex-col gap-0.5 border-r p-1.5">
        {presets.map(({ label, from, to }) => (
          <Button key={label} variant="ghost" size="sm" className="justify-start font-normal" onClick={() => { setMonth(from); onChange({ from: isoDate(from), to: isoDate(to) }) }}>{label}</Button>
        ))}
      </div>
      <Calendar
        mode="range"
        locale={ca}
        month={month}
        onMonthChange={setMonth}
        selected={{ from: value.from ? parseISO(value.from) : undefined, to: value.to ? parseISO(value.to) : undefined }}
        onSelect={(range) => onChange({ from: range?.from && isoDate(range.from), to: range?.to && isoDate(range.to) })}
      />
    </div>
  )
}

function AmountRange({ value, onChange }: { value: FilterValue; onChange: (value: FilterValue) => void }) {
  const [text, setText] = useState({ min: value.min === undefined ? '' : inputCents(value.min), max: value.max === undefined ? '' : inputCents(value.max) })
  const type = (end: 'min' | 'max', typed: string) => {
    const next = { ...text, [end]: typed }
    setText(next)
    onChange({ min: parseCents(next.min) ?? undefined, max: parseCents(next.max) ?? undefined })
  }
  return (
    <div className="flex items-center gap-2 p-2">
      <Input autoFocus inputMode="decimal" placeholder={t.filter.min} aria-label={t.filter.min} value={text.min} onChange={(event) => type('min', event.target.value)} className="w-24" />
      <span className="text-muted-foreground">–</span>
      <Input inputMode="decimal" placeholder={t.filter.max} aria-label={t.filter.max} value={text.max} onChange={(event) => type('max', event.target.value)} className="w-24" />
      <span className="pr-1 text-muted-foreground">€</span>
    </div>
  )
}
