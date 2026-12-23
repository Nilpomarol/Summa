import type { ReactNode } from 'react'
import { AmountInput } from '@/components/amount-input'
import { FieldError } from '@/components/ui/field'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

/** The head of a form about money: what it is for, beside its [tile], over the amount, where the form starts. [placeholder] while it has no name of its own. */
export function AmountHead({ tile, title, placeholder, note, value, onChange, error }: { tile: ReactNode; title: string; placeholder?: boolean; note?: ReactNode; value: string; onChange: (amount: string) => void; error?: string }) {
  return (
    <div className="flex flex-col gap-4">
      <div className="flex items-center gap-4 pr-8">
        {tile}
        <div className="min-w-0 flex-1">
          <p className={cn('truncate pb-1.5 text-sm font-medium', placeholder && 'text-muted-foreground')}>{title}</p>
          <div className={error && 'text-destructive'}><AmountInput id="amount" label={t.field.amount} value={value} onChange={onChange} invalid={Boolean(error)} /></div>
          {note && <p className="pt-1 text-muted-foreground">{note}</p>}
        </div>
      </div>
      {error && <FieldError>{error}</FieldError>}
    </div>
  )
}
