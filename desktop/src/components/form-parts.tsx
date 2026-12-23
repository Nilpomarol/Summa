import { useEffect, useState, type ReactNode, type SyntheticEvent } from 'react'
import { parseISO } from 'date-fns'
import { ca } from 'react-day-picker/locale'
import { CalendarDays, ChevronsUpDown, TriangleAlert } from 'lucide-react'
import { ChoiceDialog } from '@/components/choice-dialog'
import { OptionPicker, type Creation, type Option } from '@/components/option-picker'
import { Button } from '@/components/ui/button'
import { Calendar } from '@/components/ui/calendar'
import { Checkbox } from '@/components/ui/checkbox'
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Field, FieldError, FieldGroup, FieldLabel } from '@/components/ui/field'
import { InputGroup, InputGroupAddon, InputGroupInput } from '@/components/ui/input-group'
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/popover'
import { isoDate, shortDate } from '@/lib/format'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

/**
 * Every form in the app: a dialog with its fields, saved by its button or by Ctrl+Enter from any field.
 * [error] is what is wrong with the whole of it, and [warning] what saving once more accepts, in the
 * words of [submitLabel], or answers [otherwise]. Once [changed], leaving it asks first. It hangs from its top, so what grows only goes down.
 */
export function FormDialog({ title, head, tint, aside, notice, error, warning, submitLabel = t.common.save, otherwise, saving, changed, onSubmit, onClose, children }: {
  title: string
  /** What leads the form in place of its title, on a band tinted with [tint]. */
  head?: ReactNode
  tint?: string
  /** Further fields, beside the first ones and as tall as them, so showing them never changes the form's height. */
  aside?: ReactNode
  /** Something to see to before saving, over the buttons. */
  notice?: ReactNode
  error?: string
  warning?: string
  submitLabel?: string
  otherwise?: { label: string; run: () => void }
  saving?: boolean
  /** It says something that would be lost. */
  changed: boolean
  onSubmit: () => void
  onClose: () => void
  children: ReactNode
}) {
  // Read before the form's first field takes the focus: closing gives it back, or to the page's table if a menu had it.
  const [opener] = useState(() => {
    const focused = document.activeElement
    // A list is gone once it has opened a form, so the field it belongs to stands for it.
    const list = focused?.closest('[data-slot=popover-content]')
    return (list ? document.querySelector(`[aria-controls="${list.id}"]`) : focused) as HTMLElement | null
  })
  const giveBack = (event: Event) => {
    event.preventDefault()
    const menuItem = opener?.closest('[role=menu]') || !opener?.isConnected || opener === document.body
    ;(menuItem ? document.querySelector<HTMLElement>('[role=grid], [role=treegrid]') : opener)?.focus({ preventScroll: true })
  }
  // A second press while the first is being saved would save it twice.
  const submit = () => { if (!saving) onSubmit() }
  const [leaving, setLeaving] = useState(false)
  const leave = () => { if (changed) setLeaving(true); else onClose() }
  // Going back a page (Alt+←, the mouse's button) would take the form with it.
  useEffect(() => {
    if (!changed) return
    const stay = (event: NavigateEvent) => { if (event.navigationType === 'traverse' && event.cancelable && !event.defaultPrevented) { event.preventDefault(); setLeaving(true) } }
    window.navigation?.addEventListener('navigate', stay)
    return () => window.navigation?.removeEventListener('navigate', stay)
  }, [changed])
  return (
    <Dialog open onOpenChange={(open) => { if (!open) leave() }}>
      <DialogContent
        aria-describedby={undefined}
        onCloseAutoFocus={giveBack}
        className={cn('top-[9vh] translate-y-0 gap-0 overflow-hidden p-0 transition-[max-width] duration-200 motion-reduce:transition-none', aside ? 'sm:max-w-[min(56rem,calc(100%-2rem))]' : head ? 'sm:max-w-lg' : 'sm:max-w-md')}
      >
        <form
          className="flex max-h-[calc(91dvh-1rem)] min-w-0 flex-col"
          onSubmit={(event) => { if (isWithin(event)) { event.preventDefault(); submit() } }}
          onKeyDown={(event) => { if (event.key === 'Enter' && event.ctrlKey && isWithin(event)) { event.preventDefault(); submit() } }}
        >
          <div className={cn('grid min-h-0 overflow-y-auto', aside && 'md:grid-cols-[32rem_minmax(0,1fr)]')}>
            <div className="min-w-0">
              {head ? (
                <div className="border-b p-4 transition-colors duration-250" style={{ background: `color-mix(in oklab, ${tint} 12%, var(--popover))` }}>
                  <DialogTitle className="sr-only">{title}</DialogTitle>
                  {head}
                </div>
              ) : <DialogHeader className="p-4 pb-0"><DialogTitle>{title}</DialogTitle></DialogHeader>}
              <FieldGroup className="gap-4 p-4">{children}</FieldGroup>
            </div>
            {aside && (
              <div className="relative border-t bg-muted/60 md:border-t-0 md:border-l">
                <FieldGroup className="gap-4 p-4 md:absolute md:inset-0 md:overflow-y-auto">{aside}</FieldGroup>
              </div>
            )}
          </div>
          {(notice || error || warning) && (
            <div className="flex flex-col gap-2 border-t p-4">
              {notice}
              {error && <FieldError>{error}</FieldError>}
              {warning && <p role="alert" className="flex items-center gap-2 text-sm text-alert"><TriangleAlert className="size-4 shrink-0" />{warning}</p>}
            </div>
          )}
          <DialogFooter className="m-0 px-4 py-3">
            <Button type="button" variant="outline" onClick={leave}>{t.common.cancel}</Button>
            {otherwise && <Button type="button" variant="outline" onClick={otherwise.run}>{otherwise.label}</Button>}
            <Button type="submit">{submitLabel}</Button>
          </DialogFooter>
        </form>
        {leaving && <ChoiceDialog title={t.discard.title} body={t.discard.body} cancel={t.discard.keep} choices={[{ label: t.discard.run, run: onClose, variant: 'destructive' }]} onClose={() => setLeaving(false)} />}
      </DialogContent>
    </Dialog>
  )
}

/** Lists and forms opened from a form are inside it for React, so their events reach it, but not on the page. */
const isWithin = ({ currentTarget, target }: SyntheticEvent) => currentTarget.contains(target as Node)

/** A field's name over it and what is wrong with it under it. */
export function FormField({ label, htmlFor, error, children }: { label?: string; htmlFor?: string; error?: string; children: ReactNode }) {
  return (
    <Field data-invalid={error ? true : undefined}>
      {label && <FieldLabel htmlFor={htmlFor} className="text-xs font-normal text-muted-foreground group-data-[invalid=true]/field:text-destructive">{label}</FieldLabel>}
      {children}
      {error && <FieldError>{error}</FieldError>}
    </Field>
  )
}

const NONE = 'none'

/** An amount in euros that is not what its form is about. */
export const AmountField = ({ id, label, value, onChange, error }: { id: string; label: string; value: string; onChange: (value: string) => void; error?: string }) => (
  <FormField label={label} htmlFor={id} error={error}>
    <InputGroup>
      <InputGroupInput id={id} inputMode="decimal" autoComplete="off" className="tabular-nums" aria-invalid={Boolean(error)} value={value} onChange={(event) => onChange(event.target.value)} />
      <InputGroupAddon align="inline-end">€</InputGroupAddon>
    </InputGroup>
  </FormField>
)

/** One of some things; [optional] adds a way to have none. */
export function SelectField({ id, options, value, onChange, optional, placeholder, create, invalid }: {
  id: string
  options: Option[]
  value: string | null
  onChange: (value: string | null) => void
  optional?: string
  /** What it says while nothing is chosen, when something has to be. */
  placeholder?: string
  create?: Creation
  invalid?: boolean
}) {
  const chosen = options.find((option) => option.value === value)
  return (
    <OptionPicker
      options={optional ? [{ value: NONE, label: optional }, ...options] : options}
      selected={[value ?? NONE]}
      onSelect={(next) => onChange(next === NONE ? null : next)}
      create={create}
    >
      <Button id={id} type="button" variant="outline" aria-invalid={invalid} className="w-full justify-start font-normal">
        {chosen?.mark}
        <span className={chosen ? 'truncate' : 'truncate text-muted-foreground'}>{chosen?.label ?? optional ?? placeholder ?? t.common.none}</span>
        <ChevronsUpDown className="ml-auto text-muted-foreground" />
      </Button>
    </OptionPicker>
  )
}

export function CheckField({ id, label, checked, onChange, className }: { id: string; label: ReactNode; checked: boolean; onChange: (checked: boolean) => void; className?: string }) {
  return (
    <Field orientation="horizontal" className={cn('w-auto', className)}>
      <Checkbox id={id} checked={checked} onCheckedChange={(next) => onChange(next === true)} />
      <FieldLabel htmlFor={id} className="font-normal">{label}</FieldLabel>
    </Field>
  )
}

/** [optional] is what it says with no date, and the way to leave it so. */
export function DateField({ id, value, onChange, optional, invalid }: { id: string; value: string; onChange: (value: string) => void; optional?: string; invalid?: boolean }) {
  const [open, setOpen] = useState(false)
  const shown = value ? parseISO(value) : undefined
  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild>
        <Button id={id} type="button" variant="outline" aria-invalid={invalid} className="w-full justify-start font-normal"><CalendarDays className="text-muted-foreground" />{value ? shortDate(value) : <span className="text-muted-foreground">{optional}</span>}</Button>
      </PopoverTrigger>
      <PopoverContent align="start" className="w-auto p-0">
        <Calendar mode="single" required locale={ca} defaultMonth={shown} selected={shown} onSelect={(date) => { onChange(isoDate(date)); setOpen(false) }} />
        {optional && value && <Button variant="ghost" size="sm" className="mx-2 mb-2" onClick={() => { onChange(''); setOpen(false) }}>{optional}</Button>}
      </PopoverContent>
    </Popover>
  )
}
