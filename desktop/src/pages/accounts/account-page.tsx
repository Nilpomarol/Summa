import { useMemo } from 'react'
import { HandCoins, Plus, TriangleAlert, Users } from 'lucide-react'
import { AsideList, AsideRow } from '@/components/aside'
import { Amount, DotName, IconTile, Marker, NO_COLOR } from '@/components/cells'
import { columnsFor, DataTable, type Columns } from '@/components/data-table'
import { FilterBar } from '@/components/filter-bar'
import { KeyFigures, MonthTotal } from '@/components/key-figures'
import { Lead } from '@/components/lead'
import { EmptyState, PageHeader } from '@/components/page'
import { PageMenu } from '@/components/page-menu'
import { Button } from '@/components/ui/button'
import { useFlow, useStatement, type AccountRow, type Ledger, type Movement, type Statement, type StatementEntry } from '@/data/api'
import { money, monthName, percent } from '@/lib/format'
import { accountIconOf, goalIconOf } from '@/lib/icons'
import { go } from '@/lib/place'
import { effectColumns, movementColumns } from '@/pages/movements/columns'
import { movementFields, useFinding } from '@/pages/movements/finding'
import { useMovements } from '@/pages/movements/use-movements'
import { t } from '@/strings'
import { useAccountActions } from './use-account-actions'

/** A movement with what it did to the account. */
type Entry = Movement & StatementEntry

/** One account: what there is in it and whose it is, and every movement that made it so. */
export function AccountPage({ ledger, account }: { ledger: Ledger; account: AccountRow }) {
  const { data: statement, isError } = useStatement(account.id)
  return statement ? <Opened ledger={ledger} account={account} statement={statement} /> : (
    <>
      <PageHeader title={account.name} within={list} />
      {isError && <EmptyState title={t.failure.loadTitle} body={t.failure.loadBody} />}
    </>
  )
}

const list = [{ label: t.nav.accounts, onOpen: () => go('accounts') }]

function Opened({ ledger, account, statement }: { ledger: Ledger; account: AccountRow; statement: Statement }) {
  const movements = useMovements(ledger, { accountId: account.id })
  const { contribute, actions, dialogs } = useAccountActions(ledger)
  const entries = useMemo(() => {
    const movementOf = new Map(ledger.movements.map((movement) => [movement.id, movement]))
    return statement.entries.flatMap((entry) => { const movement = movementOf.get(entry.id); return movement ? [{ ...movement, ...entry }] : [] })
  }, [ledger, statement])
  const balances = entries.every(({ balanceCents }) => balanceCents !== null)
  const shares = entries.some(({ ownCents }) => ownCents !== null)
  const columns = useMemo(() => statementColumns(ledger, account.id, { balances, shares }), [ledger, account.id, balances, shares])
  const fields = useMemo(() => movementFields<Entry>(ledger, { accountId: account.id, cents: ({ deltaCents }) => deltaCents }), [ledger, account.id])
  const { found, bar } = useFinding(ledger, entries, fields)
  const { data: flow } = useFlow(account.id, useMemo(() => found.map(entryId), [found]))
  const byMonth = useMemo(() => ({
    by: 'date',
    of: ({ date }: Entry) => ({ key: date.slice(0, 7), label: monthName(date) }),
    aside: (month: string) => {
      const { inCents = 0, outCents = 0 } = flow?.months[month] ?? {}
      return <><MonthTotal label={t.account.in} cents={inCents} /><MonthTotal label={t.account.out} cents={-outCents} /></>
    },
  }), [flow])

  return (
    <>
      <PageHeader title={account.name} icon={<IconTile medium icon={accountIconOf(account.icon)} color={account.color ?? NO_COLOR} />} within={list}>
        {account.shared && <Button variant="outline" onClick={() => contribute(account)}><HandCoins />{t.contribution.run}</Button>}
        <PageMenu of={account} actions={actions(account)} />
        <Button onClick={movements.record}><Plus />{t.common.new}</Button>
      </PageHeader>
      <Lead
        label={t.account.balance}
        cents={account.balanceCents}
        changeCents={account.monthCents}
        history={statement.history}
        aside={(statement.members.length > 0 || statement.goals.length > 0) && <Holders account={account} statement={statement} />}
      >
        {account.shared && <p className="flex items-center gap-1.5 text-muted-foreground"><Marker icon={Users} label={t.mark.shared} className="text-shared" />{t.account.yourShare} <Amount cents={account.ownerCents} className="font-medium text-foreground tabular-nums" /></p>}
        {account.low && <p className="flex items-center gap-1.5 text-alert"><TriangleAlert className="size-3.5" />{t.account.low}</p>}
      </Lead>
      <DataTable
        id="statement"
        data={found}
        columns={columns}
        rowId={entryId}
        section={byMonth}
        defaultSort={newestFirst}
        actions={movements.actions}
        onOpen={movements.correct}
        toolbar={<FilterBar {...bar} />}
        summary={
          <KeyFigures
            figures={[
              { label: t.account.in, cents: flow?.all.inCents, className: 'text-income' },
              { label: t.account.out, cents: flow && 0 - flow.all.outCents },
              { label: t.difference, cents: flow?.all.netCents },
            ]}
          />
        }
        empty={entries.length === 0 ? <EmptyState title={t.account.noMovements} /> : <EmptyState title={t.filter.emptyTitle} body={t.filter.emptyBody} />}
      />
      {movements.dialogs}
      {dialogs}
    </>
  )
}

/** Whose the money is, and what it is kept for. */
function Holders({ account, statement: { members, goals } }: { account: AccountRow; statement: Statement }) {
  return (
    <>
      {members.length > 0 && (
        <AsideList title={t.account.members}>
          {members.map(({ name, ownershipBasisPoints, expenseBasisPoints }) => (
            <AsideRow key={name}>
              <span className="flex-1 truncate">{name ?? t.account.you}</span>
              {expenseBasisPoints !== ownershipBasisPoints && <span className="text-xs text-muted-foreground">{t.account.expenses(percent(expenseBasisPoints))}</span>}
              {percent(ownershipBasisPoints)}
            </AsideRow>
          ))}
        </AsideList>
      )}
      {goals.length > 0 && (
        <AsideList title={t.account.goals}>
          {goals.map(({ id, name, icon, color, dedicated, reservedCents }) => (
            <AsideRow key={id} onOpen={() => go('goals', id)}>
              <IconTile icon={goalIconOf(icon)} color={color ?? NO_COLOR} />
              <span className="flex-1 truncate" title={name}>{name}</span>
              {dedicated ? t.account.whole : money(reservedCents)}
            </AsideRow>
          ))}
          {account.freeCents !== null && !goals.some(({ dedicated }) => dedicated) && <AsideRow><span className="flex-1 text-muted-foreground">{t.account.free}</span>{money(account.freeCents)}</AsideRow>}
        </AsideList>
      )}
    </>
  )
}

/** A movement's own columns, with the account at its other side in place of this one, and what it did here and left in place of what it came to. */
function statementColumns(ledger: Ledger, accountId: string, { balances, shares }: { balances: boolean; shares: boolean }): Columns<Entry> {
  const column = columnsFor<Entry>()
  const otherOf = (m: Entry) => ledger.accountOf.get(m.accountId === accountId ? m.destAccountId : m.accountId)
  const own = column.accessor((m) => m.ownCents ?? undefined, {
    id: 'own', header: t.account.yourShare, size: 104, sortDescFirst: true, meta: { align: 'end' },
    cell: ({ getValue }) => getValue() !== undefined && <Amount cents={getValue()!} className="text-shared" />,
  })
  return [
    ...movementColumns<Entry>(ledger).flatMap((shown): Columns<Entry> => {
      if (shown.id === 'total' || shown.id === 'amount') return []
      if (shown.id === 'date' && shares) return [shown, own]
      if (shown.id !== 'account') return [shown]
      return [column.accessor((m) => otherOf(m)?.name, {
        id: 'other', header: t.field.other, size: 130,
        cell: ({ row }) => { const other = otherOf(row.original); return other && <DotName color={other.color ?? NO_COLOR}>{other.name}</DotName> },
      })]
    }),
    ...effectColumns<Entry>({ header: t.field.amount, balance: t.account.balance }, balances),
  ]
}

const entryId = ({ id }: Entry) => id
const newestFirst = [{ id: 'date', desc: true }]
