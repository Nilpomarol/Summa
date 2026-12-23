import { useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import { ChevronDown, ChevronLeft, ChevronRight, GitCompareArrows, Wallet } from 'lucide-react'
import { optionsOf } from '@/components/cells'
import { currentMonth, MonthGrid, MonthPicker } from '@/components/month-nav'
import { OptionPicker, type Option } from '@/components/option-picker'
import { EmptyState, PageHeader, PageTabs } from '@/components/page'
import { Segmented } from '@/components/segmented'
import { Button } from '@/components/ui/button'
import { useAnalysis, useLedger, type AnalysisInput, type AnalysisView, type Ledger } from '@/data/api'
import { monthYear } from '@/lib/format'
import { useMovements } from '@/pages/movements/use-movements'
import { t } from '@/strings'
import { CategoriesTab } from './categories'
import { ChangedTab } from './changed'
import { KindsTab } from './kinds'
import { MovementsDialog } from './movements-dialog'
import type { Shown } from './parts'
import { averagedMonths, comparedOf, monthsAway, nameOfPeriod, namesOf, periodOf, useLook, type Look, type Tab } from './period'
import { SavingTab } from './saving'
import { Summary } from './summary'

const set = useLook.setState
const TABS = Object.entries(t.analysis.tabs).map(([value, label]) => ({ value: value as Tab, label }))
const pages: Record<Tab, (shown: Shown) => ReactNode> = { summary: Summary, changed: ChangedTab, categories: CategoriesTab, kinds: KindsTab, saving: SavingTab }

export function AnalysisPage() {
  const { data: ledger, isError: noLedger } = useLedger()
  const look = useLook()
  const input = { period: periodOf(look), compare: comparedOf(look), accountId: look.accountId }
  const { data, isError } = useAnalysis(input)
  if (ledger && data && !isError) return <Analysis ledger={ledger} {...data} look={look} />
  return (
    <>
      <PageHeader title={t.nav.analysis} />
      {(noLedger || isError) && <EmptyState title={t.failure.loadTitle} body={t.failure.loadBody} />}
    </>
  )
}

/** A month or a year, against another, of all the accounts or one: at a glance, and then what each part of it is made of. */
function Analysis({ ledger, of: { period, compare, accountId }, view, look }: { ledger: Ledger; /** What the figures are of, while the header may already ask for others. */ of: AnalysisInput; view: AnalysisView; look: Look }) {
  const { tab, picked } = look
  const yearly = period.length === 4
  const { correct, dialogs } = useMovements(ledger)
  const [open, setOpen] = useState<Parameters<Shown['onMovements']>[0] | null>(null)
  const onMovement = (id: string) => { const movement = ledger.movements.find((one) => one.id === id); if (movement) correct(movement) }
  const Page = pages[tab]
  // Another tab starts at its top; the tabs themselves stay, so that their mark can slide.
  const scroller = useRef<HTMLDivElement>(null)
  useLayoutEffect(() => { scroller.current!.scrollTop = 0 }, [tab])
  return (
    <>
      <PageHeader title={t.nav.analysis} tabs={<><PageTabs label={t.analysis.scope} value={look.yearly ? 'year' : 'month'} onChange={(scope) => set(scope === 'year' ? { yearly: true, year: look.month.slice(0, 4) } : { yearly: false })} options={[{ value: 'month', label: t.analysis.scopes.month }, { value: 'year', label: t.analysis.scopes.year }]} /><Period look={look} first={view.firstMonth} /></>}>
        <Comparison look={look} first={view.firstMonth} />
        <Account ledger={ledger} accountId={look.accountId} />
      </PageHeader>
      <div className="@container min-h-0 flex-1 overflow-y-auto p-4" ref={scroller}>
        <div className="grid gap-3">
          <div className="flex overflow-x-auto"><Segmented tabs label={t.analysis.view} options={TABS} value={tab} onChange={(next) => set({ tab: next })} /></div>
          <Page
            ledger={ledger} view={view} period={period} yearly={yearly} lit={yearly ? null : period} accountId={accountId} picked={picked}
            against={compare === null ? null : namesOf(compare, averagedMonths(period, view.firstMonth))}
            onMonth={(month) => set({ yearly: false, month })}
            onTab={(next, key) => set({ tab: next, ...(key && { picked: key }) })}
            onMovements={setOpen}
            onMovement={onMovement}
          />
        </div>
      </div>
      {open && <MovementsDialog ledger={ledger} title={open.title} of={{ period: open.period ?? period, accountId, key: open.key, income: open.income ?? false }} onOpen={onMovement} onClose={() => setOpen(null)} />}
      {dialogs}
    </>
  )
}

/** From this year back to the first one there is anything in. */
const yearsSince = (first: string) => { const [oldest, newest] = [first, currentMonth()].map((month) => Number(month.slice(0, 4))); return Array.from({ length: newest - oldest + 1 }, (_, at) => String(newest - at)) }
const asOption = (period: string): Option => ({ value: period, label: nameOfPeriod(period) })

function Period({ look, first }: { look: Look; first: string }) {
  const { yearly } = look
  const period = periodOf(look)
  const pick = (next: string) => set(yearly ? { year: next } : { month: next })
  const step = (by: number) => pick(yearly ? String(Number(period) + by) : monthsAway(period, by))
  const [before, after] = yearly ? [t.month.previousYear, t.month.nextYear] : [t.month.previous, t.month.next]
  const [oldest, newest] = yearly ? [first.slice(0, 4), currentMonth().slice(0, 4)] : [first, currentMonth()]
  return (
    <div data-slot="month-nav" className="flex items-center gap-1">
      <Button variant="outline" size="icon" aria-label={before} title={before} disabled={period <= oldest} onClick={() => step(-1)}><ChevronLeft /></Button>
      {yearly
        ? <OptionPicker options={yearsSince(first).map(asOption)} selected={[period]} onSelect={pick}><Button variant="ghost" className="min-w-20 text-[15px] font-semibold">{period}<ChevronDown className="text-muted-foreground" /></Button></OptionPicker>
        : <MonthPicker month={period} first={first} last={currentMonth()} onChange={pick} className="min-w-40 text-[15px] @max-3xl:min-w-0" />}
      <Button variant="outline" size="icon" aria-label={after} title={after} disabled={period >= newest} onClick={() => step(1)}><ChevronRight /></Button>
    </div>
  )
}

/** The ones that follow the period first, each saying which one it is now; then any other. */
function Comparison({ look, first }: { look: Look; first: string }) {
  const { yearly, month } = look
  const period = periodOf(look)
  const compared = comparedOf(look)
  const choice = yearly ? look.yearCompare : look.monthCompare
  const months = averagedMonths(month, first)
  // As the service has it, a year known only in part is not one to compare with.
  const since = yearly ? (first.endsWith('-01') ? first.slice(0, 4) : String(Number(first.slice(0, 4)) + 1)) : first
  const follow = (value: string, name: string, which: string): Option[] => (which >= since ? [{ value, label: `${name}: ${yearly ? which : monthYear(`${which}-01`)}` }] : [])
  const options: Option[] = [
    ...(yearly ? follow('previous', t.analysis.lastYears, String(Number(period) - 1)) : [
      ...follow('previous', t.analysis.previous, monthsAway(month, -1)),
      ...(months > 0 ? [{ value: 'average', label: t.analysis.averageOf(months) }] : []),
      ...follow('second', t.analysis.second, monthsAway(month, -2)),
      ...follow('lastYear', t.analysis.lastYear, monthsAway(month, -12)),
    ]),
    { value: 'nothing', label: t.analysis.nothing },
  ]
  // The one before is told above already.
  const others = yearly ? yearsSince(first).filter((one) => one !== period && one >= since && one !== String(Number(period) - 1)).map(asOption) : []
  const pick = (next: string) => set(yearly ? { yearCompare: next } : { monthCompare: next })
  const name = compared === null ? t.analysis.nothing : compared === 'average' && months === 0 ? t.analysis.average : namesOf(compared, months).name
  return (
    <OptionPicker
      options={[...options.slice(0, -1), ...others, ...options.slice(-1)]} selected={[choice]} onSelect={pick}
      more={yearly || first >= currentMonth() ? undefined : (close) => <div className="border-t p-2.5"><p className="mb-1 px-1 text-xs text-muted-foreground">{t.analysis.otherMonth}</p><MonthGrid picked={compared === 'average' ? null : compared} first={first} last={currentMonth()} taken={period} onPick={(next) => { close(); pick(next) }} /></div>}
    >
      <Button variant="outline" title={`${t.analysis.compared}: ${name}`} aria-label={`${t.analysis.compared}: ${name}`}><GitCompareArrows /><span className="font-normal text-muted-foreground @max-5xl:hidden">{t.analysis.compared}</span><span className="@max-4xl:hidden">{name}</span><ChevronDown className="text-muted-foreground" /></Button>
    </OptionPicker>
  )
}

const ALL = 'all'
function Account({ ledger, accountId }: { ledger: Ledger; accountId: string | null }) {
  const name = accountId === null ? t.analysis.allAccounts : ledger.accountOf.get(accountId)?.name ?? ''
  return (
    <OptionPicker options={[{ value: ALL, label: t.analysis.allAccounts }, ...optionsOf(ledger.accounts.filter(({ archived }) => !archived))]} selected={[accountId ?? ALL]} onSelect={(next) => set({ accountId: next === ALL ? null : next })}>
      <Button variant="outline" title={`${t.analysis.account}: ${name}`} aria-label={`${t.analysis.account}: ${name}`}><Wallet /><span className="max-w-40 truncate @max-4xl:hidden">{name}</span><ChevronDown className="text-muted-foreground" /></Button>
    </OptionPicker>
  )
}
