import { useState, type ReactNode } from 'react'
import { ChartLine, Table2 } from 'lucide-react'
import { Amount } from '@/components/cells'
import { Trend } from '@/components/charts'
import { Button } from '@/components/ui/button'
import type { BalancePoint } from '@/data/api'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

/**
 * What a page is about, said first: one figure, what there is to say of it, and how it got there month
 * by month, or as its own [chart] tells it, as a chart or as the same figures in a table. [aside] is what else there is to know.
 */
export function Lead({ label, cents, changeCents, history = [], chart, small, children, aside }: {
  label: string
  cents: number
  /** What this month has changed it by, when it is what there is and not what this month came to. */
  changeCents?: number
  history?: BalancePoint[]
  chart?: (asTable: boolean) => ReactNode
  /** Where what follows matters more. */
  small?: boolean
  children?: ReactNode
  aside?: ReactNode
}) {
  const [asTable, setAsTable] = useState(false)
  const other = asTable ? t.chart.asChart : t.chart.asTable
  return (
    <section className={cn('@container shrink-0 px-4 pt-3', small ? 'pb-1' : 'border-b pb-3')}>
      <div className={cn('flex gap-6', small ? 'h-28' : 'h-36')}>
        <div className="flex min-w-fit shrink-0 flex-col gap-1">
          <div className="flex h-5 items-center gap-1 text-muted-foreground">
            <h2>{label}</h2>
            <Button variant="ghost" size="icon-xs" aria-label={`${label}: ${other}`} title={other} onClick={() => setAsTable(!asTable)}>{asTable ? <ChartLine /> : <Table2 />}</Button>
          </div>
          <Amount cents={cents} className={cn('leading-[1.15] font-semibold tracking-tight whitespace-nowrap tabular-nums', small ? 'text-4xl @max-3xl:text-3xl' : 'text-5xl @max-3xl:text-4xl')} />
          {changeCents !== undefined && <p className="text-muted-foreground tabular-nums"><Amount cents={changeCents} signed className="font-medium text-foreground" /> {t.chart.thisMonth}</p>}
          {children}
        </div>
        <div className="flex min-w-0 flex-1">{chart ? chart(asTable) : <Trend label={label} history={history} current={changeCents !== undefined ? t.chart.now : undefined} asTable={asTable} />}</div>
        {aside && <div className="flex w-60 shrink-0 flex-col gap-4 overflow-y-auto border-l pl-4 @max-3xl:w-48">{aside}</div>}
      </div>
    </section>
  )
}
