import { AmountHead } from '@/components/amount-head'
import { Amount, NO_COLOR } from '@/components/cells'
import { FormDialog } from '@/components/form-parts'
import { useSaveTripBudget, type TripRow } from '@/data/api'
import { useCheckedForm } from '@/hooks/use-checked-form'
import { inputCents, parseCents } from '@/lib/format'
import { t } from '@/strings'
import { TripTile } from './parts'

const controls: Record<string, string> = { AMOUNT: 'amount' }

/** Sets what a trip can cost, changes it or takes it away: what that is a day, beside the last ones like it. */
export function BudgetDialog({ trip, trips, onRemove, onClose }: { trip: TripRow; trips: TripRow[]; onRemove: () => void; onClose: () => void }) {
  const { form, edit, errorOf, ...frame } = useCheckedForm({ id: trip.id, amount: trip.budget ? inputCents(trip.budget.limitCents) : '' }, useSaveTripBudget(), controls, onClose)
  const cents = parseCents(form.amount)
  const others = trips.filter(({ id, type, status, perDayCents }) => id !== trip.id && type === trip.type && status === 'FINISHED' && perDayCents).slice(0, 3)
  const facts = [
    ...(trip.days !== null && cents ? [{ label: t.trip.budgetForm.perDay(trip.days), cents: Math.floor(cents / trip.days) }] : []),
    ...(trip.totalCents !== 0 ? [{ label: t.trip.budgetForm.spent, cents: trip.totalCents }] : []),
  ]
  return (
    <FormDialog
      title={trip.budget ? t.trip.budgetForm.change : t.trip.budgetForm.set}
      tint={trip.color ?? NO_COLOR}
      head={<AmountHead tile={<TripTile trip={trip} large />} title={`${t.trip.budget} · ${trip.name}`} value={form.amount} onChange={(amount) => edit({ amount })} error={errorOf('amount')} />}
      otherwise={trip.budget ? { label: t.trip.budgetForm.remove, run: onRemove } : undefined}
      {...frame}
      onClose={onClose}
    >
      {facts.length > 0 && <dl className="grid gap-1.5 rounded-lg bg-foreground/5 p-3 tabular-nums">{facts.map(({ label, cents }) => <div key={label} className="flex justify-between gap-3"><dt className="text-muted-foreground">{label}</dt><dd className="font-medium"><Amount cents={cents} /></dd></div>)}</dl>}
      {others.length > 0 && (
        <section>
          <h3 className="mb-1.5 text-xs text-muted-foreground">{t.trip.budgetForm.others}</h3>
          <ul className="grid gap-1.5 tabular-nums">{others.map((other) => <li key={other.id} className="flex items-center gap-2"><TripTile trip={other} /><span className="min-w-0 flex-1 truncate">{other.name}</span><Amount cents={other.perDayCents!} /></li>)}</ul>
        </section>
      )}
    </FormDialog>
  )
}
