import { useMemo } from 'react'
import { Plus } from 'lucide-react'
import { Amount } from '@/components/cells'
import { DataTable } from '@/components/data-table'
import { FilterBar } from '@/components/filter-bar'
import { KeyFigures } from '@/components/key-figures'
import { EmptyState, PageHeader, PageTabs } from '@/components/page'
import { Button } from '@/components/ui/button'
import { useLedger, useTotals, type Ledger, type Movement } from '@/data/api'
import { useKept } from '@/hooks/use-kept'
import { t } from '@/strings'
import { movementColumns } from './columns'
import { movementFields, useFinding, type Asked } from './finding'
import { useMovements } from './use-movements'
import { useMonths } from './use-movements-table'

const tabs = [
  { value: 'all', label: t.type.all },
  { value: 'expense', label: t.type.expenses, color: 'var(--expense)' },
  { value: 'income', label: t.type.incomes, color: 'var(--income)' },
  { value: 'transfer', label: t.type.transfers, color: 'var(--transfer)' },
] as const

/** All of them, or narrowed from the start to what another page [asked] for. */
export function MovementsPage({ asked }: { asked?: string }) {
  const { data: ledger, isError } = useLedger()
  if (ledger) return <Movements ledger={ledger} asked={readAsked(asked)} />
  return (
    <>
      <PageHeader title={t.nav.movements} />
      {isError && <EmptyState title={t.failure.loadTitle} body={t.failure.loadBody} />}
    </>
  )
}

/** An address that cannot be read asks for nothing. */
function readAsked(asked?: string): Asked {
  try { return asked ? JSON.parse(asked) : { filters: {} } } catch { return { filters: {} } }
}

function Movements({ ledger, asked }: { ledger: Ledger; asked: Asked }) {
  const { record, correct, actions, dialogs } = useMovements(ledger)
  const [tab, setTab] = useKept<(typeof tabs)[number]['value']>('type', asked.type ?? 'all')
  const columns = useMemo(() => movementColumns(ledger), [ledger])
  const { found, bar } = useFinding(ledger, ledger.movements, useMemo(() => movementFields(ledger), [ledger]), asked)
  // A refund shows on its expense, except where the money itself is the subject.
  const withRefunds = Boolean(bar.filters.account)
  const shown = useMemo(() => found.filter((m) => (tab === 'all' || m.type === tab) && (m.type !== 'refund' || withRefunds)), [found, tab, withRefunds])

  const { totals, byMonth } = useMonths(shown)

  return (
    <>
      <PageHeader title={t.nav.movements} count={{ of: shown.length, label: t.table.count(shown.length) }} tabs={<PageTabs label={t.field.type} options={tabs} value={tab} onChange={setTab} />}>
        <Button onClick={record}><Plus />{t.common.new}</Button>
      </PageHeader>
      <DataTable
        id="movements"
        data={shown}
        columns={columns}
        rowId={rowId}
        section={byMonth}
        defaultSort={newestFirst}
        actions={actions}
        onOpen={correct}
        pickedSummary={(rows) => <PickedTotal ids={rows.map(rowId)} />}
        toolbar={<FilterBar {...bar} />}
        summary={
          <KeyFigures
            figures={[
              { label: t.type.incomes, cents: totals?.all.incomeCents, className: 'text-income' },
              { label: t.type.expenses, cents: totals && 0 - totals.all.expenseCents },
              { label: t.difference, cents: totals?.all.netCents },
            ]}
          />
        }
        empty={<EmptyState title={t.filter.emptyTitle} body={t.filter.emptyBody} />}
      />
      {dialogs}
    </>
  )
}

/** Nothing while only money moved between accounts is picked. */
function PickedTotal({ ids }: { ids: string[] }) {
  const all = useTotals(ids).data?.all
  return all && (all.incomeCents !== 0 || all.expenseCents !== 0) ? <Amount cents={all.netCents} signed className="font-semibold" /> : null
}

const rowId = (m: Movement) => m.id
const newestFirst = [{ id: 'date', desc: true }]
