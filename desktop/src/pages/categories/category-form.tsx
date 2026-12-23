import { useState } from 'react'
import { AppearanceHead } from '@/components/appearance'
import { IconTile, NO_COLOR, optionsOf } from '@/components/cells'
import { FormDialog, FormField, SelectField } from '@/components/form-parts'
import { Segmented } from '@/components/segmented'
import { FieldDescription } from '@/components/ui/field'
import { editCategory, useSaveCategory, type CategoryForm, type CategoryFormView, type Ledger, type Outcome } from '@/data/api'
import { useServedForm, type Change } from '@/hooks/use-served-form'
import { categoryIcons, iconOf } from '@/lib/icons'
import { t } from '@/strings'
import { CategoryTile } from './parts'

const controls: Record<string, string> = { NAME: 'name', PARENT: 'parent' }
const kinds = [
  { value: 'EXPENSE', label: t.category.kind.EXPENSE, color: 'var(--expense)' },
  { value: 'INCOME', label: t.category.kind.INCOME, color: 'var(--income)' },
  { value: 'BOTH', label: t.category.kind.BOTH, color: 'var(--transfer)' },
] as const

/** Makes a category, or changes the one it was opened from. */
export function CategoryFormDialog({ ledger, opened, onClose }: { ledger: Ledger; opened: CategoryFormView; onClose: () => void }) {
  const { view: { form, parentIds }, edit: change, settled, changed } = useServedForm(opened, editCategory)
  const save = useSaveCategory()
  const [outcome, setOutcome] = useState<Outcome | null>(null)
  const edit = (next: Change<CategoryForm>) => { setOutcome(null); change(next) }
  const errorOf = (id: string) => (outcome?.problem && controls[outcome.field ?? ''] === id ? t.problem[outcome.problem] : undefined)
  const submit = async () => save.mutate(await settled(), {
    onSuccess: (next) => {
      if (!next.problem) return onClose()
      setOutcome(next)
      document.getElementById(controls[next.field ?? ''])?.focus()
    },
  })
  return (
    <FormDialog
      title={form.id ? t.category.edit : t.create.category}
      tint={kinds.find(({ value }) => value === form.kind)?.color}
      head={<AppearanceHead icons={categoryIcons} tile={<IconTile large icon={iconOf(form.iconKey)} color={form.colorHex ?? NO_COLOR} />} icon={form.iconKey} color={form.colorHex} name={form.name} error={errorOf('name')} onIcon={(iconKey) => edit({ iconKey })} onColor={(colorHex) => edit({ colorHex })} onName={(name) => edit({ name })} />}
      saving={save.isPending}
      changed={changed}
      onSubmit={() => void submit()}
      onClose={onClose}
    >
      <FormField label={t.category.use}>
        <Segmented label={t.category.use} options={kinds} value={form.kind} onChange={(kind) => edit({ kind })} />
      </FormField>
      <FormField label={t.category.parent} htmlFor="parent" error={errorOf('parent')}>
        {parentIds
          ? <SelectField id="parent" options={optionsOf(ledger.categories.filter(({ id }) => parentIds.includes(id)))} value={form.parentId} onChange={(parentId) => edit({ parentId })} optional={t.category.noParent} invalid={Boolean(errorOf('parent'))} />
          : <FieldDescription>{t.category.hasInside}</FieldDescription>}
      </FormField>
      {(form.parentId || form.id) && <Preview form={form} ledger={ledger} />}
    </FormDialog>
  )
}

/** Where it will be: under the one it goes in, among the others there, or over those inside it. */
function Preview({ form, ledger: { categories, categoryOf } }: { form: CategoryForm; ledger: Ledger }) {
  const own = { id: form.id ?? '', name: form.name.trim() || t.category.unnamed, icon: form.iconKey, color: form.colorHex }
  const top = form.parentId ? categoryOf.get(form.parentId) : own
  const others = categories.filter(({ id, parentId, archived }) => !archived && id !== own.id && parentId === top?.id)
  const inside = form.parentId ? [...others, own].toSorted((a, b) => a.name.localeCompare(b.name, 'ca')) : others
  if (!top || inside.length === 0) return null
  const line = (row: typeof own) => <span className="flex min-w-0 items-center gap-2"><CategoryTile row={row} /><span className={row === own ? 'truncate font-semibold' : 'truncate text-muted-foreground'}>{row.name}</span></span>
  return (
    <div className="grid gap-2 rounded-lg bg-foreground/5 p-3">
      <p className="text-xs text-muted-foreground">{t.category.preview}</p>
      {line(top)}
      <ul className="grid max-h-32 gap-2 overflow-y-auto pl-7">{inside.map((row) => <li key={row.id}>{line(row)}</li>)}</ul>
    </div>
  )
}
