import { useMemo, useState } from 'react'
import { ArrowDownLeft, ArrowLeftRight, ArrowUpRight, ChevronRight, User } from 'lucide-react'
import { AmountInput } from '@/components/amount-input'
import { categoryOptions, IconTile, NO_COLOR, optionsOf } from '@/components/cells'
import { CreateCategoryDialog, CreatePersonDialog } from '@/components/create-forms'
import { CheckField, DateField, FormDialog, FormField, SelectField } from '@/components/form-parts'
import { Segmented } from '@/components/segmented'
import { SuggestInput } from '@/components/suggest-input'
import { FieldDescription, FieldError } from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import {
  inUse, useSaveMovement,
  type Account, type Frequency, type FormView, type Ledger, type MovementForm, type MovementType, type Outcome, type SaveDecisions, type SaveQuestion,
} from '@/data/api'
import { money, shortDate } from '@/lib/format'
import { iconOf } from '@/lib/icons'
import { cn } from '@/lib/utils'
import { t } from '@/strings'
import { usedNames } from './names'
import { ExpenseSharing, IncomeSharing, type Sharing } from './sharing-fields'
import { useMovementForm, type Change } from './use-movement-form'

/** The service's fields, by the control of each: where a problem is told and the focus goes. */
const controls: Record<string, string> = {
  TYPE: 'type', AMOUNT: 'amount', DATE: 'date', ACCOUNT: 'account', DESTINATION_ACCOUNT: 'destination', CATEGORY: 'category', TAG: 'tag',
  PERSON: 'person', SPLIT: 'split', INCOME_OWNER: 'owner',
}

/** What saving once more answers to each question. */
const accepted: Record<SaveQuestion, Partial<SaveDecisions>> = {
  DUPLICATE: { duplicateAccepted: true },
  SPLIT_REMOVED: { splitRemovalAccepted: true },
  RECURRING_STOP: { recurrenceStop: 'END_SERIES' },
}

/** The fields among the details, which open when one of them is wrong. */
const detailControls: (string | undefined)[] = ['tag', 'person', 'split', 'owner']

/** Each kind of movement has its colour all through its form, and its sign while it has no category. */
export const kinds = {
  EXPENSE: { label: t.type.expense, color: 'var(--expense)', icon: ArrowUpRight },
  INCOME: { label: t.type.income, color: 'var(--income)', icon: ArrowDownLeft },
  TRANSFER: { label: t.type.transfer, color: 'var(--transfer)', icon: ArrowLeftRight },
}
const types = (['EXPENSE', 'INCOME', 'TRANSFER'] as const).map((value) => ({ value, ...kinds[value] }))
const frequencies = (['WEEKLY', 'FORTNIGHTLY', 'MONTHLY', 'YEARLY'] as const).map((value) => ({ value, label: t.repeat.every[value] }))

/** People stand among the accounts an expense can be paid from. */
const PERSON = 'person:'
/** It was their money, so it left no account. */
const paidBy = (personId: string): Change => ({ expenseKind: 'DEBT', forOtherPersonId: personId, accountId: null })

/** Records a movement, or corrects the one it was opened from. */
export function MovementFormDialog({ ledger, opened, onClose }: { ledger: Ledger; opened: FormView; onClose: () => void }) {
  const { view, edit: change, settled, changed } = useMovementForm(opened)
  const save = useSaveMovement()
  /** What the last try to save came to, with the answers given in it, until something changes. */
  const [tried, setTried] = useState<{ outcome: Outcome; answers: SaveDecisions } | null>(null)
  const [creating, setCreating] = useState<{ what: 'category' | 'person'; name: string; use: (id: string) => Change } | null>(null)

  const { form, amountCents } = view
  const { type, recurringMatch: match } = form
  const transfer = type === 'TRANSFER'
  const paidByPerson = type === 'EXPENSE' && form.expenseKind === 'DEBT'
  const account = ledger.accountOf.get(form.accountId)
  const accounts = optionsOf(inUse(ledger.accounts, opened.form.accountId))
  const payers = inUse(ledger.people, opened.form.forOtherPersonId).map(({ id, name }) => ({ value: PERSON + id, label: t.paidBy(name), mark: <User className="size-3.5 text-muted-foreground" /> }))
  const destinations = inUse(ledger.accounts, opened.form.destinationAccountId).filter(({ id, shared }) => id !== form.accountId && shared === account?.shared)
  const categories = inUse(ledger.categories, opened.form.categoryId).filter((category) => category.archived || category.types.some((kind) => kind.toUpperCase() === type))

  const { icon, color: kindColor } = kinds[type]
  const names = useMemo(() => usedNames(ledger.movements, type.toLowerCase() as MovementType, form.name), [ledger.movements, type, form.name])

  const problem = tried?.outcome.problem
  const control = controls[tried?.outcome.field ?? '']
  const question = tried?.outcome.question as SaveQuestion | null | undefined
  const errorOf = (id: string) => (problem && control === id ? t.problem[problem] : undefined)

  const edit = (next: Change) => { setTried(null); change(next) }
  const newPerson = (use: (id: string) => Change, label: string = t.create.person) => ({ label, run: (name: string) => setCreating({ what: 'person', name, use }) })

  const accountField = (
    <SelectField
      id="account"
      options={type === 'EXPENSE' ? [...accounts, ...payers] : accounts}
      value={paidByPerson ? PERSON + form.forOtherPersonId : form.accountId}
      onChange={(id) => edit(id?.startsWith(PERSON) ? paidBy(id.slice(PERSON.length)) : { accountId: id, ...(paidByPerson && { expenseKind: 'PERSONAL' }) })}
      placeholder={t.common.choose}
      create={type === 'EXPENSE' ? newPerson(paidBy, t.create.payer) : undefined}
      invalid={Boolean(errorOf('account'))}
    />
  )

  async function submit(answer?: Partial<SaveDecisions>) {
    const filled = await settled()
    const answers = { ...filled.saveDecisions, ...tried?.answers, ...answer }
    save.mutate({ ...filled, saveDecisions: answers }, {
      onSuccess: (outcome) => {
        if (!outcome.problem && !outcome.question) return onClose()
        setTried({ outcome, answers })
        document.getElementById(controls[outcome.field ?? ''])?.focus()
      },
    })
  }

  const category = transfer ? undefined : ledger.categoryOf.get(form.categoryId)
  const title = form.movementId ? t.movement.edit : t.movement.newOf[type]
  const color = category?.color ?? kindColor
  const open = form.showOptional || detailControls.includes(control)

  return (
    <FormDialog
      title={title}
      tint={color}
      head={
        <div className="flex flex-col gap-4">
          <FormField error={errorOf('type')}>
            <div className="pr-8"><Segmented id="type" label={t.field.type} options={types} value={type} onChange={(next) => edit({ type: next })} /></div>
          </FormField>
          <div className="flex items-center gap-4">
            <IconTile large icon={category ? iconOf(category.icon) : icon} color={color} />
            <div className="min-w-0 flex-1">
              <p className={cn('truncate pb-1.5 text-sm font-medium', !form.name && 'text-muted-foreground')}>{form.name || title}</p>
              <div className="transition-colors" style={{ color: errorOf('amount') ? 'var(--destructive)' : kindColor }}>
                <AmountInput id="amount" label={t.field.amount} value={form.amount} onChange={(amount) => edit({ amount })} invalid={Boolean(errorOf('amount'))} />
              </div>
            </div>
          </div>
          {errorOf('amount') && <FieldError>{errorOf('amount')}</FieldError>}
        </div>
      }
      aside={open && (
        <Details ledger={ledger} opened={opened} view={view} edit={edit} errorOf={errorOf} newPerson={newPerson} account={account} />
      )}
      notice={match && <RecurringMatch form={form} match={match} amountCents={amountCents} edit={edit} />}
      warning={question ? t.question[question] : undefined}
      submitLabel={question === 'RECURRING_STOP' ? t.repeat.endSeries : question ? t.movement.saveAnyway : undefined}
      otherwise={question === 'RECURRING_STOP' ? { label: t.repeat.detach, run: () => void submit({ recurrenceStop: 'DETACH' }) } : undefined}
      error={problem && !control ? t.problem[problem] : undefined}
      saving={save.isPending}
      changed={changed}
      onSubmit={() => void submit(question ? accepted[question] : undefined)}
      onClose={onClose}
    >
      <FormField label={t.field.name} htmlFor="name">
        <SuggestInput
          id="name"
          value={form.name}
          onChange={(name) => edit({ name })}
          suggestions={names.map(({ name, categoryId }) => { const used = ledger.categoryOf.get(categoryId); return { label: name, mark: <IconTile icon={used ? iconOf(used.icon) : icon} color={used?.color ?? (used ? NO_COLOR : kindColor)} /> } })}
          // Its category comes with it, unless one was chosen or that one is no longer there.
          onPick={(index) => { const { name, categoryId } = names[index]; edit({ name, ...(!form.categoryId && categories.some(({ id }) => id === categoryId) && { categoryId }) }) }}
        />
      </FormField>
      {/* Two lines of fields for every type, so changing it moves nothing. */}
      {transfer ? (
        <div className="grid grid-cols-2 gap-4">
          <FormField label={t.field.origin} htmlFor="account" error={errorOf('account')}>{accountField}</FormField>
          <FormField label={t.field.destination} htmlFor="destination" error={errorOf('destination')}>
            <SelectField
              id="destination"
              options={optionsOf(destinations)}
              value={form.destinationAccountId}
              onChange={(destinationAccountId) => edit({ destinationAccountId })}
              placeholder={t.common.choose}
              invalid={Boolean(errorOf('destination'))}
            />
          </FormField>
        </div>
      ) : (
        <FormField label={t.field.category} htmlFor="category" error={errorOf('category')}>
          <SelectField
            id="category"
            options={categoryOptions(categories, true)}
            value={form.categoryId}
            onChange={(categoryId) => edit({ categoryId })}
            optional={t.noCategory}
            create={{ label: t.create.category, run: (name) => setCreating({ what: 'category', name, use: (categoryId) => ({ categoryId }) }) }}
            invalid={Boolean(errorOf('category'))}
          />
        </FormField>
      )}
      <div className={cn('grid gap-4', !transfer && 'grid-cols-2')}>
        {!transfer && <FormField label={t.field.account} htmlFor="account" error={errorOf('account') ?? (paidByPerson ? errorOf('person') : undefined)}>{accountField}</FormField>}
        <FormField label={t.field.date} htmlFor="date" error={errorOf('date')}>
          <DateField id="date" value={form.date} onChange={(date) => edit({ date })} />
        </FormField>
      </div>
      {transfer && account && destinations.length === 0 && <FieldDescription>{noDestination(ledger.accounts, account)}</FieldDescription>}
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
      {creating?.what === 'category' && <CreateCategoryDialog ledger={ledger} type={type} name={creating.name} onCreated={(id) => edit(creating.use(id))} onClose={() => setCreating(null)} />}
      {creating?.what === 'person' && <CreatePersonDialog name={creating.name} onCreated={(id) => edit(creating.use(id))} onClose={() => setCreating(null)} />}
    </FormDialog>
  )
}

/** What the closed details hold, in a line. */
function detailsIn(form: MovementForm, ledger: Ledger) {
  const { type, expenseKind } = form
  const person = ledger.personOf.get(form.forOtherPersonId)?.name
  return [
    type !== 'TRANSFER' && (expenseKind === 'SHARED' || (expenseKind === 'DEBT' && form.payerSplit)) && t.share.shared,
    type !== 'TRANSFER' && expenseKind === 'FOR_OTHER' && person && t.share.for(person),
    type !== 'TRANSFER' && ledger.tripOf.get(form.tripId)?.name,
    form.isRecurring && t.repeat.every[form.recurringFrequency],
    type === 'EXPENSE' && form.isOneTime && t.mark.oneTime,
    type !== 'TRANSFER' && form.payee,
    form.notes,
  ].filter(Boolean).join(' · ')
}

/** What a movement may also say. The notes take the room that is left, so the column is full for every type. */
function Details({ opened, view, edit, ...rest }: Omit<Sharing, 'view' | 'edit'> & { opened: FormView; view: FormView; edit: (change: Change) => void }) {
  const { ledger, errorOf, account } = rest
  const { form } = view
  const sharing = { ...rest, view, edit }
  const { type } = form
  const transfer = type === 'TRANSFER'
  const tags = ledger.tags.filter(({ tripIds }) => tripIds.includes(form.tripId ?? ''))
  return (
    <>
      {type === 'EXPENSE' && <ExpenseSharing {...sharing} />}
      {type === 'INCOME' && account?.shared && <IncomeSharing {...sharing} />}
      <div className="grid grid-cols-2 gap-4 [&>*:last-child:nth-child(odd)]:col-span-2">
        {!transfer && (
          <FormField label={t.field.trip} htmlFor="trip">
            <SelectField id="trip" options={optionsOf(inUse(ledger.trips, opened.form.tripId))} value={form.tripId} onChange={(tripId) => edit({ tripId })} optional={t.noTrip} />
          </FormField>
        )}
        {!transfer && tags.length > 0 && (
          <FormField label={t.field.tag} htmlFor="tag" error={errorOf('tag')}>
            <SelectField id="tag" options={optionsOf(tags)} value={form.tagId} onChange={(tagId) => edit({ tagId })} optional={t.noTag} invalid={Boolean(errorOf('tag'))} />
          </FormField>
        )}
        {/* What someone else paid never repeats. A series already running is changed in Recurrents, and here only left. */}
        {!(type === 'EXPENSE' && form.expenseKind === 'DEBT') && (
          <FormField label={t.repeat.label} htmlFor="repeat">
            <SelectField
              id="repeat"
              options={form.templateId
                ? [{ value: form.recurringFrequency, label: form.templateStatus === 'ENDED' ? t.repeat.ended : t.repeat.linked(t.repeat.every[form.recurringFrequency]) }]
                : frequencies}
              value={form.isRecurring ? form.recurringFrequency : null}
              onChange={(frequency) => edit(frequency ? { isRecurring: true, recurringFrequency: frequency as Frequency } : { isRecurring: false })}
              optional={t.common.no}
            />
          </FormField>
        )}
        {!transfer && (
          <FormField label={t.field.payee} htmlFor="payee">
            <Input id="payee" autoComplete="off" value={form.payee} onChange={(event) => edit({ payee: event.target.value })} />
          </FormField>
        )}
      </div>
      {type === 'EXPENSE' && <CheckField id="one-time" label={t.oneTime} checked={form.isOneTime} onChange={(isOneTime) => edit({ isOneTime })} />}
      <div className="flex flex-1 *:flex-1">
        <FormField label={t.field.notes} htmlFor="notes">
          <Textarea id="notes" rows={2} className="flex-1 resize-none" value={form.notes} onChange={(event) => edit({ notes: event.target.value })} />
        </FormField>
      </div>
    </>
  )
}

/** The recurring item a new movement looks like a payment of, ticked to save it as that one. */
function RecurringMatch({ form, match, amountCents, edit }: { form: MovementForm; match: NonNullable<MovementForm['recurringMatch']>; amountCents: number | null; edit: (change: Change) => void }) {
  const now = match.fixedAmountCents
  return (
    <div className="flex flex-col gap-2">
      <CheckField id="match" label={t.repeat.match(match.name, shortDate(match.dueDate))} checked={form.linkToRecurring} onChange={(linkToRecurring) => edit({ linkToRecurring })} />
      {form.linkToRecurring && now !== null && amountCents !== null && amountCents !== now && (
        <CheckField
          id="match-amount"
          label={t.repeat.updateAmount(money(amountCents), money(now))}
          checked={form.updateRecurringAmount}
          onChange={(updateRecurringAmount) => edit({ updateRecurringAmount })}
        />
      )}
    </div>
  )
}

const noDestination = (accounts: Account[], from: Account) =>
  inUse(accounts).some(({ shared }) => shared !== from.shared) ? t.transferFromShared : t.transferNeedsAccount
