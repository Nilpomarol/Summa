import { useState } from 'react'
import { CircleCheck, CirclePause, CirclePlay, HandCoins, PiggyBank } from 'lucide-react'
import { toast } from 'sonner'
import { ChoiceDialog } from '@/components/choice-dialog'
import type { RowAction } from '@/components/data-table'
import { openAllocation, openGoal, useArchiveAllocation, useArchiveGoal, useCompleteGoal, useSetGoalStatus, type GoalRow, type Ledger } from '@/data/api'
import { useEditing } from '@/hooks/use-editing'
import { money } from '@/lib/format'
import { t } from '@/strings'
import { AllocationDialog } from './allocation-form'
import { GoalFormDialog } from './goal-form'

/** What is done to [goals] and to the money put aside for them, from their list and from the page of each, with the [dialogs] to put in it. */
export function useGoalActions(ledger: Ledger, goals: GoalRow[]) {
  const [completing, setCompleting] = useState<GoalRow | null>(null)
  const setStatus = useSetGoalStatus()
  const complete = useCompleteGoal()
  const editing = useEditing({
    open: openGoal,
    form: (opened, close) => <GoalFormDialog ledger={ledger} opened={opened} onClose={close} />,
    archive: useArchiveGoal().mutateAsync,
    texts: t.goal,
  })
  const allocations = useEditing({
    open: openAllocation,
    form: (opened, close) => <AllocationDialog ledger={ledger} goal={goals.find(({ id }) => id === opened.form.goalId)!} opened={opened} onClose={close} />,
    archive: useArchiveAllocation().mutateAsync,
    texts: t.allocation,
  })
  const finish = (goal: GoalRow, release: boolean | null) => {
    setCompleting(null)
    complete.mutate({ id: goal.id, release }, { onSuccess: ({ question }) => { if (question) setCompleting(goal); else toast(t.goal.completed) } })
  }
  const reserve = ({ id }: GoalRow) => allocations.start({ goalId: id })
  const release = ({ id }: GoalRow) => allocations.start({ goalId: id, release: true })
  return {
    create: editing.create,
    reserve,
    release,
    complete: (goal: GoalRow) => finish(goal, null),
    allocationActions: allocations.actions,
    correct: (id: string) => allocations.start({ id }),
    actions: (goal: GoalRow): RowAction<GoalRow>[] => [
      ...(canReserve(goal) ? [{ label: t.goal.reserve, icon: PiggyBank, run: () => reserve(goal) }] : []),
      ...(canRelease(goal) ? [{ label: t.goal.release, icon: HandCoins, run: () => release(goal) }] : []),
      ...(goal.status === 'ACTIVE'
        ? [{ label: t.goal.pause, icon: CirclePause, run: () => setStatus.mutate({ id: goal.id, status: 'PAUSED' }) }]
        : [{ label: t.goal.resume, icon: CirclePlay, run: () => setStatus.mutate({ id: goal.id, status: 'ACTIVE' }) }]),
      ...(goal.status === 'COMPLETED' ? [] : [{ label: t.goal.complete, icon: CircleCheck, run: () => finish(goal, null) }]),
      ...editing.actions<GoalRow>(goal.id),
    ],
    dialogs: (
      <>
        {editing.dialogs}
        {allocations.dialogs}
        {completing && (
          <ChoiceDialog
            title={t.goal.completeTitle}
            body={t.goal.completeBody(money(completing.savedCents))}
            choices={[{ label: t.goal.completeKeep, run: () => finish(completing, false), variant: 'outline' }, { label: t.goal.completeRelease, run: () => finish(completing, true) }]}
            onClose={() => setCompleting(null)}
          />
        )}
      </>
    ),
  }
}

export const canReserve = ({ dedicated, status }: GoalRow) => !dedicated && status !== 'COMPLETED'
export const canRelease = ({ dedicated, savedCents }: GoalRow) => !dedicated && savedCents > 0
