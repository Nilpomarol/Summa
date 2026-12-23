import { AppearanceHead } from '@/components/appearance'
import { IconTile, NO_COLOR, optionsOf } from '@/components/cells'
import { AmountField, DateField, FormDialog, FormField, SelectField } from '@/components/form-parts'
import { Segmented } from '@/components/segmented'
import { FieldDescription } from '@/components/ui/field'
import { Textarea } from '@/components/ui/textarea'
import { inUse, useSaveGoal, type GoalFormView, type Ledger } from '@/data/api'
import { useCheckedForm } from '@/hooks/use-checked-form'
import { categoryIcons, goalIconOf } from '@/lib/icons'
import { t } from '@/strings'

const controls: Record<string, string> = { NAME: 'name', TARGET: 'target', ACCOUNT: 'account' }
const modes = (['ALLOCATIONS', 'DEDICATED_ACCOUNT'] as const).map((value) => ({ value, label: t.goal.modes[value] }))

/** Sets a goal, or changes the one it was opened from. An account already given to another goal is not offered. */
export function GoalFormDialog({ ledger, opened, onClose }: { ledger: Ledger; opened: GoalFormView; onClose: () => void }) {
  const { form, edit, errorOf, ...frame } = useCheckedForm(opened.form, useSaveGoal(), controls, onClose)
  const icon = form.icon || null
  const color = form.color || null
  const dedicated = form.fundingMode === 'DEDICATED_ACCOUNT'
  const accounts = optionsOf(inUse(ledger.accounts).filter(({ id }) => !opened.takenAccountIds.includes(id)))
  return (
    <FormDialog
      title={form.id ? t.goal.edit : t.goal.new}
      tint={color ?? NO_COLOR}
      head={<AppearanceHead icons={categoryIcons} tile={<IconTile large icon={goalIconOf(icon)} color={color ?? NO_COLOR} />} icon={icon} color={color} name={form.name} error={errorOf('name')} onIcon={(icon) => edit({ icon })} onColor={(color) => edit({ color })} onName={(name) => edit({ name })} />}
      {...frame}
      onClose={onClose}
    >
      <div className="grid grid-cols-2 gap-4">
        <AmountField id="target" label={t.goal.targetAmount} value={form.target} onChange={(target) => edit({ target })} error={errorOf('target')} />
        <FormField label={t.goal.date} htmlFor="date"><DateField id="date" optional={t.goal.noDate} value={form.targetDate} onChange={(targetDate) => edit({ targetDate })} /></FormField>
      </div>
      <FormField label={t.goal.mode}><Segmented label={t.goal.mode} options={modes} value={form.fundingMode} onChange={(fundingMode) => edit({ fundingMode })} /></FormField>
      <FormField label={dedicated ? t.goal.dedicatedAccount : t.goal.usualAccount} htmlFor="account" error={errorOf('account')}>
        <SelectField id="account" options={accounts} value={form.accountId} onChange={(accountId) => edit({ accountId })} optional={dedicated ? undefined : t.goal.noAccount} placeholder={t.common.choose} invalid={Boolean(errorOf('account'))} />
        <FieldDescription>{dedicated ? t.goal.dedicatedHelp : t.goal.usualHelp}</FieldDescription>
      </FormField>
      <FormField label={t.field.notes} htmlFor="notes"><Textarea id="notes" rows={2} value={form.notes} onChange={(event) => edit({ notes: event.target.value })} /></FormField>
    </FormDialog>
  )
}
