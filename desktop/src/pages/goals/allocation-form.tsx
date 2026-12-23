import { AmountHead } from '@/components/amount-head'
import { IconTile, NO_COLOR, optionsOf } from '@/components/cells'
import { DateField, FormDialog, FormField, SelectField } from '@/components/form-parts'
import { Segmented } from '@/components/segmented'
import { Textarea } from '@/components/ui/textarea'
import { useSaveAllocation, type AllocationFormView, type GoalRow, type Ledger } from '@/data/api'
import { useCheckedForm } from '@/hooks/use-checked-form'
import { money, parseCents } from '@/lib/format'
import { goalIconOf } from '@/lib/icons'
import { t } from '@/strings'

const controls: Record<string, string> = { AMOUNT: 'amount', ACCOUNT: 'account', DATE: 'date' }
const ways = [{ value: 'reserve', label: t.goal.reserve }, { value: 'release', label: t.goal.release }] as const

/** Puts money aside for a goal, or gives it back. It stays in its account all along. */
export function AllocationDialog({ ledger, goal, opened, onClose }: { ledger: Ledger; goal: GoalRow; opened: AllocationFormView; onClose: () => void }) {
  const { form, edit, errorOf, ...frame } = useCheckedForm(opened.form, useSaveAllocation(), controls, onClose)
  const color = goal.color ?? NO_COLOR
  const offered = opened.accounts.filter(({ id, heldCents }) => !form.release || heldCents > 0 || id === opened.form.accountId)
  const account = opened.accounts.find(({ id }) => id === form.accountId)
  return (
    <FormDialog
      title={form.id ? t.goal.editAllocation : t.goal.newAllocation}
      tint={color}
      head={
        <AmountHead
          tile={<IconTile large icon={goalIconOf(goal.icon)} color={color} />}
          title={goal.name}
          note={account && (form.release ? t.goal.releasable(money(account.heldCents)) : t.goal.available(money(account.freeCents)))}
          value={form.amount}
          onChange={(amount) => edit({ amount })}
          error={errorOf('amount')}
        />
      }
      warning={account && !form.release && (parseCents(form.amount) ?? 0) > Math.max(0, account.freeCents) ? t.goal.over(money(Math.max(0, account.freeCents))) : undefined}
      submitLabel={form.id ? undefined : form.release ? t.goal.release : t.goal.reserve}
      {...frame}
      onClose={onClose}
    >
      <Segmented label={t.goal.kind} options={ways} value={form.release ? 'release' : 'reserve'} onChange={(way) => edit({ release: way === 'release' })} />
      <div className="grid grid-cols-2 gap-4">
        <FormField label={t.field.account} htmlFor="account" error={errorOf('account')}>
          <SelectField id="account" options={optionsOf(ledger.accounts.filter(({ id }) => offered.some((one) => one.id === id)))} value={form.accountId} onChange={(accountId) => edit({ accountId })} placeholder={t.common.choose} invalid={Boolean(errorOf('account'))} />
        </FormField>
        <FormField label={t.field.date} htmlFor="date" error={errorOf('date')}><DateField id="date" value={form.date} onChange={(date) => edit({ date })} /></FormField>
      </div>
      <FormField label={t.field.notes} htmlFor="notes"><Textarea id="notes" rows={2} value={form.notes} onChange={(event) => edit({ notes: event.target.value })} /></FormField>
    </FormDialog>
  )
}
