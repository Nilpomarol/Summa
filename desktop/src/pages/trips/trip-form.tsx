import { useState } from 'react'
import { differenceInCalendarDays, parseISO } from 'date-fns'
import { AppearanceHead } from '@/components/appearance'
import { IconTile, NO_COLOR, optionsOf } from '@/components/cells'
import { AmountField, DateField, FormDialog, FormField, SelectField } from '@/components/form-parts'
import { Segmented } from '@/components/segmented'
import { Textarea } from '@/components/ui/textarea'
import { inUse, useSaveTrip, type Ledger, type TripForm } from '@/data/api'
import { useCheckedForm } from '@/hooks/use-checked-form'
import { longWeekDay, money, parseCents, todayDate } from '@/lib/format'
import { categoryIcons } from '@/lib/icons'
import { t } from '@/strings'
import { tripIconOf } from './parts'

const controls: Record<string, string> = { NAME: 'name', START_DATE: 'start', END_DATE: 'end', ACCOUNT: 'account', BUDGET: 'budget' }
const types = (['TRIP', 'CELEBRATION', 'OTHER'] as const).map((value) => ({ value, label: t.trip.type[value] }))
const states = (['PLANNED', 'ACTIVE', 'FINISHED'] as const).map((value) => ({ value, label: t.trip.status[value] }))

const stateOf = (start: string, end: string) => (start > todayDate() ? 'PLANNED' : end && end < todayDate() ? 'FINISHED' : 'ACTIVE')
const awayOf = (start: string, end: string) => {
  const away = differenceInCalendarDays(parseISO(start), parseISO(todayDate()))
  return away === 1 ? t.trip.tomorrow : away > 0 ? t.trip.startsIn(away) : end < todayDate() ? t.trip.isOver : t.trip.isOn
}

/** Makes a trip, or changes the one it was opened from. */
export function TripFormDialog({ ledger, opened, onClose }: { ledger: Ledger; opened: TripForm; onClose: () => void }) {
  const { form, edit, errorOf, ...frame } = useCheckedForm(opened, useSaveTrip(), controls, onClose)
  const [stated, setStated] = useState(form.id !== null)
  /** A new trip is as its dates say, until its state is chosen. */
  const date = (dates: { startDate?: string; endDate?: string }) => {
    const { startDate, endDate } = { ...form, ...dates }
    edit(stated || !startDate ? dates : { ...dates, status: stateOf(startDate, endDate) })
  }
  const days = form.startDate && form.endDate ? differenceInCalendarDays(parseISO(form.endDate), parseISO(form.startDate)) + 1 : 0
  const budget = parseCents(form.budget)
  const icon = form.icon || null
  const color = form.color || null
  return (
    <FormDialog
      title={form.id ? t.trip.edit : t.trip.new}
      tint={color ?? NO_COLOR}
      head={<AppearanceHead icons={categoryIcons} tile={<IconTile large icon={tripIconOf(icon, form.type)} color={color ?? NO_COLOR} />} icon={icon} color={color} name={form.name} error={errorOf('name')} onIcon={(icon) => edit({ icon })} onColor={(color) => edit({ color })} onName={(name) => edit({ name })} />}
      {...frame}
      onClose={onClose}
    >
      <FormField label={t.field.type}><Segmented label={t.field.type} options={types} value={form.type} onChange={(type) => edit({ type })} /></FormField>
      <div className="grid grid-cols-2 gap-4">
        <FormField label={t.trip.start} htmlFor="start" error={errorOf('start')}>
          <DateField id="start" optional={t.trip.noDate} invalid={Boolean(errorOf('start'))} value={form.startDate} onChange={(startDate) => date({ startDate })} />
        </FormField>
        <FormField label={t.trip.end} htmlFor="end" error={errorOf('end')}>
          <DateField id="end" optional={t.trip.noDate} invalid={Boolean(errorOf('end'))} value={form.endDate} onChange={(endDate) => date({ endDate })} />
        </FormField>
      </div>
      {days > 0 && (
        <p className="flex justify-between gap-3 rounded-lg bg-foreground/5 px-3 py-2">
          <span><span className="font-medium">{t.trip.daysOf(days)}</span>, {days === 1 ? longWeekDay(form.startDate) : t.trip.fromTo(longWeekDay(form.startDate), longWeekDay(form.endDate))}</span>
          <span className="text-muted-foreground">{awayOf(form.startDate, form.endDate)}</span>
        </p>
      )}
      <FormField label={t.trip.when}><Segmented label={t.trip.when} options={states} value={form.status} onChange={(status) => { setStated(true); edit({ status }) }} /></FormField>
      <div className="grid grid-cols-2 items-start gap-4">
        <div className="grid gap-1.5">
          <AmountField id="budget" label={t.trip.budget} value={form.budget} onChange={(budget) => edit({ budget })} error={errorOf('budget')} />
          {days > 1 && budget !== null && <p className="text-xs text-muted-foreground">{t.trip.perDayOf(money(Math.floor(budget / days)))}</p>}
        </div>
        <FormField label={t.trip.account} htmlFor="account" error={errorOf('account')}>
          <SelectField id="account" options={optionsOf(inUse(ledger.accounts))} value={form.defaultAccountId} onChange={(defaultAccountId) => edit({ defaultAccountId })} optional={t.trip.noAccount} invalid={Boolean(errorOf('account'))} />
        </FormField>
      </div>
      <FormField label={t.field.notes} htmlFor="notes"><Textarea id="notes" rows={2} value={form.notes} onChange={(event) => edit({ notes: event.target.value })} /></FormField>
    </FormDialog>
  )
}
