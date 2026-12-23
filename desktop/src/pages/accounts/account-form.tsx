import { useState } from 'react'
import { TriangleAlert, UserPlus, X } from 'lucide-react'
import { AppearanceHead } from '@/components/appearance'
import { IconTile, NO_COLOR } from '@/components/cells'
import { CreatePersonDialog } from '@/components/create-forms'
import { AmountField, CheckField, FormDialog, FormField, SelectField } from '@/components/form-parts'
import { OptionPicker } from '@/components/option-picker'
import { Segmented } from '@/components/segmented'
import { Button } from '@/components/ui/button'
import { FieldDescription, FieldError } from '@/components/ui/field'
import { InputGroup, InputGroupAddon, InputGroupInput } from '@/components/ui/input-group'
import { editAccount, useSaveAccount, type AccountForm, type AccountFormView, type AccountMember, type AccountType, type Outcome } from '@/data/api'
import { useServedForm, type Change } from '@/hooks/use-served-form'
import { money, percent } from '@/lib/format'
import { accountIconOf, accountIcons } from '@/lib/icons'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

const controls: Record<string, string> = { NAME: 'name', STARTING_BALANCE: 'starting-balance', LOW_BALANCE_THRESHOLD: 'threshold', OWNERSHIP: 'shared', MEMBERS: 'members' }
const types = (['BANK', 'CASH', 'SAVINGS', 'INVESTMENT', 'OTHER'] as const).map((value) => ({ value, label: t.account.type[value] }))

/** Makes an account, or changes the one it was opened from. */
export function AccountFormDialog({ opened, onClose }: { opened: AccountFormView; onClose: () => void }) {
  const { view, edit: change, settled, changed } = useServedForm(opened, editAccount)
  const save = useSaveAccount()
  const [outcome, setOutcome] = useState<Outcome | null>(null)
  const { form } = view
  const shared = form.ownershipKind === 'SHARED'
  const edit = (next: Change<AccountForm>) => { setOutcome(null); change(next) }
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
      title={form.id ? t.account.edit : t.account.new}
      tint={form.colorHex ?? NO_COLOR}
      head={<AppearanceHead icons={accountIcons} tile={<IconTile large icon={accountIconOf(form.iconKey)} color={form.colorHex ?? NO_COLOR} />} icon={form.iconKey} color={form.colorHex} name={form.name} error={errorOf('name')} onIcon={(iconKey) => edit({ iconKey })} onColor={(colorHex) => edit({ colorHex })} onName={(name) => edit({ name })} />}
      aside={shared && <Members view={view} edit={edit} error={errorOf('members')} />}
      saving={save.isPending}
      changed={changed}
      onSubmit={() => void submit()}
      onClose={onClose}
    >
      <FormField label={t.field.type} htmlFor="type">
        <SelectField id="type" options={types} value={form.type} onChange={(type) => edit({ type: type as AccountType })} />
      </FormField>
      <div className="grid grid-cols-2 gap-4">
        <AmountField id="starting-balance" label={t.account.startingBalance} value={form.startingBalance} onChange={(startingBalance) => edit({ startingBalance })} error={errorOf('starting-balance')} />
        <AmountField id="threshold" label={t.account.threshold} value={form.lowBalanceThreshold} onChange={(lowBalanceThreshold) => edit({ lowBalanceThreshold })} error={errorOf('threshold')} />
      </div>
      <CheckField id="default" label={t.account.isDefault} checked={form.isDefault} onChange={(isDefault) => edit({ isDefault })} />
      <div className="flex flex-col gap-1.5">
        <CheckField id="shared" label={t.account.shared} checked={shared} onChange={(on) => edit({ ownershipKind: on ? 'SHARED' : 'PERSONAL' })} />
        {errorOf('shared') ? <FieldError>{errorOf('shared')}</FieldError> : <FieldDescription>{t.account.sharedHelp}</FieldDescription>}
      </div>
    </FormDialog>
  )
}

/** Whose a shared account is and who pays how much of what it spends: equal parts, or the percentages typed. */
function Members({ view, edit, error }: { view: AccountFormView; edit: (change: Change<AccountForm>) => void; error?: string }) {
  const { form: { members, equalShares, separateExpenses }, ownershipBasisPoints, expenseBasisPoints, ownerBasisPoints, balanceCents } = view
  const [creating, setCreating] = useState<string | null>(null)
  const set = (personId: string | null, change: Partial<AccountMember>) =>
    edit((form) => ({ members: form.members.map((member) => (member.personId === personId ? { ...member, ...change } : member)) }))
  const nameOf = ({ personId, name }: AccountMember) => (personId === null ? t.account.you : name)
  const apart = !equalShares && separateExpenses
  const field = (member: AccountMember, of: 'ownershipPercent' | 'defaultExpensePercent', label: string) => (
    <InputGroup className="w-24">
      <InputGroupInput aria-label={label} inputMode="decimal" autoComplete="off" className="text-right tabular-nums" value={member[of]} onChange={(event) => set(member.personId, { [of]: event.target.value })} />
      <InputGroupAddon align="inline-end">%</InputGroupAddon>
    </InputGroup>
  )
  const off = [offBy(t.account.balance, ownershipBasisPoints), apart && offBy(t.type.expenses, expenseBasisPoints)].filter((text) => typeof text === 'string')
  return (
    <>
      <div id="members" tabIndex={-1} className="flex flex-col gap-2 outline-none">
        <p className="text-xs text-muted-foreground">{t.account.sharing}</p>
        <div className="flex flex-col gap-2 rounded-lg border bg-popover p-3">
          <Segmented
            label={t.account.sharing}
            options={[{ value: 'equal', label: t.account.equal }, { value: 'custom', label: t.account.custom }]}
            value={equalShares ? 'equal' : 'custom'}
            onChange={(next) => edit({ equalShares: next === 'equal' })}
          />
          {apart && <p className="flex justify-end gap-2 pr-9 text-right text-xs text-muted-foreground *:w-24 *:pr-2"><span>{t.account.balance}</span><span>{t.type.expenses}</span></p>}
          <ul className="divide-y">
            {members.filter(({ enabled }) => enabled).map((member) => (
              <li key={member.personId ?? 'owner'} className="flex h-10 items-center gap-2 text-sm">
                <span className="flex-1 truncate">{nameOf(member)}</span>
                {equalShares ? <span className="tabular-nums">{member.ownershipPercent} %</span> : field(member, 'ownershipPercent', t.account.ofBalance(nameOf(member)))}
                {apart && field(member, 'defaultExpensePercent', t.account.ofExpenses(nameOf(member)))}
                {member.personId === null
                  ? <span className="size-7" />
                  : <Button type="button" variant="ghost" size="icon-sm" aria-label={t.share.remove(nameOf(member))} onClick={() => set(member.personId, { enabled: false })}><X /></Button>}
              </li>
            ))}
          </ul>
          <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
            <OptionPicker
              options={members.filter(({ enabled }) => !enabled).map(({ personId, name }) => ({ value: personId!, label: name }))}
              selected={[]}
              onSelect={(id) => set(id, { enabled: true })}
              create={{ label: t.create.person, run: setCreating }}
            >
              <Button type="button" variant="outline" size="sm"><UserPlus />{t.share.add}</Button>
            </OptionPicker>
            {off.map((text) => <p key={text} role="status" className={cn('flex items-center gap-1.5 text-sm', error ? 'text-destructive' : 'text-alert')}><TriangleAlert className="size-4 shrink-0" />{text}</p>)}
          </div>
        </div>
        {error && <FieldError>{error}</FieldError>}
      </div>
      {!equalShares && (
        <div className="flex flex-col gap-1.5">
          <CheckField id="separate" label={t.account.separate} checked={separateExpenses} onChange={(on) => edit({ separateExpenses: on })} />
          {separateExpenses && <FieldDescription>{t.account.expenseHelp}</FieldDescription>}
        </div>
      )}
      {balanceCents !== null && ownerBasisPoints !== null && <FieldDescription>{t.account.preview(money(balanceCents), percent(ownerBasisPoints))}</FieldDescription>}
      {creating !== null && (
        <CreatePersonDialog
          name={creating}
          onCreated={(personId, name) => edit((form) => ({ members: [...form.members, { personId, name, enabled: true, ownershipPercent: '0,00', defaultExpensePercent: '0,00' }] }))}
          onClose={() => setCreating(null)}
        />
      )}
    </>
  )
}

/** How far some percentages are from the whole, if they are. */
const offBy = (what: string, basisPoints: number | null) =>
  basisPoints === null ? t.account.unreadable(what) : basisPoints < 10_000 ? t.account.left(what, percent(10_000 - basisPoints)) : basisPoints > 10_000 && t.account.over(what, percent(basisPoints - 10_000))
