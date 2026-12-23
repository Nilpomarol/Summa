import { Amount, IconTile, NO_COLOR } from '@/components/cells'
import type { DetectedRow, Ledger, RecurringRow, RecurringType } from '@/data/api'
import { monthName, shortDate } from '@/lib/format'
import { iconOf } from '@/lib/icons'
import { cn } from '@/lib/utils'
import { kinds } from '@/pages/movements/columns'
import { t } from '@/strings'

type Told = { type: RecurringType; name: string | null; payee: string | null; categoryId: string | null }

/** What it is called or, without a name, what tells it best. */
export const nameOf = ({ type, name, payee, categoryId }: Told, { categoryOf }: Ledger) => name || payee || categoryOf.get(categoryId)?.name || t.type[type]

/** What it is told by: its category, or its kind when it can have none. */
export function lookOf({ type, categoryId }: Pick<Told, 'type' | 'categoryId'>, { categoryOf }: Ledger) {
  const category = categoryOf.get(categoryId)
  return { icon: kinds[type]?.icon ?? iconOf(category?.icon), color: kinds[type]?.color ?? category?.color ?? NO_COLOR }
}

export const RecurringTile = ({ item, ledger, ...size }: { item: Pick<Told, 'type' | 'categoryId'>; ledger: Ledger; large?: boolean; medium?: boolean }) => <IconTile {...lookOf(item, ledger)} {...size} />

/** What it comes to, or about what; nothing while that is not known. What comes in has its colour. */
export const Expected = ({ item: { type, approximate }, cents, className }: { item: Pick<DetectedRow, 'type' | 'approximate'>; cents: number | null; className?: string }) =>
  cents === null ? null : <span className={cn('whitespace-nowrap', type === 'income' && 'text-income', className)}>{approximate && '~'}<Amount cents={cents} signed={type === 'income'} /></span>

/** How often it comes. */
export function cadenceOf({ frequency, interval, unit, dayOfMonth }: RecurringRow) {
  if (frequency === 'CUSTOM' && interval && unit) return t.recurring.everyUnit[unit](interval)
  return frequency === 'MONTHLY' && dayOfMonth ? t.recurring.monthlyOn(dayOfMonth) : t.repeat.every[frequency]
}

/** How far its next date is. */
export const distanceOf = ({ days }: RecurringRow) =>
  days === 0 ? t.recurring.today : days === 1 ? t.recurring.tomorrow : days === -1 ? t.recurring.yesterday : days > 0 ? t.recurring.daysIn(days) : t.recurring.daysAgo(-days)

/** Its next date with how far it is: red once it should have come. */
export const NextDate = ({ item }: { item: RecurringRow }) => (
  <span className={item.late ? 'text-destructive' : undefined} title={item.late ? t.recurring.late : undefined}>{shortDate(item.nextDate)} · {item.due > 1 ? t.recurring.pending(item.due) : distanceOf(item)}</span>
)

/** What passing over its next occurrence passes over: that month, that year or that day. */
export const periodOf = ({ frequency, nextDate }: RecurringRow) =>
  frequency === 'YEARLY' ? nextDate.slice(0, 4) : frequency === 'MONTHLY' ? monthName(nextDate).toLowerCase() : shortDate(nextDate)
