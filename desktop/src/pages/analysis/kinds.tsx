import { useMemo } from 'react'
import { Amount, IconTile, NO_COLOR } from '@/components/cells'
import { Flow, MonthStacks, ValueColumns } from '@/components/charts'
import { money, weekDay } from '@/lib/format'
import { iconOf } from '@/lib/icons'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { titleOf } from '@/pages/movements/columns'
import { t } from '@/strings'
import { flowOf } from './flow'
import { Away, Card, Figure, fixedOf, KIND_ORDER, kindOf, KINDS, Line, Named, nameOf, Nothing, OwnBar, share, type Shown } from './parts'

/** What repeats and what does not: each kind by itself, the way the money takes through them, month by month, and what is in the two that are always there. */
export function KindsTab({ ledger, view, lit, against, accountId, onMonth, onTab, onMovements }: Shown) {
  const months = view.months.map(({ month }) => month)
  const part = fixedOf(view)
  const top = view.weekdays.indexOf(Math.max(...view.weekdays))
  const flow = useMemo(() => flowOf(view, accountId === null ? t.analysis.flow.kept : t.analysis.flow.keptHere), [view, accountId])
  const dearest = Math.max(1, ...view.recurring.map(({ cents }) => cents))
  const open = (key: string) => {
    const income = view.income.find((row) => `income:${row.key}` === key)
    if (income) onMovements({ key: income.key, title: nameOf(income), income: true })
    else onTab('categories', key)
  }
  return (
    <>
      <div className="grid grid-cols-1 gap-3 @xl:grid-cols-2 @5xl:grid-cols-4">
        {KIND_ORDER.map((kind) => {
          const { cents, beforeCents, averageCents, months: each } = kindOf(view, kind)
          const { name, color, icon } = KINDS[kind]
          const weight = (cents / Math.max(1, view.spentCents)) * 10_000
          return (
            <section key={kind} className="flex min-w-0 flex-col rounded-xl border p-4 tabular-nums" style={{ background: `color-mix(in oklab, ${color} 11%, var(--card))`, borderColor: `color-mix(in oklab, ${color} 28%, var(--card))` }}>
              <h2 className="flex items-center gap-2 font-semibold"><IconTile icon={icon} color={color} />{name}</h2>
              <p className="mt-2 flex items-baseline justify-between gap-2"><Amount cents={cents} className={cn('text-2xl leading-tight font-semibold tracking-tight', cents === 0 && 'opacity-50')} />{weight > 0 && weight <= 10_000 && <span className="font-medium">{share(weight)}</span>}</p>
              {beforeCents !== null && against && <Away difference={cents - beforeCents} than={view.running ? t.analysis.sameDay(against.than) : against.than} className="text-xs text-foreground/75" />}
              <div className="mt-auto flex h-28 pt-2"><MonthStacks label={name} months={months} parts={[{ key: kind, name, color, cents: each }]} line={{ cents: averageCents, label: '' }} picked={lit} onPick={onMonth} asTable={false} /></div>
              <p className="mt-1 text-xs text-foreground/75">{t.analysis.aMonth(money(averageCents))}</p>
            </section>
          )
        })}
      </div>
      <Card title={t.analysis.flow.title} note={t.analysis.flow.help} height="h-[27rem]" chart={(asTable) => (flow.links.length > 0 ? <Flow label={t.field.amount} {...flow} onOpen={open} asTable={asTable} /> : <Nothing>{t.analysis.nothingSpent}</Nothing>)} />
      <Card title={t.analysis.made} note={t.analysis.madeHelp} keys={KIND_ORDER.map((kind) => KINDS[kind])} height="h-60" chart={(asTable) => (
        <MonthStacks label={t.analysis.spent} months={months} parts={KIND_ORDER.map((kind) => ({ key: kind, ...KINDS[kind], cents: kindOf(view, kind).months }))} picked={lit} onPick={onMonth} asTable={asTable} />
      )} />
      <div className="grid grid-cols-1 gap-3 @4xl:grid-cols-2">
        <Card title={t.analysis.kinds.RECURRING} note={part === null ? undefined : t.analysis.decided(part)}>
          <div className="mt-2">
            {view.recurring.length === 0 && <Nothing>{t.analysis.noRecurring}</Nothing>}
            {view.recurring.map(({ templateId, movementId, cents }) => {
              const movement = ledger.movements.find(({ id }) => id === movementId)
              const { icon, color } = ledger.categoryOf.get(movement?.categoryId ?? null) ?? {}
              return <Line key={templateId} onOpen={() => go('recurring', templateId)}><Named className="w-40" mark={<IconTile icon={iconOf(icon)} color={color ?? NO_COLOR} />} name={movement ? titleOf(movement, ledger) : ''} /><OwnBar cents={cents} most={dearest} color={KINDS.RECURRING.color} /><Figure cents={cents} /></Line>
            })}
          </div>
        </Card>
        <Card title={t.analysis.week} note={view.weekdays[top] > 0 ? t.analysis.weekMost(t.analysis.weekdays[top]) : t.analysis.weekHelp} height="h-56" chart={(asTable) => (
          // 2024 began on a Monday.
          <ValueColumns label={t.analysis.spent} of={t.analysis.weekday} color={KINDS.VARIABLE.color} asTable={asTable} columns={view.weekdays.map((cents, at) => ({ key: String(at), label: weekDay(`2024-01-0${at + 1}`), name: t.analysis.weekdays[at], cents, strong: at === top }))} />
        )} />
      </div>
    </>
  )
}
