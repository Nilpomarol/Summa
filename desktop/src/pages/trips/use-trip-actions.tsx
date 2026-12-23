import { useState } from 'react'
import { List, PiggyBank } from 'lucide-react'
import { toast } from 'sonner'
import type { RowAction } from '@/components/data-table'
import { Consequences, DeleteDialog } from '@/components/delete-dialog'
import { openTrip, useArchiveTrip, useSaveTripBudget, useTrips, type Ledger, type TripRow } from '@/data/api'
import { useEditing } from '@/hooks/use-editing'
import { useUndoing } from '@/hooks/use-undoing'
import { money } from '@/lib/format'
import { t } from '@/strings'
import { openInMovements } from '@/pages/movements/finding'
import { BudgetDialog } from './budget-form'
import { TripTile } from './parts'
import { TripFormDialog } from './trip-form'

/** What is done to trips, from their list and from the page of each, with the [dialogs] to put in it. */
export function useTripActions(ledger: Ledger) {
  const trips = useTrips().data?.trips ?? []
  const [budgeted, setBudgeted] = useState<TripRow | null>(null)
  const { mutateAsync: saveBudget } = useSaveTripBudget()
  const { told } = useUndoing()
  const { create, actions: common, dialogs } = useEditing({
    open: openTrip,
    form: (opened, close) => <TripFormDialog ledger={ledger} opened={opened} onClose={close} />,
    archive: useArchiveTrip().mutateAsync,
    texts: { ...t.trip, deleteTitle: t.common.delete },
    question: (id, remove, close) => {
      const trip = trips.find((row) => row.id === id)!
      const movements = ledger.movements.filter(({ tripId, type }) => tripId === id && type !== 'refund').length
      return (
        <DeleteDialog tile={<TripTile trip={trip} medium />} title={t.trip.deleteTitle(trip.name)} body={t.trip.deleteBody} onConfirm={remove} onClose={close}>
          <Consequences>
            {movements === 0 ? t.trip.deleteUnused : t.trip.deleteMovements(movements)}
            {trip.budget && t.trip.deleteBudget(money(trip.budget.limitCents))}
            {trip.ownTags.length > 0 && t.trip.deleteTags(trip.ownTags)}
          </Consequences>
        </DeleteDialog>
      )
    },
  })
  const removeBudget = (id: string) => { setBudgeted(null); saveBudget({ id, amount: '' }).then(() => told(t.trip.budgetForm.removed), () => toast.error(t.failure.loadBody)) }
  const actions = (trip: TripRow): RowAction<TripRow>[] => {
    const [edit, remove] = common<TripRow>(trip.id)
    return [{ label: t.movement.see, icon: List, run: () => openInMovements({ filters: { trip: { values: [trip.id] } } }) }, edit, { label: t.trip.budget, icon: PiggyBank, run: () => setBudgeted(trip) }, remove]
  }
  return {
    create,
    actions,
    budget: setBudgeted,
    dialogs: <>{dialogs}{budgeted && <BudgetDialog trip={budgeted} trips={trips} onRemove={() => removeBudget(budgeted.id)} onClose={() => setBudgeted(null)} />}</>,
  }
}
