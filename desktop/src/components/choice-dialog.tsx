import { useState, type ComponentProps, type ReactNode } from 'react'
import {
  AlertDialog, AlertDialogAction, AlertDialogCancel, AlertDialogContent, AlertDialogDescription, AlertDialogFooter, AlertDialogHeader, AlertDialogMedia, AlertDialogTitle,
} from '@/components/ui/alert-dialog'
import { t } from '@/strings'

/** A question whose answers are [choices], the expected one last, or to leave it as it was. [children] tell more of it. */
export function ChoiceDialog({ tile, title, body, choices, cancel = t.common.cancel, onClose, children }: {
  /** Who or what it is about. */
  tile?: ReactNode
  title: string
  body: string
  choices: { label: string; run: () => void; variant?: ComponentProps<typeof AlertDialogAction>['variant'] }[]
  /** The answer that leaves it as it was. */
  cancel?: string
  onClose: () => void
  children?: ReactNode
}) {
  // Read before the question takes the focus, which goes back to it if it is still there.
  const [opener] = useState(() => document.activeElement as HTMLElement | null)
  return (
    <AlertDialog open onOpenChange={(opened) => { if (!opened) onClose() }}>
      <AlertDialogContent onCloseAutoFocus={(event) => { if (opener?.isConnected && opener !== document.body) { event.preventDefault(); opener.focus({ preventScroll: true }) } }} className="data-[size=default]:sm:max-w-md">
        <AlertDialogHeader className="sm:has-data-[slot=alert-dialog-media]:grid-cols-[auto_1fr]">
          {tile && <AlertDialogMedia className="mb-0 size-auto bg-transparent">{tile}</AlertDialogMedia>}
          <AlertDialogTitle>{title}</AlertDialogTitle>
          <AlertDialogDescription>{body}</AlertDialogDescription>
        </AlertDialogHeader>
        <div className="grid grid-cols-1 gap-1.5 empty:hidden">{children}</div>
        <AlertDialogFooter>
          <AlertDialogCancel>{cancel}</AlertDialogCancel>
          {choices.map(({ label, run, variant }) => <AlertDialogAction key={label} variant={variant} onClick={run}>{label}</AlertDialogAction>)}
        </AlertDialogFooter>
      </AlertDialogContent>
    </AlertDialog>
  )
}
