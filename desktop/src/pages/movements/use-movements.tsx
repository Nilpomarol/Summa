import { useState } from 'react'
import { Copy, MapPin, Pencil, Shapes, Tag, Trash2, Undo2, Wallet, type LucideIcon } from 'lucide-react'
import { useHotkeys } from 'react-hotkeys-hook'
import { toast } from 'sonner'
import { categoryOptions, optionsOf } from '@/components/cells'
import type { RowAction } from '@/components/data-table'
import type { Option } from '@/components/option-picker'
import { ChoiceDialog } from '@/components/choice-dialog'
import {
  correctSettlement, editForm, inUse, openContribution, openForm, openRefund, useDeleteMovements, useDuplicate, useFile,
  type ContributionForm, type FiledBy, type FormView, type Ledger, type Movement, type RefundView, type SettlementView, type Starts,
} from '@/data/api'
import { noDialog, useUndoing } from '@/hooks/use-undoing'
import { inputCents, isoDate, money, shortDate } from '@/lib/format'
import { ContributionDialog } from '@/pages/accounts/contribution-form'
import { SettlementDialog } from '@/pages/people/settlement-form'
import { t } from '@/strings'
import { NONE } from './finding'
import { MovementFormDialog } from './movement-form'
import { RefundDialog } from './refund-form'

const hasForm = ({ type }: Movement) => type === 'expense' || type === 'income' || type === 'transfer'

type Open = { form: 'movement'; view: FormView } | { form: 'refund'; opened: RefundView } | { form: 'contribution'; opened: ContributionForm } | { form: 'settlement'; opened: SettlementView }

/**
 * Everything that is done to movements, for any page that lists them: the actions of its table, the
 * key for a new one, which [starts] with what it says (or with none, when there can be no new one), and the [dialogs] to put in it.
 */
export function useMovements(ledger: Ledger, starts: Starts | null = {}) {
  const { categories, trips, tags, accounts, accountOf } = ledger
  const { mutate: file } = useFile()
  const { mutate: duplicate } = useDuplicate()
  const { mutate: remove } = useDeleteMovements()
  const [open, setOpen] = useState<Open | null>(null)
  /** A recurring payment being deleted, which may then be due again. */
  const [dueAgain, setDueAgain] = useState<{ id: string; gone: () => void } | null>(null)
  const { told } = useUndoing()

  const show = (opening: Promise<Open>) => { opening.then(setOpen, () => toast.error(t.failure.loadBody)) }
  const recordWith = (starts: Starts) => show(openForm(starts).then((view) => ({ form: 'movement', view })))
  /** A transfer to an account, from the one that is used for all. */
  const moveInto = (id: string) => show(openForm({}).then(({ form }) => editForm(form, { ...form, type: 'TRANSFER', destinationAccountId: id })).then((view) => ({ form: 'movement', view })))
  const record = () => recordWith(starts ?? {})
  const correct = (movement: Movement) => {
    if (hasForm(movement)) show(openForm({ id: movement.id }).then((view) => ({ form: 'movement', view })))
    else if (movement.type === 'contribution') show(openContribution(movement.id).then((opened) => ({ form: 'contribution', opened })))
    else if (movement.type === 'refund') show(openRefund(movement.id).then((opened) => ({ form: 'refund', opened })))
    else if (movement.peopleIds.some((id) => ledger.personOf.get(id)?.archived)) toast(t.movement.personGone)
    else show(correctSettlement(movement.id).then((opened) => ({ form: 'settlement', opened })))
  }
  const refund = ({ id, accountId, shared, totalCents }: Movement) => setOpen({
    form: 'refund',
    opened: { form: { expenseId: id, id: null, amount: inputCents(totalCents), actualAmount: '', accountId, date: isoDate(new Date()), notes: '' }, shared, leftCents: totalCents },
  })
  const discard = (ids: string[], gone: () => void, rewind?: boolean) => remove({ ids, rewind }, {
    onSuccess: ({ question }) => {
      if (question) return setDueAgain({ id: ids[0], gone })
      gone()
      told(t.movement.deleted(ids.length))
    },
  })
  useHotkeys('ctrl+n', record, { preventDefault: true, enabled: () => starts !== null && noDialog() })

  function actions<M extends Movement>(rows: M[]): RowAction<M>[] {
    const [first, ...others] = rows
    const alone = others.length === 0
    // Several can share a category only when all are expenses or all are income.
    const kind = rows.every((m) => m.type === first.type) && (first.type === 'expense' || first.type === 'income') ? first.type : null
    // Each is offered only where the service takes it, for all of them alike.
    const recorded = rows.every((m) => m.type === 'expense' || m.type === 'income')
    const fitting = recorded ? inUse(tags).filter(({ tripIds }) => rows.every(({ tripId }) => tripId !== null && tripIds.includes(tripId))) : []
    const own = inUse(accounts).filter(({ shared }) => !shared)
    const movable = recorded && rows.every((m) => own.includes(accountOf.get(m.accountId)!))
    const filing = (by: FiledBy, label: string, icon: LucideIcon, options: Option[], none?: string): RowAction<M> | false => options.length > 0 && {
      label, icon,
      options: none ? [...options, { value: NONE, label: none }] : options,
      choose: (chosen, value) => file({ ids: chosen.map(({ id }) => id), by, to: value === NONE ? null : value }, { onSuccess: () => told(t.movement.filed(chosen.length)) }),
    }
    const offered: (RowAction<M> | false)[] = [
      alone && { label: t.common.edit, icon: Pencil, keys: { label: t.key.enter, key: 'Enter' }, run: () => correct(first) },
      alone && hasForm(first) && { label: t.common.duplicate, icon: Copy, keys: { label: 'Ctrl+D', key: 'd', ctrl: true }, run: () => duplicate({ id: first.id }, { onSuccess: ({ problem }) => { if (problem) toast.error(t.problem[problem]) } }) },
      alone && first.type === 'expense' && first.totalCents > 0 && { label: t.movement.refund, icon: Undo2, run: () => refund(first) },
      // A refund is told on its expense, so it is there that it is found.
      ...(alone && first.refundedCents > 0 ? ledger.movements.filter(({ refundsId }) => refundsId === first.id).map((one) => ({ label: t.movement.editRefundOf(money(one.amountCents), shortDate(one.date)), icon: Undo2, run: () => correct(one) })) : []),
      kind !== null && filing('CATEGORY', t.field.category, Shapes, categoryOptions(inUse(categories).filter(({ types }) => types.includes(kind)), true), t.noCategory),
      recorded && filing('TRIP', t.field.trip, MapPin, optionsOf(inUse(trips)), t.noTrip),
      filing('TAG', t.field.tag, Tag, optionsOf(fitting), t.noTag),
      movable && own.length > 1 && filing('ACCOUNT', t.field.account, Wallet, optionsOf(own)),
      {
        label: t.common.delete, icon: Trash2, destructive: true, keys: { label: t.key.delete, key: 'Delete' },
        run: (chosen, gone) => discard(chosen.map(({ id }) => id), gone),
      },
    ]
    return offered.filter((action) => action !== false)
  }

  const close = () => setOpen(null)
  const dialogs = (
    <>
      {open?.form === 'movement' && <MovementFormDialog ledger={ledger} opened={open.view} onClose={close} />}
      {open?.form === 'refund' && <RefundDialog ledger={ledger} opened={open.opened} onClose={close} />}
      {open?.form === 'settlement' && <SettlementDialog ledger={ledger} opened={open.opened} onClose={close} />}
      {open?.form === 'contribution' && <ContributionDialog ledger={ledger} opened={open.opened} onClose={close} />}
      {dueAgain !== null && (
        <ChoiceDialog
          title={t.movement.deleteTitle}
          body={t.movement.dueAgain}
          choices={[
            { label: t.common.delete, run: () => discard([dueAgain.id], dueAgain.gone, false), variant: 'outline' },
            { label: t.movement.deleteDueAgain, run: () => discard([dueAgain.id], dueAgain.gone, true) },
          ]}
          onClose={() => setDueAgain(null)}
        />
      )}
    </>
  )
  return { record, recordWith, moveInto, correct, actions, dialogs }
}
