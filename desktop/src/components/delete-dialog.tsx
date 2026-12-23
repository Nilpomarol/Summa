import type { ReactNode } from 'react'
import { ChoiceDialog } from '@/components/choice-dialog'
import { t } from '@/strings'

/** What going takes with it, in the question about it. */
export const Consequences = ({ children }: { children: ReactNode[] }) => {
  const told = children.filter(Boolean)
  return told.length > 0 && <ul className="grid gap-2.5 rounded-lg bg-foreground/5 p-3 text-left text-sm">{told.map((one, at) => <li key={at} className="grid gap-1">{one}</li>)}</ul>
}

/** Asked before deleting what takes other things with it, which [children] tell. */
export const DeleteDialog = ({ confirm = t.common.delete, onConfirm, ...question }: { tile?: ReactNode; title: string; body: string; confirm?: string; onConfirm: () => void; onClose: () => void; children?: ReactNode }) => (
  <ChoiceDialog {...question} choices={[{ label: confirm, run: onConfirm, variant: 'destructive' }]} />
)
