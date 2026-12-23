import { useRef, useState } from 'react'
import { BellOff, CirclePause, CirclePlay, CircleStop, Link2, ListChecks, Pencil, Plus, SkipForward } from 'lucide-react'
import { toast } from 'sonner'
import { ChoiceDialog } from '@/components/choice-dialog'
import type { RowAction } from '@/components/data-table'
import {
  askCandidates, askPayments, detectRecurring, openOccurrence, openTemplate, useArchiveRecurring, useSaveOccurrence, useSetRecurringStatus, useSkip,
  type DetectedRow, type Ledger, type Movement, type OccurrenceView, type RecurringRow,
} from '@/data/api'
import { useEditing } from '@/hooks/use-editing'
import { useUndoing } from '@/hooks/use-undoing'
import { money } from '@/lib/format'
import { t } from '@/strings'
import { OccurrenceDialog } from './occurrence-form'
import { nameOf, periodOf, RecurringTile } from './parts'
import { DetectedDialog, LinkDialog } from './pick-dialogs'
import { RecurringFormDialog } from './recurring-form'

type Open =
  | { what: 'occurrence'; item: RecurringRow; opened: OccurrenceView }
  | { what: 'link'; item: RecurringRow; movements: Movement[]; suggested: string[]; next: boolean }
  | { what: 'end'; item: RecurringRow; totalCents: number }
  | { what: 'detected'; detected: DetectedRow[] }

/** What its next occurrence is recorded as. */
export const registerLabel = ({ due, type }: RecurringRow) => (due > 0 ? t.recurring.register : type === 'income' ? t.recurring.addIncome : t.recurring.addPayment)

/** What is done to recurring items and their occurrences, from their list, the page of each and the reminder, with the [dialogs] to put in it. */
export function useRecurringActions(ledger: Ledger) {
  const [open, setOpen] = useState<Open | null>(null)
  const { mutate: setStatus } = useSetRecurringStatus()
  const { mutate: pass } = useSkip()
  const { told } = useUndoing()
  const save = useSaveOccurrence()
  // A second click before the first is saved would record the next one too.
  const busy = useRef(false)
  const editing = useEditing({
    open: openTemplate,
    form: (opened, close) => <RecurringFormDialog ledger={ledger} opened={opened} onClose={close} />,
    archive: useArchiveRecurring().mutateAsync,
    texts: t.recurring,
  })
  const show = (opening: Promise<Open>) => { opening.then(setOpen, () => toast.error(t.failure.loadBody)) }
  const close = () => setOpen(null)
  const register = (item: RecurringRow) => show(openOccurrence(item.id).then((opened) => ({ what: 'occurrence', item, opened })))
  /** Records it as expected, at once; one with no amount yet, or one the service finds wrong, opens its form instead. */
  const record = (item: RecurringRow) => {
    if (item.amountCents === null) return register(item)
    if (busy.current) return
    busy.current = true
    openOccurrence(item.id).then((opened) => save.mutate(opened.form, {
      onSuccess: ({ problem }) => { if (problem) setOpen({ what: 'occurrence', item, opened }); else told(t.recurring.registered(nameOf(item, ledger))) },
      onSettled: () => { busy.current = false },
    }), () => { busy.current = false; toast.error(t.failure.loadBody) })
  }
  /** Records every occurrence due of some items, each as expected and on its date; one the service finds wrong opens its form and stops there. */
  const recordAll = async (items: RecurringRow[]) => {
    if (busy.current) return
    busy.current = true
    let done = 0
    try {
      for (const item of items) {
        for (let left = item.due; left > 0; left--) {
          const opened = await openOccurrence(item.id)
          const { problem } = await save.mutateAsync(opened.form)
          if (problem) return setOpen({ what: 'occurrence', item, opened })
          done += 1
        }
      }
    } catch {
      toast.error(t.failure.save, { id: 'record-all' })
    } finally {
      busy.current = false
      if (done > 0) told(t.recurring.registeredAll(done), done)
    }
  }
  const link = (item: RecurringRow, next: boolean) => show(askCandidates(item.id, !next).then(({ ids, suggestedIds }) => ({
    what: 'link', item, next, suggested: suggestedIds, movements: ids.flatMap((id) => ledger.movements.find((movement) => movement.id === id) ?? []),
  })))
  const resume = ({ id }: RecurringRow) => setStatus({ id, status: 'ACTIVE' })
  const pause = ({ id }: RecurringRow) => setStatus({ id, status: 'PAUSED' })
  const skip = ({ id }: RecurringRow, all = false) => { close(); pass({ id, all }, { onSuccess: () => told(all ? t.recurring.skippedAll : t.recurring.skipped) }) }
  return {
    create: editing.create,
    register,
    record,
    recordAll,
    skip: (item: RecurringRow) => skip(item),
    resume,
    /** Which one is being recorded now. */
    recording: save.isPending ? save.variables?.templateId : undefined,
    detect: () => show(detectRecurring().then((detected) => ({ what: 'detected', detected }))),
    actions: (item: RecurringRow): RowAction<RecurringRow>[] => {
      const { id, status, due, payments } = item
      return [
        ...(status !== 'ACTIVE' ? [] : [
          ...(due > 0
            ? [{ label: t.recurring.register, icon: Plus, run: () => record(item) }, { label: t.recurring.changeFirst, icon: Pencil, run: () => register(item) }]
            : [{ label: registerLabel(item), icon: Plus, run: () => register(item) }]),
          { label: t.recurring.recorded, icon: ListChecks, run: () => link(item, true) },
          { label: t.recurring.skip(periodOf(item)), icon: SkipForward, run: () => skip(item) },
          ...(due > 1 ? [{ label: t.recurring.skipAll, icon: BellOff, run: () => skip(item, true) }] : []),
        ]),
        { label: t.recurring.link, icon: Link2, run: () => link(item, false) },
        status === 'ACTIVE'
          ? { label: t.recurring.pause, icon: CirclePause, run: () => pause(item) }
          : { label: t.recurring.resume, icon: CirclePlay, run: () => resume(item) },
        ...(status === 'ENDED' ? [] : [{ label: t.recurring.end, icon: CircleStop, run: () => show(askPayments(id).then(({ totalCents }) => ({ what: 'end', item, totalCents }))) }]),
        // One with payments is ended, so they keep saying what they were.
        ...editing.actions<RecurringRow>(id).filter(({ destructive }) => !destructive || payments === 0),
      ]
    },
    dialogs: (
      <>
        {editing.dialogs}
        {open?.what === 'occurrence' && <OccurrenceDialog ledger={ledger} item={open.item} opened={open.opened} onSkip={() => skip(open.item)} onRecorded={() => link(open.item, true)} onClose={close} />}
        {open?.what === 'link' && <LinkDialog ledger={ledger} {...open} onClose={close} />}
        {open?.what === 'detected' && <DetectedDialog ledger={ledger} detected={open.detected} onClose={close} />}
        {open?.what === 'end' && (
          <ChoiceDialog
            tile={<RecurringTile large item={open.item} ledger={ledger} />}
            title={t.recurring.endTitle(nameOf(open.item, ledger))}
            body={t.recurring.endBody}
            choices={[
              ...(open.item.status === 'ACTIVE' ? [{ label: t.recurring.pause, variant: 'secondary' as const, run: () => { pause(open.item); close() } }] : []),
              { label: t.recurring.endRun, variant: 'destructive', run: () => { setStatus({ id: open.item.id, status: 'ENDED' }); close() } },
            ]}
            onClose={close}
          >
            {open.item.payments > 0 && <p className="mt-1 font-medium tabular-nums sm:col-start-2">{(open.item.type === 'income' ? t.recurring.incomes : t.recurring.payments)(open.item.payments)} · {t.recurring.inTotal(money(open.totalCents))}</p>}
          </ChoiceDialog>
        )}
      </>
    ),
  }
}
