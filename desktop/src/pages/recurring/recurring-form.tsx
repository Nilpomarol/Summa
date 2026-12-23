import { useState, type ReactNode } from 'react'
import { ChevronRight, Handshake } from 'lucide-react'
import { AmountInput } from '@/components/amount-input'
import { categoryOptions, IconTile, optionsOf } from '@/components/cells'
import { CreateCategoryDialog, CreatePersonDialog } from '@/components/create-forms'
import { AmountField, DateField, FormDialog, FormField, SelectField } from '@/components/form-parts'
import { Segmented } from '@/components/segmented'
import { Button } from '@/components/ui/button'
import { FieldDescription, FieldError } from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { editTemplate, inUse, useSaveTemplate, type Account, type Ledger, type Outcome, type RecurringUnit, type TemplateForm, type TemplateFormView } from '@/data/api'
import { useServedForm, type Change as ServedChange } from '@/hooks/use-served-form'
import { inputCents, money, shortDate } from '@/lib/format'
import { iconOf } from '@/lib/icons'
import { cn } from '@/lib/utils'
import { kinds as movementKinds } from '@/pages/movements/movement-form'
import { ExpenseSharing, IncomeSharing, type Sharing, type SharingForm } from '@/pages/movements/sharing-fields'
import { t } from '@/strings'

type Change = ServedChange<TemplateForm>

const controls: Record<string, string> = {
  AMOUNT: 'amount', ACCOUNT: 'account', DESTINATION_ACCOUNT: 'destination', PERSON: 'person', SPLIT: 'split', INCOME_OWNER: 'owner', SCHEDULE: 'schedule', NEXT_DUE_DATE: 'date', DATE_FLEX: 'margin',
}
/** The fields among the details, which open when one of them is wrong. */
const detailControls = ['person', 'split']

const kinds = { ...movementKinds, SETTLEMENT: { label: t.type.settlement, color: 'var(--settlement)', icon: Handshake } }
const types = (['EXPENSE', 'INCOME', 'TRANSFER', 'SETTLEMENT'] as const).map((value) => ({ value, ...kinds[value] }))
const amountKinds = [{ value: 'fixed', label: t.recurring.fixed }, { value: 'variable', label: t.recurring.variable }] as const
const frequencies = (['WEEKLY', 'FORTNIGHTLY', 'MONTHLY', 'YEARLY', 'CUSTOM'] as const).map((value) => ({ value, label: t.repeat.every[value] }))
const monthDays = Array.from({ length: 31 }, (_, day) => ({ value: String(day + 1), label: String(day + 1) }))
const weekdays = t.recurring.weekdays.map((label, day) => ({ value: String(day), label }))
const units = (['DAYS', 'WEEKS', 'MONTHS', 'YEARS'] as const).map((value) => ({ value, label: t.recurring.units[value] }))
const directions = (['PERSON_TO_USER', 'USER_TO_PERSON'] as const).map((value) => ({ value, label: t.recurring.directions[value] }))
const scopes = (['ALL', 'RECURRING'] as const).map((value) => ({ value, label: t.person.scopes[value] }))

/** Who it is shared with, as the movement form asks it. */
const sharingOf = ({ sharing, sharingPersonId, splitEditor }: TemplateForm): SharingForm => ({ expenseKind: sharing, forOtherPersonId: sharingPersonId, splitEditor, payerSplit: false })
const asTemplate = (change: ServedChange<SharingForm>): Change => (form) => {
  const { expenseKind: sharing, forOtherPersonId: sharingPersonId, splitEditor } = { ...sharingOf(form), ...(typeof change === 'function' ? change(sharingOf(form)) : change) }
  return { sharing: sharing === 'DEBT' ? null : sharing, sharingPersonId, splitEditor }
}

/** Sets something that repeats, or changes the one it was opened from. */
export function RecurringFormDialog({ ledger, opened, onClose }: { ledger: Ledger; opened: TemplateFormView; onClose: () => void }) {
  const { view, edit: change, settled, changed } = useServedForm(opened, editTemplate)
  const save = useSaveTemplate()
  const [outcome, setOutcome] = useState<Outcome | null>(null)
  const [creating, setCreating] = useState<{ what: 'category' | 'person'; name: string; use: (id: string) => Change } | null>(null)

  const { form } = view
  const { type, frequency } = form
  const transfer = type === 'TRANSFER'
  const settlement = type === 'SETTLEMENT'
  const account = ledger.accountOf.get(form.accountId)
  const destinations = inUse(ledger.accounts, opened.form.destinationAccountId).filter(({ id, shared }) => id !== form.accountId && shared === account?.shared)
  const categories = inUse(ledger.categories, opened.form.categoryId).filter((category) => category.archived || category.types.some((kind) => kind.toUpperCase() === type))

  const problem = outcome?.problem
  const control = controls[outcome?.field ?? '']
  const errorOf = (id: string) => (problem && control === id ? t.problem[problem] : undefined)
  const edit = (next: Change) => { setOutcome(null); change(next) }
  // While there is no amount, the shares are of none.
  const sharing: Sharing = {
    ledger, errorOf, account,
    view: { form: sharingOf(form), amountCents: view.amountCents, shares: view.amountCents === null ? null : view.shares },
    edit: (next) => edit(asTemplate(next)),
    newPerson: (use, label = t.create.person) => ({ label, run: (name) => setCreating({ what: 'person', name, use: (id) => asTemplate(use(id)) }) }),
  }

  async function submit() {
    save.mutate(await settled(), {
      onSuccess: (next) => {
        if (!next.problem) return onClose()
        setOutcome(next)
        document.getElementById(controls[next.field ?? ''])?.focus()
      },
    })
  }

  const category = transfer || settlement ? undefined : ledger.categoryOf.get(form.categoryId)
  const title = form.id ? t.recurring.edit : t.recurring.new
  const color = category?.color ?? kinds[type].color
  const open = form.showOptional || (!settlement && detailControls.includes(control))
  const margins = [...new Set([0, 1, 3, 5, 7, Number(form.dateFlex) || 0])].sort((a, b) => a - b).map((days) => ({ value: String(days), label: days === 0 ? t.recurring.exact : `± ${days}` }))

  return (
    <FormDialog
      title={title}
      tint={color}
      head={
        <div className="flex flex-col gap-4">
          <div className="pr-8"><Segmented id="type" label={t.field.type} options={types} value={type} onChange={(next) => edit({ type: next })} /></div>
          <div className="flex items-end gap-4">
            <IconTile large icon={category ? iconOf(category.icon) : kinds[type].icon} color={color} />
            <div className="min-w-0 flex-1"><FormField label={t.field.name} htmlFor="name"><Input id="name" autoFocus autoComplete="off" className="bg-popover text-[15px] font-medium dark:bg-popover" value={form.name} onChange={(event) => edit({ name: event.target.value })} /></FormField></div>
          </div>
        </div>
      }
      aside={open && <Details ledger={ledger} opened={opened} form={form} edit={edit} sharing={sharing} account={account} />}
      error={problem && !control ? t.problem[problem] : undefined}
      saving={save.isPending}
      changed={changed}
      onSubmit={() => void submit()}
      onClose={onClose}
    >
      <Box title={t.recurring.howMuch}>
        <div className="flex items-center gap-4">
          <div className="min-w-0 flex-1 transition-colors" style={{ color: errorOf('amount') ? 'var(--destructive)' : kinds[type].color }}>
            <AmountInput id="amount" autoFocus={false} label={t.field.amount} value={form.amount} onChange={(amount) => edit({ amount })} invalid={Boolean(errorOf('amount'))} />
          </div>
          <div className="w-56 shrink-0"><Segmented label={t.recurring.kind} options={amountKinds} value={form.amountIsVariable ? 'variable' : 'fixed'} onChange={(kind) => edit({ amountIsVariable: kind === 'variable' })} /></div>
        </div>
        {errorOf('amount') && <FieldError>{errorOf('amount')}</FieldError>}
        {form.amountIsVariable && <FieldDescription>{t.recurring.variableHelp}</FieldDescription>}
      </Box>
      <Box title={t.recurring.when}>
        <Segmented id="frequency" label={t.recurring.frequency} options={frequencies} value={frequency} onChange={(next) => edit({ frequency: next })} />
        <div className={cn('grid gap-4', frequency === 'CUSTOM' ? 'grid-cols-[1fr_1.5fr_2fr]' : 'grid-cols-2')}>
          {frequency === 'CUSTOM' ? (
            <>
              <FormField label={t.recurring.interval} htmlFor="schedule" error={errorOf('schedule')}>
                <Input id="schedule" inputMode="numeric" autoComplete="off" className="tabular-nums" aria-invalid={Boolean(errorOf('schedule'))} value={form.intervalCount} onChange={(event) => edit({ intervalCount: event.target.value })} />
              </FormField>
              <FormField label={t.recurring.unit} htmlFor="unit"><SelectField id="unit" options={units} value={form.customUnit} onChange={(unit) => edit({ customUnit: unit as RecurringUnit })} /></FormField>
            </>
          ) : frequency === 'WEEKLY' || frequency === 'FORTNIGHTLY' ? (
            <FormField label={t.recurring.weekday} htmlFor="schedule"><SelectField id="schedule" options={weekdays} value={form.weekday === null ? null : String(form.weekday)} onChange={(day) => edit({ weekday: Number(day) })} placeholder={t.common.choose} /></FormField>
          ) : (
            <FormField label={t.recurring.day} htmlFor="schedule" error={errorOf('schedule')}>
              <SelectField id="schedule" options={monthDays} value={form.dayOfMonth || null} onChange={(dayOfMonth) => edit({ dayOfMonth: dayOfMonth ?? '' })} placeholder={t.common.choose} invalid={Boolean(errorOf('schedule'))} />
            </FormField>
          )}
          <FormField label={form.id ? t.recurring.next : t.recurring.firstDate} htmlFor="date" error={errorOf('date')}><DateField id="date" value={form.nextDueDate} onChange={(nextDueDate) => edit({ nextDueDate })} /></FormField>
        </div>
        <FormField label={t.recurring.marginLabel} error={errorOf('margin')}>
          <Segmented id="margin" label={t.recurring.marginLabel} options={margins} value={Number(form.dateFlex) > 0 ? form.dateFlex.trim() : '0'} onChange={(days) => edit({ dateFlex: days === '0' ? '' : days })} />
          {Number(form.dateFlex) > 0 && <FieldDescription>{t.recurring.marginHelp}</FieldDescription>}
        </FormField>
        {view.dates.length > 0 && (
          <p role="status" className="text-muted-foreground tabular-nums">
            {t.recurring.willCome} <span className="font-medium text-foreground">{view.dates.map(shortDate).join(', ')}</span>…{view.yearlyCents !== null && ` · ${form.amountIsVariable ? '~' : ''}${t.recurring.aYear(money(view.yearlyCents))}`}
          </p>
        )}
      </Box>
      <div className="grid grid-cols-2 gap-4">
        <FormField label={transfer ? t.field.origin : t.field.account} htmlFor="account" error={errorOf('account')}>
          <SelectField id="account" options={optionsOf(inUse(ledger.accounts, opened.form.accountId))} value={form.accountId} onChange={(accountId) => edit({ accountId })} placeholder={t.common.choose} invalid={Boolean(errorOf('account'))} />
        </FormField>
        {transfer ? (
          <FormField label={t.field.destination} htmlFor="destination" error={errorOf('destination')}>
            <SelectField id="destination" options={optionsOf(destinations)} value={form.destinationAccountId} onChange={(destinationAccountId) => edit({ destinationAccountId })} placeholder={t.common.choose} invalid={Boolean(errorOf('destination'))} />
          </FormField>
        ) : settlement ? (
          <FormField label={t.recurring.person} htmlFor="person" error={errorOf('person')}>
            <SelectField id="person" options={optionsOf(inUse(ledger.people, opened.form.personId))} value={form.personId} onChange={(personId) => edit({ personId })} placeholder={t.common.choose} invalid={Boolean(errorOf('person'))} />
          </FormField>
        ) : (
          <FormField label={t.field.category} htmlFor="category">
            <SelectField
              id="category"
              options={categoryOptions(categories, true)}
              value={form.categoryId}
              onChange={(categoryId) => edit({ categoryId })}
              optional={t.noCategory}
              create={{ label: t.create.category, run: (name) => setCreating({ what: 'category', name, use: (categoryId) => ({ categoryId }) }) }}
            />
          </FormField>
        )}
      </div>
      {settlement && (
        <>
          <FormField label={t.recurring.direction}><Segmented label={t.recurring.direction} options={directions} value={form.settlementDirection} onChange={(settlementDirection) => edit({ settlementDirection })} /></FormField>
          <FormField label={t.person.scope}>
            <Segmented label={t.person.scope} options={scopes} value={form.settlementScope} onChange={(settlementScope) => edit({ settlementScope })} />
            <FieldDescription>{t.person.scopeHelp}</FieldDescription>
          </FormField>
        </>
      )}
      {type === 'INCOME' && account?.shared && <IncomeSharing {...sharing} />}
      <button
        type="button"
        aria-expanded={open}
        onClick={() => edit({ showOptional: !open })}
        className="-mx-2 flex h-8 items-center gap-3 rounded-md px-2 text-left outline-none hover:bg-accent focus-visible:ring-2 focus-visible:ring-ring"
      >
        <span className="font-medium whitespace-nowrap text-primary dark:text-ring">{t.movement.details}</span>
        <span className="flex-1 truncate text-xs text-muted-foreground">{!open && detailsIn(form, ledger)}</span>
        <ChevronRight className={cn('size-4 text-primary transition-transform duration-200 dark:text-ring', open && 'rotate-180')} />
      </button>
      {creating?.what === 'category' && type !== 'SETTLEMENT' && <CreateCategoryDialog ledger={ledger} type={type} name={creating.name} onCreated={(id) => edit(creating.use(id))} onClose={() => setCreating(null)} />}
      {creating?.what === 'person' && <CreatePersonDialog name={creating.name} onCreated={(id) => edit(creating.use(id))} onClose={() => setCreating(null)} />}
    </FormDialog>
  )
}

/** Fields that answer one question together. */
const Box = ({ title, children }: { title: string; children: ReactNode }) => <section className="grid gap-3 rounded-lg bg-foreground/4 p-3"><h3 className="font-medium">{title}</h3>{children}</section>

/** What the closed details hold, in a line. */
const detailsIn = (form: TemplateForm, ledger: Ledger) => [
  form.type === 'EXPENSE' && form.sharing === 'SHARED' && t.share.shared,
  form.type === 'EXPENSE' && form.sharing === 'FOR_OTHER' && t.share.for(ledger.personOf.get(form.sharingPersonId)?.name ?? ''),
  ledger.tripOf.get(form.tripId)?.name,
  form.payee,
  form.notes,
].filter(Boolean).join(' · ')

/** What it may also say, which goes to each of its movements. */
function Details({ ledger, opened, form, edit, sharing, account }: { ledger: Ledger; opened: TemplateFormView; form: TemplateForm; edit: (change: Change) => void; sharing: Sharing; account: Account | undefined }) {
  const recorded = form.type === 'EXPENSE' || form.type === 'INCOME'
  const tags = ledger.tags.filter(({ tripIds }) => tripIds.includes(form.tripId ?? ''))
  return (
    <>
      {form.type === 'EXPENSE' && <ExpenseSharing {...sharing} account={account} />}
      {form.type === 'EXPENSE' && (
        <div className="flex flex-col items-start gap-1">
          <AmountField id="refund" label={t.recurring.refund} value={form.refund} onChange={(refund) => edit({ refund })} />
          {form.suggestedRefund !== null && !form.refund && <Button type="button" variant="ghost" size="sm" onClick={() => edit({ refund: inputCents(form.suggestedRefund!) })}>{t.recurring.suggest(money(form.suggestedRefund))}</Button>}
        </div>
      )}
      {recorded && (
        <div className="grid grid-cols-2 gap-4 [&>*:last-child:nth-child(odd)]:col-span-2">
          <FormField label={t.field.trip} htmlFor="trip">
            <SelectField id="trip" options={optionsOf(inUse(ledger.trips, opened.form.tripId))} value={form.tripId} onChange={(tripId) => edit({ tripId })} optional={t.noTrip} />
          </FormField>
          {tags.length > 0 && <FormField label={t.field.tag} htmlFor="tag"><SelectField id="tag" options={optionsOf(tags)} value={form.tagId} onChange={(tagId) => edit({ tagId })} optional={t.noTag} /></FormField>}
          <FormField label={t.field.payee} htmlFor="payee"><Input id="payee" autoComplete="off" value={form.payee} onChange={(event) => edit({ payee: event.target.value })} /></FormField>
        </div>
      )}
      <div className="flex flex-1 *:flex-1">
        <FormField label={t.field.notes} htmlFor="notes"><Textarea id="notes" rows={2} className="flex-1 resize-none" value={form.notes} onChange={(event) => edit({ notes: event.target.value })} /></FormField>
      </div>
    </>
  )
}
