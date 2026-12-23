import { useState } from 'react'
import { HandCoins, Pencil, Trash2 } from 'lucide-react'
import { toast } from 'sonner'
import type { RowAction } from '@/components/data-table'
import { DeleteDialog } from '@/components/delete-dialog'
import { askArchive, openAccount, useArchiveAccount, type AccountFormView, type AccountRow, type ContributionForm, type Ledger } from '@/data/api'
import { useUndoing } from '@/hooks/use-undoing'
import { freeColor } from '@/lib/icons'
import { t } from '@/strings'
import { AccountFormDialog } from './account-form'
import { ContributionDialog, newContribution } from './contribution-form'

type Open = { form: 'account'; opened: AccountFormView } | { form: 'contribution'; opened: ContributionForm } | { form: 'archive'; account: AccountRow; recurring: number; goals: string[] }

/** What is done to accounts, from their list and from the page of each, with the [dialogs] to put in it. */
export function useAccountActions(ledger: Ledger) {
  const [open, setOpen] = useState<Open | null>(null)
  const { mutateAsync: archive } = useArchiveAccount()
  const { told } = useUndoing()
  const show = (opening: Promise<Open>) => { opening.then(setOpen, () => toast.error(t.failure.loadBody)) }
  const form = (id?: string) => show(openAccount({ id, color: freeColor(ledger.accounts) }).then((opened) => ({ form: 'account', opened })))
  const contribute = ({ id }: AccountRow) => setOpen({ form: 'contribution', opened: newContribution(id) })

  const actions = (account: AccountRow): RowAction<AccountRow>[] => [
    { label: t.common.edit, icon: Pencil, run: () => form(account.id) },
    ...(account.shared ? [{ label: t.contribution.run, icon: HandCoins, run: () => contribute(account) }] : []),
    {
      label: t.common.delete, icon: Trash2, destructive: true, keys: { label: t.key.delete, key: 'Delete' },
      run: () => show(askArchive(account.id).then((affected) => ({ form: 'archive', account, ...affected }))),
    },
  ]

  const close = () => setOpen(null)
  // Told by the promise: the account's own page, if this is it, is gone by the time it is answered.
  const remove = ({ id }: AccountRow) => { close(); archive({ id }).then(() => told(t.account.deleted), () => {}) }
  const dialogs = (
    <>
      {open?.form === 'account' && <AccountFormDialog opened={open.opened} onClose={close} />}
      {open?.form === 'contribution' && <ContributionDialog ledger={ledger} opened={open.opened} onClose={close} />}
      {open?.form === 'archive' && (
        <DeleteDialog title={t.account.deleteTitle} body={t.account.deleteBody} confirm={open.recurring > 0 ? t.account.pauseAndDelete : undefined} onConfirm={() => remove(open.account)} onClose={close}>
          {open.recurring > 0 && <p className="text-sm">{t.account.deleteRecurring(open.recurring)}</p>}
          {open.goals.length > 0 && <p className="text-sm text-alert">{t.account.deleteGoals(open.goals)}</p>}
        </DeleteDialog>
      )}
    </>
  )
  return { create: () => form(), contribute, actions, dialogs }
}
