import { AppearanceHead } from '@/components/appearance'
import { categoryOptions, IconTile, NO_COLOR, optionsOf } from '@/components/cells'
import { FormDialog, FormField, SelectField } from '@/components/form-parts'
import { Segmented } from '@/components/segmented'
import { inUse, useSaveTag, type Ledger, type TagForm, type TagsView } from '@/data/api'
import { useCheckedForm } from '@/hooks/use-checked-form'
import { categoryIcons, iconOf } from '@/lib/icons'
import { TripTile } from '@/pages/trips/parts'
import { t } from '@/strings'

const controls: Record<string, string> = { NAME: 'name', TRIP: 'trip' }
const types = (['TRIP', 'CELEBRATION', 'OTHER'] as const).map((value) => ({ value, label: t.tag.type[value] }))

/** Makes a tag, or changes the one it was opened from. */
export function TagFormDialog({ ledger, view, opened, onClose }: { ledger: Ledger; view: TagsView; opened: TagForm; onClose: () => void }) {
  const { form, edit, errorOf, ...frame } = useCheckedForm(opened, useSaveTag(), controls, onClose)

  // Without a look of its own it wears its category's, as it does in lists.
  const category = ledger.categoryOf.get(form.categoryId)
  const icon = form.icon || category?.icon || null
  const color = form.color || category?.color || null
  const trips = inUse(ledger.trips)
  const scope = form.tripId ? 'trip' : form.tripType ? 'type' : 'global'
  const scopes = [
    { value: 'global', label: t.tag.global },
    { value: 'type', label: t.tag.byType },
    ...(trips.length > 0 ? [{ value: 'trip', label: t.tag.oneTrip }] as const : []),
  ] as const
  return (
    <FormDialog
      title={form.id ? t.tag.edit : t.tag.new}
      tint={color ?? NO_COLOR}
      head={<AppearanceHead icons={categoryIcons} tile={<IconTile large icon={iconOf(icon)} color={color ?? NO_COLOR} />} icon={icon} color={color} name={form.name} error={errorOf('name')} onIcon={(icon) => edit({ icon })} onColor={(color) => edit({ color })} onName={(name) => edit({ name })} />}
      {...frame}
      onClose={onClose}
    >
      <FormField label={t.tag.scope}>
        <Segmented
          label={t.tag.scope}
          options={scopes}
          value={scope}
          onChange={(next) => edit({ tripId: next === 'trip' ? form.tripId ?? trips[0].id : null, tripType: next === 'type' ? form.tripType ?? 'TRIP' : null })}
        />
      </FormField>
      {scope === 'type' && (
        <FormField label={t.tag.byType}><Segmented label={t.tag.byType} options={types} value={form.tripType} onChange={(tripType) => edit({ tripType })} /></FormField>
      )}
      {scope === 'trip' && (
        <FormField label={t.field.trip} htmlFor="trip" error={errorOf('trip')}>
          <SelectField id="trip" options={optionsOf(trips)} value={form.tripId} onChange={(tripId) => edit({ tripId })} invalid={Boolean(errorOf('trip'))} />
        </FormField>
      )}
      <Reach form={form} view={view} />
      <FormField label={t.tag.category} htmlFor="category">
        <SelectField id="category" options={categoryOptions(inUse(ledger.categories, form.categoryId))} value={form.categoryId} onChange={(categoryId) => edit({ categoryId })} optional={t.noCategory} />
      </FormField>
    </FormDialog>
  )
}

/** On which trips it will be offered. */
function Reach({ form: { tripId, tripType }, view }: { form: TagForm; view: TagsView }) {
  const trips = view.sheets.find(({ type }) => type === tripType)?.trips.toReversed() ?? []
  return (
    <div className="grid gap-2 rounded-lg bg-foreground/5 p-3 text-xs text-muted-foreground">
      <p>{tripId ? t.tag.whereTrip : !tripType ? t.tag.whereGlobal : trips.length === 0 ? t.tag.whereTypeNone : t.tag.whereType[tripType]}</p>
      {trips.length > 0 && (
        <ul className="flex flex-wrap gap-x-3 gap-y-1.5 text-[13px] text-foreground">
          {trips.slice(0, SHOWN).map((trip) => <li key={trip.id} className="flex min-w-0 items-center gap-1.5"><TripTile trip={trip} /><span className="truncate">{trip.name}</span></li>)}
          {trips.length > SHOWN && <li className="text-muted-foreground">{t.person.more(trips.length - SHOWN)}</li>}
        </ul>
      )}
    </div>
  )
}

const SHOWN = 6
