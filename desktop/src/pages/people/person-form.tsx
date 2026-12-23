import { Appearance } from '@/components/appearance'
import { NO_COLOR, PersonTile } from '@/components/cells'
import { FormDialog, FormField } from '@/components/form-parts'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { useSavePerson, type PersonForm } from '@/data/api'
import { useCheckedForm } from '@/hooks/use-checked-form'
import { personColor } from '@/lib/icons'
import { t } from '@/strings'

const controls: Record<string, string> = { NAME: 'name' }

/** Adds a person, or changes the one it was opened from. A person has no icon, so their colours are in sight. */
export function PersonFormDialog({ opened, onClose }: { opened: PersonForm; onClose: () => void }) {
  const { form, edit, errorOf, ...frame } = useCheckedForm(opened, useSavePerson(), controls, onClose)
  const color = form.id ? personColor({ id: form.id, color: form.color }) : form.color ?? NO_COLOR
  const error = errorOf('name')
  return (
    <FormDialog
      title={form.id ? t.person.edit : t.person.new}
      tint={color}
      head={
        <div className="flex items-center gap-4 pr-8">
          <PersonTile large name={form.name} color={color} />
          <div className="min-w-0 flex-1">
            <FormField label={t.create.name} htmlFor="name" error={error}>
              <Input id="name" autoFocus autoComplete="off" aria-invalid={Boolean(error)} className="bg-background text-base font-medium" value={form.name} onChange={(event) => edit({ name: event.target.value })} />
            </FormField>
          </div>
        </div>
      }
      {...frame}
      onClose={onClose}
    >
      <Appearance color={color} onColor={(color) => edit({ color })} />
      <FormField label={t.field.notes} htmlFor="notes"><Textarea id="notes" rows={2} value={form.notes} onChange={(event) => edit({ notes: event.target.value })} /></FormField>
    </FormDialog>
  )
}
