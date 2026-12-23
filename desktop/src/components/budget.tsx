import { CalendarRange } from 'lucide-react'
import { Amount, Meter } from '@/components/cells'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { money } from '@/lib/format'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

type Limit = { spentCents: number; limitCents: number; yearly?: boolean }
const filled = ({ spentCents, limitCents }: Limit) => (limitCents > 0 ? (spentCents / limitCents) * 10_000 : 10_000)

/** Spent of the limit, in words and as a bar, red once past it. */
export function Budget({ budget: { spentCents, limitCents, yearly = false }, stacked, color }: { budget: Limit; stacked?: boolean; /** That of the card it is on. */ color?: string }) {
  const over = spentCents > limitCents
  return (
    <span className={cn('flex flex-1 gap-2 tabular-nums', stacked ? 'flex-col gap-1' : 'items-center')} title={over ? t.category.over : undefined}>
      <Meter basisPoints={filled({ spentCents, limitCents })} className={stacked ? 'flex-none' : undefined} over={over} color={color} />
      <span className={cn('whitespace-nowrap', !stacked && 'w-44 text-right', over ? 'text-destructive' : 'text-muted-foreground')}>
        {t.category.spentOf(money(spentCents), money(limitCents), yearly)}{stacked && over && ` · ${t.category.over}`}
      </span>
    </span>
  )
}

/** The same in a narrow cell: how much of the limit is spent, as a bar, and the limit; the words are under the pointer. */
export function BudgetCell({ budget }: { budget: Limit }) {
  const { spentCents, limitCents, yearly = false } = budget
  const over = spentCents > limitCents
  const told = t.category.spentOf(money(spentCents), money(limitCents), yearly)
  return (
    <Tooltip>
      <TooltipTrigger asChild>
        <span className={cn('flex flex-1 items-center tabular-nums', over ? 'text-destructive' : 'text-muted-foreground')}>
          <span className="sr-only">{told}</span>
          <Meter basisPoints={filled(budget)} over={over} />
          <span aria-hidden className="flex w-24 shrink-0 items-center justify-end gap-1.5">{yearly && <CalendarRange className="size-3.5" />}<Amount cents={limitCents} /></span>
        </span>
      </TooltipTrigger>
      <TooltipContent className="tabular-nums">
        <span className="font-medium">{told}{over && ` · ${t.category.over}`}</span>
      </TooltipContent>
    </Tooltip>
  )
}
