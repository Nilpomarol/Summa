import { AmountHead } from '@/components/amount-head'
import { IconTile, NO_COLOR, optionsOf } from '@/components/cells'
import { DateField, FormDialog, FormField, SelectField } from '@/components/form-parts'
import { Segmented } from '@/components/segmented'
import { FieldDescription } from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { inUse, useAccounts, useSaveContribution, type ContributionForm, type Ledger } from '@/data/api'
import { useCheckedForm } from '@/hooks/use-checked-form'
import { isoDate } from '@/lib/format'
import { accountIconOf } from '@/lib/icons'
import { t } from '@/strings'

export const newContribution = (sharedAccountId: string): ContributionForm =>
  ({ sharedAccountId, id: null, direction: 'IN', amount: '', date: isoDate(new Date()), personId: null, sourceAccountId: null, name: '', notes: '' })

const directions = (['IN', 'OUT'] as const).map((value) => ({ value, label: t.contribution.kind[value] }))
const controls: Record<string, string> = { AMOUNT: 'amount', DATE: 'date', ACCOUNT: 'source' }

/** Money a member puts into a shared account or takes out of it, or the correction of one of these, which keeps its direction. */
export function ContributionDialog({ ledger, opened, onClose }: { ledger: Ledger; opened: ContributionForm; onClose: () => void }) {
  const { form, edit, errorOf, ...frame } = useCheckedForm(opened, useSaveContribution(), controls, onClose)
  const { direction } = form
  const account = ledger.accountOf.get(form.sharedAccountId)!
  const icon = useAccounts().data?.accounts.find(({ id }) => id === account.id)?.icon
  const color = account.color ?? NO_COLOR
  const title = t.contribution.title[direction](account.name)
  return (
    <FormDialog
      title={title}
      tint={color}
      head={
        <div className="flex flex-col gap-4">
          {!form.id && <div className="pr-8"><Segmented label={t.contribution.direction} options={directions} value={direction} onChange={(next) => edit({ direction: next })} /></div>}
          <AmountHead tile={<IconTile large icon={accountIconOf(icon)} color={color} />} title={form.name || title} placeholder={!form.name} value={form.amount} onChange={(amount) => edit({ amount })} error={errorOf('amount')} />
        </div>
      }
      {...frame}
      onClose={onClose}
    >
      <div className="grid grid-cols-2 gap-4">
        <FormField label={t.contribution.member[direction]} htmlFor="member">
          <SelectField
            id="member"
            options={optionsOf(ledger.people.filter(({ id }) => account.memberIds.includes(id)))}
            value={form.personId}
            onChange={(personId) => edit({ personId, sourceAccountId: null })}
            optional={t.account.you}
          />
        </FormField>
        <FormField label={t.field.date} htmlFor="date" error={errorOf('date')}><DateField id="date" value={form.date} onChange={(date) => edit({ date })} /></FormField>
      </div>
      {form.personId === null && (
        <FormField label={t.contribution.source[direction]} htmlFor="source" error={errorOf('source')}>
          <SelectField
            id="source"
            options={optionsOf(inUse(ledger.accounts, opened.sourceAccountId).filter(({ shared }) => !shared))}
            value={form.sourceAccountId}
            onChange={(sourceAccountId) => edit({ sourceAccountId })}
            optional={t.contribution.external}
            invalid={Boolean(errorOf('source'))}
          />
        </FormField>
      )}
      <FormField label={t.field.name} htmlFor="name"><Input id="name" autoComplete="off" value={form.name} onChange={(event) => edit({ name: event.target.value })} /></FormField>
      <FormField label={t.field.notes} htmlFor="notes"><Textarea id="notes" rows={2} value={form.notes} onChange={(event) => edit({ notes: event.target.value })} /></FormField>
      <FieldDescription>{t.contribution.effect[direction]}</FieldDescription>
    </FormDialog>
  )
}
