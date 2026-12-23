import { useId, useState, type ReactNode } from 'react'
import { addDays, parseISO } from 'date-fns'
import type { LucideIcon } from 'lucide-react'
import { Area, AreaChart, Bar, BarChart, CartesianGrid, Cell, LabelList, Layer, Pie, PieChart, Rectangle, ReferenceDot, ReferenceLine, Sankey, usePlotArea, useXAxisScale, useYAxisScale, XAxis, YAxis, ZIndexLayer, type SankeyLinkProps, type SankeyNodeProps } from 'recharts'
import { Amount, IconTile } from '@/components/cells'
import { packed } from '@/components/packs'
import { ChartContainer, ChartTooltip, ChartTooltipContent } from '@/components/ui/chart'
import type { BalancePoint } from '@/data/api'
import { dayMonth, isoDate, money, monthName, percent, shortMonth, todayDate } from '@/lib/format'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

const euros = (cents: number) => (cents / 100).toLocaleString('ca-ES', { maximumFractionDigits: 0, useGrouping: 'always' })
const axis = { tickLine: false, axisLine: false, tickMargin: 8 } as const
const margin = { left: 0, right: 16, top: 6, bottom: 0 }
const box = 'aspect-auto h-full min-w-0 flex-1'

/** What a chart tells, as a table; [change] heads the column for what each one changed by, and [also] those of what else there is to tell. */
function Figures({ label, of, change, also = [], rows }: { label: string; of: string; change?: string; also?: string[]; rows: { key: string; name: string; cents: number; change?: number | null; also?: (number | null)[] }[] }) {
  return (
    <div className="min-w-0 flex-1 overflow-auto" tabIndex={0} role="region" aria-label={label}>
      <table className="w-full tabular-nums">
        <thead className="sticky top-0 bg-background text-xs text-muted-foreground"><tr><th className="pb-1 text-left font-normal">{of}</th>{change && <th className="pb-1 pl-4 text-right font-normal">{change}</th>}<th className="pb-1 pl-4 text-right font-normal">{label}</th>{also.map((name) => <th key={name} className="pb-1 pl-4 text-right font-normal">{name}</th>)}</tr></thead>
        <tbody>{rows.map(({ key, name, cents, change, also: others = [] }) => <tr key={key} className="border-t"><td className="py-1">{name}</td>{change !== undefined && <td className="py-1 pl-4 text-right">{change !== null && <Amount cents={change} signed />}</td>}<td className="py-1 pl-4 text-right"><Amount cents={cents} /></td>{others.map((one, at) => <td key={also[at]} className="py-1 pl-4 text-right text-muted-foreground">{one !== null && <Amount cents={one} />}</td>)}</tr>)}</tbody>
      </table>
    </div>
  )
}

const tooltip = (nameOf: (point: never) => ReactNode) => (
  <ChartTooltipContent hideIndicator labelFormatter={(_, [first]) => nameOf(first.payload as never)} formatter={(value) => <span className="font-medium text-foreground tabular-nums">{money(Number(value))}</span>} />
)

/** A figure month by month. [current] names the last month, when it is not over and is told by what there is now. */
export function Trend({ label, history, current, asTable }: { label: string; history: BalancePoint[]; current?: string; asTable: boolean }) {
  const nameOf = ({ month }: BalancePoint) => (current && month === history.at(-1)?.month ? current : monthName(month))
  if (asTable) return <Figures label={label} of={t.chart.month} rows={history.toReversed().map((point) => ({ key: point.month, name: nameOf(point), cents: point.cents }))} />
  return (
    <ChartContainer config={{ cents: { label, color: 'var(--chart-1)' } }} className={box}>
      <AreaChart data={history} margin={margin}>
        <CartesianGrid vertical={false} />
        <XAxis dataKey="month" {...axis} tickFormatter={shortMonth} interval="preserveStartEnd" minTickGap={16} />
        <YAxis {...axis} width={56} tickFormatter={euros} tickCount={4} ticks={history.some(({ cents }) => cents !== 0) ? undefined : [0]} domain={[(least: number) => Math.min(0, least), 'auto']} />
        <ChartTooltip cursor={{ stroke: 'var(--muted-foreground)', strokeWidth: 1 }} content={tooltip(nameOf)} />
        <Area dataKey="cents" type="linear" stroke="var(--color-cents)" strokeWidth={2} fill="var(--color-cents)" fillOpacity={0.12} isAnimationActive={false} />
      </AreaChart>
    </ChartContainer>
  )
}

/** How much a figure went up or down each month, from what there was at the end of the one before. */
export function Changes({ label, history, asTable }: { label: string; history: BalancePoint[]; asTable: boolean }) {
  const now = history.at(-1)?.month
  const data = history.slice(1).map(({ month, cents }, at) => ({ month, cents, change: cents - history[at].cents }))
  const nameOf = (month: string) => (month === now ? t.chart.now : monthName(month))
  if (asTable) return <Figures label={label} of={t.chart.month} change={t.chart.change} rows={data.toReversed().map(({ month, ...figures }) => ({ key: month, name: nameOf(month), ...figures }))} />
  return (
    <ChartContainer config={{ change: { label: t.chart.change } }} className={cn(box, 'ml-auto max-w-[min(50cqw-6px,40rem)] @max-xl:max-w-none [&_.recharts-surface]:overflow-visible')} aria-label={`${label}: ${t.chart.change}`}>
      <BarChart data={data} margin={{ left: 0, right: 0, top: 4, bottom: 0 }} barCategoryGap="10%">
        <XAxis dataKey="month" {...axis} tickFormatter={shortMonth} interval="equidistantPreserveStart" minTickGap={2} />
        <YAxis hide />
        <ChartTooltip
          cursor={{ fill: 'var(--muted)' }}
          content={<ChartTooltipContent hideIndicator labelFormatter={(_, [first]) => monthName(first.payload.month)} formatter={(value) => <Amount cents={Number(value)} signed className="font-medium text-foreground tabular-nums" />} />}
        />
        <ReferenceLine y={0} stroke="var(--border)" />
        <Bar dataKey="change" radius={2} maxBarSize={36} isAnimationActive={false}>
          {data.map(({ month, change }) => <Cell key={month} fill={change < 0 ? 'var(--chart-4)' : 'var(--chart-3)'} />)}
        </Bar>
      </BarChart>
    </ChartContainer>
  )
}

/** [label] over its [note] is what it is called under it, and [name] tells it in full; an [outside] one is not of the rest's kind, and is cut short if it would dwarf them. */
export type Column = { key: string; label: string; note: string; name: string; cents: number; outside?: boolean }

/** A figure for each of some things side by side, parted by what it is made of, with a [line] to measure them by; one can be picked. */
export function Columns({ label, of, columns, parts, line, picked, onPick, asTable }: { label: string; of: string; columns: Column[]; parts: (Omit<Part, 'cents'> & { cents: number[] })[]; line: number; picked: string | null; onPick: (key: string) => void; asTable: boolean }) {
  if (asTable) return <Figures label={label} of={of} rows={columns} />
  const tallest = Math.max(1, line, ...columns.filter(({ outside }) => !outside).map(({ cents }) => cents))
  const isLast = (part: number, at: number) => !parts.slice(part + 1).some(({ cents }) => cents[at] > 0)
  const data = columns.map(({ key, cents, outside }, at) => {
    const drawn = outside && cents > tallest * 1.5 ? (tallest * 1.5) / cents : 1
    return { key, cents, ...Object.fromEntries(parts.flatMap((part, order) => [[part.key, Math.max(0, part.cents[at]) * drawn], [`over ${part.key}`, part.cents[at] > 0 && isLast(order, at) ? money(cents) : undefined]])) }
  })
  const columnOf = (key: string) => columns.find((column) => column.key === key)!
  return (
    <ChartContainer config={Object.fromEntries(parts.map(({ key, name, color }) => [key, { label: name, color }]))} className={box}>
      <BarChart data={data} margin={{ left: 0, right: 0, top: 20, bottom: 0 }} barCategoryGap="10%" onClick={({ activeIndex }) => { const at = data[Number(activeIndex ?? NaN)]; if (at) onPick(at.key) }} className="[&_.recharts-surface]:cursor-pointer [&_.recharts-surface]:overflow-visible [&_g]:outline-none">
        <XAxis
          dataKey="key" tickLine={false} axisLine={{ stroke: 'var(--border)' }} height={38} interval="preserveStartEnd" minTickGap={6} tickFormatter={(key: string) => columnOf(key).note}
          tick={({ x, y, payload }) => {
            const { label, note } = columnOf(payload.value)
            return <text x={x} y={Number(y) + 6} textAnchor="middle" className="text-xs"><tspan x={x} className="fill-foreground font-medium">{label}</tspan><tspan x={x} dy={15} className="fill-muted-foreground">{note}</tspan></text>
          }}
        />
        <YAxis hide />
        <ChartTooltip
          cursor={{ fill: 'var(--muted)' }}
          content={<ChartTooltipContent hideIndicator labelFormatter={(_, [first]) => <span className="flex justify-between gap-4"><span>{columnOf(first.payload.key).name}</span><span className="tabular-nums">{money(first.payload.cents)}</span></span>} formatter={(value, series, { payload }) => { const part = parts.find(({ key }) => key === series); return part && Number(value) > 0 && <span className="flex flex-1 justify-between gap-4"><span className="text-muted-foreground">{part.name}</span><span className="font-medium text-foreground tabular-nums">{money(part.cents[data.findIndex(({ key }) => key === payload.key)])}</span></span> }} />}
        />
        {parts.map(({ key, color }, part) => (
          <Bar key={key} dataKey={key} stackId="all" maxBarSize={88} isAnimationActive={false}>
            {/* What the whole of it comes to, over its last part, while there is room to read it. */}
            {columns.length <= 8 && <LabelList dataKey={`over ${key}`} position="top" className="fill-foreground text-xs font-medium tabular-nums" />}
            {columns.map((column, at) => <Cell key={column.key} fill={color} fillOpacity={picked !== null && picked !== column.key ? 0.3 : column.outside ? 0.6 : 1} radius={(isLast(part, at) ? [6, 6, 0, 0] : 0) as never} />)}
          </Bar>
        ))}
        {line > 0 && <ReferenceLine y={line} stroke="var(--foreground)" strokeOpacity={0.6} strokeDasharray="4 4" />}
      </BarChart>
    </ChartContainer>
  )
}

/** [done] is solid and [toCome] pale. */
export type BarRow = { key: string; name: string; /** Under its name. */ note?: string; /** Under its figure. */ aside?: string; mark?: ReactNode; color: string; done: number; toCome: number }
// With bars of 28, edges fall on whole pixels at a screen scale of 100, 125 and 150 %: others look blurred.
const BAR_ROW = { row: 60, bar: 28, name: 184 }
const SMALL_BAR_ROW = { row: 36, bar: 20, name: 168 }
/** With something under its figure. */
const TWO_LINE_BAR_ROW = { row: 48, bar: 24, name: 168 }

/** What each of some things comes to, a bar under the other, as long as its part of the [whole], or of them all, with what it is before it and its figure after; each opens. */
export function Bars({ label, of, rows, whole = 0, small, onOpen }: { label: string; of: { done: string; toCome: string }; rows: BarRow[]; whole?: number; small?: boolean; onOpen: (key: string) => void }) {
  const size = !small ? BAR_ROW : rows.some(({ aside }) => aside) ? TWO_LINE_BAR_ROW : SMALL_BAR_ROW
  const rowOf = (key: string) => rows.find((row) => row.key === key)!
  return (
    <ChartContainer config={{ done: { label: of.done }, toCome: { label: of.toCome } }} className={cn('aspect-auto w-full', small ? 'text-[13px]' : 'text-[15px]')} style={{ height: rows.length * size.row }} aria-label={label}>
      <BarChart layout="vertical" data={rows} margin={{ left: 0, right: 0, top: 0, bottom: 0 }} barSize={size.bar} accessibilityLayer={false} onClick={({ activeIndex }) => { const at = rows[Number(activeIndex ?? NaN)]; if (at) onOpen(at.key) }} className="[&_.recharts-surface]:cursor-pointer [&_.recharts-surface]:overflow-visible [&_g]:outline-none">
        <XAxis type="number" hide domain={[0, Math.max(whole, rows.reduce((sum, { done, toCome }) => sum + done + toCome, 0))]} />
        <YAxis
          type="category" dataKey="key" width={size.name} interval={0} tickLine={false} axisLine={false}
          tick={({ y, payload }) => {
            const { key, name, note, mark } = rowOf(payload.value)
            return (
              <foreignObject x={0} y={Number(y) - size.row / 2} width={size.name - 12} height={size.row}>
                <button type="button" onClick={(event) => { event.stopPropagation(); onOpen(key) }} className="flex size-full items-center gap-3 rounded-lg text-left text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset">{mark}<span className="min-w-0 leading-tight"><span className="block truncate" title={name}>{name}</span>{note && <span className="block truncate text-xs text-muted-foreground" title={note}>{note}</span>}</span></button>
              </foreignObject>
            )
          }}
        />
        <YAxis
          yAxisId="figure" orientation="right" type="category" dataKey="key" width={112} interval={0} tickSize={0} tickMargin={0} tickLine={false} axisLine={false}
          tick={({ x, y, payload }) => {
            const { done, toCome, aside } = rowOf(payload.value)
            return <foreignObject x={Number(x)} y={Number(y) - size.row / 2} width={112} height={size.row}><span className="flex size-full flex-col items-end justify-center leading-tight text-foreground tabular-nums"><Amount cents={done + toCome} className="font-medium" />{aside && <span className="text-xs whitespace-nowrap text-muted-foreground">{aside}</span>}</span></foreignObject>
          }}
        />
        <ChartTooltip
          cursor={{ fill: 'var(--muted)', radius: 8 }}
          content={<ChartTooltipContent hideIndicator labelFormatter={(_, [first]) => first.payload.name} formatter={(value, series) => Number(value) > 0 && <span className="flex flex-1 justify-between gap-4"><span className="text-muted-foreground">{of[series as keyof typeof of]}</span><span className="font-medium text-foreground tabular-nums">{money(Number(value))}</span></span>} />}
        />
        {(['done', 'toCome'] as const).map((part) => (
          <Bar key={part} dataKey={part} stackId="all" background={{ fill: 'var(--muted)', radius: 6 }} minPointSize={(_, index) => (rows[index]?.[part] > 0 ? 6 : 0)} isAnimationActive={false}>
            {rows.map(({ key, color, done, toCome }) => <Cell key={key} fill={part === 'toCome' ? `color-mix(in srgb, ${color} 35%, transparent)` : color} radius={(part === 'done' ? [6, toCome ? 0 : 6, toCome ? 0 : 6, 6] : [done ? 0 : 6, 6, 6, done ? 0 : 6]) as never} />)}
          </Bar>
        ))}
        {/* The axis of the figures is drawn only for bars of its own. */}
        <Bar yAxisId="figure" dataKey={() => 0} tooltipType="none" isAnimationActive={false} />
      </BarChart>
    </ChartContainer>
  )
}

/** One of what a figure is made of; its [icon] is drawn on it where it fits. */
export type Part = { key: string; name: string; color: string; cents: number; icon?: LucideIcon }

/** What one thing comes to beside the rest of its list, as long as its part of the [whole] and parted by what it is made of, with a mark where it usually ends. [tinted] is for a card of a colour. */
export function ShareBar({ parts, whole, usual = 0, tinted }: { parts: Part[]; whole: number; usual?: number; tinted?: boolean }) {
  const shown = parts.filter(({ cents }) => cents > 0)
  return (
    <ChartContainer config={{}} className={cn('aspect-auto h-5 w-full rounded-[6px]', tinted ? 'bg-foreground/10' : 'bg-accent')}>
      <BarChart layout="vertical" data={[Object.fromEntries(shown.map(({ key, cents }) => [key, cents]))]} margin={{ left: 0, right: 0, top: 0, bottom: 0 }} barSize={20} accessibilityLayer={false}>
        <XAxis type="number" hide domain={[0, Math.max(1, whole)]} />
        <YAxis type="category" hide />
        {shown.map(({ key, color, icon: Icon }, at) => {
          const [first, last] = [at === 0 ? 6 : 0, at === shown.length - 1 ? 6 : 0]
          return <Bar key={key} dataKey={key} stackId="all" fill={color} radius={[first, last, last, first]} minPointSize={4} isAnimationActive={false} label={Icon && (({ x, y, width, height }) => (Number(width) < 20 ? <g /> : <Icon x={Number(x) + Number(width) / 2 - 6} y={Number(y) + Number(height) / 2 - 6} width={12} height={12} color="white" strokeWidth={2.25} />))} />
        })}
        {/* The mark is drawn only over a bar, even of nothing. */}
        {shown.length === 0 && <Bar dataKey={() => 0} isAnimationActive={false} />}
        {usual > 0 && <ReferenceLine x={usual} stroke="var(--foreground)" strokeWidth={2} />}
      </BarChart>
    </ChartContainer>
  )
}

export type SplitPart = { key: string; name: string; color: string; icon?: LucideIcon; cents: number; /** Paler, for what is still to come. */ faint?: boolean; /** Those of the same one, side by side, make a single block. */ block?: string; /** More about it, for who points at it. */ about?: { label: string; cents?: number }[]; onOpen?: () => void }

const GAP = 'gap'

/**
 * A whole and what has gone of it, each part as long as what it took; what is [left] is empty, before
 * the part at the [end]. The one pointed at stands out and is told in full.
 */
export function SplitBar({ parts, whole, left, end }: { parts: SplitPart[]; whole: number; left: Pick<SplitPart, 'name' | 'cents' | 'about'>; end: SplitPart }) {
  const all = Math.max(1, whole, [...parts, end].reduce((sum, { cents }) => sum + Math.max(0, cents), 0))
  // One too thin to be told from an edge stays out.
  const seen = ({ cents }: SplitPart) => cents >= all / 100
  const taken = parts.filter(seen)
  const last = [end].filter(seen)
  const gap = { key: GAP, name: left.name, color: 'transparent', cents: all - [...taken, ...last].reduce((sum, { cents }) => sum + cents, 0) }
  const shown: SplitPart[] = [...taken, ...[gap].filter(seen), ...last]
  const told = (key: unknown) => {
    const part = shown.find((one) => one.key === key)
    if (!part) return null
    const { name, cents, about = [] } = key === GAP ? left : part
    return (
      <span className="grid gap-1 tabular-nums">
        <span className="flex justify-between gap-6 text-sm"><span>{name}</span><span>{money(cents)}</span></span>
        {[{ label: t.chart.partOf(percent(Math.round((cents / all) * 100) * 100)) }, ...about].map((line: { label: string; cents?: number }) => (
          <span key={line.label} className="flex justify-between gap-6 font-normal text-muted-foreground"><span>{line.label}</span>{line.cents !== undefined && <span>{money(line.cents)}</span>}</span>
        ))}
      </span>
    )
  }
  return (
    <ChartContainer config={{}} className="aspect-auto h-14 w-full rounded-lg bg-foreground/6 text-[13px] [&_[data-part]]:transition-opacity [&:has([data-part]:hover)_[data-part]:not(:hover)]:opacity-40">
      {/* Recharts stacks its bars in the order they came in, so another set of them starts anew. */}
      <BarChart key={shown.map(({ key }) => key).join()} layout="vertical" data={[Object.fromEntries(shown.map(({ key, cents }) => [key, cents]))]} margin={{ left: 0, right: 0, top: 0, bottom: 0 }} barSize={56} accessibilityLayer={false}>
        <XAxis type="number" hide domain={[0, all]} />
        <YAxis type="category" hide />
        <ChartTooltip shared={false} cursor={false} position={{ y: 62 }} allowEscapeViewBox={{ y: true }} wrapperStyle={{ zIndex: 20 }} isAnimationActive={false} content={<ChartTooltipContent hideIndicator labelFormatter={(_, [first]) => told(first?.dataKey)} formatter={() => null} />} />
        {shown.map(({ key, name, color, icon: Icon, faint, block, onOpen }, at) => {
          const [follows, goesOn] = [-1, 1].map((step) => block !== undefined && shown[at + step]?.block === block)
          return (
            <Bar
              key={key} dataKey={key} stackId="all" isAnimationActive={false} onClick={onOpen}
              shape={({ x, width }: { x?: number; width?: number }) => (
                <foreignObject x={x} y={0} width={Math.max(2, (width ?? 0) - (goesOn ? 0 : 3))} height="100%">
                  <div data-part className={cn('@container size-full', onOpen && 'cursor-pointer')}>
                    <div className={cn('flex size-full items-center justify-center gap-2 overflow-hidden rounded-lg px-1 whitespace-nowrap', follows && 'rounded-l-none border-l border-background/60', goesOn && 'rounded-r-none', key === GAP ? 'text-muted-foreground' : 'text-foreground ring-1 ring-foreground/10 ring-inset')} style={{ background: key === GAP ? undefined : `color-mix(in oklab, ${color} ${faint ? 26 : 62}%, var(--background))` }}>
                      {Icon && <Icon className="size-4.5 shrink-0 @max-[1.75rem]:hidden" />}<span className="truncate font-medium @max-[8rem]:hidden">{name}</span>
                    </div>
                  </div>
                </foreignObject>
              )}
            />
          )
        })}
      </BarChart>
    </ChartContainer>
  )
}

/** What each month came to, parted by what it is made of, with a [line] to measure them by; the [picked] one stands out, or all alike without one, and another can be picked. A [faint] part leaves the rest in sight. */
export function MonthStacks({ label, months, parts, line, picked, onPick, asTable }: { label: string; months: string[]; parts: (Omit<Part, 'cents'> & { cents: number[]; faint?: boolean })[]; line?: { cents: number; label: string }; picked: string | null; onPick: (month: string) => void; asTable: boolean }) {
  const totals = months.map((_, at) => parts.reduce((sum, { cents }) => sum + cents[at], 0))
  if (asTable) return <Figures label={label} of={t.chart.month} rows={months.map((month, at) => ({ key: month, name: monthName(month), cents: totals[at] })).toReversed()} />
  const data = months.map((month, at) => ({ month, total: totals[at], ...Object.fromEntries(parts.map(({ key, cents }) => [key, Math.max(0, cents[at])])) }))
  const tallest = Math.max(line?.cents ?? 0, ...totals)
  return (
    <ChartContainer config={Object.fromEntries(parts.map(({ key, name, color }) => [key, { label: name, color }]))} className={box}>
      <BarChart data={data} margin={{ left: 0, right: 0, top: 18, bottom: 0 }} barCategoryGap="12%" onClick={({ activeIndex }) => { const at = months[Number(activeIndex ?? NaN)]; if (at) onPick(at) }} className="[&_.recharts-surface]:cursor-pointer [&_.recharts-surface]:overflow-visible [&_g]:outline-none">
        <XAxis dataKey="month" {...axis} tickFormatter={shortMonth} interval="equidistantPreserveStart" minTickGap={2} />
        <YAxis hide domain={[0, Math.max(1, tallest)]} />
        <ChartTooltip
          cursor={{ fill: 'var(--muted)' }}
          content={<ChartTooltipContent hideIndicator labelFormatter={(_, [first]) => <span className="flex justify-between gap-4"><span>{monthName(first.payload.month)}</span><span className="tabular-nums">{money(first.payload.total)}</span></span>} formatter={(value, series) => parts.length > 1 && Number(value) > 0 && <span className="flex flex-1 justify-between gap-4"><span className="text-muted-foreground">{parts.find(({ key }) => key === series)?.name}</span><span className="font-medium text-foreground tabular-nums">{money(Number(value))}</span></span>} />}
        />
        {parts.map(({ key, color, faint }, part) => (
          <Bar key={key} dataKey={key} stackId="all" maxBarSize={44} isAnimationActive={false}>
            {months.map((month, at) => <Cell key={month} fill={color} fillOpacity={faint ? 0.2 : picked === null || month === picked ? 1 : 0.5} radius={(parts.slice(part + 1).some(({ cents }) => cents[at] > 0) ? 0 : [4, 4, 0, 0]) as never} />)}
          </Bar>
        ))}
        {line && line.cents > 0 && <ReferenceLine y={line.cents} stroke="var(--foreground)" strokeOpacity={0.6} strokeDasharray="4 4" label={{ value: line.label, position: 'insideBottomRight', fill: 'var(--foreground)', fontSize: 12 }} />}
      </BarChart>
    </ChartContainer>
  )
}

type Drawn = { x?: number; y?: number; width?: number; height?: number; index?: number }

/** What was spent each month inside what came in, with a [line] to measure it by, or a mark on each at what it was before; one can be picked. */
export function MoneyMonths({ months, line = 0, beforeLabel, picked, onPick, asTable }: { months: { month: string; spentCents: number; incomeCents: number; savedCents: number; beforeCents: number | null }[]; line?: number; beforeLabel?: string; picked: string | null; onPick: (month: string) => void; asTable: boolean }) {
  const { spent, income, saved } = t.analysis
  if (asTable) return <Figures label={spent} of={t.chart.month} also={[income, saved]} rows={months.map(({ month, spentCents, incomeCents, savedCents }) => ({ key: month, name: monthName(month), cents: spentCents, also: [incomeCents, savedCents] })).toReversed()} />
  const most = Math.max(1, line, ...months.flatMap(({ spentCents, incomeCents, beforeCents }) => [spentCents, incomeCents, beforeCents ?? 0]))
  const data = months.map((one) => ({ ...one, spent: Math.max(0, one.spentCents), income: Math.max(0, one.incomeCents) }))
  const lit = (month: string) => (picked === null || month === picked ? 1 : 0.5)
  return (
    <ChartContainer config={{ spent: { label: spent }, income: { label: income } }} className={box}>
      <BarChart data={data} margin={{ left: 0, right: 0, top: 4, bottom: 0 }} barCategoryGap="10%" onClick={({ activeIndex }) => { const at = months[Number(activeIndex ?? NaN)]; if (at) onPick(at.month) }} className="[&_.recharts-surface]:cursor-pointer [&_.recharts-surface]:overflow-visible [&_g]:outline-none">
        <XAxis dataKey="month" {...axis} tickFormatter={shortMonth} interval="equidistantPreserveStart" minTickGap={2} />
        {/* A second axis lays one bar over the other. */}
        <XAxis xAxisId="over" dataKey="month" hide />
        <YAxis hide domain={[0, most]} />
        <ChartTooltip
          cursor={{ fill: 'var(--muted)' }}
          content={<ChartTooltipContent hideIndicator labelFormatter={(_, [first]) => monthName(first.payload.month)} formatter={(_, series, { payload }) => (
            <span className="grid flex-1 gap-1">
              {(series === 'income' ? [[income, payload.incomeCents]] : [[spent, payload.spentCents], [saved, payload.savedCents], ...(beforeLabel && payload.beforeCents !== null ? [[beforeLabel, payload.beforeCents]] : [])]).map(([name, cents]) => (
                <span key={name} className="flex justify-between gap-4"><span className="text-muted-foreground">{name}</span><span className="font-medium text-foreground tabular-nums">{money(cents)}</span></span>
              ))}
            </span>
          )} />}
        />
        <Bar dataKey="income" maxBarSize={72} radius={[5, 5, 0, 0]} isAnimationActive={false}>{months.map(({ month }) => <Cell key={month} fill="var(--chart-3)" fillOpacity={0.45 * lit(month)} />)}</Bar>
        <Bar
          xAxisId="over" dataKey="spent" maxBarSize={72} isAnimationActive={false}
          shape={({ x = 0, y = 0, width = 0, height = 0, index = 0 }: Drawn) => {
            const { month, beforeCents } = months[index]
            // The foot of the bars is where one of nothing would be.
            const mark = beforeCents !== null && beforeCents > 0 ? y + height - (data[index].spent > 0 ? (beforeCents / data[index].spent) * height : 0) : null
            return (
              <g>
                <Rectangle x={x + width * 0.17} y={y} width={width * 0.66} height={height} radius={[4, 4, 0, 0]} fill="var(--chart-4)" fillOpacity={lit(month)} />
                {mark !== null && <line x1={x + width * 0.08} x2={x + width * 0.92} y1={mark} y2={mark} stroke="var(--foreground)" strokeWidth={2} />}
              </g>
            )
          }}
        />
        {line > 0 && <ReferenceLine y={line} stroke="var(--foreground)" strokeOpacity={0.6} strokeDasharray="4 4" />}
      </BarChart>
    </ChartContainer>
  )
}

export type Step = { key: string; name: string; color: string; icon: LucideIcon; cents: number }

/** How one figure became another: a step up or down for each thing that made the difference. The two ends fade at the foot, because they do not start from nothing. */
export function Steps({ label, of, from, to, steps, onOpen, asTable }: { label: string; of: string; from: { name: string; cents: number }; to: { name: string; cents: number }; steps: Step[]; onOpen: (key: string) => void; asTable: boolean }) {
  const id = useId()
  if (asTable) return <Figures label={label} of={of} rows={steps} />
  const levelAfter = (count: number) => steps.slice(0, count).reduce((level, { cents }) => level + cents, from.cents)
  const moved = steps.map((step, at) => ({ ...step, start: levelAfter(at), end: levelAfter(at + 1) }))
  const levels = [from.cents, to.cents, ...moved.map(({ end }) => end)]
  const [low, high] = [Math.min(...levels), Math.max(...levels)]
  const foot = low > 0 ? Math.max(0, low - (high - low || high) * 0.35) : low
  const data = [
    { key: 'from', name: from.name, cents: from.cents, span: [foot, from.cents] },
    ...moved.map(({ key, name, cents, start, end }) => ({ key, name, cents, span: [Math.min(start, end), Math.max(start, end)] })),
    { key: 'to', name: to.name, cents: to.cents, span: [foot, to.cents] },
  ]
  const isEnd = (at: number) => at === 0 || at === data.length - 1
  const gap = 0.12
  return (
    <ChartContainer config={{ span: { label } }} className={box}>
      <BarChart data={data} margin={{ left: 0, right: 0, top: 22, bottom: 0 }} barCategoryGap={`${gap * 100}%`} accessibilityLayer={false} onClick={({ activeIndex }) => { const at = Number(activeIndex ?? NaN); if (data[at] && !isEnd(at)) onOpen(data[at].key) }} className="[&_g]:outline-none">
        <defs>
          {[['from', 'var(--chart-2)'], ['to', 'var(--chart-4)']].map(([end, color]) => (
            <linearGradient key={end} id={`${id}-${end}`} x1="0" y1="0" x2="0" y2="1"><stop offset="60%" stopColor={color} /><stop offset="100%" stopColor={color} stopOpacity={0} /></linearGradient>
          ))}
        </defs>
        <XAxis
          dataKey="key" tickLine={false} axisLine={false} height={48} interval={0}
          tick={({ x, y, index, width, visibleTicksCount }) => {
            const step = moved[index - 1]
            const room = Number(width) / visibleTicksCount
            return (
              <foreignObject x={Number(x) - room / 2} y={Number(y)} width={room} height={44}>
                <span className="flex flex-col items-center gap-1 px-0.5 text-foreground">{isEnd(index) ? <span className="line-clamp-2 text-center leading-tight font-medium">{data[index].name}</span> : <><IconTile icon={step.icon} color={step.color} /><span className="max-w-full truncate" title={step.name}>{step.name}</span></>}</span>
              </foreignObject>
            )
          }}
        />
        <YAxis hide domain={[foot, high]} />
        <ChartTooltip cursor={{ fill: 'var(--muted)' }} content={<ChartTooltipContent hideIndicator labelFormatter={(_, [first]) => first.payload.name} formatter={(_, __, { payload }) => <Amount cents={payload.cents} signed={payload.key !== 'from' && payload.key !== 'to'} className="font-medium text-foreground tabular-nums" />} />} />
        <Bar
          dataKey="span" isAnimationActive={false}
          shape={({ x = 0, y = 0, width = 0, height = 0, index = 0 }: Drawn) => {
            const { key, cents } = data[index]
            const end = isEnd(index)
            const tall = Math.max(3, height)
            const leaves = end || cents > 0 ? y : y + height
            return (
              <g className={end ? undefined : 'cursor-pointer'}>
                <Rectangle x={x} y={y} width={width} height={tall} radius={end ? [5, 5, 0, 0] : 4} fill={end ? `url(#${id}-${key})` : cents > 0 ? 'var(--chart-4)' : 'var(--chart-3)'} />
                {index < data.length - 1 && <line x1={x + width} x2={x + width * (1 + (2 * gap) / (1 - 2 * gap))} y1={leaves} y2={leaves} stroke="var(--muted-foreground)" strokeOpacity={0.6} />}
                <text x={x + width / 2} y={y - 7} textAnchor="middle" className={cn('text-xs font-medium tabular-nums', end ? 'fill-foreground' : cents > 0 ? 'fill-expense' : 'fill-income')}>{end ? money(cents) : `${cents > 0 ? '+' : '−'}${euros(Math.abs(cents))} €`}</text>
              </g>
            )
          }}
        />
      </BarChart>
    </ChartContainer>
  )
}

/** Figures over the same [points], the first one filled and the other, which it is measured by, dashed; each as far as it goes. With [fit] the axis starts where they do and not from nothing; [bare], only their shape is told, and how far they go. */
export function Lines({ of, points, ticks, series, fit, bare, onPick, asTable }: { of: string; points: string[]; /** What some of the points are called under them. */ ticks: Record<number, string>; series: { name: string; color: string; cents: number[] }[]; fit?: boolean; bare?: boolean; onPick?: (at: number) => void; asTable: boolean }) {
  const [main, ...others] = series
  if (asTable) return <Figures label={main.name} of={of} also={others.map(({ name }) => name)} rows={points.slice(0, main.cents.length).map((name, at) => ({ key: name, name, cents: main.cents[at], also: others.map(({ cents }) => cents[at] ?? null) })).toReversed()} />
  const data = points.map((_, at) => ({ at, ...Object.fromEntries(series.map(({ cents }, line) => [`s${line}`, cents[at]])) }))
  const end = main.cents.length - 1
  return (
    <ChartContainer config={Object.fromEntries(series.map(({ name, color }, line) => [`s${line}`, { label: name, color }]))} className={box}>
      <AreaChart data={data} margin={bare ? { left: 8, right: 10, top: 8, bottom: 0 } : { ...margin, top: 10 }} onClick={({ activeIndex }) => { const at = Number(activeIndex ?? NaN); if (points[at] !== undefined) onPick?.(at) }} className={cn(onPick && '[&_.recharts-surface]:cursor-pointer')}>
        {bare ? <ReferenceLine y={0} stroke="var(--border)" /> : <CartesianGrid vertical={false} />}
        {bare && end >= 0 && <ReferenceLine x={end} stroke="var(--border)" />}
        <XAxis dataKey="at" type="number" domain={[0, Math.max(1, points.length - 1)]} ticks={Object.keys(ticks).map(Number)} {...axis} tickFormatter={(at: number) => ticks[at] ?? ''} interval="equidistantPreserveStart" minTickGap={4} />
        <YAxis {...axis} hide={bare} width={52} tickFormatter={euros} tickCount={4} domain={fit ? ['auto', 'auto'] : [(least: number) => Math.min(0, least), 'auto']} />
        <ChartTooltip cursor={{ stroke: 'var(--muted-foreground)', strokeWidth: 1 }} content={<ChartTooltipContent hideIndicator labelFormatter={(_, [first]) => points[first.payload.at]} formatter={(value, name) => <span className="flex flex-1 justify-between gap-4"><span className="text-muted-foreground">{series[Number(String(name).slice(1))]?.name}</span><span className="font-medium text-foreground tabular-nums">{money(Number(value))}</span></span>} />} />
        {others.map(({ color }, line) => <Area key={line} dataKey={`s${line + 1}`} type="linear" stroke={color} strokeWidth={2} strokeDasharray="5 5" fill="none" isAnimationActive={false} />)}
        <Area dataKey="s0" type="linear" stroke={main.color} strokeWidth={bare ? 2.5 : 2} fill={main.color} fillOpacity={0.12} isAnimationActive={false} />
        {end >= 0 && <ReferenceDot x={end} y={main.cents[end]} r={4} fill={main.color} stroke="var(--card)" strokeWidth={2} />}
      </AreaChart>
    </ChartContainer>
  )
}

/** Something that will move an account in [at] days, and what it leaves in it. */
export type Coming = { key: string; at: number; name: string; cents: number | null; leftCents: number; approximate: boolean; icon: LucideIcon; color: string }

const TILE = 22
const dateAt = (at: number) => isoDate(addDays(parseISO(todayDate()), at))
const comingCents = ({ cents, approximate }: Coming) => (cents === null ? t.budget.noAmount : `${approximate ? '~' : ''}${money(cents, true)}`)

/** Where the tile of each day's things to come goes, on the line; those of today have none, as the day's own dot is there. */
function usePacks(coming: Coming[]) {
  const [x, y] = [useXAxisScale(), useYAxisScale()]
  if (!x || !y) return []
  return packed(coming.filter(({ at }) => at > 0).map((one) => ({
    of: one, weight: Math.abs(one.cents ?? 0), x: Number(x(one.at)), y: Number(y(coming.findLast(({ at }) => at === one.at)!.leftCents)),
  })), TILE + 4)
}

/** A tile for what is to come, with how many when there are more, and the name of those that change the most. */
function Marks({ now, coming }: { now: number; coming: Coming[] }) {
  const [area, x, y] = [usePlotArea(), useXAxisScale(), useYAxisScale()]
  const packs = usePacks(coming)
  if (!area || !x || !y) return null
  type Box = [left: number, top: number, width: number, height: number]
  const high = 32
  // Neither another tile nor the line can go under a name.
  const taken: Box[] = packs.map(({ x, y, all }) => (all.length > 1 ? [x - TILE / 2, y - TILE, TILE * 1.5, TILE * 1.5] : [x - TILE / 2, y - TILE / 2, TILE, TILE]))
  coming.forEach(({ at, leftCents }, index) => {
    const before = coming[index - 1] ?? { at: 0, leftCents: now }
    const [from, to, over, under] = [Number(x(before.at)), Number(x(at)), Number(y(before.leftCents)), Number(y(leftCents))]
    taken.push([from, over, to - from, 1], [to, Math.min(over, under), 1, Math.abs(over - under)])
  })
  const free = ([left, top, width, height]: Box) => left > Number(x(0)) + 4 && left + width < area.x + area.width + 20 && top > area.y - 8
    && taken.every(([l, u, w, h]) => left + width <= l || l + w <= left || top + height <= u || u + h <= top)
  // Beside it, where the line has just come from another height, or over what follows.
  const labels = packs.slice(0, 3).flatMap((pack) => {
    const wide = Math.min(120, 8 + 6.8 * Math.max(pack.of.name.length, comingCents(pack.of).length))
    const box = [wide, 80].flatMap((width): Box[] => [[pack.x - TILE / 2 - 6 - width, pack.y - high / 2, width, high], [pack.x - TILE / 2, pack.y - high - TILE / 2 - 3, width, high]]).find(free)
    if (!box) return []
    taken.push(box)
    return [{ pack, box, end: box[1] > pack.y - high }]
  })
  return (
    <g className="pointer-events-none">
      {packs.map(({ x, y, of: { key, icon: Icon, color }, all }) => (
        <foreignObject key={key} x={x - TILE / 2 - 3} y={y - TILE / 2 - 7} width={TILE + 14} height={TILE + 14}>
          <span className={cn('relative mt-1 flex size-7 items-center justify-center rounded-lg border-3 border-card', color.startsWith('var(') ? 'text-background' : 'text-white')} style={{ background: color }}>
            <Icon className="size-3" strokeWidth={2.25} />
            {all.length > 1 && <span className="absolute -top-2 -right-2 flex h-4 min-w-4 items-center justify-center rounded-full bg-foreground px-1 text-[10px] font-semibold text-background tabular-nums">{all.length}</span>}
          </span>
        </foreignObject>
      ))}
      {labels.map(({ pack: { of }, box: [left, top, wide], end }) => (
        <foreignObject key={of.key} x={left} y={top} width={wide} height={high}>
          <span className={cn('flex h-full flex-col justify-center text-xs leading-tight tabular-nums', end && 'text-right')}>
            <span className="truncate font-medium">{of.name}</span>
            <span className={(of.cents ?? 0) > 0 ? 'text-income' : 'text-muted-foreground'}>{comingCents(of)}</span>
          </span>
        </foreignObject>
      ))}
    </g>
  )
}

/** What there was that day or, from today, what is to come on it, with all that its tile stands for, and what will be left. */
function DayTold({ at, past, next, coming }: { at: number; past: number[]; next: number[]; coming: Coming[] }) {
  const pack = usePacks(coming).find(({ all }) => all.some((one) => one.at === at))
  const told = pack ? coming.filter((one) => pack.all.includes(one)) : coming.filter((one) => one.at === at)
  return (
    <span className="grid gap-1 tabular-nums">
      <span className="font-medium">{at === 0 ? t.trip.today : dayMonth(dateAt(at))}</span>
      {at <= 0 && <span className="flex justify-between gap-6 font-normal"><span className="text-muted-foreground">{t.home.balance}</span>{money(past[past.length - 1 + at])}</span>}
      {told.map((one) => <span key={one.key} className="flex justify-between gap-6 font-normal"><span>{one.name}{one.at !== at && <span className="text-muted-foreground"> · {dayMonth(dateAt(one.at))}</span>}</span><span className={(one.cents ?? 0) > 0 ? 'text-income' : undefined}>{comingCents(one)}</span></span>)}
      {(at > 0 || told.length > 0) && <span className="flex justify-between gap-6 font-normal"><span className="text-muted-foreground">{t.home.left}</span>{money(next[at])}</span>}
    </span>
  )
}

/** An account day by day up to today, the last of the [past], and then only as what is known will leave it. */
export function Ahead({ past, days, coming, asTable }: { past: number[]; days: number; coming: Coming[]; asTable: boolean }) {
  if (asTable) return <Figures label={t.home.left} of={t.field.date} change={t.field.amount} rows={coming.map((one) => ({ key: one.key, name: `${dayMonth(dateAt(one.at))} · ${one.name}${one.cents === null ? ` (${t.budget.noAmount})` : ''}`, cents: one.leftCents, change: one.cents }))} />
  const now = past[past.length - 1]
  const next = Array.from({ length: days + 1 }, (_, day) => coming.findLast(({ at }) => at <= day)?.leftCents ?? now)
  const [least, most] = [Math.min(...past, ...next), Math.max(...past, ...next)]
  // Little against a lot would be a flat line, so the axis starts not far under the least.
  const floor = least < 0 ? least : Math.max(0, least - (most - least) * 0.6)
  const data = [
    ...past.map((cents, day) => ({ at: day - past.length + 1, past: cents })),
    // Twice today: what is late comes out of it at once.
    { at: 0, next: now }, ...next.map((cents, day) => ({ at: day, next: cents })),
  ]
  return (
    <ChartContainer config={{ past: { label: t.home.balance, color: 'var(--chart-1)' }, next: { label: t.home.left, color: 'var(--chart-1)' } }} className={cn(box, '[&_.recharts-surface]:overflow-visible')}>
      <AreaChart data={data} margin={{ left: 22, right: 22, top: 0, bottom: 0 }}>
        <XAxis dataKey="at" type="number" domain={[1 - past.length, days]} ticks={[1 - past.length, -15, 0, 15, days]} interval={0} {...axis} tickFormatter={(at: number) => (at === 0 ? t.recurring.today : dayMonth(dateAt(at)))} />
        <YAxis hide type="number" domain={[floor, Math.max(most, floor + 1)]} padding={{ top: 42, bottom: 14 }} allowDataOverflow />
        {least < 0 && <ReferenceLine y={0} stroke="var(--border)" />}
        <ReferenceLine x={0} stroke="var(--border)" />
        <ChartTooltip isAnimationActive={false} cursor={{ stroke: 'var(--muted-foreground)', strokeWidth: 1 }} content={<ChartTooltipContent hideIndicator labelFormatter={(_, [first]) => first && <DayTold at={first.payload.at} past={past} next={next} coming={coming} />} formatter={() => null} />} />
        <Area dataKey="past" type="stepAfter" baseValue={floor} stroke="var(--chart-1)" strokeWidth={2} fill="var(--chart-1)" fillOpacity={0.12} activeDot={false} isAnimationActive={false} />
        <Area dataKey="next" type="stepAfter" stroke="var(--chart-1)" strokeWidth={2} strokeDasharray="5 5" fill="none" activeDot={false} isAnimationActive={false} />
        <ReferenceDot x={0} y={now} r={4.5} fill="var(--chart-1)" stroke="var(--card)" strokeWidth={2} />
        {/* Over the lines and the pointer's, which Recharts draws last. */}
        <ZIndexLayer zIndex={1150}><Marks now={now} coming={coming} /></ZIndexLayer>
      </AreaChart>
    </ChartContainer>
  )
}

/** Told over it by its [note], or else by its figure. */
export type ValueColumn = { key: string; label: string; name: string; cents: number; note?: string; strong: boolean }

/** A figure for each of some things side by side, each told over its column; those below nothing hang from it. */
export function ValueColumns({ label, of, columns, color, onPick, asTable }: { label: string; of: string; columns: ValueColumn[]; color: string; onPick?: (key: string) => void; asTable: boolean }) {
  if (asTable) return <Figures label={label} of={of} rows={columns} />
  const data = columns.map((column) => ({ ...column, told: column.note ?? money(column.cents) }))
  return (
    <ChartContainer config={{ cents: { label } }} className={box}>
      <BarChart data={data} margin={{ left: 0, right: 0, top: 20, bottom: columns.some(({ cents }) => cents < 0) ? 18 : 0 }} barCategoryGap="16%" onClick={({ activeIndex }) => { const at = columns[Number(activeIndex ?? NaN)]; if (at) onPick?.(at.key) }} className={cn('[&_g]:outline-none', onPick && '[&_.recharts-surface]:cursor-pointer')}>
        <XAxis dataKey="key" {...axis} tickFormatter={(key: string) => columns.find((one) => one.key === key)?.label ?? ''} interval="equidistantPreserveStart" minTickGap={2} />
        <YAxis hide />
        <ChartTooltip cursor={{ fill: 'var(--muted)' }} content={<ChartTooltipContent hideIndicator labelFormatter={(_, [first]) => first.payload.name} formatter={(value) => <Amount cents={Number(value)} className="font-medium text-foreground tabular-nums" />} />} />
        <ReferenceLine y={0} stroke="var(--border)" />
        <Bar dataKey="cents" radius={[4, 4, 0, 0]} maxBarSize={72} isAnimationActive={false}>
          <LabelList dataKey="told" position="top" className="fill-foreground text-xs tabular-nums" />
          {columns.map(({ key, cents, strong }) => <Cell key={key} fill={cents < 0 ? 'var(--chart-4)' : color} fillOpacity={strong ? 1 : 0.55} />)}
        </Bar>
      </BarChart>
    </ChartContainer>
  )
}

/** How much more or less one thing of a list came to, from the middle, beside the one that changed the [most]. */
export const DifferenceBar = ({ cents, most }: { cents: number; most: number }) => (
  <ChartContainer config={{}} className="aspect-auto h-5 w-full">
    <BarChart layout="vertical" data={[{ cents }]} margin={{ left: 0, right: 0, top: 0, bottom: 0 }} barSize={16} accessibilityLayer={false}>
      <XAxis type="number" hide domain={[-Math.max(1, most), Math.max(1, most)]} />
      <YAxis type="category" hide />
      <Bar dataKey="cents" radius={[0, 4, 4, 0]} minPointSize={2} fill={cents > 0 ? 'var(--chart-4)' : 'var(--chart-3)'} isAnimationActive={false} />
      <ReferenceLine x={0} stroke="var(--border)" />
    </BarChart>
  </ChartContainer>
)

/** What each of a few things is of them all, in a ring around the one thing to tell of it. */
export function Ring({ parts, children }: { parts: Part[]; children: ReactNode }) {
  const shown = parts.filter(({ cents }) => cents > 0)
  const whole = shown.reduce((sum, { cents }) => sum + cents, 0)
  return (
    <div className="relative size-34 shrink-0 @md:size-44">
      <ChartContainer config={{}} className="aspect-auto size-full [&_*]:outline-none">
        <PieChart margin={{ left: 0, right: 0, top: 0, bottom: 0 }}>
          <ChartTooltip wrapperStyle={{ zIndex: 1 }} content={<ChartTooltipContent hideLabel hideIndicator formatter={(value, name) => <Told name={name} cents={Number(value)} note={t.chart.partOf(percent(Math.round((Number(value) / whole) * 100) * 100))} />} />} />
          {/* Short of the box: right at its edge, the smooth rim is cut off and looks jagged. */}
          <Pie data={shown.map(({ name, cents, color }) => ({ name, value: cents, fill: color }))} dataKey="value" nameKey="name" innerRadius="69%" outerRadius="98%" startAngle={90} endAngle={-270} paddingAngle={shown.length > 1 ? 3 : 0} cornerRadius={4} stroke="none" isAnimationActive={false} />
        </PieChart>
      </ChartContainer>
      <div className="pointer-events-none absolute inset-0 grid place-content-center text-center">{children}</div>
    </div>
  )
}

const Told = ({ name, cents, note }: { name: ReactNode; cents: number; note?: string }) => (
  <span className="grid flex-1 gap-0.5"><span className="flex justify-between gap-6"><span>{name}</span><span className="font-medium tabular-nums">{money(cents)}</span></span>{note && <span className="text-muted-foreground">{note}</span>}</span>
)

/** One of the things money goes through: where it starts, where it ends or in the [middle], which says where its name goes. */
export type FlowNode = { key: string; name: string; color: string; side: 'start' | 'middle' | 'end'; opens?: boolean }
export type FlowLink = { from: string; to: string; cents: number }

/** Money from where it comes to where it goes, each stream as wide as what goes along it; those of the one pointed at stand out. */
export function Flow({ label, nodes, links, onOpen, asTable }: { label: string; nodes: FlowNode[]; links: FlowLink[]; onOpen: (key: string) => void; asTable: boolean }) {
  const id = useId()
  const [over, setOver] = useState<string | null>(null)
  const nameOf = (key: string) => nodes.find((node) => node.key === key)!.name
  if (asTable) return <Figures label={label} of={t.analysis.flow.stream} rows={links.map(({ from, to, cents }) => ({ key: `${from}>${to}`, name: `${nameOf(from)} → ${nameOf(to)}`, cents }))} />
  const at = new Map(nodes.map(({ key }, index) => [key, index]))
  const Node = ({ x, y, width, height, index, payload }: SankeyNodeProps) => {
    const { key, name, color, side, opens } = nodes[index]
    const figure = money(payload.value)
    // One in the middle has it on what goes into it, which is a single stream, and not on those that part from it.
    const before = side !== 'end'
    const open = opens ? () => onOpen(key) : undefined
    return (
      <Layer
        {...(open && { role: 'button', tabIndex: 0, 'aria-label': `${name}, ${figure}`, onClick: open, onKeyDown: (event: React.KeyboardEvent) => { if (event.key === 'Enter') open() } })}
        className={cn(open && 'cursor-pointer outline-none [&:focus-visible_text]:underline [&:hover_text]:underline')}
        onMouseEnter={() => setOver(key)} onMouseLeave={() => setOver(null)}
      >
        <Rectangle x={x} y={y} width={width} height={Math.max(2, height)} radius={3} fill={color} />
        {/* Its ground keeps it clear over the streams. */}
        <text x={before ? x - 8 : x + width + 8} y={y + height / 2} dominantBaseline="central" textAnchor={before ? 'end' : 'start'} stroke="var(--card)" strokeWidth={side === 'middle' ? 4 : 0} strokeLinejoin="round" paintOrder="stroke" className="fill-foreground text-[13px]">
          <tspan>{name.length > 18 ? `${name.slice(0, 17)}…` : name}</tspan><tspan dx={7} className="fill-muted-foreground tabular-nums">{figure}</tspan>
        </text>
      </Layer>
    )
  }
  const Link = ({ sourceX, targetX, sourceY, targetY, sourceControlX, targetControlX, linkWidth, index }: SankeyLinkProps) => {
    const { from, to } = links[index]
    const lit = over === null || over === from || over === to
    return (
      <g>
        <linearGradient id={`${id}${index}`} gradientUnits="userSpaceOnUse" x1={sourceX} x2={targetX}><stop offset="0%" stopColor={nodes[at.get(from)!].color} /><stop offset="100%" stopColor={nodes[at.get(to)!].color} /></linearGradient>
        <path d={`M${sourceX},${sourceY}C${sourceControlX},${sourceY} ${targetControlX},${targetY} ${targetX},${targetY}`} fill="none" stroke={`url(#${id}${index})`} strokeWidth={Math.max(1, linkWidth)} strokeOpacity={lit ? (over === null ? 0.38 : 0.6) : 0.1} className="transition-[stroke-opacity] hover:[stroke-opacity:0.65] motion-reduce:transition-none" />
      </g>
    )
  }
  return (
    <div className="min-w-0 flex-1 overflow-x-auto">
      <ChartContainer config={{}} className="aspect-auto h-full min-w-[56rem]">
        <Sankey data={{ nodes: nodes.map(({ name }) => ({ name })), links: links.map(({ from, to, cents }) => ({ source: at.get(from)!, target: at.get(to)!, value: cents })) }} node={Node} link={Link} nodeWidth={10} nodePadding={20} linkCurvature={0.5} sort={false} align="left" margin={{ left: 190, right: 210, top: 10, bottom: 10 }}>
          <ChartTooltip content={<ChartTooltipContent hideLabel hideIndicator formatter={(value, name) => <Told name={String(name).replace(' - ', ' → ')} cents={Number(value)} />} />} />
        </Sankey>
      </ChartContainer>
    </div>
  )
}
