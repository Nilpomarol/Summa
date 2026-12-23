import { ArrowRight, Check } from 'lucide-react'
import { AmountInput } from '@/components/amount-input'
import { Amount, optionsOf, PersonTile } from '@/components/cells'
import { DateField, FormDialog, FormField, SelectField } from '@/components/form-parts'
import { Button } from '@/components/ui/button'
import { FieldError } from '@/components/ui/field'
import { Textarea } from '@/components/ui/textarea'
import { inUse, useCover, useSettle, type Cover, type Ledger, type PendingItem, type SettlementView } from '@/data/api'
import { useCheckedForm } from '@/hooks/use-checked-form'
import { inputCents, money, parseCents, shortDate } from '@/lib/format'
import { personColor } from '@/lib/icons'
import { cn } from '@/lib/utils'
import { t } from '@/strings'
import { pendingTitle } from './parts'

const controls: Record<string, string> = { AMOUNT: 'amount', ACCOUNT: 'account', DATE: 'date' }

/** Pays what is pending between a person and the owner, or part of it, whoever owes it, and tells what that settles; or corrects such a payment, as if it were not there yet. */
export function SettlementDialog({ ledger, opened: { form: opened, color, pending }, onClose }: { ledger: Ledger; opened: SettlementView; onClose: () => void }) {
  const { form, edit, errorOf, ...frame } = useCheckedForm(opened, useSettle(), controls, onClose)
  const { data: cover } = useCover(form)
  const person = { id: form.personId, name: form.personName, color }
  const inward = form.direction === 'PERSON_TO_USER'
  const cents = parseCents(form.amount) ?? 0
  const error = errorOf('amount')
  const who = <span className="flex items-center gap-2"><PersonTile medium name={person.name} color={personColor(person)} /><span className="max-w-48 truncate">{person.name}</span></span>
  const you = <span className="flex h-9 items-center rounded-full bg-foreground/10 px-3.5">{t.person.you}</span>
  const amounts = [
    { label: t.person.all, cents: form.outstandingCents, scope: 'ALL' },
    { label: t.person.half, cents: Math.round(form.outstandingCents / 2), scope: 'ALL' },
    // Only when it is not the same as all of it.
    ...(cover && cover.recurringCents > 0 && cover.recurringCents < form.outstandingCents ? [{ label: t.person.onlyRecurring, cents: cover.recurringCents, scope: 'RECURRING' }] as const : []),
  ] as const
  return (
    <FormDialog
      title={form.id ? t.person.editSettlement(form.personName) : t.person.settleWith(form.personName)}
      tint={personColor(person)}
      head={
        <div className="flex flex-col items-center gap-2.5 text-center">
          <p className="flex items-center gap-3 px-8 text-sm font-medium">{inward ? who : you}<ArrowRight className="size-4 text-muted-foreground" />{inward ? you : who}</p>
          <div className={error && 'text-destructive'}><AmountInput id="amount" label={t.field.amount} value={form.amount} onChange={(amount) => edit({ amount })} invalid={Boolean(error)} /></div>
          {error ? <FieldError>{error}</FieldError> : <Left cover={cover} inward={inward} name={form.personName} />}
          <div className="flex flex-wrap justify-center gap-1.5" role="group" aria-label={t.field.amount}>
            {form.outstandingCents > 0 && amounts.map(({ label, cents: some, scope }) => {
              const chosen = form.scope === scope && cents === some
              return <Button key={label} type="button" size="sm" variant="outline" aria-pressed={chosen} title={scope === 'RECURRING' ? t.person.scopeHelp : undefined} className={cn('rounded-full tabular-nums', chosen && 'border-primary bg-row-selected dark:bg-row-selected')} onClick={() => edit({ amount: inputCents(some), scope })}>{label} · {money(some)}</Button>
            })}
          </div>
        </div>
      }
      submitLabel={form.id ? undefined : `${inward ? t.person.settle : t.person.pay}${cents > 0 ? ` ${money(cents)}` : ''}`}
      {...frame}
      onClose={onClose}
    >
      {pending.length > 0 && <FormField label={t.person.covers}><Covers name={person.name} pending={pending} cover={cover} /></FormField>}
      <div className="grid grid-cols-2 gap-4">
        <FormField label={inward ? t.person.into : t.person.from} htmlFor="account" error={errorOf('account')}>
          <SelectField id="account" options={optionsOf(inUse(ledger.accounts))} value={form.accountId} onChange={(accountId) => edit({ accountId })} placeholder={t.common.choose} invalid={Boolean(errorOf('account'))} />
        </FormField>
        <FormField label={t.field.date} htmlFor="date" error={errorOf('date')}><DateField id="date" value={form.date} onChange={(date) => edit({ date })} /></FormField>
      </div>
      <FormField label={t.field.notes} htmlFor="notes"><Textarea id="notes" rows={2} value={form.notes} onChange={(event) => edit({ notes: event.target.value })} /></FormField>
    </FormDialog>
  )
}

/** What will be pending once it is paid. */
function Left({ cover, inward, name }: { cover?: Cover; inward: boolean; name: string }) {
  if (!cover) return <p>&nbsp;</p>
  const { leftCents } = cover
  if (leftCents < 0) return <p role="status" className="text-alert">{t.person.over(money(-leftCents), inward ? name : t.person.yours)}</p>
  return <p role="status" className="text-foreground/75">{leftCents === 0 ? t.person.even : <>{inward ? t.person.theyWillOwe : t.person.youWillOwe} <Amount cents={leftCents} className="font-medium text-foreground tabular-nums" /></>}</p>
}

/** Each thing pending, filled as far as the payment settles it. */
function Covers({ name, pending: items, cover }: { name: string; pending: PendingItem[]; cover?: Cover }) {
  return (
    <ul className="grid max-h-48 gap-1.5 overflow-y-auto">
      {items.map((item) => {
        const pending = Math.abs(item.remainingCents)
        const covered = cover?.covered.find(({ id }) => id === item.id)?.cents ?? 0
        const filled = `${(covered / pending) * 100}%`
        return (
          <li key={item.id} className="flex items-center justify-between gap-3 rounded-md px-3 py-1.5" style={{ background: `linear-gradient(90deg, color-mix(in oklab, var(--income) 24%, var(--popover)) ${filled}, color-mix(in oklab, var(--foreground) 6%, var(--popover)) ${filled})` }}>
            <span className="flex min-w-0 items-center gap-1.5">
              {covered >= pending && <Check className="size-3.5 shrink-0 text-income" />}
              <span className="truncate">{pendingTitle(item, name)}<span className="text-foreground/65"> · {shortDate(item.date)}</span></span>
            </span>
            <span className="shrink-0 tabular-nums">{covered > 0 && covered < pending ? <>{money(covered)} <span className="text-foreground/65">{t.goal.of(money(pending))}</span></> : money(pending)}</span>
          </li>
        )
      })}
    </ul>
  )
}
