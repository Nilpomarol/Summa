import { useRef, useState } from 'react'
import { sameForm } from '@/lib/same-form'

export type Change<Form> = Partial<Form> | ((form: Form) => Partial<Form>)

/**
 * A form being filled in. An edit shows at once and is sent to the service, which answers with the
 * form and what follows from the edit: a share that takes the rest, a category that no longer fits.
 * Edits are answered one by one, and an answer shows only once none is waiting, so typing on is never undone.
 */
export function useServedForm<Form extends object, View extends { form: Form }>(opened: View, answer: (before: Form, after: Form) => Promise<View>) {
  const [view, setView] = useState(opened)
  const answered = useRef(opened.form)
  const waiting = useRef(0)
  const queue = useRef(Promise.resolve())

  const edit = (change: Change<Form>) => {
    const changed = (form: Form) => ({ ...form, ...(typeof change === 'function' ? change(form) : change) })
    setView((shown) => ({ ...shown, form: changed(shown.form) }))
    waiting.current += 1
    queue.current = queue.current.then(async () => {
      const after = changed(answered.current)
      const answerTo = await answer(answered.current, after).catch((error: unknown) => { console.error(error); return null })
      // Without an answer what was typed stays; saving will tell if the service is gone.
      answered.current = answerTo?.form ?? after
      waiting.current -= 1
      if (answerTo && waiting.current === 0) setView(answerTo)
    })
  }

  /** The form with every edit answered, as it can be saved. */
  const settled = () => queue.current.then(() => answered.current)

  return { view, edit, settled, changed: !sameForm(view.form, opened.form) }
}
