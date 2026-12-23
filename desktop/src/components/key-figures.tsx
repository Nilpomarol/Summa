import { Amount } from '@/components/cells'
import { cn } from '@/lib/utils'

/** [cents] as the service counted them, or undefined while it has not. */
export type Figure = { label: string; cents: number | undefined; className?: string }

/** What a list comes to, in its filters' row. Their room is kept, so what is beside them stays put. [plain] ones do not tell what comes in from what goes out. */
export function KeyFigures({ figures, plain }: { figures: Figure[]; plain?: boolean }) {
  return (
    <dl className="flex shrink-0 gap-3 whitespace-nowrap">
      {figures.map(({ label, cents, className }) => (
        <div key={label} className="min-w-20">
          <dt className="text-xs leading-4 text-muted-foreground">{label}</dt>
          <dd className={cn('text-[13px] leading-4 font-semibold tabular-nums', className)}>{cents === undefined ? '–' : <Amount cents={cents} signed={!plain} />}</dd>
        </div>
      ))}
    </dl>
  )
}

/** What a month comes to, in its heading; nothing when it comes to nothing. What comes in has its colour. */
export const MonthTotal = ({ label, cents }: { label: string; cents: number }) => cents === 0 ? null
  : <span className={cn(cents > 0 && 'text-income')} title={label}><span className="sr-only">{label} </span><Amount cents={cents} signed className="font-medium" /></span>
