import type { MouseEvent, ReactNode } from 'react'
import { Amount, IconTile, NO_COLOR } from '@/components/cells'
import { Button } from '@/components/ui/button'
import type { GoalRow } from '@/data/api'
import { money, percent, shortDate } from '@/lib/format'
import { goalIconOf } from '@/lib/icons'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

export const GoalTile = ({ goal: { icon, color } }: { goal: GoalRow }) => <IconTile icon={goalIconOf(icon)} color={color ?? NO_COLOR} />

export const GoalName = ({ goal }: { goal: GoalRow }) => (
  <span className="flex min-w-0 items-center gap-2"><GoalTile goal={goal} /><span className="truncate font-medium" title={goal.name}>{goal.name}</span></span>
)

/** Whole, and never 100 % before it is there. */
const progressOf = ({ progressBasisPoints, reached }: GoalRow) => percent((reached ? Math.round : Math.floor)(progressBasisPoints / 100) * 100)

/** A goal in its colour, which fills it from the left as money is put aside: [head] names it, and [action] is what to do with it next. */
export function GoalFill({ goal, head, remaining, action, className }: { goal: GoalRow; head: ReactNode; /** Tells what is left too. */ remaining?: boolean; action?: ReactNode; className?: string }) {
  const { color, savedCents, targetCents, remainingCents, progressBasisPoints, targetDate, reached, overdue, monthlyCents, months, status } = goal
  const tint = (share: number) => `color-mix(in oklab, ${color ?? NO_COLOR} ${share}%, var(--card))`
  const filled = `${Math.min(100, Math.max(0, progressBasisPoints / 100))}%`
  const left = <Amount cents={remainingCents} className="font-medium text-foreground" />
  return (
    <div className={cn('flex flex-1 flex-col px-4 py-3 tabular-nums', className)} style={{ background: `linear-gradient(90deg, ${tint(38)} ${filled}, ${tint(14)} ${filled})` }}>
      <div className="flex min-h-6 items-center justify-between gap-3">
        {head}
        {/* Makes room for the card's menu while it shows. */}
        {targetDate && <span className={cn('shrink-0 transition-[padding] group-focus-within:pr-7 group-hover:pr-7 group-has-[[data-state=open]]:pr-7', overdue ? 'font-medium text-destructive' : 'text-foreground/75')} title={t.goal.date}>{shortDate(targetDate)}</span>}
      </div>
      <div className="mt-1.5 flex items-baseline justify-between gap-3">
        <p className="truncate"><Amount cents={savedCents} className="text-3xl leading-tight font-semibold tracking-tight" /> <span className="text-foreground/75">{t.goal.of(money(targetCents))}</span></p>
        <span className="shrink-0 text-lg font-semibold">{progressOf(goal)}</span>
      </div>
      <div className="mt-2.5 flex min-h-8 items-center justify-between gap-3">
        <p className="text-foreground/75">
          {status !== 'ACTIVE' ? t.goal.section[status]
            : reached ? <span className="font-medium text-income">{t.goal.reached}</span>
              : overdue ? <><span className="font-medium text-destructive">{t.goal.overdue}</span> · {t.goal.remaining.toLowerCase()} {left}</>
                : monthlyCents === null || months === null ? <>{t.goal.remaining} {left}</>
                  : <>{remaining ? <>{t.goal.remaining} {left} · {t.goal.need.toLowerCase()}</> : t.goal.need} <Amount cents={monthlyCents} className="font-medium text-foreground" /> {t.goal.aMonth}, {t.goal.months(months)}</>}
        </p>
        {action}
      </div>
    </div>
  )
}

/** What a goal asks for next, without opening it. */
export function Next({ goal, onReserve, onComplete }: { goal: GoalRow; onReserve: (goal: GoalRow) => void; onComplete: (goal: GoalRow) => void }) {
  // The card under it opens the goal.
  const only = (run: () => void) => (event: MouseEvent) => { event.stopPropagation(); run() }
  if (goal.reached) return <Button size="sm" onClick={only(() => onComplete(goal))}>{t.goal.complete}</Button>
  const [label, run] = goal.dedicated ? [t.goal.openAccount, () => go('accounts', goal.accountIds[0])] as const : [t.goal.reserve, () => onReserve(goal)] as const
  return <Button size="sm" variant="ghost" className="bg-foreground/10 hover:bg-foreground/20 dark:hover:bg-foreground/20" onClick={only(run)}>{label}</Button>
}

/** The next to be due first, then those with no date, and last those that only wait to be completed. */
export const byDate = (a: GoalRow, b: GoalRow) => Number(a.reached) - Number(b.reached) || (a.targetDate ?? '9').localeCompare(b.targetDate ?? '9')
