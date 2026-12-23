import { useState } from 'react'
import { Wallet } from 'lucide-react'
import { AmountHead } from '@/components/amount-head'
import { Amount, IconTile, NO_COLOR } from '@/components/cells'
import { ShareBar } from '@/components/charts'
import { AmountField, FormDialog } from '@/components/form-parts'
import { Checkbox } from '@/components/ui/checkbox'
import { Field, FieldDescription, FieldError, FieldLabel } from '@/components/ui/field'
import { InputGroup, InputGroupAddon, InputGroupInput } from '@/components/ui/input-group'
import { Switch } from '@/components/ui/switch'
import { editPlan, useSavePlan, type Ledger, type Outcome, type PlanForm, type PlanFormView } from '@/data/api'
import { useServedForm } from '@/hooks/use-served-form'
import { money } from '@/lib/format'
import { iconOf } from '@/lib/icons'
import { t } from '@/strings'
import { PARTS } from './parts'

const controls: Record<string, string> = { AMOUNT: 'amount', TARGET: 'target', LIMITS: 'limits' }

/** Sets what to spend each month, by what comes in and what to keep of it; the first time, with some limits to start with. */
export function PlanDialog({ ledger, opened, onRemove, onClose }: { ledger: Ledger; opened: PlanFormView; onRemove: (id: string) => void; onClose: () => void }) {
  const { view, edit: change, settled, changed } = useServedForm(opened, editPlan)
  const save = useSavePlan()
  const [outcome, setOutcome] = useState<Outcome | null>(null)
  const { form, fixedCents, dailyCents, weekCents, savingCents, limitsCents } = view
  const { id } = opened.form
  const errorOf = (control: string) => (outcome?.problem && controls[outcome.field ?? ''] === control ? t.problem[outcome.problem] : undefined)
  const edit = (next: Partial<PlanForm>) => { setOutcome(null); change(next) }
  const editLimit = (categoryId: string, next: Partial<PlanForm['limits'][number]>) => { setOutcome(null); change(({ limits }) => ({ limits: limits.map((limit) => (limit.categoryId === categoryId ? { ...limit, ...next } : limit)) })) }

  async function submit() {
    save.mutate(await settled(), {
      onSuccess: (next) => {
        if (!next.problem) return onClose()
        setOutcome(next)
        document.getElementById(controls[next.field ?? ''])?.focus()
      },
    })
  }

  const parts = [
    { ...PARTS.fixed, cents: fixedCents, note: false },
    { ...PARTS.daily, cents: Math.max(0, dailyCents ?? 0), note: weekCents !== null && t.budget.plan.perWeek(Math.round(weekCents / 100)) },
    { ...PARTS.saving, cents: savingCents ?? 0, note: false },
  ]
  return (
    <FormDialog
      title={id ? t.budget.editPlan : t.budget.createPlan}
      tint={PARTS.daily.color}
      head={<AmountHead tile={<IconTile icon={Wallet} color={PARTS.daily.color} large />} title={id ? t.budget.plan.edit : t.budget.plan.new} note={t.budget.plan.eachMonth} value={form.limit} onChange={(limit) => edit({ limit })} error={errorOf('amount')} />}
      submitLabel={id ? t.common.save : t.budget.createPlan}
      otherwise={id ? { label: t.budget.plan.remove, run: () => onRemove(id) } : undefined}
      error={outcome?.problem && !outcome.field ? t.problem[outcome.problem] : undefined}
      saving={save.isPending}
      changed={changed}
      onSubmit={() => void submit()}
      onClose={onClose}
    >
      <div className="grid grid-cols-[minmax(0,1fr)_auto_minmax(0,1fr)] gap-x-3">
        <AmountField id="income" label={t.budget.income} value={form.income} onChange={(income) => edit({ income })} />
        <span aria-hidden className="pt-7 text-muted-foreground">−</span>
        <AmountField id="target" label={t.budget.plan.target} value={form.target} onChange={(target) => edit({ target })} error={errorOf('target')} />
      </div>
      <div className="rounded-lg bg-muted p-3">
        <ShareBar tinted parts={parts} whole={parts.reduce((sum, { cents }) => sum + cents, 0)} />
        <dl className="mt-2.5 grid gap-1.5 tabular-nums">
          {parts.map(({ key, name, color, cents, note }) => (
            <div key={key} className="flex items-center gap-2"><span className="size-2.5 rounded-[3px]" style={{ background: color }} /><dt>{name}</dt>{note && <span className="truncate text-xs text-muted-foreground">{note}</span>}<dd className="ml-auto font-medium"><Amount cents={cents} /></dd></div>
          ))}
        </dl>
        {dailyCents !== null && dailyCents < 0 && <p className="mt-2 text-alert">{t.budget.plan.tooLow}</p>}
      </div>
      {form.limits.length > 0 && (
        <fieldset id="limits" tabIndex={-1} className="grid grid-cols-1 gap-2 outline-none">
          <legend className="mb-2 text-xs text-muted-foreground">{t.budget.plan.starting}</legend>
          {form.limits.map(({ categoryId, picked, amount }) => {
            const category = ledger.categoryOf.get(categoryId)
            const name = category?.name ?? t.noCategory
            return (
              <div key={categoryId} className="flex items-center gap-2.5">
                <Checkbox id={`limit-${categoryId}`} checked={picked} onCheckedChange={(next) => editLimit(categoryId, { picked: next === true })} />
                <FieldLabel htmlFor={`limit-${categoryId}`} className="min-w-0 flex-1 font-normal"><IconTile icon={iconOf(category?.icon)} color={category?.color ?? NO_COLOR} /><span className="truncate">{name}</span></FieldLabel>
                <InputGroup className="w-32 shrink-0"><InputGroupInput aria-label={`${t.category.budget}: ${name}`} inputMode="decimal" autoComplete="off" disabled={!picked} className="text-right tabular-nums" value={amount} onChange={(event) => editLimit(categoryId, { amount: event.target.value })} /><InputGroupAddon align="inline-end">€</InputGroupAddon></InputGroup>
              </div>
            )
          })}
          {errorOf('limits') ? <FieldError>{errorOf('limits')}</FieldError> : <p className="text-xs text-muted-foreground tabular-nums">{t.budget.plan.limitsSum(money(limitsCents))}</p>}
        </fieldset>
      )}
      {([['trips', t.budget.plan.trips], ['extraordinary', t.budget.plan.extraordinary]] as const).map(([key, label]) => (
        <Field key={key} orientation="horizontal"><FieldLabel htmlFor={key} className="flex-1 font-normal">{label}</FieldLabel><Switch id={key} checked={form[key]} onCheckedChange={(on) => edit({ [key]: on })} /></Field>
      ))}
      {id && <FieldDescription>{t.budget.plan.from}</FieldDescription>}
    </FormDialog>
  )
}
