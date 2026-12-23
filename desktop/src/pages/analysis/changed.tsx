import { Ellipsis } from 'lucide-react'
import { NO_COLOR } from '@/components/cells'
import { Steps } from '@/components/charts'
import { t } from '@/strings'
import { Biggest, Pace, whyOf } from './lists'
import { Card, colorOf, Difference, differencesOf, Figure, iconFor, Line, Named, NoBefore, RowTile, type Shown } from './parts'
import { nameOfPeriod } from './period'

/** As many steps as can be told apart; the smaller ones go together. */
const STEPS = 7

/** From what it is compared with to what it came to: by what, along the days, and in every category. */
export function ChangedTab(shown: Shown) {
  const { view, period, against, onTab } = shown
  const { before } = view
  const all = differencesOf(view)
  const most = Math.abs(all[0]?.difference ?? 0)
  const apart = all.slice(0, STEPS).toSorted((a, b) => b.difference - a.difference)
  const rest = before ? view.spentCents - before.spentCents - apart.reduce((sum, { difference }) => sum + difference, 0) : 0
  const steps = [
    ...apart.map(({ row, name, difference }) => ({ key: row.key, name, color: colorOf(row), icon: iconFor(row), cents: difference })),
    ...(rest !== 0 ? [{ key: '', name: t.analysis.others, color: NO_COLOR, icon: Ellipsis, cents: rest }] : []),
  ]
  return (
    <>
      {before && against ? (
        <Card title={whyOf(shown)!} note={t.analysis.steps(view.running ? t.analysis.sameDay(against.name.toLowerCase()) : against.name.toLowerCase())} height="h-72" chart={(asTable) => (
          <Steps label={t.analysis.difference} of={t.field.category} from={{ name: against.name, cents: before.spentCents }} to={{ name: nameOfPeriod(period), cents: view.spentCents }} steps={steps} onOpen={(key) => onTab('categories', key || undefined)} asTable={asTable} />
        )} />
      ) : <Card title={t.analysis.tabs.changed}><NoBefore against={against} /></Card>}
      <div className="grid grid-cols-1 gap-3 @4xl:grid-cols-[minmax(0,1.7fr)_minmax(0,1fr)]">
        <Pace {...shown} full height="h-60" />
        <Biggest {...shown} />
      </div>
      {before && all.length > 0 && (
        <Card title={t.analysis.all} note={t.analysis.allHelp}>
          <div className="mt-2">
            {all.toSorted((a, b) => b.difference - a.difference).map(({ row, name, difference }) => (
              <Line key={row.key} onOpen={() => onTab('categories', row.key)}><Named className="w-44" mark={<RowTile row={row} />} name={name} /><Difference cents={difference} most={most} /><Figure cents={row.cents} className="w-24 font-normal text-muted-foreground" /></Line>
            ))}
          </div>
        </Card>
      )}
    </>
  )
}
