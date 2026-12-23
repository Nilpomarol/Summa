import { useState } from 'react'
import { Pencil, Plus } from 'lucide-react'
import { toast } from 'sonner'
import { categoryOptions } from '@/components/cells'
import { currentMonth } from '@/components/month-nav'
import { OptionPicker } from '@/components/option-picker'
import { EmptyState, PageHeader, PageTabs } from '@/components/page'
import { Button } from '@/components/ui/button'
import { openPlan, useBudgetMonth, useBudgetMonths, useCategories, useLedger, useRemoveLimit, type CategorySection, type Ledger, type PlanFormView } from '@/data/api'
import { useUndoing } from '@/hooks/use-undoing'
import { useKept } from '@/hooks/use-kept'
import { useCategoryActions } from '@/pages/categories/use-category-actions'
import { t } from '@/strings'
import { Month } from './month'
import { Months } from './months'
import { useView } from './parts'
import { PlanDialog } from './plan-form'

export function BudgetsPage() {
  const { data: ledger, isError: noLedger } = useLedger()
  const { data: categories, isError: noCategories } = useCategories(currentMonth())
  if (ledger && categories) return <Budgets ledger={ledger} section={categories.expense} />
  return (
    <>
      <PageHeader title={t.nav.budgets} />
      {(noLedger || noCategories) && <EmptyState title={t.failure.loadTitle} body={t.failure.loadBody} />}
    </>
  )
}

/** The plan: a month against it, or the last ones side by side. */
function Budgets({ ledger, section }: { ledger: Ledger; section: CategorySection }) {
  const view = useView((state) => state.view)
  const [month, setMonth] = useKept('month', currentMonth)
  const { data: shown, isError } = useBudgetMonth(month)
  const { data: months, isError: noMonths } = useBudgetMonths()
  const { limit, dialogs } = useCategoryActions(ledger, section, 'expense')
  const [plan, setPlan] = useState<PlanFormView | null>(null)
  const { mutateAsync: remove } = useRemoveLimit()
  const { told } = useUndoing()
  const editPlan = () => { openPlan().then(setPlan, () => toast.error(t.failure.loadBody)) }
  const setLimit = (id: string) => { const row = section.rows.find((one) => one.id === id); if (row) limit?.(row) }
  const planned = months && months.limitCents !== null
  return (
    <>
      <PageHeader title={t.nav.budgets} tabs={<PageTabs label={t.budget.view} value={view} onChange={(next) => useView.setState({ view: next })} options={[{ value: 'month', label: t.budget.views.month }, { value: 'months', label: t.budget.views.months }]} />}>
        <OptionPicker options={categoryOptions(ledger.categories.filter(({ archived, types }) => !archived && types.includes('expense')))} selected={[]} onSelect={setLimit}>
          <Button variant="outline"><Plus />{t.budget.addLimit}</Button>
        </OptionPicker>
        {planned && <Button onClick={editPlan}><Pencil />{t.budget.editPlan}</Button>}
      </PageHeader>
      {(view === 'month' ? isError : noMonths) ? <EmptyState title={t.failure.loadTitle} body={t.failure.loadBody} />
        : view === 'months' ? months && <Months ledger={ledger} view={months} month={month} onMonth={(next) => { setMonth(next); useView.setState({ view: 'month' }) }} />
          : shown && <Month ledger={ledger} view={shown} month={month} onMonth={setMonth} onLimit={setLimit} onPlan={editPlan} />}
      {dialogs}
      {plan && <PlanDialog ledger={ledger} opened={plan} onRemove={(id) => { setPlan(null); remove({ id }).then(() => told(t.budget.plan.removed), () => {}) }} onClose={() => setPlan(null)} />}
    </>
  )
}
