import { useState } from 'react'
import { DatabaseZap, Hourglass, ServerCrash } from 'lucide-react'
import { Band } from '@/components/band'
import { Button } from '@/components/ui/button'
import { openFolder, restartService, useOpenAgain, type StartView } from '@/data/api'
import { RestoreDialog } from '@/pages/settings/restore-dialog'
import { t } from '@/strings'
import { Frame } from './frame'

const s = t.start

/** The data is there and does not open: what is wrong with it, and going back to a backup. */
export function Unopened({ start: { state, detail, databaseFile, copies } }: { start: StartView }) {
  const [restoring, setRestoring] = useState(false)
  const again = useOpenAgain()
  const newer = state === 'NEWER'
  return (
    <Frame>
      <Band
        tone="warn" icon={newer ? Hourglass : DatabaseZap} title={newer ? s.newer : s.broken} body={newer ? s.newerBody : s.brokenBody} className="m-auto w-full max-w-2xl"
        actions={<>
          <Button variant={newer ? 'outline' : 'default'} onClick={() => setRestoring(true)}>{t.settings.restore}</Button>
          {!newer && <Button variant="outline" disabled={again.isPending} onClick={() => again.mutate({})}>{t.settings.again}</Button>}
          <Button variant="outline" onClick={() => openFolder(false)}>{t.settings.openFolder}</Button>
        </>}
        foot={<Detail lines={newer ? [databaseFile] : [databaseFile, detail]} />}
      />
      {restoring && <RestoreDialog copies={copies} safety={s.kept} onClose={() => setRestoring(false)} />}
    </Frame>
  )
}

/** The service behind the pages never began to answer. */
export function Stopped({ error }: { error: unknown }) {
  const [trying, setTrying] = useState(false)
  const again = () => { setTrying(true); void restartService().finally(() => setTrying(false)) }
  return (
    <Frame>
      <Band
        tone="warn" icon={ServerCrash} title={s.stopped} body={s.stoppedBody} className="m-auto w-full max-w-2xl"
        actions={<Button disabled={trying} onClick={again}>{t.settings.again}</Button>}
        foot={<Detail lines={[error instanceof Error ? error.message : String(error)]} />}
      />
    </Frame>
  )
}

/** Not for the owner to read, but what whoever looks into it will ask for. */
const Detail = ({ lines }: { lines: (string | null)[] }) => (
  <div className="col-span-full text-xs break-words text-muted-foreground select-text">{lines.filter(Boolean).map((line) => <p key={line}>{line}</p>)}</div>
)
