import { editForm, type FormView, type MovementForm } from '@/data/api'
import { useServedForm, type Change as ServedChange } from '@/hooks/use-served-form'

export type Change = ServedChange<MovementForm>
export type Edit = (change: Change) => void

export const useMovementForm = (opened: FormView) => useServedForm(opened, editForm)
