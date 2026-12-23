import { useMemo } from 'react'
import { Plus } from 'lucide-react'
import { Amount, NO_COLOR } from '@/components/cells'
import { ShareBar } from '@/components/charts'
import { PageHeader } from '@/components/page'
import { PageMenu } from '@/components/page-menu'
import { Button } from '@/components/ui/button'
import type { Ledger, TagRow, TagsView } from '@/data/api'
import { monthYear, percent } from '@/lib/format'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { useMovements } from '@/pages/movements/use-movements'
import { useMovementsTable } from '@/pages/movements/use-movements-table'
import { TripTile } from '@/pages/trips/parts'
import { t } from '@/strings'
import { scopeOf, TagTile } from './parts'
import { useTagActions } from './use-tag-actions'

const list = { label: t.nav.trips, onOpen: () => go('trips') }

/** One tag: what it usually comes to, on each trip beside what the trip cost, and its movements by trip. */
export function TagPage({ ledger, view, tag }: { ledger: Ledger; view: TagsView; tag: TagRow }) {
  const { actions, dialogs } = useTagActions(ledger, view)
  // A tagged movement needs a trip, so without one to put it in there is no new one from here.
  const movements = useMovements(ledger, tag.takesMovements ? { tagId: tag.id } : null)
  // A refund is told on its expense.
  const entries = useMemo(() => ledger.movements.filter(({ tagId, type }) => tagId === tag.id && type !== 'refund'), [ledger, tag.id])
  const trips = useMemo(() => tag.trips.map(({ trip, cents }) => ({ id: trip?.id ?? null, name: trip?.name ?? t.tag.deletedTrip, cents })), [tag.trips])
  const { table } = useMovementsTable(ledger, { id: 'tag', entries, without: 'tag', trips, movements, empty: t.tag.noMovements })
  return (
    <>
      <PageHeader title={tag.name} icon={<TagTile tag={tag} />} within={[list]}>
        <PageMenu of={tag} actions={actions(tag.id)} />
        {tag.takesMovements && <Button onClick={movements.record}><Plus />{t.common.new}</Button>}
      </PageHeader>
      <div className="@container max-h-3/5 shrink-0 overflow-y-auto border-b px-4 py-3">
        <div className="grid gap-x-7 gap-y-4 @2xl:grid-cols-[18rem_minmax(0,1fr)]">
          <Summary tag={tag} />
          <Trips tag={tag} />
        </div>
      </div>
      {table}
      {movements.dialogs}
      {dialogs}
    </>
  )
}

/** What it usually comes to on a trip, or what it came to on the only one. */
function Summary({ tag }: { tag: TagRow }) {
  const there = tag.trips.flatMap(({ trip }) => (trip ? [trip] : []))
  const several = there.length > 1
  const facts = [
    { label: t.tag.eachDay, value: <Amount cents={tag.perDayCents} /> },
    ...(several ? [{ label: t.tag.inTrips(there.length), value: <Amount cents={tag.trips.reduce((sum, { trip, cents }) => sum + (trip ? cents : 0), 0)} /> }] : []),
    { label: several ? t.tag.part : t.tag.partOfOne, value: percent(Math.round(tag.shareBasisPoints / 100) * 100) },
  ]
  return (
    <section className="flex flex-col gap-3 self-start rounded-xl border p-4" style={{ background: `color-mix(in oklab, ${tag.color ?? NO_COLOR} 16%, var(--card))` }}>
      <div className="flex items-center gap-3">
        <TagTile tag={tag} medium />
        <div className="min-w-0 leading-tight">
          <h2 className="truncate font-semibold" title={tag.name}>{tag.name}</h2>
          <p className="mt-0.5 truncate text-xs text-foreground/75">{scopeOf(tag)}{tag.categoryName && ` · ${tag.categoryName}`}</p>
        </div>
      </div>
      <div className="tabular-nums">
        <p className="text-xs text-foreground/75">{several ? t.tag.average : there.length === 1 ? t.tag.onTrip(there[0].name) : t.tag.total}</p>
        <Amount cents={there.length > 0 ? tag.perTripCents : tag.totalCents} className="text-3xl leading-tight font-semibold tracking-tight whitespace-nowrap" />
      </div>
      {there.length > 0 && (
        <dl className="grid gap-1 border-t border-foreground/15 pt-2.5 tabular-nums">
          {facts.map(({ label, value }) => <div key={label} className="flex justify-between gap-3"><dt className="text-foreground/75">{label}</dt><dd className="font-medium">{value}</dd></div>)}
        </dl>
      )}
    </section>
  )
}

/** Each trip it was used on, the last one first: its part of what the trip cost, and what it came to a day beside the usual. */
function Trips({ tag }: { tag: TagRow }) {
  if (tag.trips.length === 0) return <p className="text-muted-foreground">{t.tag.unused}</p>
  const compared = tag.trips.filter(({ trip }) => trip).length > 1
  return (
    <section className="@container min-w-0">
      <h2 className="mb-1 flex justify-between gap-3 font-medium">{t.tag.byTrip}<span className="truncate text-xs leading-5 font-normal text-muted-foreground @max-2xl:hidden">{t.tag.byTripHelp}</span></h2>
      <ul className="tabular-nums">
        {tag.trips.map(({ trip, cents, perDayCents, shareBasisPoints }) => (
          <li key={trip?.id ?? 'gone'}>
            <button
              type="button"
              disabled={!trip}
              onClick={() => { if (trip) go('trips', trip.id) }}
              className="grid h-12 w-full grid-cols-[minmax(0,1fr)_6rem] items-center gap-x-4 rounded-lg px-2 text-left outline-none enabled:hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset @sm:grid-cols-[minmax(0,1fr)_7rem_6rem] @2xl:grid-cols-[12rem_minmax(0,1fr)_7rem_6rem]"
            >
              <span className="flex min-w-0 items-center gap-2.5 leading-tight">
                {trip && <TripTile trip={trip} medium />}
                <span className="min-w-0">
                  <span className="block truncate font-medium" title={trip?.name}>{trip?.name ?? t.tag.deletedTrip}</span>
                  {trip && <span className="block truncate text-xs text-muted-foreground">{[trip.days !== null && t.tag.days(trip.days), trip.startDate && monthYear(trip.startDate)].filter(Boolean).join(' · ')}</span>}
                </span>
              </span>
              <span className="flex items-center gap-3 @max-2xl:hidden">
                {trip && shareBasisPoints !== null && <><span className="min-w-0 flex-1"><ShareBar parts={[{ key: 'tag', name: tag.name, color: tag.color ?? NO_COLOR, cents }]} whole={trip.cents} /></span><span className="w-12 text-right whitespace-nowrap text-muted-foreground">{percent(Math.round(shareBasisPoints / 100) * 100)}</span></>}
              </span>
              <span className="text-right leading-tight @max-sm:hidden">
                {perDayCents !== null && <><span className="block"><Amount cents={perDayCents} /> <span className="text-xs text-muted-foreground">{t.tag.aDay}</span></span>{compared && <Away cents={perDayCents} usual={tag.perDayCents} finished={trip!.finished} />}</>}
              </span>
              <Amount cents={cents} className="text-right font-medium" />
            </button>
          </li>
        ))}
      </ul>
    </section>
  )
}

/** How far a day of it was from the usual; coming to less is good news only when the trip is over. */
function Away({ cents, usual, finished }: { cents: number; usual: number; finished: boolean }) {
  const away = usual > 0 ? Math.round((cents / usual - 1) * 100) : 0
  if (Math.abs(away) < 5) return <span className="block text-xs text-muted-foreground">{t.tag.usual}</span>
  return <span className={cn('block text-xs', away > 0 ? 'text-expense' : finished ? 'text-income' : 'text-muted-foreground')}>{away > 0 ? '+' : '−'}{Math.abs(away)} %</span>
}
