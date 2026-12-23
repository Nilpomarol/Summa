import { useState, type ReactNode } from 'react'
import { CalendarDays, ChartColumn, ChevronDown, ChevronRight, Ellipsis, Plane, RefreshCw, Sparkles, Table2, type LucideIcon } from 'lucide-react'
import { Amount, IconTile, NO_COLOR } from '@/components/cells'
import { DifferenceBar, ShareBar } from '@/components/charts'
import { Button } from '@/components/ui/button'
import type { ActualKind, AnalysisRow, AnalysisView, Ledger } from '@/data/api'
import { money, percent } from '@/lib/format'
import { iconOf } from '@/lib/icons'
import { cn } from '@/lib/utils'
import { tripIconOf } from '@/pages/trips/parts'
import { t } from '@/strings'
import type { Tab } from './period'

/** What every tab is given: the figures, and what can be opened from them. */
export type Shown = {
  ledger: Ledger
  view: AnalysisView
  period: string
  yearly: boolean
  /** The month that stands out in the charts; none in a year, which is all of them. */
  lit: string | null
  /** How what it is compared with is called, and whether there was anything then; null when it is compared with nothing. */
  against: { name: string; than: string; of: string } | null
  accountId: string | null
  picked: string | null
  onMonth: (month: string) => void
  onTab: (tab: Tab, picked?: string) => void
  /** The movements a figure is made of: a row's, or all; of the period or of a month of it. */
  onMovements: (what: { key: string | null; title: string; period?: string; income?: boolean }) => void
  onMovement: (id: string) => void
}

export const KINDS: Record<ActualKind, { name: string; color: string; icon: LucideIcon }> = {
  RECURRING: { name: t.analysis.kinds.RECURRING, color: '#3B7DD8', icon: RefreshCw },
  VARIABLE: { name: t.analysis.kinds.VARIABLE, color: '#2F9E5B', icon: CalendarDays },
  TRIP: { name: t.analysis.kinds.TRIP, color: '#A25BD0', icon: Plane },
  ONE_OFF: { name: t.analysis.kinds.ONE_OFF, color: '#E07B2E', icon: Sparkles },
}
/** From what repeats to what does not. */
export const KIND_ORDER: ActualKind[] = ['RECURRING', 'VARIABLE', 'TRIP', 'ONE_OFF']
export const kindOf = (view: AnalysisView, kind: ActualKind) => view.kinds.find((one) => one.kind === kind)!

/** What part of all that was spent was fixed payments; none when it says nothing, as when more came back than went out. */
export function fixedOf(view: AnalysisView) {
  const fixed = kindOf(view, 'RECURRING').cents
  return view.spentCents > 0 && fixed >= 0 && fixed <= view.spentCents ? share((fixed / view.spentCents) * 10_000) : null
}

export const nameOf = ({ name }: Pick<AnalysisRow, 'name'>) => name ?? t.noCategory
export const colorOf = ({ color }: Pick<AnalysisRow, 'color'>) => color ?? NO_COLOR
/** In a chart, where one as dark as the page, or as light, would not be seen on it. */
export const inkOf = (row: Pick<AnalysisRow, 'color'>) => `oklch(from ${colorOf(row)} clamp(0.42, l, 0.82) c h)`
export const iconFor = ({ tripType, icon }: Pick<AnalysisRow, 'tripType' | 'icon'>) => (tripType ? tripIconOf(icon, tripType) : iconOf(icon))
export const RowTile = ({ row, medium }: { row: AnalysisRow; medium?: boolean }) => <IconTile icon={iconFor(row)} color={colorOf(row)} medium={medium} />
export const OthersTile = () => <IconTile icon={Ellipsis} color={NO_COLOR} />

/** What each row came to against what it did before, those that changed the most first. */
export const differencesOf = ({ rows }: AnalysisView) => rows.map((row) => ({ row, name: nameOf(row), difference: row.cents - (row.beforeCents ?? 0) }))
  .filter(({ difference }) => difference !== 0).toSorted((a, b) => Math.abs(b.difference) - Math.abs(a.difference))

/** Spending more is told as a warning and less as good news; the comparison is up to the same day, so it holds for a month under way too. */
export const tone = (cents: number) => (cents > 0 ? 'text-expense' : cents < 0 ? 'text-income' : 'text-muted-foreground')

/** «266 € més que la mitjana». */
export function Away({ difference, than, className }: { difference: number; than: string; className?: string }) {
  if (difference === 0) return <p className={cn('text-muted-foreground', className)}>{t.analysis.same(than)}</p>
  return <p className={cn('text-muted-foreground tabular-nums', className)}><span className={cn('font-medium', tone(difference))}>{money(Math.abs(difference))} {difference > 0 ? t.analysis.more : t.analysis.less}</span> {t.analysis.than(than)}</p>
}

export const share = (basisPoints: number) => percent(Math.round(basisPoints / 100) * 100)

export type Key = { name: string; color: string; line?: 'solid' | 'dashed' | 'mark' }
export const Legend = ({ keys, className }: { keys: Key[]; className?: string }) => (
  <ul className={cn('flex flex-wrap justify-end gap-x-3 gap-y-0.5 text-xs text-muted-foreground', className)}>
    {keys.map(({ name, color, line }) => (
      <li key={name} className="flex items-center gap-1.5 whitespace-nowrap">
        <span className={cn(line === 'mark' ? 'h-3 w-0.5' : line ? 'w-3.5 border-t-2' : 'size-2.5 rounded-[3px]', line === 'dashed' && 'border-dashed')} style={line && line !== 'mark' ? { borderColor: color } : { background: color }} />{name}
      </li>
    ))}
  </ul>
)

/** One thing the page tells. What it says as a [chart] can be read as a table too; its title opens the tab that says more. */
export function Card({ title, note, keys, aside, onOpen, chart, height, className, children }: {
  title: string
  note?: ReactNode
  keys?: Key[]
  aside?: ReactNode
  onOpen?: () => void
  chart?: (asTable: boolean) => ReactNode
  /** The chart's, as a class. */
  height?: string
  className?: string
  children?: ReactNode
}) {
  const [asTable, setAsTable] = useState(false)
  const other = asTable ? t.chart.asChart : t.chart.asTable
  return (
    <section className={cn('flex min-w-0 flex-col rounded-xl border bg-card p-4 [&_thead]:bg-card', className)}>
      <header className="flex items-start justify-between gap-4">
        <div className="min-w-0">
          <div className="flex h-5 items-center gap-1">
            <h2 className="truncate font-semibold">
              {onOpen ? <button type="button" onClick={onOpen} className="group/title flex items-center gap-0.5 rounded outline-none focus-visible:ring-2 focus-visible:ring-ring">{title}<ChevronRight className="size-3.5 text-muted-foreground transition-colors group-hover/title:text-foreground" /></button> : title}
            </h2>
            {chart && <Button variant="ghost" size="icon-xs" className="text-muted-foreground" aria-label={`${title}: ${other}`} title={other} onClick={() => setAsTable(!asTable)}>{asTable ? <ChartColumn /> : <Table2 />}</Button>}
          </div>
          {note && <p className="text-xs text-muted-foreground">{note}</p>}
        </div>
        {aside ?? (keys && <Legend keys={keys} />)}
      </header>
      {chart && <div className={cn('mt-3 flex min-h-0', height)}>{chart(asTable)}</div>}
      {children}
    </section>
  )
}

/** A line that opens to those inside it, by an arrow of its own before it; [aligned], one without any leaves its room. */
export function Unfold({ row, aligned, picked, line }: { row: AnalysisRow; aligned: boolean; picked?: string | null; line: (row: AnalysisRow, inside: boolean) => ReactNode }) {
  const [open, setOpen] = useState(row.inside.some(({ key }) => key === picked))
  const inside = row.inside.filter(({ cents, beforeCents }) => cents !== 0 || (picked !== undefined && (beforeCents ?? 0) !== 0))
  return (
    <>
      <div className={cn('relative', aligned && 'pl-5')}>
        {inside.length > 0 && <Button variant="ghost" size="icon-xs" className="absolute top-1/2 -left-1.5 -translate-y-1/2 text-muted-foreground" aria-expanded={open} aria-label={t.analysis.unfold(nameOf(row))} title={t.analysis.unfold(nameOf(row))} onClick={() => setOpen(!open)}><ChevronDown className={cn('transition-transform duration-120 motion-reduce:transition-none', !open && '-rotate-90')} /></Button>}
        {line(row, false)}
      </div>
      {open && inside.map((one) => <div key={one.key} className="ml-5 border-l pl-4">{line(one, true)}</div>)}
    </>
  )
}
/** What is of a category itself and not of one inside it is told so. */
export const insideName = (parent: AnalysisRow, row: AnalysisRow) => (parent.categoryId === row.categoryId ? t.category.own : nameOf(row))

/** A line of a card's list, which opens what it is about. */
export const Line = ({ onOpen, on, title, className, children }: { onOpen?: () => void; on?: boolean; title?: string; className?: string; children: ReactNode }) => {
  const look = cn('-mx-2 flex h-[34px] w-[calc(100%+1rem)] items-center gap-3 rounded-lg px-2 text-left tabular-nums', className)
  return onOpen
    ? <button type="button" aria-pressed={on} title={title} onClick={onOpen} className={cn(look, 'outline-none hover:bg-foreground/6 focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset', on && 'bg-row-selected hover:bg-row-selected')}>{children}</button>
    : <div title={title} className={look}>{children}</div>
}

export const Named = ({ mark, name, className }: { mark: ReactNode; name: string; className?: string }) => (
  <span className={cn('flex w-34 shrink-0 items-center gap-2', className)}>{mark}<span className="min-w-0 truncate" title={name}>{name}</span></span>
)

/** What something came to beside the biggest of its list, with a mark at what it did before. */
export const OwnBar = ({ cents, most, color, usual }: { cents: number; most: number; color: string; usual?: number }) => (
  <span className="min-w-8 flex-1"><ShareBar parts={[{ key: 'own', name: '', color, cents }]} whole={most} usual={usual} /></span>
)

export const Figure = ({ cents, className, signed }: { cents: number; className?: string; signed?: boolean }) => <Amount cents={cents} signed={signed} className={cn('w-20 shrink-0 text-right font-medium', className)} />

/** What changed in one thing, from the middle. */
export const Difference = ({ cents, most }: { cents: number; most: number }) => (
  <>
    <span className="min-w-8 flex-1"><DifferenceBar cents={cents} most={most} /></span>
    <Figure cents={cents} signed className={tone(cents)} />
  </>
)

export const Nothing = ({ children }: { children: ReactNode }) => <p className="py-2 text-muted-foreground">{children}</p>
/** In place of a comparison there is nothing for. */
export const NoBefore = ({ against }: Pick<Shown, 'against'>) => (
  <div className="flex flex-1 flex-col items-center justify-center gap-1 py-6 text-center"><p className="font-medium">{t.analysis.noBefore}</p><p className="max-w-72 text-muted-foreground">{against ? t.analysis.noBeforeBody : t.analysis.noCompareBody}</p></div>
)
