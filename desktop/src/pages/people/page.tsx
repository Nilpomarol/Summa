import type { MouseEvent, ReactNode } from 'react'
import { Check, ExternalLink, MessageSquareText, Plus } from 'lucide-react'
import { useHotkeys } from 'react-hotkeys-hook'
import { Amount, PersonTile } from '@/components/cells'
import { ItemCard } from '@/components/item-card'
import { EmptyState, PageHeader } from '@/components/page'
import { Button } from '@/components/ui/button'
import { useLedger, usePeople, type Ledger, type PeopleView, type PersonRow } from '@/data/api'
import { noDialog } from '@/hooks/use-undoing'
import { shortDate } from '@/lib/format'
import { personColor } from '@/lib/icons'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { t } from '@/strings'
import { Pending, Way } from './parts'
import { PersonPage } from './person-page'
import { usePersonActions } from './use-person-actions'

/** The people there is something with, or one of them. One that is gone leaves the list in its place. */
export function PeoplePage({ id }: { id?: string }) {
  const { data: ledger, isError: noLedger } = useLedger()
  const { data: view, isError: noPeople } = usePeople()
  if (ledger && view) {
    const person = view.people.find((row) => row.id === id)
    return person ? <PersonPage key={person.id} ledger={ledger} person={person} /> : <People ledger={ledger} view={view} />
  }
  return (
    <>
      <PageHeader title={t.nav.people} />
      {(noLedger || noPeople) && <EmptyState title={t.failure.loadTitle} body={t.failure.loadBody} />}
    </>
  )
}

const open = ({ id }: PersonRow) => go('people', id)
const mostFirst = (a: PersonRow, b: PersonRow) => Math.abs(b.balanceCents) - Math.abs(a.balanceCents)
const tinted = (person: PersonRow, share: number) => ({ background: `color-mix(in oklab, ${personColor(person)} ${share}%, var(--card))` })
/** Makes room for the card's menu while it shows. */
const besideMenu = 'transition-[padding] group-focus-within:pr-7 group-hover:pr-7 group-has-[[data-state=open]]:pr-7'

/** Who owes the owner on one side and whom the owner owes on the other, and below who there is nothing pending with. */
function People({ ledger, view: { people, owedCents, owesCents } }: { ledger: Ledger; view: PeopleView }) {
  const { create, settle, tell, actions, dialogs } = usePersonActions(ledger, people)
  useHotkeys('ctrl+n', create, { preventDefault: true, enabled: noDialog })
  const settled = people.filter(({ balanceCents }) => balanceCents === 0)
  const card = (person: PersonRow) => ({
    of: person,
    label: person.name,
    onOpen: () => open(person),
    actions: [{ label: t.account.open, icon: ExternalLink, keys: { label: t.key.enter, key: 'Enter' }, run: () => open(person) }, ...actions(person)],
  })
  // The card under it opens the person.
  const only = (run: () => void) => (event: MouseEvent) => { event.stopPropagation(); run() }
  const side = (owing: PersonRow[]) => owing.sort(mostFirst).map((person) => (
    <ItemCard key={person.id} {...card(person)} className="overflow-hidden p-0 focus-visible:border-ring">
      <div className="flex flex-1 flex-col gap-3 px-4 py-3" style={tinted(person, 20)}>
        <div className="flex items-center gap-3">
          <PersonTile medium name={person.name} color={personColor(person)} />
          <span className="min-w-0 flex-1 truncate text-base font-medium" title={person.name}>{person.name}</span>
          <span className={cn('flex shrink-0 flex-col items-end', besideMenu)}>
            <Way cents={person.balanceCents} />
            <Amount cents={Math.abs(person.balanceCents)} className={cn('text-2xl leading-7 font-semibold tracking-tight tabular-nums', person.balanceCents > 0 ? 'text-income' : 'text-debt')} />
          </span>
        </div>
        <Pending person={person} most={3} />
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="ghost" className="mr-auto bg-foreground/10 hover:bg-foreground/20 dark:hover:bg-foreground/20" onClick={only(() => tell(person))}><MessageSquareText />{t.person.tell}</Button>
          <Button size="sm" onClick={only(() => settle(person))}>{person.balanceCents > 0 ? t.person.settle : t.person.pay}</Button>
        </div>
      </div>
    </ItemCard>
  ))
  return (
    <>
      <PageHeader title={t.nav.people}><Button onClick={create}><Plus />{t.common.new}</Button></PageHeader>
      {people.length === 0 ? (
        <EmptyState title={t.person.emptyTitle} body={t.person.emptyBody}><Button onClick={create}><Plus />{t.person.new}</Button></EmptyState>
      ) : (
        <div className="@container min-h-0 flex-1 overflow-y-auto p-4 pt-3">
          <div className="grid items-start gap-x-3 gap-y-6 @xl:grid-cols-2">
            <Side title={t.person.owed} cents={owedCents} className="text-income" none={t.person.nobodyOwes}>{side(people.filter(({ balanceCents }) => balanceCents > 0))}</Side>
            <Side title={t.person.owes} cents={owesCents} className="text-debt" none={t.person.noneOwed}>{side(people.filter(({ balanceCents }) => balanceCents < 0))}</Side>
          </div>
          {settled.length > 0 && (
            <>
              <h2 className="mt-6 mb-2 flex items-center gap-1.5 text-base font-medium"><Check className="size-4 text-income" />{t.person.settled}</h2>
              <div className="grid gap-3 @xl:grid-cols-2">
                {settled.map((person) => (
                  <ItemCard key={person.id} {...card(person)} className="overflow-hidden p-0 focus-visible:border-ring">
                    <div className="flex items-center gap-3 px-4 py-3" style={tinted(person, 10)}>
                      <PersonTile medium name={person.name} color={personColor(person)} />
                      <div className={cn('min-w-0 flex-1', besideMenu)}>
                        <p className="truncate text-base font-medium" title={person.name}>{person.name}</p>
                        <p className="truncate text-foreground/75">{person.lastDate ? t.person.since(shortDate(person.lastDate)) : t.person.never}</p>
                      </div>
                    </div>
                  </ItemCard>
                ))}
              </div>
            </>
          )}
        </div>
      )}
      {dialogs}
    </>
  )
}

const Side = ({ title, cents, className, none, children }: { title: string; cents: number; className: string; none: string; children: ReactNode[] }) => (
  <section className="grid min-w-0 gap-3">
    <div>
      <h2 className="text-muted-foreground">{title}</h2>
      <Amount cents={cents} className={cn('block text-4xl leading-tight font-semibold tracking-tight whitespace-nowrap tabular-nums', cents === 0 ? 'text-muted-foreground' : className)} />
    </div>
    {children.length > 0 ? children : <p className="rounded-xl border border-dashed px-4 py-6 text-center text-muted-foreground">{none}</p>}
  </section>
)
