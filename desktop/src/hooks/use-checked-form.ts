import { useState } from 'react'
import type { UseMutationResult } from '@tanstack/react-query'
import type { Outcome } from '@/data/api'
import { sameForm } from '@/lib/same-form'
import { t } from '@/strings'

/**
 * A form that is filled in here and checked by the service when it is saved. [controls] gives the
 * field on screen for each of the service's: what is wrong is told by it, or by the whole form.
 */
export function useCheckedForm<Form extends object>(opened: Form, { mutate, isPending }: UseMutationResult<Outcome, Error, Form>, controls: Record<string, string>, onClose: () => void) {
  const [form, setForm] = useState(opened)
  const [outcome, setOutcome] = useState<Outcome | null>(null)
  const control = controls[outcome?.field ?? '']
  const problem = outcome?.problem ? t.problem[outcome.problem] : undefined
  return {
    form,
    changed: !sameForm(form, opened),
    edit: (change: Partial<Form>) => { setOutcome(null); setForm((was) => ({ ...was, ...change })) },
    errorOf: (id: string) => (control === id ? problem : undefined),
    error: control ? undefined : problem,
    saving: isPending,
    onSubmit: () => mutate(form, {
      onSuccess: (next) => {
        if (!next.problem) return onClose()
        setOutcome(next)
        document.getElementById(controls[next.field ?? ''])?.focus()
      },
    }),
  }
}
