import { useState } from 'react'
import { addMonths, parseISO } from 'date-fns'
import { ChevronDown, ChevronLeft, ChevronRight } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/popover'
import { isoDate, monthName, shortMonth, todayDate } from '@/lib/format'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

export const currentMonth = () => todayDate().slice(0, 7)

/** The month a page looks at (`YYYY-MM`), and the ones beside it. A [past] page goes no further than this one. */
export function MonthNav({ month, onChange, past, small }: { month: string; onChange: (month: string) => void; past?: boolean; /** In a table's row of filters. */ small?: boolean }) {
  const now = currentMonth()
  const move = (by: number) => onChange(isoDate(addMonths(parseISO(`${month}-01`), by)).slice(0, 7))
  const size = small ? 'icon-sm' : 'icon'
  return (
    <div data-slot="month-nav" className="flex items-center gap-1.5">
      <Button variant="outline" size={size} aria-label={t.month.previous} title={t.month.previous} onClick={() => move(-1)}><ChevronLeft /></Button>
      <h2><MonthPicker month={month} last={past ? now : undefined} onChange={onChange} className={cn('min-w-44', small ? 'h-7 text-base' : 'text-lg')} /></h2>
      <Button variant="outline" size={size} aria-label={t.month.next} title={t.month.next} disabled={past && month >= now} onClick={() => move(1)}><ChevronRight /></Button>
      {month !== now && <Button variant="ghost" size={small ? 'sm' : 'default'} onClick={() => onChange(now)}>{t.month.now}</Button>}
    </div>
  )
}

/** The month a page looks at, by its name, which opens the others to go straight to one. */
export function MonthPicker({ month, first, last, onChange, className }: { month: string; first?: string; last?: string; onChange: (month: string) => void; className?: string }) {
  const [open, setOpen] = useState(false)
  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild><Button variant="ghost" title={t.month.choose} className={cn('font-semibold', className)}>{monthName(`${month}-01`)}<ChevronDown className="text-muted-foreground" /></Button></PopoverTrigger>
      <PopoverContent align="start" className="w-60"><MonthGrid picked={month} first={first} last={last} onPick={(next) => { setOpen(false); onChange(next) }} /></PopoverContent>
    </Popover>
  )
}

/** The months from the [first] to the [last], or with no end where there is none, a year at a time with its twelve in sight. The one [taken] cannot be chosen. */
export function MonthGrid({ picked, first = '0001-01', last = '9999-12', taken, onPick }: { picked: string | null; first?: string; last?: string; taken?: string; onPick: (month: string) => void }) {
  const [year, setYear] = useState(Number((picked ?? taken ?? currentMonth()).slice(0, 4)))
  const turn = (by: number, label: string, icon: React.ReactNode) => <Button variant="ghost" size="icon-sm" aria-label={label} title={label} disabled={by < 0 ? year <= Number(first.slice(0, 4)) : year >= Number(last.slice(0, 4))} onClick={() => setYear(year + by)}>{icon}</Button>
  return (
    <div className="grid gap-1.5">
      <div className="flex items-center justify-between">
        {turn(-1, t.month.previousYear, <ChevronLeft />)}
        <span className="font-semibold tabular-nums" aria-live="polite">{year}</span>
        {turn(1, t.month.nextYear, <ChevronRight />)}
      </div>
      <div className="grid grid-cols-4 gap-1">
        {Array.from({ length: 12 }, (_, at) => `${year}-${String(at + 1).padStart(2, '0')}`).map((month) => (
          <Button key={month} variant={month === picked ? 'default' : 'ghost'} size="sm" className="px-0 font-normal aria-pressed:font-semibold" aria-pressed={month === picked} aria-label={monthName(`${month}-01`)} disabled={month < first || month > last || month === taken} onClick={() => onPick(month)}>{shortMonth(`${month}-01`)}</Button>
        ))}
      </div>
    </div>
  )
}
