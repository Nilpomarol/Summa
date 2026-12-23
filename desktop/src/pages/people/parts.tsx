import { ArrowDownLeft, ArrowUpRight } from 'lucide-react'
import { Amount } from '@/components/cells'
import type { PendingItem, PersonRow } from '@/data/api'
import { money, shortDate } from '@/lib/format'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

export const pendingTitle = ({ title, type }: PendingItem, name: string) => title?.trim() || t.person.source[type](name)

/** Which way money is owed, in words, with an arrow and in its colour: in to the owner, or out. */
export function Way({ cents, className }: { cents: number; className?: string }) {
  const Icon = cents > 0 ? ArrowDownLeft : ArrowUpRight
  return <span className={cn('inline-flex items-center gap-1 font-medium', cents > 0 ? 'text-income' : 'text-debt', className)}><Icon className="size-4" />{cents > 0 ? t.person.owesYou : t.person.youOwe}</span>
}

type Line = { key: string; title: string; date?: string; cents: number; totalCents: number }

/** What the balance is of, parted by who owes it when there is some of each; [most] of each at first sight. As a [sum], what goes against the balance is taken from it. */
export function Pending({ person, most = Infinity, sum: asSum }: { person: PersonRow; most?: number; sum?: boolean }) {
  const lines: Line[] = [
    ...person.pending.map((item) => ({ key: item.id, title: pendingTitle(item, person.name), date: item.date, cents: item.remainingCents, totalCents: item.totalCents })),
    { key: 'credit', title: t.person.credit, cents: person.creditCents, totalCents: person.creditCents },
    { key: 'recurring', title: t.person.recurringCredit, cents: person.recurringCreditCents, totalCents: person.recurringCreditCents },
  ].filter(({ cents }) => cents !== 0)
  const ways = [lines.filter(({ cents }) => cents > 0), lines.filter(({ cents }) => cents < 0)].filter((way) => way.length > 0)
  if (person.balanceCents < 0) ways.reverse()
  return (
    <div className="grid gap-2.5">
      {ways.map((way) => {
        const inward = way[0].cents > 0
        const sign = asSum && inward !== person.balanceCents > 0 ? -1 : 1
        return (
          <div key={String(inward)}>
            <h3 className={cn('text-xs font-medium', inward ? 'text-income' : 'text-debt')}>{inward ? t.person.owesYouFor : t.person.youOweFor}</h3>
            <ul>
              {way.slice(0, most).map(({ key, title, date, cents, totalCents }) => (
                <li key={key} className="flex items-baseline justify-between gap-3 py-0.5">
                  <span className="min-w-0 truncate" title={title}>{title}{date && <span className="text-foreground/65"> · {shortDate(date)}</span>}</span>
                  <span className="shrink-0 tabular-nums"><Amount cents={sign * Math.abs(cents)} />{cents !== totalCents && <span className="text-foreground/65"> {t.goal.of(money(Math.abs(totalCents)))}</span>}</span>
                </li>
              ))}
              {way.length > most && <li className="flex justify-between gap-3 py-0.5 text-foreground/65 tabular-nums"><span>{t.person.more(way.length - most)}</span><Amount cents={sign * Math.abs(way.slice(most).reduce((sum, { cents }) => sum + cents, 0))} /></li>}
            </ul>
          </div>
        )
      })}
    </div>
  )
}
