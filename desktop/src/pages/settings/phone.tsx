import { useState } from 'react'
import { isTauri } from '@tauri-apps/api/core'
import { disable, enable, isEnabled } from '@tauri-apps/plugin-autostart'
import { useMutation, useQuery } from '@tanstack/react-query'
import { Copy, Smartphone } from 'lucide-react'
import { toast } from 'sonner'
import { Band } from '@/components/band'
import { ChoiceDialog } from '@/components/choice-dialog'
import { Button } from '@/components/ui/button'
import { Switch } from '@/components/ui/switch'
import { useKeepListening, useNewCode, usePhone, useStopSync } from '@/data/api'
import { cn } from '@/lib/utils'
import { t } from '@/strings'
import { when } from './when'

const s = t.settings.phone

/** Pairing with the phone, how it stands, and whether it goes on with the window closed. */
export function Phone({ className }: { className?: string }) {
  const { data: phone } = usePhone()
  const [asking, setAsking] = useState<'renew' | 'stop' | null>(null)
  const newCode = useNewCode()
  const stopSync = useStopSync()
  const keep = useKeepListening()
  const { data: autostart } = useQuery({ queryKey: ['autostart'], queryFn: isEnabled, enabled: isTauri() })
  const start = useMutation({ mutationFn: (on: boolean) => (on ? enable() : disable()) })
  // With nothing to wait for in the tray, Windows need not start it either.
  const rest = () => { if (autostart) start.mutate(false) }
  if (!phone) return null
  const { code, problem, connected, lastAt, keepListening } = phone
  if (!code) return (
    <Band
      tone="plain" icon={Smartphone} title={s.off} body={s.offBody} className={cn('content-center', className)}
      actions={<Button disabled={newCode.isPending} onClick={() => newCode.mutate({})}>{s.start}</Button>}
      aside={
        <ol className="grid content-center gap-3">
          {s.steps.map((step, at) => (
            <li key={step} className="flex gap-3"><span className="grid size-6 shrink-0 place-items-center rounded-full bg-foreground/8 text-xs font-semibold">{at + 1}</span><span className="pt-0.5 text-muted-foreground">{step}</span></li>
          ))}
        </ol>
      }
    />
  )
  const last = lastAt && s.last(when(lastAt))
  const copy = () => { navigator.clipboard.writeText(code).then(() => toast(s.copied), () => toast.error(t.failure.copy)) }
  return (
    <Band
      tone={problem ? 'warn' : connected ? 'good' : 'plain'}
      icon={Smartphone}
      title={problem ? s.problem : connected ? s.connected : s.waiting}
      body={problem ? s.problems[problem] : connected ? last : last ? `${last}. ${s.later}` : s.pair}
      className={className}
      actions={<>
        <Button variant="outline" onClick={() => setAsking('renew')}>{s.renew}</Button>
        <Button variant="outline" onClick={() => setAsking('stop')}>{s.stop}</Button>
      </>}
      aside={
        <div>
          <div className="text-xs text-muted-foreground">{s.code}</div>
          <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
            <span className="text-2xl font-semibold tracking-wider whitespace-nowrap tabular-nums select-text">{code}</span>
            <Button variant="outline" size="sm" onClick={copy}><Copy />{s.copy}</Button>
          </div>
          {!connected && !problem && <p className="pt-2 text-xs text-muted-foreground">{last ? s.pair : s.firewall}</p>}
        </div>
      }
      foot={<>
        <Choice id="keep-listening" label={s.keep} help={s.keepHelp} checked={keepListening} onChange={(on) => keep.mutate({ on }, { onSuccess: () => { if (!on) rest() } })} />
        {autostart !== undefined && <Choice id="autostart" label={s.autostart} help={s.autostartHelp} checked={autostart} disabled={!keepListening} onChange={start.mutate} />}
        {asking === 'renew' && <ChoiceDialog title={s.renewTitle} body={s.renewBody} choices={[{ label: s.renew, run: () => newCode.mutate({}) }]} onClose={() => setAsking(null)} />}
        {asking === 'stop' && <ChoiceDialog title={s.stopTitle} body={s.stopBody} choices={[{ label: s.stop, variant: 'destructive', run: () => stopSync.mutate({}, { onSuccess: rest }) }]} onClose={() => setAsking(null)} />}
      </>}
    />
  )
}

const Choice = ({ id, label, help, checked, disabled, onChange }: { id: string; label: string; help: string; checked: boolean; disabled?: boolean; onChange: (on: boolean) => void }) => (
  <div className="flex items-center justify-between gap-3">
    <label htmlFor={id}>{label}<span id={`${id}-help`} className="block text-xs text-muted-foreground">{help}</span></label>
    <Switch id={id} aria-describedby={`${id}-help`} checked={checked} disabled={disabled} onCheckedChange={onChange} />
  </div>
)
