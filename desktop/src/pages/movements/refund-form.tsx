import { Controller, useForm } from 'react-hook-form'
import { optionsOf } from '@/components/cells'
import { DateField, FormDialog, FormField, SelectField } from '@/components/form-parts'
import { FieldDescription } from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { inUse, useRefund, type Ledger, type RefundInput, type RefundView } from '@/data/api'
import { money, parseCents } from '@/lib/format'
import { t } from '@/strings'

/** The service's fields, as this form calls them; anything else is about the whole form. */
const fieldNames = { AMOUNT: 'amount', ACTUAL_AMOUNT: 'actualAmount', DATE: 'date', ACCOUNT: 'accountId' } as const

/** What came back of an expense, and where it went; a new one, or one already recorded. */
export function RefundDialog({ ledger, opened: { form: opened, shared, leftCents }, onClose }: { ledger: Ledger; opened: RefundView; onClose: () => void }) {
  const refund = useRefund()
  const { register, control, handleSubmit, watch, setError, formState: { errors, isDirty } } = useForm<RefundInput>({ defaultValues: opened })
  const amount = watch('amount')
  const over = (parseCents(amount) ?? 0) > leftCents
  const submit = handleSubmit((form) => refund.mutate(form, {
    onSuccess: ({ problem, field }) => {
      if (problem) setError(fieldNames[field as keyof typeof fieldNames] ?? 'root', { message: t.problem[problem] }, { shouldFocus: true })
      else onClose()
    },
  }))
  return (
    <FormDialog title={opened.id ? t.movement.editRefund : t.movement.refundTitle} error={errors.root?.message} saving={refund.isPending} changed={isDirty} onSubmit={submit} onClose={onClose}>
      <div className="grid grid-cols-2 gap-4">
        <FormField label={`${t.field.amount} (€)`} htmlFor="amount" error={errors.amount?.message}>
          <Input id="amount" autoFocus inputMode="decimal" aria-invalid={Boolean(errors.amount)} {...register('amount')} />
        </FormField>
        <FormField label={t.field.date} htmlFor="date" error={errors.date?.message}>
          <Controller name="date" control={control} render={({ field: { value, onChange } }) => <DateField id="date" value={value} onChange={onChange} />} />
        </FormField>
      </div>
      <FieldDescription className={over ? 'text-alert' : undefined}>{over ? t.movement.refundOver : t.movement.refundLeft(money(leftCents))}</FieldDescription>
      <div className="grid grid-cols-2 gap-4">
        <FormField label={t.field.account} htmlFor="accountId" error={errors.accountId?.message}>
          <Controller name="accountId" control={control} render={({ field: { value, onChange } }) => (
            <SelectField id="accountId" options={optionsOf(inUse(ledger.accounts))} value={value} onChange={onChange} invalid={Boolean(errors.accountId)} />
          )} />
        </FormField>
        {shared && (
          <FormField label={`${t.movement.refundShare} (€)`} htmlFor="actualAmount" error={errors.actualAmount?.message}>
            <Input id="actualAmount" inputMode="decimal" placeholder={amount} aria-invalid={Boolean(errors.actualAmount)} {...register('actualAmount')} />
          </FormField>
        )}
      </div>
      <FormField label={t.field.notes} htmlFor="notes"><Textarea id="notes" rows={2} {...register('notes')} /></FormField>
    </FormDialog>
  )
}
