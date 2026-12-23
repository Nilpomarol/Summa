import { AmountHead } from '@/components/amount-head'
import { NO_COLOR } from '@/components/cells'
import { FormDialog, FormField } from '@/components/form-parts'
import { Segmented } from '@/components/segmented'
import { FieldDescription } from '@/components/ui/field'
import { useSaveLimit, type CategoryRow, type LimitForm } from '@/data/api'
import { useCheckedForm } from '@/hooks/use-checked-form'
import { money } from '@/lib/format'
import { t } from '@/strings'
import { CategoryTile, nameOf } from './parts'

const controls: Record<string, string> = { AMOUNT: 'amount' }
const periods = [{ value: 'month', label: t.category.limit.month }, { value: 'year', label: t.category.limit.year }] as const

/** Sets the most to spend in a category, changes it or takes it away. */
export function LimitDialog({ row, opened, onRemove, onClose }: { row: CategoryRow; opened: LimitForm; onRemove: (id: string) => void; onClose: () => void }) {
  const { form, edit, errorOf, ...frame } = useCheckedForm(opened, useSaveLimit(), controls, onClose)
  const { averageCents } = row.figures
  const { id } = opened
  return (
    <FormDialog
      title={id ? t.category.limit.change : t.category.limit.set}
      tint={row.color ?? NO_COLOR}
      head={<AmountHead tile={<CategoryTile row={row} large />} title={`${t.category.limit.name} · ${nameOf(row)}`} note={averageCents > 0 && t.category.limit.average(money(averageCents))} value={form.amount} onChange={(amount) => edit({ amount })} error={errorOf('amount')} />}
      otherwise={id ? { label: t.category.limit.remove, run: () => onRemove(id) } : undefined}
      {...frame}
      onClose={onClose}
    >
      <FormField label={t.category.limit.period}>
        <Segmented label={t.category.limit.period} options={periods} value={form.yearly ? 'year' : 'month'} onChange={(period) => edit({ yearly: period === 'year' })} />
        <FieldDescription>{form.yearly ? t.category.limit.yearHelp : t.category.limit.monthHelp}</FieldDescription>
      </FormField>
    </FormDialog>
  )
}
