import { useMemo, useState, type ComponentType, type ReactNode } from 'react'
import { ListFilter, Plus } from 'lucide-react'
import { Amount, IconTile, NO_COLOR, PersonTile } from '@/components/cells'
import { Command, CommandDialog, CommandEmpty, CommandGroup, CommandInput, CommandItem, CommandList, CommandShortcut } from '@/components/ui/command'
import { useAccounts, useGoals, useLedger, usePeople, useRecurring, useTags, useTrips, type Ledger, type Movement } from '@/data/api'
import { shortDate, plainText, sought } from '@/lib/format'
import { accountIconOf, iconOf, personColor } from '@/lib/icons'
import { go } from '@/lib/place'
import { GoalTile } from '@/pages/goals/parts'
import { figureColor, MovementName } from '@/pages/movements/columns'
import { openInMovements, searchable } from '@/pages/movements/finding'
import { useMovements } from '@/pages/movements/use-movements'
import { nameOf, RecurringTile } from '@/pages/recurring/parts'
import { TagTile } from '@/pages/tags/parts'
import { TripTile } from '@/pages/trips/parts'
import { t } from '@/strings'

type Page = { id: string; label: string; icon: ComponentType; keys: string | null }

/** Everything there is, found from anywhere by its name: the pages, what has a page of its own, and the movements, which open where one is. */
export function Search({ open, pages, onClose }: { open: boolean; pages: Page[]; onClose: () => void }) {
  const { data: ledger } = useLedger()
  return ledger ? <Searching open={open} pages={pages} ledger={ledger} onClose={onClose} /> : null
}

function Searching({ open, pages, ledger, onClose }: { open: boolean; pages: Page[]; ledger: Ledger; onClose: () => void }) {
  const { record, correct, dialogs } = useMovements(ledger, null)
  const then = (run: () => void) => () => { onClose(); run() }
  return (
    <>
      <CommandDialog open={open} onOpenChange={(on) => { if (!on) onClose() }} title={t.search.title} description={t.search.placeholder} className="top-24 sm:max-w-xl">
        <Results pages={pages} ledger={ledger} then={then} onRecord={record} onMovement={correct} />
      </CommandDialog>
      {dialogs}
    </>
  )
}

const THINGS = 7
const MOVEMENTS = 6

function Results({ pages, ledger, then, onRecord, onMovement }: { pages: Page[]; ledger: Ledger; then: (run: () => void) => () => void; onRecord: () => void; onMovement: (movement: Movement) => void }) {
  const [query, setQuery] = useState('')
  const things = useThings(ledger)
  const { places, named, movements } = useMemo(() => {
    const says = sought(query)
    const start = plainText(query.trim())
    const first = ({ name }: Thing) => (plainText(name).startsWith(start) ? 0 : 1)
    return {
      places: pages.filter(({ label }) => says(label)),
      named: start ? things.filter(({ name }) => says(name)).sort((a, b) => first(a) - first(b)) : [],
      // A refund is told on its expense.
      movements: start ? ledger.movements.filter((m) => m.type !== 'refund' && says(searchable(m, ledger))).sort((a, b) => b.date.localeCompare(a.date)) : [],
    }
  }, [query, pages, things, ledger])
  const create = sought(query)(`${t.movement.new} ${t.common.new}`)
  return (
    <Command shouldFilter={false}>
      <CommandInput value={query} onValueChange={setQuery} placeholder={t.search.placeholder} />
      <CommandList className="max-h-[min(28rem,60vh)]">
        <CommandEmpty>{t.common.noResults}</CommandEmpty>
        {named.length > 0 && (
          <CommandGroup heading={t.search.things}>
            {named.slice(0, THINGS).map(({ page, id, name, kind, mark }) => (
              <CommandItem key={`${page}/${id}`} value={`${page}/${id}`} onSelect={then(() => go(page, id))}>{mark}<span className="truncate">{name}</span><Aside>{kind}</Aside></CommandItem>
            ))}
          </CommandGroup>
        )}
        {(places.length > 0 || create) && (
          <CommandGroup heading={query.trim() ? undefined : t.search.goTo}>
            {create && <CommandItem value="new" onSelect={then(onRecord)}><Plus className="mx-0.5" /><span className="truncate">{t.movement.new}</span></CommandItem>}
            {places.map(({ id, label, icon: Icon, keys }) => (
              <CommandItem key={id} value={id} onSelect={then(() => go(id))}><Icon /><span className="truncate">{label}</span><Aside>{keys}</Aside></CommandItem>
            ))}
          </CommandGroup>
        )}
        {movements.length > 0 && (
          <CommandGroup heading={t.nav.movements}>
            {movements.slice(0, MOVEMENTS).map((m) => (
              <CommandItem key={m.id} value={m.id} onSelect={then(() => onMovement(m))}>
                <MovementName movement={m} ledger={ledger} />
                <Aside><span className="mr-3">{shortDate(m.date)}</span><Amount cents={m.figureCents} signed={m.type === 'income'} className={figureColor(m) ?? 'text-foreground'} /></Aside>
              </CommandItem>
            ))}
            {movements.length > MOVEMENTS && (
              <CommandItem value="all" onSelect={then(() => openInMovements({ filters: {}, query: query.trim() }))}><ListFilter className="mx-0.5 text-muted-foreground" />{t.search.all(movements.length)}</CommandItem>
            )}
          </CommandGroup>
        )}
      </CommandList>
    </Command>
  )
}

/** What is told at the end of a result. */
const Aside = ({ children }: { children: ReactNode }) => <CommandShortcut className="shrink-0 pl-3 tracking-normal tabular-nums">{children}</CommandShortcut>

type Thing = { page: string; id: string; name: string; kind: string; mark: ReactNode }

/** All that has a page of its own, with its own mark. */
function useThings(ledger: Ledger): Thing[] {
  const accounts = useAccounts().data?.accounts
  const people = usePeople().data?.people
  const trips = useTrips().data?.trips
  const tags = useTags().data?.tags
  const goals = useGoals().data?.goals
  const recurring = useRecurring().data?.items
  return useMemo(() => [
    ...(accounts ?? []).map((one) => ({ page: 'accounts', id: one.id, name: one.name, kind: t.field.account, mark: <IconTile icon={accountIconOf(one.icon)} color={one.color ?? NO_COLOR} /> })),
    ...(people ?? []).map((one) => ({ page: 'people', id: one.id, name: one.name, kind: t.search.person, mark: <PersonTile name={one.name} color={personColor(one)} /> })),
    ...ledger.categories.filter(({ archived }) => !archived).map((one) => ({ page: 'categories', id: one.id, name: one.name, kind: t.field.category, mark: <IconTile icon={iconOf(one.icon)} color={one.color ?? NO_COLOR} /> })),
    ...(goals ?? []).map((one) => ({ page: 'goals', id: one.id, name: one.name, kind: t.search.goal, mark: <GoalTile goal={one} /> })),
    ...(trips ?? []).map((one) => ({ page: 'trips', id: one.id, name: one.name, kind: t.field.trip, mark: <TripTile trip={one} /> })),
    ...(tags ?? []).map((one) => ({ page: 'tags', id: one.id, name: one.name, kind: t.field.tag, mark: <TagTile tag={one} /> })),
    ...(recurring ?? []).map((one) => ({ page: 'recurring', id: one.id, name: nameOf(one, ledger), kind: t.mark.recurring, mark: <RecurringTile item={one} ledger={ledger} /> })),
  ], [accounts, people, trips, tags, goals, recurring, ledger])
}
