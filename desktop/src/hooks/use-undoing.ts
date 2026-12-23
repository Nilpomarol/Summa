import { toast } from 'sonner'
import { useUndo } from '@/data/api'
import { t } from '@/strings'

/** A page's own keys rest while a form or a question is over it. */
export const noDialog = () => !document.querySelector('[data-slot=dialog-content], [data-slot=alert-dialog-content]')

/** [told] says what was done, with a way to take it back: only the last or, when it was several [times], each of them; Ctrl+Z does it anywhere in the app. */
export function useUndoing() {
  const { mutateAsync } = useUndo()
  const undo = async (times = 1) => {
    toast.dismiss('undo')
    // One that fails has said so, and the rest stay as they were.
    try { for (let left = times; left > 0; left--) await mutateAsync({}) } catch { /* told */ }
  }
  return { undo: () => void undo(), told: (what: string, times = 1) => toast(what, { id: 'undo', duration: 8000, action: { label: t.common.undo, onClick: () => void undo(times) } }) }
}
