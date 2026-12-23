import { TriangleAlert, UserPlus, X } from 'lucide-react'
import { optionsOf } from '@/components/cells'
import { FormField, SelectField } from '@/components/form-parts'
import { OptionPicker, type Creation } from '@/components/option-picker'
import { Segmented } from '@/components/segmented'
import { Button } from '@/components/ui/button'
import { FieldDescription } from '@/components/ui/field'
import { InputGroup, InputGroupAddon, InputGroupInput } from '@/components/ui/input-group'
import { inUse, ME, type Account, type FormView, type Ledger, type MovementForm, type SplitEditor } from '@/data/api'
import { money, percent } from '@/lib/format'
import { cn } from '@/lib/utils'
import { t } from '@/strings'
import type { Change as FormChange } from '@/hooks/use-served-form'

/** What a form says of who shares it, be it a movement's or a recurring item's. */
export type SharingForm = Pick<MovementForm, 'expenseKind' | 'payerSplit' | 'forOtherPersonId' | 'splitEditor'>
type Change = FormChange<SharingForm>

export type Sharing = {
  ledger: Ledger
  view: Omit<FormView, 'form'> & { form: SharingForm }
  edit: (change: Change) => void
  errorOf: (control: string) => string | undefined
  /** Makes a person from a list of them, and then uses them. */
  newPerson: (use: (id: string) => Change, label?: string) => Creation
  account: Account | undefined
}

/** Whose an expense is: only the owner's, shared, or all for someone else, who then owes it. */
export function ExpenseSharing(props: Sharing) {
  const { ledger, view: { form, amountCents, shares }, edit, errorOf, newPerson, account } = props
  if (form.expenseKind === 'DEBT') {
    return (
      <>
        <FormField label={t.share.myPart}>
          <Segmented
            label={t.share.myPart}
            options={[{ value: 'all', label: t.share.all }, { value: 'split', label: t.share.shared }]}
            value={form.payerSplit ? 'split' : 'all'}
            onChange={(part) => edit({ payerSplit: part === 'split' })}
          />
        </FormField>
        {form.payerSplit && <SplitFields {...props} locked={form.forOtherPersonId} />}
      </>
    )
  }
  // A shared account pays its own expense, so only whose part is whose is left to say.
  if (account?.shared) {
    const own = shares?.sharesCentsByParticipantId[ME]
    return (
      <>
        <FieldDescription>{t.share.account}</FieldDescription>
        <SplitFields {...props} summary={own !== undefined && amountCents !== null ? t.share.accountSummary(money(-amountCents), money(own)) : undefined} />
      </>
    )
  }
  const person = ledger.personOf.get(form.forOtherPersonId)
  return (
    <>
      <FormField label={t.share.forWhom}>
        <Segmented
          label={t.share.forWhom}
          options={[{ value: 'PERSONAL', label: t.share.mine }, { value: 'SHARED', label: t.share.shared }, { value: 'FOR_OTHER', label: t.share.other }]}
          value={form.expenseKind ?? 'PERSONAL'}
          onChange={(expenseKind) => edit({ expenseKind })}
        />
      </FormField>
      {form.expenseKind === 'SHARED' && <SplitFields {...props} />}
      {form.expenseKind === 'FOR_OTHER' && (
        <FormField error={errorOf('person')}>
          <SelectField
            id="person"
            options={optionsOf(inUse(ledger.people, form.forOtherPersonId))}
            value={form.forOtherPersonId}
            onChange={(forOtherPersonId) => edit({ forOtherPersonId })}
            placeholder={t.share.pickPerson}
            create={newPerson((forOtherPersonId) => ({ forOtherPersonId }))}
            invalid={Boolean(errorOf('person'))}
          />
          {person && amountCents !== null && amountCents > 0 && <FieldDescription>{t.share.owes(person.name, money(amountCents))}</FieldDescription>}
        </FormField>
      )}
    </>
  )
}

/** Whose an income into a shared account is. Nothing is chosen until it is said, since landing there does not decide it. */
export function IncomeSharing(props: Sharing) {
  const { ledger, view: { form, amountCents, shares }, edit, errorOf, account } = props
  const own = shares?.sharesCentsByParticipantId[ME]
  return (
    <>
      <FormField label={t.share.incomeOwner} error={errorOf('owner')}>
        <Segmented
          id="owner"
          label={t.share.incomeOwner}
          options={[{ value: 'PERSONAL', label: t.share.incomeMine }, { value: 'SHARED', label: t.share.incomeShared }, { value: 'FOR_OTHER', label: t.share.incomeOther }]}
          value={form.expenseKind}
          onChange={(expenseKind) => edit({ expenseKind })}
        />
        <FieldDescription>{form.expenseKind === 'PERSONAL' && amountCents !== null ? t.share.incomeCounted(money(amountCents)) : t.share.incomeHelp}</FieldDescription>
      </FormField>
      {form.expenseKind === 'SHARED' && <SplitFields {...props} summary={own === undefined ? undefined : t.share.incomeSummary(money(own))} />}
      {form.expenseKind === 'FOR_OTHER' && (
        <FormField label={t.share.member} htmlFor="person" error={errorOf('person')}>
          <SelectField
            id="person"
            options={optionsOf(ledger.people.filter(({ id }) => account?.memberIds.includes(id)))}
            value={form.forOtherPersonId}
            onChange={(forOtherPersonId) => edit({ forOtherPersonId })}
            placeholder={t.share.pickPerson}
            invalid={Boolean(errorOf('person'))}
          />
        </FormField>
      )}
    </>
  )
}

const methods = (['EQUAL', 'EXACT', 'PERCENTAGE'] as const).map((value) => ({ value, label: t.share.method[value] }))

/**
 * How an amount is divided: who is in, each with their share, and how the shares are said. The
 * service works them out; [locked] is who cannot be taken out, having paid.
 */
function SplitFields({ ledger, view: { form, amountCents, shares }, edit, errorOf, newPerson, summary, locked }: Sharing & { summary?: string; locked?: string | null }) {
  const split = form.splitEditor
  if (!split) return null
  const { method, selectedPersonIds } = split
  const change = (next: (split: SplitEditor) => Partial<SplitEditor>): Change => ({ splitEditor }: SharingForm) => ({ splitEditor: splitEditor && { ...splitEditor, ...next(splitEditor) } })
  const without = (id: string) => ({ selectedPersonIds: current }: SplitEditor) => ({ selectedPersonIds: current.filter((other) => other !== id) })
  const add = (id: string) => change(({ selectedPersonIds: current }) => ({ selectedPersonIds: [...current, id] }))
  const nameOf = (id: string) => (id === ME ? t.share.me : ledger.personOf.get(id)?.name ?? '')
  const typed = method === 'EXACT' ? 'exactAmounts' : 'percentages'
  const balance = balanceOf(shares)
  return (
    <div id="split" tabIndex={-1} className="flex flex-col gap-2 rounded-lg border bg-popover p-3 outline-none">
      <Segmented label={t.share.title} options={methods} value={method} onChange={(next) => edit(change(() => ({ method: next })))} />
      <ul className="divide-y">
        {[ME, ...selectedPersonIds].map((id) => (
          <li key={id} className="flex h-10 items-center gap-2 text-sm">
            <span className="flex-1 truncate">{nameOf(id)}</span>
            {method === 'EQUAL'
              ? <span className="tabular-nums">{money(shares?.sharesCentsByParticipantId[id] ?? 0)}</span>
              : (
                <InputGroup className="w-28">
                  <InputGroupInput
                    aria-label={t.share.of(nameOf(id))}
                    inputMode="decimal"
                    autoComplete="off"
                    className="text-right tabular-nums"
                    value={split[typed][id] ?? ''}
                    onChange={(event) => edit(change((current) => ({ [typed]: { ...current[typed], [id]: event.target.value } })))}
                  />
                  <InputGroupAddon align="inline-end">{method === 'EXACT' ? '€' : '%'}</InputGroupAddon>
                </InputGroup>
              )}
            {id === ME || id === locked
              ? <span className="size-7" />
              : <Button type="button" variant="ghost" size="icon-sm" aria-label={t.share.remove(nameOf(id))} onClick={() => edit(change(without(id)))}><X /></Button>}
          </li>
        ))}
      </ul>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
        <OptionPicker options={optionsOf(inUse(ledger.people).filter(({ id }) => !selectedPersonIds.includes(id)))} selected={[]} onSelect={(id) => edit(add(id))} create={newPerson(add)}>
          <Button type="button" variant="outline" size="sm"><UserPlus />{t.share.add}</Button>
        </OptionPicker>
        {/* Nothing is said of a split that adds up, except what it comes to when the rows cannot tell. */}
        {balance && (amountCents ?? 0) > 0
          ? <p role="status" className={cn('flex items-center gap-1.5 text-sm', errorOf('split') ? 'text-destructive' : 'text-alert')}><TriangleAlert className="size-4 shrink-0" />{balance}</p>
          : summary && <FieldDescription>{summary}</FieldDescription>}
      </div>
    </div>
  )
}

/** What keeps the shares from adding up to the amount, if anything. */
function balanceOf(shares: FormView['shares']): string | null {
  if (!shares || shares.valid) return null
  const { deltaCents, deltaBasisPoints, problem } = shares
  if (deltaCents) return deltaCents > 0 ? t.share.left(money(deltaCents)) : t.share.over(money(-deltaCents))
  if (deltaBasisPoints) {
    const points = percent(Math.abs(deltaBasisPoints))
    return deltaBasisPoints > 0 ? t.share.left(points) : t.share.over(points)
  }
  return t.problem[problem ?? 'SPLIT_RECONCILE']
}
