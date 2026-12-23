import { useMemo } from 'react'
import { endOfMonth, parseISO } from 'date-fns'
import { CalendarDays, Euro, MapPin, Shapes, Sparkles, Tag, Users, Wallet } from 'lucide-react'
import { categoryOptions, optionsOf } from '@/components/cells'
import { applyFilters, type FilterField, type Filters } from '@/components/filter-bar'
import type { Ledger, Movement } from '@/data/api'
import { useKept } from '@/hooks/use-kept'
import { inputCents, isoDate, sought } from '@/lib/format'
import { go } from '@/lib/place'
import { t } from '@/strings'
import { titleOf } from './columns'

/** What stands for having none in a list to choose from. */
export const NONE = 'none'

/** What Moviments is opened with by other pages. It goes in the address, so that going back and forward keeps it. */
export type Asked = { type?: 'expense' | 'income'; filters: Filters; query?: string }
export const openInMovements = (asked: Asked) => go('movements', JSON.stringify(asked))
/** From the first day to the last of a month (`YYYY-MM`) or a year. */
export const daysOf = (period: string) => (period.length === 4 ? { from: `${period}-01-01`, to: `${period}-12-31` } : { from: `${period}-01`, to: isoDate(endOfMonth(parseISO(`${period}-01`))) })

const given = (...ids: (string | null)[]) => ids.filter((id) => id !== null)

/** Everything a list of movements can be narrowed by; inside one account, by the other one and by what it did there. */
export const movementFields = <M extends Movement>({ categories, categoryOf, accounts, people, trips, tags }: Ledger, within?: { accountId: string; cents: (m: M) => number }): FilterField<M>[] => [
  { id: 'category', label: t.field.category, icon: Shapes, kind: 'options', options: [{ value: NONE, label: t.noCategory }, ...categoryOptions(categories)], of: (m) => (m.categoryId ? given(m.categoryId, categoryOf.get(m.categoryId)?.parentId ?? null) : [NONE]) },
  { id: 'account', label: within ? t.field.other : t.field.account, icon: Wallet, kind: 'options', options: optionsOf(accounts.filter(({ id }) => id !== within?.accountId)), of: (m) => given(m.accountId, m.destAccountId) },
  { id: 'date', label: t.field.date, icon: CalendarDays, kind: 'dates', of: (m) => m.date },
  { id: 'amount', label: t.field.amount, icon: Euro, kind: 'amounts', of: (m) => Math.abs(within ? within.cents(m) : m.figureCents) },
  { id: 'people', label: t.field.people, icon: Users, kind: 'options', options: optionsOf(people), of: (m) => m.peopleIds },
  { id: 'trip', label: t.field.trip, icon: MapPin, kind: 'options', options: [{ value: NONE, label: t.noTrip }, ...optionsOf(trips)], of: (m) => [m.tripId ?? NONE] },
  { id: 'tag', label: t.field.tag, icon: Tag, kind: 'options', options: optionsOf(tags), of: (m) => given(m.tagId) },
  {
    id: 'marks', label: t.field.marks, icon: Sparkles, kind: 'options',
    options: [{ value: 'shared', label: t.mark.shared }, { value: 'recurring', label: t.mark.recurring }, { value: 'oneTime', label: t.mark.oneTime }, { value: 'refunded', label: t.mark.refunded }],
    of: (m) => [m.shared && 'shared', m.recurring && 'recurring', m.oneTime && 'oneTime', m.refundedCents > 0 && 'refunded'].filter((mark) => mark !== false),
  },
]

/** Everything the row says, to be searched as it reads. */
export const searchable = (m: Movement, ledger: Ledger) => [
  titleOf(m, ledger), m.payee, m.notes, ledger.categoryOf.get(m.categoryId)?.name, ledger.accountOf.get(m.accountId)?.name, ledger.accountOf.get(m.destAccountId)?.name,
  ledger.tripOf.get(m.tripId)?.name, ledger.tagOf.get(m.tagId)?.name, ...m.peopleIds.map((id) => ledger.personOf.get(id)?.name), inputCents(m.amountCents),
].filter(Boolean).join(' ')

/** A list of movements as narrowed by its search and its filters, which may [start] with something. */
export function useFinding<M extends Movement>(ledger: Ledger, movements: M[], fields: FilterField<M>[], start: Asked = { filters: {} }) {
  const [query, setQuery] = useKept('query', start.query ?? '')
  const [filters, setFilters] = useKept<Filters>('filters', start.filters)
  const found = useMemo(() => {
    const narrowed = applyFilters(movements, fields, filters)
    const says = sought(query)
    return query.trim() ? narrowed.filter((m) => says(searchable(m, ledger))) : narrowed
  }, [movements, query, filters, fields, ledger])
  const search = { value: query, onChange: setQuery }
  return { found, search, bar: { search, fields, filters, onChange: setFilters } }
}
