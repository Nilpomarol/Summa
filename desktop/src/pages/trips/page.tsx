import { useMemo, type CSSProperties, type ReactNode } from 'react'
import { ExternalLink, Plus } from 'lucide-react'
import { useHotkeys } from 'react-hotkeys-hook'
import { Amount, IconTile, Meter, NO_COLOR } from '@/components/cells'
import { ItemCard } from '@/components/item-card'
import { EmptyState, PageHeader, PageTabs } from '@/components/page'
import { Segmented } from '@/components/segmented'
import { Button } from '@/components/ui/button'
import { useLedger, useTags, useTrips, type Ledger, type SheetRow, type TagsView, type TripRow } from '@/data/api'
import { noDialog } from '@/hooks/use-undoing'
import { money } from '@/lib/format'
import { iconOf } from '@/lib/icons'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { inkOf } from '@/pages/analysis/parts'
import { TagTile } from '@/pages/tags/parts'
import { useTagActions } from '@/pages/tags/use-tag-actions'
import { t } from '@/strings'
import { datesOf, tintOf, TripTile, useTripLook, ways, whenOf, type Measure } from './parts'
import { TripPage } from './trip-page'
import { useTripActions } from './use-trip-actions'

/** The trips, or one of them. One that is gone leaves them all in its place. */
export function TripsPage({ id }: { id?: string }) {
  const [{ data: ledger, isError: noLedger }, { data: view, isError: noTrips }, { data: tags, isError: noTags }] = [useLedger(), useTrips(), useTags()]
  const trip = view?.trips.find((row) => row.id === id)
  if (ledger && trip) return <TripPage key={trip.id} ledger={ledger} trip={trip} />
  if (ledger && view && tags) return <Trips ledger={ledger} trips={view.trips} tags={tags} />
  return (
    <>
      <PageHeader title={t.nav.trips} />
      {(noLedger || noTrips || noTags) && <EmptyState title={t.failure.loadTitle} body={t.failure.loadBody} />}
    </>
  )
}

const open = ({ id }: TripRow) => go('trips', id)
const enter = (run: () => void) => ({ label: t.account.open, icon: ExternalLink, keys: { label: t.key.enter, key: 'Enter' }, run })
const measures = [{ value: 'whole', label: t.trip.measure.whole }, { value: 'day', label: t.trip.measure.day }] as const

/** What a line of the table is about, with what it came to on each trip. */
type Line = { key: string; name: string; color: string; head: ReactNode; figures: SheetRow }

/** Every trip of a type beside the others, the last one first, against what the money went on: a tag or a category on each line. */
function Trips({ ledger, trips, tags }: { ledger: Ledger; trips: TripRow[]; tags: TagsView }) {
  const { create, actions, dialogs } = useTripActions(ledger)
  const { create: createTag, actions: tagActions, dialogs: tagDialogs } = useTagActions(ledger, tags)
  useHotkeys('ctrl+n', create, { preventDefault: true, enabled: noDialog })
  const { by, measure: chosen, type } = useTripLook()
  const { sheets } = tags
  // Until one is picked, the type of the trip that matters now: under way, next to come or the last one.
  const sheet = sheets.find((one) => one.type === (type ?? trips[0]?.type)) ?? sheets.at(0)
  const shown = useMemo(() => (sheet?.trips ?? []).flatMap(({ id }, at) => { const trip = trips.find((row) => row.id === id); return trip ? [{ trip, at }] : [] }).reverse(), [sheet, trips])
  const longer = shown.some(({ trip }) => trip.days !== 1)
  const measure = longer ? chosen : 'whole'
  const isUsed = ({ cells }: SheetRow) => cells.some((cell) => cell !== null)
  const tagOf = (id: string | null) => tags.tags.find((tag) => tag.id === id)!
  const lines = by === 'tags'
    ? [...(sheet?.rows ?? []).filter(isUsed).map((figures): Line => {
        const tag = tagOf(figures.id)
        const run = () => go('tags', tag.id)
        const head = <ItemCard row of={tag} label={tag.name} onOpen={run} actions={[enter(run), ...tagActions(tag.id)]} className={cn(HEAD, 'gap-2.5 py-0 last:border-b hover:bg-muted data-[state=open]:bg-muted')}><TagTile tag={tag} /><Named>{tag.name}</Named></ItemCard>
        return { key: tag.id, name: tag.name, color: tag.color ?? NO_COLOR, head, figures }
      }), ...(sheet && isUsed(sheet.untagged) ? [rest(sheet.untagged, t.tag.untagged)] : [])]
    : (sheet?.categories ?? []).filter(isUsed).map((figures): Line => {
        const category = ledger.categoryOf.get(figures.id)
        if (!category) return rest(figures, t.noCategory)
        const head = <button type="button" onClick={() => go('categories', category.id)} className={cn(HEAD, 'gap-2.5 text-left outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset')}><IconTile icon={iconOf(category.icon)} color={category.color ?? NO_COLOR} /><Named>{category.name}</Named></button>
        return { key: category.id, name: category.name, color: category.color ?? NO_COLOR, head, figures }
      })
  const unused = (sheet?.rows ?? []).filter((row) => !isUsed(row))
  const several = shown.length > 1
  const most = Math.max(1, ...lines.flatMap(({ figures }) => figures.cells.map((cell) => (cell ? centsIn(cell, measure) : 0))))
  return (
    <>
      <PageHeader title={t.nav.trips} tabs={sheets.length > 1 && <PageTabs label={t.trip.kinds} value={sheet!.type} onChange={(type) => useTripLook.setState({ type })} options={sheets.map(({ type }) => ({ value: type, label: t.tag.sheets[type] }))} />}>
        <Button onClick={create}><Plus />{t.field.trip}</Button>
      </PageHeader>
      {shown.length === 0 && <EmptyState title={t.trip.emptyTitle} body={t.trip.emptyBody}><Button onClick={create}><Plus />{t.trip.new}</Button></EmptyState>}
      <div className={cn('@container min-h-0 overflow-auto p-4', shown.length > 0 && 'flex-1')}>
        {shown.length > 0 && (
          <>
            <div className="sticky left-0 mb-3 flex flex-wrap justify-between gap-x-6 gap-y-2">
              <Segmented tabs label={t.trip.by} options={ways} value={by} onChange={(by) => useTripLook.setState({ by })} />
              {longer && <Segmented tabs label={t.trip.look} options={measures} value={measure} onChange={(measure) => useTripLook.setState({ measure })} />}
            </div>
            <div
              role="table" aria-label={t.nav.trips} className="grid tabular-nums"
              style={{ '--trips': shown.length, minWidth: 'calc(17rem + var(--trips) * 13.5rem)', gridTemplateColumns: `11rem repeat(${shown.length}, minmax(13.5rem, ${several ? '1fr' : '30rem'})) ${several ? '6rem' : ''}` } as CSSProperties}
            >
              <div role="row" className="contents">
                <div role="columnheader" className={cn(HEAD, 'items-end border-b-0 pb-3 text-muted-foreground')}>{t.trip.goneOn}</div>
                {shown.map(({ trip }) => (
                  <div key={trip.id} role="columnheader" className="flex min-w-0 px-1 pb-1">
                    <ItemCard of={trip} label={trip.name} onOpen={() => open(trip)} actions={[enter(() => open(trip)), ...actions(trip)]} className="flex-1 overflow-hidden p-0"><TripHead trip={trip} /></ItemCard>
                  </div>
                ))}
                {several && <div role="columnheader" className="flex items-end justify-end px-2 pb-3 text-muted-foreground">{t.trip.average}</div>}
              </div>
              {lines.map(({ key, name, color, head, figures }) => (
                <div key={key} role="row" className="contents">
                  <div role="rowheader" className="contents">{head}</div>
                  {shown.map(({ trip, at }) => {
                    const cell = figures.cells[at]
                    return (
                      <div key={trip.id} role="cell" title={cell ? `${name} · ${trip.name}: ${money(cell.cents)}` : undefined} className="flex min-w-0 flex-col justify-center gap-1.5 border-b px-4">
                        {cell ? <><Amount cents={centsIn(cell, measure)} className="leading-none font-medium" /><Meter basisPoints={(centsIn(cell, measure) / most) * 10_000} color={inkOf({ color })} className="flex-none bg-transparent" /></> : <span className="text-muted-foreground">–</span>}
                      </div>
                    )
                  })}
                  {several && <div role="cell" className="flex items-center justify-end border-b px-2 text-muted-foreground"><Amount cents={measure === 'day' ? figures.perDayCents : figures.perTripCents} /></div>}
                </div>
              ))}
            </div>
          </>
        )}
        {(by === 'tags' || shown.length === 0) && (
          <div className={cn('sticky left-0 flex flex-wrap items-center gap-2', shown.length > 0 && 'mt-4')}>
            {unused.length > 0 && <span className="mr-1 text-muted-foreground">{t.trip.unusedTags}</span>}
            {unused.map(({ id }) => { const tag = tagOf(id); return <Button key={id} variant="outline" className="border-dashed bg-transparent pl-1.5 font-normal text-muted-foreground" onClick={() => go('tags', tag.id)}><TagTile tag={tag} />{tag.name}</Button> })}
            <Button variant="ghost" onClick={createTag}><Plus />{t.field.tag}</Button>
          </div>
        )}
      </div>
      {dialogs}
      {tagDialogs}
    </>
  )
}

/** The first cell of a line, which stays while the trips go by under it. */
const HEAD = 'sticky -left-4 z-1 -ml-4 flex min-h-13 min-w-0 items-center border-b bg-background pr-2 pl-4'
const Named = ({ children }: { children: string }) => <span className="min-w-0 flex-1 truncate font-medium" title={children}>{children}</span>
const rest = (figures: SheetRow, name: string): Line => ({ key: 'rest', name, color: NO_COLOR, head: <div className={cn(HEAD, 'text-muted-foreground')}>{name}</div>, figures })
const centsIn = ({ cents, perDayCents }: { cents: number; perDayCents: number }, measure: Measure) => (measure === 'day' ? perDayCents : cents)

/** A trip over its column: what it has cost and, while there is one, how much of its budget that is. */
function TripHead({ trip }: { trip: TripRow }) {
  const { name, status, days, totalCents, perDayCents, budget, color } = trip
  const over = budget !== null && budget.spentCents > budget.limitCents
  return (
    <div className="flex flex-1 flex-col gap-2 px-3.5 py-3" style={{ background: tintOf(trip) }}>
      <div>
        <div className="flex min-w-0 items-center gap-2 pr-5"><TripTile trip={trip} /><h3 className="truncate font-semibold" title={name}>{name}</h3></div>
        <p className="mt-1 text-xs text-foreground/75">{datesOf(trip) || t.trip.noDates}</p>
      </div>
      <div className="flex flex-wrap items-baseline justify-between gap-x-3">
        <Amount cents={totalCents} className="text-2xl leading-tight font-semibold tracking-tight whitespace-nowrap" />
        <span className="text-xs text-foreground/75">{status !== 'FINISHED' ? whenOf(trip) : days !== null && days > 1 && perDayCents !== null && t.trip.perDayOf(money(perDayCents))}</span>
      </div>
      {!budget && <p className="mt-auto text-xs text-foreground/75">{t.trip.noBudget}</p>}
      {budget && (
        <div className="mt-auto text-xs text-foreground/75">
          <span className="mb-1 flex"><Meter basisPoints={budget.limitCents > 0 ? (budget.spentCents / budget.limitCents) * 10_000 : 10_000} over={over} color={color ?? NO_COLOR} /></span>
          <span className={cn('flex justify-between gap-3', over && 'text-destructive')}>{t.budget.of(money(budget.limitCents))}{over && <span>{t.category.over}</span>}</span>
          {budget.daysLeft !== null && budget.leftPerDayCents !== null && <p>{t.trip.leftPerDay(budget.daysLeft)} {money(budget.leftPerDayCents)}</p>}
        </div>
      )}
    </div>
  )
}
