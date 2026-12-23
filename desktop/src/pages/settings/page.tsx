import { useState, type ReactNode } from 'react'
import { getVersion } from '@tauri-apps/api/app'
import { isTauri } from '@tauri-apps/api/core'
import { useQuery } from '@tanstack/react-query'
import { Folder, Keyboard, Palette, ShieldAlert, ShieldCheck, TriangleAlert, type LucideIcon } from 'lucide-react'
import { subDays } from 'date-fns'
import { useTheme } from 'next-themes'
import { RadioGroup } from 'radix-ui'
import { toast } from 'sonner'
import { Band } from '@/components/band'
import { EmptyState, PageHeader } from '@/components/page'
import { Segmented } from '@/components/segmented'
import { Button } from '@/components/ui/button'
import { Kbd, KbdGroup } from '@/components/ui/kbd'
import { Switch } from '@/components/ui/switch'
import { openFolder, useBackUp, useChooseBackup, useSettings, type SettingsView } from '@/data/api'
import { dayMonth, isoDate } from '@/lib/format'
import { SIZES, useSize } from '@/lib/size'
import { cn } from '@/lib/utils'
import { t } from '@/strings'
import { FolderDialog } from './folder-form'
import { Phone } from './phone'
import { RestoreDialog } from './restore-dialog'
import { when } from './when'

const s = t.settings

/** Whether the data is safe, first and at a glance; then this computer's few choices, and what there is to look up. */
export function SettingsPage() {
  const { data, isError } = useSettings()
  const { data: version } = useQuery({ queryKey: ['version'], queryFn: getVersion, enabled: isTauri() })
  return (
    <>
      <PageHeader title={t.nav.settings} />
      {isError ? <EmptyState title={t.failure.loadTitle} body={t.failure.loadBody} /> : data && (
        <div className="@container min-h-0 flex-1 overflow-y-auto p-4">
          <div className="grid grid-cols-1 gap-3 @3xl:grid-cols-3">
            <Backups view={data} />
            <Phone className="@3xl:col-span-2" />
            <Card icon={Palette} title={s.look}><Themes /><Size /></Card>
            <Card icon={Keyboard} title={s.shortcuts} className="@3xl:col-span-3">
              <div className="grid gap-x-8 gap-y-4 @xl:grid-cols-2 @3xl:grid-cols-3">
                {s.shortcutGroups.map(([group, list]) => (
                  <section key={group}>
                    <h3 className="pb-1 text-xs text-muted-foreground">{group}</h3>
                    <dl>
                      {list.map(([what, ...keys]) => (
                        <div key={what} className="flex h-8 items-center justify-between gap-3">
                          <dt className="truncate">{what}</dt>
                          <dd><KbdGroup>{keys.map((key) => <Kbd key={key} className="bg-foreground/8 text-foreground">{key}</Kbd>)}</KbdGroup></dd>
                        </div>
                      ))}
                    </dl>
                  </section>
                ))}
              </div>
            </Card>
            <p className="flex items-center gap-3 px-1 text-xs text-muted-foreground @3xl:col-span-3">
              {s.versions(version, data.schemaVersion)}
              <Button variant="outline" size="sm" title={data.databaseFile} onClick={() => openFolder(false)}>{s.openFolder}</Button>
            </p>
          </div>
        </div>
      )}
    </>
  )
}

const Card = ({ icon: Icon, title, action, className, children }: { icon: LucideIcon; title: string; action?: ReactNode; className?: string; children: ReactNode }) => (
  <section className={cn('min-w-0 rounded-xl border bg-card p-4', className)}>
    <div className="mb-2 flex min-h-7 items-center gap-2">
      <Icon className="size-4 text-muted-foreground" />
      <h2 className="flex-1 font-semibold">{title}</h2>
      {action}
    </div>
    {children}
  </section>
)

/** How the backups stand, in words and by its colour, the days that have one, and where they go. */
function Backups({ view }: { view: SettingsView }) {
  const [dialog, setDialog] = useState<'folder' | 'restore' | null>(null)
  const choose = useChooseBackup()
  const backUp = useBackUp()
  const { backupFolder, backupDue, backupFailed, lastBackupAt, lastBackupDays } = view
  const last = lastBackupAt && s.state.last(when(lastBackupAt))
  const [icon, title, body] =
    backupFailed ? [TriangleAlert, s.state.failed, [last, s.state.failedBody].filter(Boolean).join('. ')] as const
    : !lastBackupAt ? [ShieldAlert, s.state.never, s.state.neverBody] as const
    : backupDue ? [ShieldAlert, s.state.stale(lastBackupDays!), s.state.staleBody] as const
    : [ShieldCheck, s.state.safe, last] as const
  const make = () => backUp.mutate({}, { onSuccess: ({ problem }) => { if (problem) toast.error(t.problem[problem]); else toast(s.made) } })
  return (
    <>
      <Band
        tone={backupFailed || backupDue ? 'warn' : 'good'} icon={icon} title={title} body={body} className="@3xl:col-span-3"
        actions={<>
          {backupFolder ? <Button disabled={backUp.isPending} onClick={make}>{backupFailed ? s.again : s.now}</Button> : <Button onClick={() => setDialog('folder')}>{s.pickFolder}</Button>}
          <Button variant="outline" onClick={() => setDialog('restore')}>{s.restore}</Button>
        </>}
        aside={<Days view={view} />}
        foot={backupFolder && <>
          <div className="flex items-center gap-2">
            <Folder className="size-4 shrink-0 text-muted-foreground" />
            <div className="min-w-0 flex-1"><div className="text-xs text-muted-foreground">{s.folder}</div><div className="truncate select-text" title={backupFolder}>{backupFolder}</div></div>
            <Button variant="outline" size="sm" onClick={() => openFolder(true)}>{s.open}</Button>
            <Button variant="outline" size="sm" onClick={() => setDialog('folder')}>{s.change}</Button>
          </div>
          <div className="flex items-center justify-between gap-3">
            <label htmlFor="backup-on-close">{s.onClose}</label>
            <Switch id="backup-on-close" checked={view.backupOnClose} onCheckedChange={(onClose) => choose.mutate({ folder: backupFolder, onClose })} />
          </div>
        </>}
      />
      {dialog === 'folder' && <FolderDialog view={view} onClose={() => setDialog(null)} />}
      {dialog === 'restore' && <RestoreDialog copies={view.copies} safety={<>{s.safety} <span className="break-all select-text">{view.safetyCopy}</span></>} onClose={() => setDialog(null)} />}
    </>
  )
}

/** The last two weeks, day by day up to today, marking those with a backup in the folder. */
function Days({ view }: { view: SettingsView }) {
  const made = new Set(view.copies.map(({ at }) => isoDate(new Date(at))))
  const days = Array.from({ length: 14 }, (_, back) => isoDate(subDays(new Date(), 13 - back)))
  return (
    <div className="self-center text-xs text-muted-foreground">
      <div className="flex justify-between pb-2"><span>{s.days}</span><span>{s.keeps}</span></div>
      <ol className="grid grid-cols-14 gap-1 tabular-nums @xl:gap-1.5">
        {days.map((day) => (
          <li key={day} title={`${dayMonth(day)}: ${made.has(day) ? s.withCopy : s.withoutCopy}`} className={cn('grid h-8 place-items-center rounded-md', made.has(day) ? 'bg-[color-mix(in_oklab,var(--tint)_45%,var(--card))] font-semibold text-foreground' : 'bg-foreground/6')}>
            {Number(day.slice(8))}<span className="sr-only"> {made.has(day) ? s.withCopy : s.withoutCopy}</span>
          </li>
        ))}
      </ol>
      <div className="flex justify-between pt-1.5"><span>{dayMonth(days[0])}</span><span className="first-letter:uppercase">{s.today}</span></div>
    </div>
  )
}

const LIGHT = { side: '#0b3b29', page: '#ffffff', ink: '#14201a' }
const DARK = { side: '#0a2219', page: '#161a17', ink: '#e8ede9' }

/** The three themes, each as a small picture of the app. */
function Themes() {
  const { theme, setTheme } = useTheme()
  return (
    <RadioGroup.Root value={theme ?? 'system'} onValueChange={setTheme} aria-label={s.look} className="grid grid-cols-3 gap-3">
      {(['system', 'light', 'dark'] as const).map((value) => (
        <RadioGroup.Item key={value} value={value} className="group text-center font-medium outline-none">
          <span aria-hidden className="relative mb-2 block h-24 overflow-hidden rounded-lg border ring-ring ring-offset-2 ring-offset-card group-focus-visible:ring-3 group-data-checked:ring-2 @3xl:h-32">
            <Picture of={value === 'dark' ? DARK : LIGHT} />
            {value === 'system' && <Picture of={DARK} className="[clip-path:polygon(66%_0,100%_0,100%_100%,44%_100%)]" />}
          </span>
          {s[value]}
        </RadioGroup.Item>
      ))}
    </RadioGroup.Root>
  )
}

const sizes = SIZES.map((value) => ({ value, label: `${Math.round(Number(value) * 100)} %` }))

/** How large the app is drawn. */
const Size = () => (
  <div className="mt-4 flex items-center gap-4"><span className="shrink-0 font-medium">{s.size}</span><Segmented label={s.size} options={sizes} value={useSize(({ size }) => size)} onChange={(size) => useSize.setState({ size })} /></div>
)

const Picture = ({ of: { side, page, ink }, className }: { of: typeof LIGHT; className?: string }) => (
  <span className={cn('absolute inset-0 flex gap-2 p-1.5', className)} style={{ background: side }}>
    <span className="grid w-1/5 content-start gap-1.5 pt-1.5 pl-1">{[80, 60, 70, 60].map((width, at) => <span key={at} className="h-1 rounded-full bg-white/30" style={{ width: `${width}%` }} />)}</span>
    <span className="grid flex-1 content-start gap-2 rounded-md p-2.5" style={{ background: page, color: ink }}>
      <span className="h-2 w-2/5 rounded-full bg-current" />
      {[60, 48].map((width) => <span key={width} className="h-1.5 rounded-full bg-current opacity-20" style={{ width: `${width}%` }} />)}
    </span>
  </span>
)
