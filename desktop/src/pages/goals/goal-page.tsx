import { useMemo, useState } from 'react'
import { ChartLine, HandCoins, PiggyBank, Table2, TriangleAlert } from 'lucide-react'
import { AsideList, AsideRow } from '@/components/aside'
import { Amount, DotName, Marker, NO_COLOR, TextCell } from '@/components/cells'
import { Changes } from '@/components/charts'
import { columnsFor, DataTable, type Columns } from '@/components/data-table'
import { EmptyState, PageHeader } from '@/components/page'
import { PageMenu } from '@/components/page-menu'
import { Button } from '@/components/ui/button'
import { useGoal, type AllocationRow, type BalancePoint, type GoalDetail, type GoalRow, type Ledger } from '@/data/api'
import { money, monthName, shortDate } from '@/lib/format'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { t } from '@/strings'
import { GoalFill, GoalTile } from './parts'
import { canRelease, canReserve, useGoalActions } from './use-goal-actions'

const list = [{ label: t.nav.goals, onOpen: () => go('goals') }]

/** One goal: how far it is, what it takes to get there, and the money put aside for it, each time it was. */
export function GoalPage({ ledger, goal }: { ledger: Ledger; goal: GoalRow }) {
  const { data: detail, isError } = useGoal(goal.id)
  return detail ? <Opened ledger={ledger} goal={goal} detail={detail} /> : (
    <>
      <PageHeader title={goal.name} within={list} />
      {isError && <EmptyState title={t.failure.loadTitle} body={t.failure.loadBody} />}
    </>
  )
}

function Opened({ ledger, goal, detail }: { ledger: Ledger; goal: GoalRow; detail: GoalDetail }) {
  const { reserve, release, correct, allocationActions, actions, dialogs } = useGoalActions(ledger, useMemo(() => [goal], [goal]))
  const { allocations, accounts } = detail
  const balances = allocations.every(({ heldCents }) => heldCents !== null)
  const columns = useMemo(() => allocationColumns(ledger, balances), [ledger, balances])
  const [whole] = goal.accountIds
  return (
    <>
      <PageHeader title={goal.name} icon={<GoalTile goal={goal} />} within={list}>
        <PageMenu of={goal} actions={actions(goal)} />
        {canRelease(goal) && <Button variant="outline" onClick={() => release(goal)}><HandCoins />{t.goal.release}</Button>}
        {canReserve(goal) && <Button onClick={() => reserve(goal)}><PiggyBank />{t.goal.reserve}</Button>}
      </PageHeader>
      <section className="@container shrink-0 px-4 pt-3 pb-1">
        <div className="grid gap-3 @xl:grid-cols-2">
          <GoalFill goal={goal} remaining className="rounded-xl border" head={<span className="text-foreground/75">{t.goal.saved}</span>} />
          <div className="flex min-w-0 gap-4">
            {detail.history && <History history={detail.history} />}
            {(accounts.length > 1 || accounts.some(({ missingCents }) => missingCents > 0)) && (
              <div className="w-48 shrink-0 overflow-y-auto">
                <AsideList title={t.goal.byAccount}>
                  {accounts.map(({ accountId, cents, missingCents }) => {
                    const account = ledger.accountOf.get(accountId)
                    return (
                      <AsideRow key={accountId} onOpen={() => go('accounts', accountId)}>
                        <span className="min-w-0 flex-1"><DotName color={account?.color ?? NO_COLOR}>{account?.name}</DotName></span>
                        {missingCents > 0 && <Marker icon={TriangleAlert} label={t.goal.short(money(missingCents))} className="text-alert" />}
                        <Amount cents={cents} />
                      </AsideRow>
                    )
                  })}
                </AsideList>
              </div>
            )}
          </div>
        </div>
      </section>
      {goal.dedicated ? (
        <EmptyState title={t.goal.whole(ledger.accountOf.get(whole)?.name ?? '')} body={t.goal.wholeBody}><Button variant="outline" onClick={() => go('accounts', whole)}>{t.goal.openAccount}</Button></EmptyState>
      ) : (
        <DataTable
          id="goal"
          data={allocations}
          columns={columns}
          rowId={allocationId}
          section={byMonth}
          defaultSort={newestFirst}
          onOpen={({ id }) => correct(id)}
          actions={(rows) => (rows.length === 1 ? allocationActions<AllocationRow>(rows[0].id) : [])}
          toolbar={<span className="text-muted-foreground">{t.goal.allocations(allocations.length)}</span>}
          empty={<EmptyState title={t.goal.noAllocations} body={t.goal.noAllocationsBody}>{canReserve(goal) && <Button onClick={() => reserve(goal)}><PiggyBank />{t.goal.reserve}</Button>}</EmptyState>}
        />
      )}
      {dialogs}
    </>
  )
}

/** What was put aside and given back each month. */
function History({ history }: { history: BalancePoint[] }) {
  const [asTable, setAsTable] = useState(false)
  const other = asTable ? t.chart.asChart : t.chart.asTable
  return (
    <div className="flex h-33 min-w-0 flex-1 flex-col">
      <div className="flex h-6 items-center gap-1 text-muted-foreground">
        <h2>{t.goal.eachMonth}</h2>
        <Button variant="ghost" size="icon-xs" aria-label={`${t.goal.eachMonth}: ${other}`} title={other} onClick={() => setAsTable(!asTable)}>{asTable ? <ChartLine /> : <Table2 />}</Button>
      </div>
      <div className="flex min-h-0 flex-1"><Changes label={t.goal.saved} history={history} asTable={asTable} /></div>
    </div>
  )
}

const allocationId = ({ id }: AllocationRow) => id
const byMonth = { by: 'date', of: ({ date }: AllocationRow) => ({ key: date.slice(0, 7), label: monthName(date) }) }
const newestFirst = [{ id: 'date', desc: true }]

const column = columnsFor<AllocationRow>()
const allocationColumns = (ledger: Ledger, balances: boolean): Columns<AllocationRow> => [
  column.accessor(({ amountCents }) => (amountCents < 0 ? t.goal.released : t.goal.reserved), {
    id: 'kind', header: t.goal.kind, size: 160, enableHiding: false, meta: { pin: 'start', grow: true },
    cell: ({ row: { original: { amountCents } }, getValue }) => (
      <span className="flex min-w-0 items-center gap-2 font-medium">{amountCents < 0 ? <HandCoins className="size-4 text-muted-foreground" /> : <PiggyBank className="size-4 text-muted-foreground" />}{getValue()}</span>
    ),
  }),
  column.accessor('accountName', { id: 'account', header: t.field.account, size: 200, cell: ({ row: { original: { accountId, accountName } } }) => <DotName color={ledger.accountOf.get(accountId)?.color ?? NO_COLOR}>{accountName}</DotName> }),
  column.accessor('date', { id: 'date', header: t.field.date, size: 104, sortDescFirst: true, meta: { told: ({ date }: AllocationRow) => shortDate(date) }, cell: ({ getValue }) => <TextCell>{shortDate(getValue())}</TextCell> }),
  column.accessor(({ notes }) => notes ?? undefined, { id: 'notes', header: t.field.notes, size: 260, cell: ({ getValue }) => <TextCell>{getValue()}</TextCell> }),
  column.accessor('amountCents', {
    id: 'amount', header: t.goal.amount, size: 112, sortDescFirst: true, enableHiding: false, meta: { align: 'end', pin: 'end' },
    cell: ({ getValue }) => <Amount cents={getValue()} signed className={cn('font-medium', getValue() > 0 && 'text-income')} />,
  }),
  ...(balances ? [column.accessor(({ heldCents }) => heldCents ?? undefined, {
    id: 'held', header: t.goal.after, size: 112, enableSorting: false, enableHiding: false, meta: { align: 'end', pin: 'end' }, cell: ({ getValue }) => getValue() !== undefined && <Amount cents={getValue()!} className="text-muted-foreground" />,
  })] : []),
]
