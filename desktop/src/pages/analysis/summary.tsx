import { Amount, IconTile, Meter } from '@/components/cells'
import { MoneyMonths, Ring } from '@/components/charts'
import { cn } from '@/lib/utils'
import { t } from '@/strings'
import { Biggest, Changed, Pace, Where, Worth } from './lists'
import { Away, Card, fixedOf, KIND_ORDER, kindOf, KINDS, Legend, share, type Shown } from './parts'

/** The page at a glance: what was spent, on what, what changed and what is left, each opening the tab that goes further. */
export function Summary(shown: Shown) {
  const { onTab } = shown
  return (
    <>
      <Spent {...shown} />
      <div className="grid grid-cols-1 gap-3 @2xl:grid-cols-2 @5xl:grid-cols-3">
        <Pace {...shown} height="min-h-40 flex-1" />
        <Where {...shown} />
        <Changed {...shown} />
        <Kinds {...shown} />
        <Biggest {...shown} />
        <Worth {...shown} height="min-h-40 flex-1" onOpen={() => onTab('saving')} />
      </div>
    </>
  )
}

/** How much of it was already decided, around the rest. */
function Kinds({ view, onTab }: Shown) {
  const part = fixedOf(view)
  return (
    <Card title={t.analysis.tabs.kinds} note={part === null ? undefined : t.analysis.decided(part)} onOpen={() => onTab('kinds')}>
      <div className="@container flex flex-1">
        <div className="flex min-w-0 flex-1 items-center gap-5 pt-3 @md:gap-7">
          <Ring parts={KIND_ORDER.map((kind) => ({ key: kind, ...KINDS[kind], cents: kindOf(view, kind).cents }))}>
            {/* The number is what is in the middle, and its word hangs from it. */}
            {part !== null && <span className="relative text-2xl leading-none font-semibold tabular-nums @md:text-3xl">{part}<span className="absolute inset-x-0 top-full mt-1 text-xs font-normal text-muted-foreground">{t.analysis.fixed}</span></span>}
          </Ring>
          <ul className="grid min-w-0 flex-1 gap-3 tabular-nums">
            {KIND_ORDER.map((kind) => {
              const { name, color, icon } = KINDS[kind]
              const { cents } = kindOf(view, kind)
              return (
                <li key={kind} className={cn('flex items-center gap-2.5', cents === 0 && 'opacity-50')}>
                  <IconTile icon={icon} color={color} />
                  <span className="grid min-w-0 flex-1 gap-1">
                    {/* Without room for both, every figure goes under its name. */}
                    <span className="flex flex-col justify-between gap-x-3 leading-tight @sm:flex-row @sm:items-baseline"><span className="truncate">{name}</span><Amount cents={cents} className="font-medium" /></span>
                    <Meter basisPoints={(Math.max(0, cents) / Math.max(1, view.spentCents)) * 10_000} color={color} className="h-1.5 flex-none" />
                  </span>
                </li>
              )
            })}
          </ul>
        </div>
      </div>
    </Card>
  )
}

function Spent({ view, yearly, lit, against, accountId, onMonth }: Shown) {
  const { spentCents, incomeCents, before, months, averageCents, running } = view
  const saved = incomeCents - spentCents
  const measured = !yearly && before && before.months > 1
  const figure = (label: string, value: React.ReactNode, note?: string) => (
    <div><p className="text-xs text-muted-foreground">{label}</p><p className="text-base leading-snug font-semibold whitespace-nowrap">{value}</p>{note && <p className="text-xs text-muted-foreground">{note}</p>}</div>
  )
  return (
    <section className="grid gap-x-7 gap-y-4 rounded-xl border bg-card p-4 @3xl:grid-cols-[17rem_minmax(0,1fr)]">
      <div className="flex flex-col tabular-nums">
        <p className="text-muted-foreground">{t.analysis.spent}</p>
        <Amount cents={spentCents} className="text-4xl leading-tight font-semibold tracking-tight whitespace-nowrap" />
        {before && against && <Away difference={spentCents - before.spentCents} than={running ? t.analysis.sameDay(against.than) : against.than} />}
        <div className="mt-auto flex gap-7 pt-4">
          {figure(t.analysis.income, <Amount cents={incomeCents} className={cn(incomeCents > 0 && 'text-income')} signed />)}
          {accountId === null
            ? figure(t.analysis.saved, <Amount cents={saved} />, incomeCents > 0 && saved > 0 ? t.analysis.ofIncome(share((saved / incomeCents) * 10_000)) : undefined)
            : figure(t.analysis.ofAll, share(view.shareBasisPoints))}
        </div>
      </div>
      <Charted
        keys={[{ name: t.analysis.spent, color: 'var(--chart-4)' }, { name: t.analysis.income, color: 'var(--chart-3)' }, ...(measured ? [{ name: t.analysis.average, color: 'var(--foreground)', line: 'dashed' as const }] : yearly && before && against ? [{ name: against.name, color: 'var(--foreground)', line: 'solid' as const }] : [])]}
      >
        <MoneyMonths months={months} line={measured ? averageCents : 0} beforeLabel={against?.name} picked={lit} onPick={onMonth} asTable={false} />
      </Charted>
    </section>
  )
}

const Charted = ({ keys, children }: { keys: React.ComponentProps<typeof Legend>['keys']; children: React.ReactNode }) => (
  <div className="flex h-44 min-w-0 flex-col gap-2"><Legend keys={keys} /><div className="flex min-h-0 flex-1">{children}</div></div>
)
