import { useState } from 'react'
import { Folder } from 'lucide-react'
import { FormDialog, FormField } from '@/components/form-parts'
import { Button } from '@/components/ui/button'
import { Switch } from '@/components/ui/switch'
import { pickFolder, useChooseBackup, type SettingsView } from '@/data/api'
import { useCheckedForm } from '@/hooks/use-checked-form'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

const s = t.settings
const controls: Record<string, string> = { FOLDER: 'folder' }

/** Where the backups go. A new folder gets its first one on being saved, so it is known to work. */
export function FolderDialog({ view, onClose }: { view: SettingsView; onClose: () => void }) {
  const { form, edit, errorOf, ...frame } = useCheckedForm({ folder: view.backupFolder ?? '', onClose: view.backupOnClose }, useChooseBackup(), controls, onClose)
  const [picking, setPicking] = useState(false)
  const pick = async () => {
    setPicking(true)
    const folder = await pickFolder(form.folder)
    setPicking(false)
    if (folder) edit({ folder })
  }
  // The root of a disc has no name but its path.
  const name = form.folder.split('\\').filter(Boolean).at(-1)
  return (
    <FormDialog title={s.folderForm.title} submitLabel={form.folder === view.backupFolder ? undefined : s.folderForm.save} {...frame} saving={frame.saving || picking} onClose={onClose}>
      <FormField label={s.folder} htmlFor="folder" error={errorOf('folder')}>
        <Button id="folder" variant="outline" autoFocus disabled={picking} aria-invalid={Boolean(errorOf('folder'))} title={form.folder || undefined} onClick={pick} className="h-auto w-full justify-start gap-3 px-3 py-2.5 text-left">
          <Folder className="size-5 text-primary" />
          <span className="min-w-0 flex-1 leading-tight">
            <span className={cn('block truncate', !name && 'text-muted-foreground')}>{name ?? s.folderForm.none}</span>
            {name && <span className="block truncate text-xs font-normal text-muted-foreground">{form.folder}</span>}
          </span>
          <span className="font-normal text-muted-foreground">{name ? s.change : s.folderForm.pick}</span>
        </Button>
        <p className="text-xs text-muted-foreground">{s.folderForm.help}</p>
      </FormField>
      <div className="flex items-center justify-between gap-3 rounded-lg bg-foreground/5 p-3">
        <label htmlFor="on-close">{s.onClose}</label>
        <Switch id="on-close" checked={form.onClose} onCheckedChange={(onClose) => edit({ onClose })} />
      </div>
    </FormDialog>
  )
}
