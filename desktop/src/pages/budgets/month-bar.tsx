import { Ellipsis, PiggyBank } from 'lucide-react'
import { Amount, NO_COLOR } from '@/components/cells'
import { SplitBar, type SplitPart } from '@/components/charts'
import type { BudgetMonth, Ledger } from '@/data/api'
import { money, shortDate } from '@/lib/format'
import { iconOf } from '@/lib/icons'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { nameOf } from '@/pages/recurring/parts'
import { t } from '@/strings'
import { PARTS, useView } from './parts'

/** Spent of what there is for it. */
export const Spent = ({ cents, of, over, className }: { cents: number; of: number | null; over: boolean; className?: string }) => (
  <span className={cn('shrink-0 text-right whitespace-nowrap tabular-nums', className)}><Amount cents={cents} className={cn('font-medium', over && 'text-destructive')} />{of !== null && <span className="text-foreground/75"> {t.budget.of(money(of))}</span>}</span>
)

/** A month as one bar: what each category has taken of it, what is still to be paid, what is left and what is kept. */
export function MonthBar({ ledger, view }: { ledger: Ledger; view: BudgetMonth }) {
  const { limits, rest, daily, due, dueCents, limitCents, saving } = view
  // All that comes in: what it goes on and, at its end, what is kept of it.
  const whole = (limitCents ?? 0) + Math.max(0, saving.plannedCents ?? 0)
  const partOf = (categoryId: string | null) => {
    const category = ledger.categoryOf.get(categoryId)
    return { name: category?.name ?? t.noCategory, color: category?.color ?? NO_COLOR, icon: iconOf(category?.icon), onOpen: () => go('categories', categoryId ?? undefined) }
  }
  const toPay = (cents: number) => (cents > 0 ? [{ label: t.budget.due, cents }] : [])
  const others = rest.categories.filter((one) => one.spentCents >= whole / 50)
  const small = rest.categories.filter((one) => !others.includes(one))
  const thisWeek = daily.weeks.find(({ current }) => current)
  const parts: SplitPart[] = [
    // One inside another's limit is already counted there.
    ...limits.filter(({ yearly, categoryId, overlaps }) => !yearly && !(overlaps && limits.some((other) => !other.yearly && other.categoryId === ledger.categoryOf.get(categoryId)?.parentId)))
      .map((one) => ({ ...partOf(one.categoryId), key: one.categoryId, cents: one.spentCents, about: [{ label: t.budget.itsLimit, cents: one.limitCents }, ...(one.spentCents > one.limitCents ? [{ label: t.budget.overBy, cents: one.spentCents - one.limitCents }] : []), ...toPay(one.dueCents)] }))
      .toSorted((a, b) => b.cents - a.cents),
    // The ones without a limit share a block; those too small to tell apart go together.
    ...others.map((one) => ({ ...partOf(one.categoryId), key: `rest ${one.categoryId}`, cents: one.spentCents, block: 'rest', about: [{ label: t.budget.inRest }, ...toPay(one.dueCents)] })),
    { key: 'rest', name: t.budget.rest, color: NO_COLOR, icon: Ellipsis, cents: small.reduce((sum, one) => sum + one.spentCents, 0), block: 'rest', about: small.filter((one) => one.spentCents !== 0).map((one) => ({ label: partOf(one.categoryId).name, cents: one.spentCents })), onOpen: () => { useView.setState({ folded: false }); go('budgets') } },
    { key: 'outside', name: t.budget.outside, color: 'var(--foreground)', cents: saving.outsideCents, faint: true },
    { key: 'due', name: t.budget.due, color: 'var(--foreground)', cents: dueCents, faint: true, about: due.map((bill) => ({ label: `${nameOf({ ...bill, type: 'expense' }, ledger)}, ${shortDate(bill.date)}`, cents: bill.cents ?? undefined })) },
    { key: 'trips', name: t.budget.tripsToCome, color: 'var(--foreground)', cents: saving.tripsCents, faint: true },
  ]
  // What the weeks to come share, so the two always agree.
  const left = { name: t.budget.toSpend, cents: Math.max(0, (daily.plannedCents ?? 0) - daily.spentCents), about: thisWeek?.budgetCents != null ? [{ label: t.budget.thisWeek, cents: Math.max(0, thisWeek.budgetCents - thisWeek.spentCents) }] : [] }
  return <SplitBar parts={parts} whole={whole} left={left} end={{ ...PARTS.saving, icon: PiggyBank, cents: saving.cents, about: saving.plannedCents === null ? [] : [{ label: t.budget.goal, cents: saving.plannedCents }] }} />
}
