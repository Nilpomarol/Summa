import { useState } from 'react'
import { FolderPlus, Gauge, List, Pencil, Trash2 } from 'lucide-react'
import { toast } from 'sonner'
import type { RowAction } from '@/components/data-table'
import { Consequences, DeleteDialog } from '@/components/delete-dialog'
import { askArchiveCategory, openCategory, openLimit, useArchiveCategory, useRemoveLimit, type CategoryForm, type CategoryFormView, type CategoryRow, type CategorySection, type Ledger, type LimitForm } from '@/data/api'
import { useUndoing } from '@/hooks/use-undoing'
import { freeColor } from '@/lib/icons'
import { t } from '@/strings'
import { daysOf, openInMovements } from '@/pages/movements/finding'
import { CategoryFormDialog } from './category-form'
import { LimitDialog } from './limit-form'
import { CategoryTile, insideOf, nameOf, type Side } from './parts'

type Open = { form: 'category'; opened: CategoryFormView } | { form: 'limit'; row: CategoryRow; opened: LimitForm } | { form: 'archive'; row: CategoryRow; recurring: number; budgets: number }

/** What is done to categories, from their list and from the page of each, where a new one starts on the [side] in sight, with the [dialogs] to put in it. */
export function useCategoryActions(ledger: Ledger, section: CategorySection, side: Side) {
  const [open, setOpen] = useState<Open | null>(null)
  const { mutateAsync: archive } = useArchiveCategory()
  const { mutateAsync: removeLimit } = useRemoveLimit()
  const { told } = useUndoing()
  const show = (opening: Promise<Open>) => { opening.then(setOpen, () => toast.error(t.failure.loadBody)) }
  const form = (what: { id?: string; parentId?: string; kind?: CategoryForm['kind'] }) => show(openCategory({ ...what, color: freeColor(ledger.categories) }).then((opened) => ({ form: 'category', opened })))

  /** Only what is spent has a limit. */
  const limit = side === 'expense' ? (row: CategoryRow) => { if (row.id) show(openLimit(row.id).then((opened) => ({ form: 'limit', row, opened }))) } : undefined

  /** None for what has no category. [month] is the one looked at. */
  const actions = (row: CategoryRow, month: string): RowAction<CategoryRow>[] => row.id === null ? [] : actionsOf(row, row.id, month)
  const actionsOf = (row: CategoryRow, id: string, month: string): RowAction<CategoryRow>[] => [
    { label: t.movement.see, icon: List, run: () => openInMovements({ type: side, filters: { category: { values: [id] }, date: daysOf(month) } }) },
    { label: t.common.edit, icon: Pencil, run: () => form({ id }) },
    ...(limit ? [{ label: t.category.limit.name, icon: Gauge, run: () => limit(row) }] : []),
    ...(row.parentId === null ? [{ label: t.category.newInside, icon: FolderPlus, run: () => form({ parentId: id }) }] : []),
    {
      label: t.common.delete, icon: Trash2, destructive: true, keys: { label: t.key.delete, key: 'Delete' },
      run: () => show(askArchiveCategory(id).then(({ recurring, budgets }) => ({ form: 'archive', row, recurring, budgets }))),
    },
  ]

  const close = () => setOpen(null)
  // Told by the promise: the category's own page, if this is it, is gone by the time it is answered.
  const remove = (id: string) => { close(); archive({ id }).then(() => told(t.category.deleted), () => {}) }
  const removeOf = (id: string) => { close(); removeLimit({ id }).then(() => told(t.category.limit.removed), () => {}) }
  const inside = open?.form === 'archive' ? insideOf(section, open.row) : []
  const dialogs = (
    <>
      {open?.form === 'category' && <CategoryFormDialog ledger={ledger} opened={open.opened} onClose={close} />}
      {open?.form === 'limit' && <LimitDialog row={open.row} opened={open.opened} onRemove={removeOf} onClose={close} />}
      {open?.form === 'archive' && (
        <DeleteDialog tile={<CategoryTile row={open.row} medium />} title={t.category.deleteTitle(nameOf(open.row))} body={t.category.deleteBody} onConfirm={() => remove(open.row.id!)} onClose={close}>
          <Consequences>
            {inside.length > 0 && <><span className="flex flex-wrap gap-x-3 gap-y-1">{inside.map((row) => <span key={row.id} className="flex items-center gap-1.5 font-medium"><CategoryTile row={row} />{nameOf(row)}</span>)}</span><span className="text-muted-foreground">{t.category.deleteInside(inside.length)}</span></>}
            {open.budgets > 0 && t.category.deleteBudgets(open.budgets)}
            {open.recurring > 0 && t.category.deleteRecurring(open.recurring)}
          </Consequences>
        </DeleteDialog>
      )}
    </>
  )
  return { create: () => form({ kind: side === 'income' ? 'INCOME' : 'EXPENSE' }), actions, limit, dialogs }
}
