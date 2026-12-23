import { useRef, useState, type ReactNode } from 'react'
import { toast } from 'sonner'
import { ChoiceDialog } from '@/components/choice-dialog'
import { PickList } from '@/components/pick-list'
import { Button } from '@/components/ui/button'
import { discardRestore, openRestore, useRestore, type Restore, type BackupCopy } from '@/data/api'
import { capitalized } from '@/lib/format'
import { t } from '@/strings'
import { when } from './when'

const s = t.settings
const FILE = 'file'
const size = (bytes: number) => `${Math.max(1, Math.round(bytes / 1024)).toLocaleString('ca')} kB`
const check = (source: File | string) => openRestore(source).catch(() => ({ problem: 'BACKUP_UNREADABLE', at: null }) as Restore)

/** Goes back to one of the folder's backups or to any other file, saying what that loses and what [safety] there is; without one there is nothing to lose. */
export function RestoreDialog({ copies: made, safety, onClose }: { copies: BackupCopy[]; safety?: ReactNode; onClose: () => void }) {
  const [picked, setPicked] = useState(made.slice(0, 1).map(({ name }) => name))
  const [other, setOther] = useState<{ file: File; at: string } | null>(null)
  const input = useRef<HTMLInputElement>(null)
  const restore = useRestore()
  const copies = made.map(({ name, at, bytes }) => ({ id: name, at, note: size(bytes) }))
  const rows = other ? [{ id: FILE, at: other.at, note: other.file.name }, ...copies] : copies
  const chosen = rows.find(({ id }) => id === picked[0])

  /** Another file is looked into at once, for its date and in case it is no backup. */
  const read = async (file: File) => {
    const { problem, at } = await check(file)
    if (problem) return void toast.error(t.problem[problem])
    discardRestore()
    setOther({ file, at: at! })
    setPicked([FILE])
  }
  const run = async () => {
    const { problem } = await check(picked[0] === FILE ? other!.file : picked[0])
    if (problem) return void toast.error(t.problem[problem])
    // The answer comes once this dialog is gone, when a mutation's own callbacks are no longer called; what fails to be asked is told by them all.
    const done = await restore.mutateAsync({}).catch(() => null)
    if (done?.problem) toast.error(t.problem[done.problem])
    else if (done) toast(s.restored)
  }
  return (
    <ChoiceDialog title={s.restoreTitle} body={s.restoreBody} choices={chosen ? [{ label: s.restoreRun, variant: safety ? 'destructive' : 'default', run }] : []} onClose={onClose}>
      {rows.length > 0
        ? <PickList single rows={rows.map(({ id, at, note }) => ({ id, title: capitalized(when(at)), note }))} picked={picked} onPick={setPicked} />
        : <p className="rounded-lg bg-foreground/5 p-3 text-muted-foreground">{safety ? s.none : s.noneYet}</p>}
      <Button variant="outline" className="mt-1 justify-self-start" onClick={() => input.current?.click()}>{rows.length > 0 ? s.otherFile : s.pickFile}</Button>
      <input ref={input} type="file" accept=".gfbackup" hidden aria-label={s.otherFile} onChange={({ target }) => { const file = target.files?.[0]; target.value = ''; if (file) read(file) }} />
      {chosen && safety && (
        <div role="status" className="mt-1 rounded-lg bg-foreground/5 p-3">
          <p className="font-medium text-alert">{s.loses(s.of(when(chosen.at)))}</p>
          <p className="text-xs text-muted-foreground">{safety}</p>
        </div>
      )}
    </ChoiceDialog>
  )
}
