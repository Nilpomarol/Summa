import { useState } from 'react'
import { Appearance } from '@/components/appearance'
import { IconTile } from '@/components/cells'
import { FormDialog, FormField } from '@/components/form-parts'
import { Input } from '@/components/ui/input'
import { useCreateCategory, useCreatePerson, type Ledger, type MovementForm } from '@/data/api'
import { categoryIcons, freeColor, iconOf } from '@/lib/icons'
import { t } from '@/strings'

// What can be made from the form that needs it, without leaving it.

type Creating = { name: string; onCreated: (id: string, name: string) => void; onClose: () => void }

export function CreatePersonDialog({ name: initial, onCreated, onClose }: Creating) {
  const [name, setName] = useState(initial)
  const create = useCreatePerson()
  const submit = () => { if (name.trim()) create.mutate({ name }, { onSuccess: ({ id }) => { onCreated(id, name.trim()); onClose() } }) }
  return (
    <FormDialog title={t.create.person} submitLabel={t.create.run} saving={create.isPending} changed={name !== initial} onSubmit={submit} onClose={onClose}>
      <FormField label={t.create.name} htmlFor="person-name">
        <Input id="person-name" autoFocus required autoComplete="off" value={name} onChange={(event) => setName(event.target.value)} />
      </FormField>
    </FormDialog>
  )
}

/** [type] is that of the movement it is for, which decides where it can be used. */
export function CreateCategoryDialog({ ledger, type, name: initial, onCreated, onClose }: Creating & { ledger: Ledger; type: MovementForm['type'] }) {
  const [name, setName] = useState(initial)
  const [icon, setIcon] = useState<string | null>(null)
  const [given] = useState(() => freeColor(ledger.categories))
  const [color, setColor] = useState(given)
  const create = useCreateCategory()
  const submit = () => { if (name.trim()) create.mutate({ name, type, icon, color }, { onSuccess: ({ id }) => { onCreated(id, name.trim()); onClose() } }) }
  return (
    <FormDialog title={t.create.category} submitLabel={t.create.run} saving={create.isPending} changed={name !== initial || icon !== null || color !== given} onSubmit={submit} onClose={onClose}>
      <FormField label={t.create.name} htmlFor="category-name">
        <div className="flex items-center gap-2">
          <IconTile icon={iconOf(icon)} color={color} />
          <Input id="category-name" autoFocus required autoComplete="off" value={name} onChange={(event) => setName(event.target.value)} />
        </div>
      </FormField>
      <Appearance icons={categoryIcons} icon={icon} color={color} onIcon={setIcon} onColor={setColor} />
    </FormDialog>
  )
}
