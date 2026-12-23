import { useState } from 'react'
import { ArrowLeft, ChartColumn, ChevronRight, History, LockKeyhole, ShieldCheck, Smartphone, type LucideIcon } from 'lucide-react'
import { AmountField, FormField } from '@/components/form-parts'
import { Button } from '@/components/ui/button'
import { FieldDescription } from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import { useArrivals, useBegin, useNewCode, usePhone } from '@/data/api'
import { useCheckedForm } from '@/hooks/use-checked-form'
import { freeColor } from '@/lib/icons'
import { Phone } from '@/pages/settings/phone'
import { RestoreDialog } from '@/pages/settings/restore-dialog'
import { t } from '@/strings'
import { Frame } from './frame'

const s = t.start

/** The first run: a first account or, for who already uses Summa, their data from the phone or a backup. */
export function Welcome() {
  const [from, setFrom] = useState<'phone' | 'backup' | null>(null)
  const { data: phone } = usePhone()
  const newCode = useNewCode()
  // What the phone brings ends this screen.
  useArrivals()
  const pair = () => { if (!phone?.code) newCode.mutate({}); setFrom('phone') }
  return (
    <Frame side={<About />}>
      {from === 'phone' ? (
        <div className="m-auto grid w-full max-w-2xl gap-3">
          <Button variant="ghost" size="sm" className="justify-self-start" onClick={() => setFrom(null)}><ArrowLeft />{s.back}</Button>
          <Phone />
        </div>
      ) : (
        <div className="m-auto grid w-full max-w-sm gap-8">
          <FirstAccount />
          <section className="grid gap-2">
            <h2 className="text-xs text-muted-foreground">{s.already}</h2>
            <Way icon={Smartphone} label={s.fromPhone} help={s.fromPhoneHelp} onClick={pair} />
            <Way icon={History} label={s.fromBackup} help={s.fromBackupHelp} onClick={() => setFrom('backup')} />
          </section>
        </div>
      )}
      {from === 'backup' && <RestoreDialog copies={[]} onClose={() => setFrom(null)} />}
    </Frame>
  )
}

function FirstAccount() {
  const { form, edit, errorOf, error, saving, onSubmit } = useCheckedForm(
    { name: '', startingBalance: '0', color: freeColor([]), categories: s.categories }, useBegin(), { NAME: 'name', STARTING_BALANCE: 'starting-balance' }, () => {},
  )
  return (
    <form className="grid gap-4" onSubmit={(event) => { event.preventDefault(); if (!saving) onSubmit() }}>
      <h1 className="text-2xl font-semibold">{s.account}</h1>
      <FormField label={t.create.name} htmlFor="name" error={errorOf('name') ?? error}>
        <Input id="name" autoFocus autoComplete="off" placeholder={s.namePlaceholder} aria-invalid={Boolean(errorOf('name'))} value={form.name} onChange={({ target }) => edit({ name: target.value })} />
      </FormField>
      <div className="grid gap-1.5">
        <AmountField id="starting-balance" label={s.balance} value={form.startingBalance} onChange={(startingBalance) => edit({ startingBalance })} error={errorOf('starting-balance')} />
        <FieldDescription>{s.balanceHelp}</FieldDescription>
      </div>
      <Button type="submit" disabled={saving}>{s.create}</Button>
    </form>
  )
}

const Way = ({ icon: Icon, label, help, onClick }: { icon: LucideIcon; label: string; help: string; onClick: () => void }) => (
  <Button variant="outline" className="h-auto justify-start gap-3 px-3 py-2.5 text-left whitespace-normal" onClick={onClick}>
    <Icon className="size-5 text-muted-foreground" />
    <span className="flex-1">{label}<span className="block text-xs font-normal text-muted-foreground">{help}</span></span>
    <ChevronRight className="text-muted-foreground" />
  </Button>
)

/** What Summa is, in the menu's place and colours. */
const About = () => (
  <>
    <img src="/logo.svg" alt="" className="absolute -right-10 -bottom-16 -z-1 h-96 opacity-8" />
    <img src="/logo.svg" alt="" className="h-14 self-start" />
    <p className="mt-6 font-brand text-4xl font-medium tracking-tight text-[#fbf4e8]">{s.title}</p>
    <p className="mt-3 text-base">{s.body}</p>
    <ul className="mt-10 grid gap-5">
      {([[LockKeyhole, s.points[0]], [ShieldCheck, s.points[1]], [ChartColumn, s.points[2]]] as const).map(([Icon, point]) => (
        <li key={point} className="flex gap-3"><Icon className="size-5 shrink-0 text-sidebar-primary" />{point}</li>
      ))}
    </ul>
  </>
)
