import { useMemo } from 'react'
import { Check, MessageSquareText, Plus } from 'lucide-react'
import { Amount, PersonTile, TextCell } from '@/components/cells'
import { columnsFor, DataTable, type Columns } from '@/components/data-table'
import { FilterBar } from '@/components/filter-bar'
import { EmptyState, PageHeader } from '@/components/page'
import { PageMenu } from '@/components/page-menu'
import { Button } from '@/components/ui/button'
import { usePerson, type Ledger, type Movement, type PersonDetail, type PersonRow } from '@/data/api'
import { monthName, shortDate } from '@/lib/format'
import { personColor } from '@/lib/icons'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { effectColumns, movementColumns } from '@/pages/movements/columns'
import { movementFields, useFinding } from '@/pages/movements/finding'
import { useMovements } from '@/pages/movements/use-movements'
import { t } from '@/strings'
import { Pending, Way } from './parts'
import { usePersonActions } from './use-person-actions'

const list = [{ label: t.nav.people, onOpen: () => go('people') }]

/** A movement with what it did to what is pending, and the day they were last even at, if it was by then. */
type Entry = Movement & PersonDetail['entries'][number] & { evenOn: string | null }

/** One person: what is pending with them, as a receipt, beside everything that has been shared. */
export function PersonPage({ ledger, person }: { ledger: Ledger; person: PersonRow }) {
  const { data: detail, isError } = usePerson(person.id)
  return detail ? <Opened ledger={ledger} person={person} detail={detail} /> : (
    <>
      <PageHeader title={person.name} within={list} />
      {isError && <EmptyState title={t.failure.loadTitle} body={t.failure.loadBody} />}
    </>
  )
}

function Opened({ ledger, person, detail }: { ledger: Ledger; person: PersonRow; detail: PersonDetail }) {
  const movements = useMovements(ledger, { personId: person.id })
  const { settle, tell, actions, dialogs } = usePersonActions(ledger, useMemo(() => [person], [person]))
  const entries = useMemo(() => {
    const movementOf = new Map(ledger.movements.map((movement) => [movement.id, movement]))
    // Newest first, so the first of a day tells how the day ended.
    let evenOn: string | null = null
    let day = ''
    return detail.entries.flatMap((entry): Entry[] => {
      const movement = movementOf.get(entry.id)
      if (!movement) return []
      if (movement.date !== day && entry.balanceCents === 0) evenOn = movement.date
      day = movement.date
      return [{ ...movement, ...entry, evenOn }]
    })
  }, [ledger, detail])
  const balances = entries.every(({ balanceCents }) => balanceCents !== null)
  const columns = useMemo(() => sharedColumns(ledger), [ledger])
  const fields = useMemo(() => movementFields<Entry>(ledger).filter(({ id }) => id !== 'people'), [ledger])
  const { found, bar } = useFinding(ledger, entries, fields)
  return (
    <>
      <PageHeader title={person.name} icon={<PersonTile name={person.name} color={personColor(person)} />} within={list}>
        <PageMenu of={person} actions={actions(person)} />
        <Button variant={person.balanceCents === 0 ? 'default' : 'outline'} onClick={movements.record}><Plus />{t.person.paidForMe}</Button>
      </PageHeader>
      <div className="@container flex min-h-0 flex-1">
        <div className="flex min-h-0 min-w-0 flex-1 flex-col @4xl:flex-row">
          <div className="shrink-0 overflow-y-auto p-4 @max-4xl:max-h-3/5 @4xl:w-88 @4xl:pr-2 @7xl:w-104">
            <Receipt person={person} evenOn={entries.find((entry) => entry.evenOn)?.evenOn ?? null} onSettle={() => settle(person)} onTell={() => tell(person)} />
          </div>
          <DataTable
            id="shared-with"
            data={found}
            columns={columns}
            rowId={entryId}
            section={balances ? byEven : byMonth}
            defaultSort={newestFirst}
            actions={movements.actions}
            onOpen={movements.correct}
            faded={isOver}
            toolbar={<FilterBar {...bar} />}
            empty={entries.length === 0 ? <EmptyState title={t.person.noMovements} /> : <EmptyState title={t.filter.emptyTitle} body={t.filter.emptyBody} />}
          />
        </div>
      </div>
      {movements.dialogs}
      {dialogs}
    </>
  )
}

/** What is pending, thing by thing, and what it comes to; or that nothing is. [evenOn] is when nothing was, last. */
function Receipt({ person, evenOn, onSettle, onTell }: { person: PersonRow; evenOn: string | null; onSettle: () => void; onTell: () => void }) {
  const { name, notes, balanceCents, lastDate } = person
  const even = balanceCents === 0
  const since = even ? (lastDate ? t.person.since(shortDate(lastDate)) : t.person.never) : evenOn && t.person.sinceSettled(shortDate(evenOn))
  return (
    <section className="rounded-xl border p-4" style={{ background: `color-mix(in oklab, ${personColor(person)} 16%, var(--card))` }}>
      <div className="flex items-center gap-3">
        <PersonTile large name={name} color={personColor(person)} />
        <div className="min-w-0">
          <h2 className="flex items-center gap-1.5 text-base font-semibold">{even && <Check className="size-4 shrink-0 text-income" />}<span className="truncate">{even ? t.person.settledWith(name) : t.person.pendingWith(name)}</span></h2>
          {since && <p className="text-foreground/75">{since}</p>}
        </div>
      </div>
      {notes && <p className="mt-3 whitespace-pre-line text-foreground/75">{notes}</p>}
      {!even && (
        <>
          <hr className={cn(perforated, 'my-3.5')} />
          <Pending person={person} sum />
          <hr className={cn(perforated, 'mt-3.5 mb-2.5')} />
          <div className="flex items-baseline justify-between gap-3">
            <Way cents={balanceCents} className="text-base" />
            <Amount cents={Math.abs(balanceCents)} className={cn('text-4xl leading-tight font-semibold tracking-tight whitespace-nowrap tabular-nums', balanceCents > 0 ? 'text-income' : 'text-debt')} />
          </div>
          <div className="mt-4 flex flex-wrap justify-between gap-2">
            <Button variant="ghost" className="bg-foreground/10 hover:bg-foreground/20 dark:hover:bg-foreground/20" onClick={onTell}><MessageSquareText />{t.person.tell}</Button>
            <Button onClick={onSettle}>{balanceCents > 0 ? t.person.settle : t.person.pay}</Button>
          </div>
        </>
      )}
    </section>
  )
}

const perforated = 'border-t border-dashed border-foreground/30'

/** What it was, when, who paid and what it did to the balance; the rest of what a movement says can be asked for. */
function sharedColumns(ledger: Ledger): Columns<Entry> {
  const column = columnsFor<Entry>()
  const paidBy = column.accessor(({ type, payerId, accountId, destAccountId }) => (type === 'settlement' ? ledger.accountOf.get(accountId ?? destAccountId)?.name : payerId ? ledger.personOf.get(payerId)?.name : t.person.you), {
    id: 'paidBy', header: t.person.paidBy, size: 112, cell: ({ getValue }) => <TextCell>{getValue()}</TextCell>,
  })
  const recorded = column.accessor(({ amountCents }) => amountCents, {
    id: 'recorded', header: t.person.amount, size: 96, sortDescFirst: true, meta: { align: 'end' }, cell: ({ getValue }) => <Amount cents={getValue()} className="text-muted-foreground" />,
  })
  const own = movementColumns<Entry>(ledger)
  const optional = own.filter(({ id }) => !['name', 'date', 'people', 'total', 'amount'].includes(id!)).map((shown) => ({ ...shown, meta: { ...shown.meta, optional: true } }))
  return [
    ...own.filter(({ id }) => id === 'name' || id === 'date').map((shown) => (shown.id === 'name' ? { ...shown, size: 160 } : shown)),
    paidBy, recorded, ...optional,
    ...effectColumns<Entry>({ header: t.person.effect, left: 'text-debt', plain: isOver }),
  ]
}

const entryId = ({ id }: Entry) => id
const isOver = ({ evenOn }: Entry) => evenOn !== null
const byEven = { by: 'date', of: ({ evenOn }: Entry) => ({ key: evenOn ?? 'open', label: evenOn ? t.person.settledOn(shortDate(evenOn)) : t.person.open }) }
const byMonth = { by: 'date', of: ({ date }: Entry) => ({ key: date.slice(0, 7), label: monthName(date) }) }
const newestFirst = [{ id: 'date', desc: true }]
