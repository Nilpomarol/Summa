import { useState, type ReactNode } from 'react'
import { Pencil, Trash2 } from 'lucide-react'
import { toast } from 'sonner'
import type { RowAction } from '@/components/data-table'
import { DeleteDialog } from '@/components/delete-dialog'
import type { Outcome } from '@/data/api'
import { useUndoing } from '@/hooks/use-undoing'
import { t } from '@/strings'

/** Making, changing and deleting the things of one page, from their list and from the page of each, with the [dialogs] to put in it. */
export function useEditing<Form, What extends { id?: string }>({ open, form, archive, texts, question }: {
  /** Brings the form of one to change, or of a new one. */
  open: (what: What) => Promise<Form>
  form: (opened: Form, close: () => void) => ReactNode
  archive: (input: { id: string }) => Promise<Outcome>
  texts: { deleteTitle: string; deleteBody: string; deleted: string }
  /** What is asked before deleting one, when [texts] do not say enough. */
  question?: (id: string, remove: () => void, close: () => void) => ReactNode
}) {
  const [opened, setOpened] = useState<Form | null>(null)
  const [deleting, setDeleting] = useState<string | null>(null)
  const { told } = useUndoing()
  const start = (what: What) => { open(what).then(setOpened, () => toast.error(t.failure.loadBody)) }
  // Told by the promise: its own page, if this is it, is gone by the time it is answered.
  const remove = (id: string) => { setDeleting(null); archive({ id }).then(({ problem }) => { if (problem) toast.error(t.problem[problem]); else told(texts.deleted) }, () => {}) }
  return {
    start,
    create: () => start({} as What),
    actions: <T,>(id: string): RowAction<T>[] => [
      { label: t.common.edit, icon: Pencil, run: () => start({ id } as What) },
      { label: t.common.delete, icon: Trash2, destructive: true, keys: { label: t.key.delete, key: 'Delete' }, run: () => setDeleting(id) },
    ],
    dialogs: (
      <>
        {opened !== null && form(opened, () => setOpened(null))}
        {deleting !== null && (question
          ? question(deleting, () => remove(deleting), () => setDeleting(null))
          : <DeleteDialog title={texts.deleteTitle} body={texts.deleteBody} onConfirm={() => remove(deleting)} onClose={() => setDeleting(null)} />)}
      </>
    ),
  }
}
