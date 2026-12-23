import { useState } from 'react'
import { ArrowRight } from 'lucide-react'
import { AmountInput } from '@/components/amount-input'
import { DotName, NO_COLOR } from '@/components/cells'
import { CheckField, DateField, FormDialog, FormField } from '@/components/form-parts'
import { Button } from '@/components/ui/button'
import { FieldError } from '@/components/ui/field'
import { editOccurrence, useSaveOccurrence, type Ledger, type OccurrenceView, type Outcome, type RecurringRow } from '@/data/api'
import { useServedForm, type Change } from '@/hooks/use-served-form'
import { inputCents, money, parseCents, shortDate, todayDate } from '@/lib/format'
import { cn } from '@/lib/utils'
import { t } from '@/strings'
import { lookOf, nameOf, periodOf, RecurringTile } from './parts'

const controls: Record<string, string> = { AMOUNT: 'amount', DATE: 'date' }

/** Records an occurrence of [item], which then waits for the next: from where to where, how much and beside what was expected. [onRecorded] is for one that is already among the movements. */
export function OccurrenceDialog({ ledger, item, opened, onSkip, onRecorded, onClose }: { ledger: Ledger; item: RecurringRow; opened: OccurrenceView; onSkip: () => void; onRecorded: () => void; onClose: () => void }) {
  const { view, edit: change, settled, changed } = useServedForm(opened, editOccurrence)
  const { form, shares, expectedCents, average, lastCents } = view
  const save = useSaveOccurrence()
  const [outcome, setOutcome] = useState<Outcome | null>(null)
  const edit = (next: Change<typeof form>) => { setOutcome(null); change(next) }
  const errorOf = (id: string) => (outcome?.problem && controls[outcome.field ?? ''] === id ? t.problem[outcome.problem] : undefined)
  const cents = parseCents(form.amount)
  const now = form.fixedAmountCents
  const error = errorOf('amount')
  const today = todayDate()
  const inward = item.type === 'income'
  const account = ledger.accountOf.get(item.accountId)
  const from = <DotName color={account?.color ?? NO_COLOR}>{form.accountName}</DotName>
  const what = <span className="flex min-w-0 items-center gap-2"><RecurringTile item={item} ledger={ledger} /><span className="truncate">{nameOf(item, ledger)}</span></span>
  const amounts = [
    ...(expectedCents !== null ? [{ label: t.recurring.planned, cents: expectedCents, about: average }] : []),
    ...(lastCents !== null && lastCents !== expectedCents ? [{ label: t.recurring.last, cents: lastCents, about: false }] : []),
  ]
  const days = [{ label: t.recurring.onToday, date: today }, ...(form.dueDate !== today ? [{ label: t.recurring.plannedDay(shortDate(form.dueDate)), date: form.dueDate }] : [])]

  async function submit() {
    save.mutate(await settled(), {
      onSuccess: (next) => {
        if (!next.problem) return onClose()
        setOutcome(next)
        document.getElementById(controls[next.field ?? ''])?.focus()
      },
    })
  }

  return (
    <FormDialog
      title={inward ? t.recurring.addIncome : t.recurring.addPayment}
      tint={lookOf(item, ledger).color}
      head={
        <div className="flex flex-col items-center gap-2.5 text-center">
          <p className="flex max-w-full min-w-0 items-center gap-3 px-8 text-sm font-medium">{inward ? what : from}<ArrowRight className="size-4 shrink-0 text-muted-foreground" />{inward ? from : what}</p>
          {form.settlementPersonName && <p className="text-foreground/75">{form.settlementPersonName}</p>}
          <div className={error && 'text-destructive'}><AmountInput id="amount" label={t.field.amount} value={form.amount} onChange={(amount) => edit({ amount })} invalid={Boolean(error)} /></div>
          {error ? <FieldError>{error}</FieldError> : <Difference {...view} />}
          {amounts.length > 0 && (
            <div className="flex flex-wrap justify-center gap-1.5" role="group" aria-label={t.field.amount}>
              {amounts.map(({ label, cents: some, about }) => <Choice key={label} chosen={cents === some} onClick={() => edit({ amount: inputCents(some) })}>{`${label} · ${about ? '~' : ''}${money(some)}`}</Choice>)}
            </div>
          )}
        </div>
      }
      submitLabel={`${t.recurring.register}${cents ? ` ${money(cents)}` : ''}`}
      saving={save.isPending}
      changed={changed}
      onSubmit={() => void submit()}
      onClose={onClose}
    >
      <FormField label={t.field.date} htmlFor="date" error={errorOf('date')}>
        <div className="flex flex-wrap items-center gap-1.5">
          {days.map(({ label, date }) => <Choice key={date} chosen={form.date === date} onClick={() => edit({ date })}>{label}</Choice>)}
          <div className="ml-auto w-36"><DateField id="date" value={form.date} onChange={(date) => edit({ date })} /></div>
        </div>
      </FormField>
      {now !== null && cents !== null && cents > 0 && cents !== now && (
        <CheckField id="update-amount" label={t.repeat.updateAmount(money(cents), money(now))} checked={form.updateAmount} onChange={(updateAmount) => edit({ updateAmount })} />
      )}
      {shares.length > 0 && (
        <FormField label={t.share.title}>
          <ul className="divide-y rounded-lg border bg-popover px-3 tabular-nums">
            {shares.map(({ personId, cents: share }) => (
              <li key={personId ?? 'me'} className="flex h-9 items-center justify-between"><span>{personId ? ledger.personOf.get(personId)?.name : t.share.me}</span>{money(share)}</li>
            ))}
          </ul>
        </FormField>
      )}
      {form.pendingCount > 1 && <p className="text-muted-foreground">{t.recurring.pending(form.pendingCount)} · {shortDate(form.dueDate)}</p>}
      <div className="grid gap-2 rounded-lg bg-foreground/4 px-3 py-2.5">
        <p className="flex items-center justify-between gap-3">{t.recurring.haveIt}<Button type="button" size="sm" variant="outline" onClick={onRecorded}>{t.recurring.recorded}</Button></p>
        <p className="flex items-center justify-between gap-3">{t.recurring.notNow}<Button type="button" size="sm" variant="outline" onClick={onSkip}>{t.recurring.skip(periodOf(item))}</Button></p>
      </div>
    </FormDialog>
  )
}

const Choice = ({ chosen, onClick, children }: { chosen: boolean; onClick: () => void; children: string }) => (
  <Button type="button" size="sm" variant="outline" aria-pressed={chosen} className={cn('rounded-full tabular-nums', chosen && 'border-primary bg-row-selected dark:bg-row-selected')} onClick={onClick}>{children}</Button>
)

/** How far what is typed is from what was expected. */
function Difference({ differenceCents, average }: OccurrenceView) {
  if (differenceCents === null) return <p>&nbsp;</p>
  if (differenceCents === 0) return <p role="status" className="text-foreground/75">{t.recurring.asExpected}</p>
  return <p role="status" className="text-foreground/75"><span className="font-medium text-foreground tabular-nums">{(differenceCents > 0 ? t.recurring.more : t.recurring.less)(money(Math.abs(differenceCents)))}</span> {average ? t.recurring.thanAverage : t.recurring.thanExpected}</p>
}
