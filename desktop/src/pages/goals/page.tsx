import { ExternalLink, Plus } from 'lucide-react'
import { useHotkeys } from 'react-hotkeys-hook'
import { Amount, DotName, NO_COLOR } from '@/components/cells'
import { ItemCard } from '@/components/item-card'
import { EmptyState, PageHeader } from '@/components/page'
import { Button } from '@/components/ui/button'
import { useGoals, useLedger, type GoalRow, type GoalsView, type Ledger } from '@/data/api'
import { noDialog } from '@/hooks/use-undoing'
import { money } from '@/lib/format'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { t } from '@/strings'
import { GoalPage } from './goal-page'
import { byDate, GoalFill, GoalName, Next } from './parts'
import { useGoalActions } from './use-goal-actions'

/** The goals, or one of them. One that is gone leaves the list in its place. */
export function GoalsPage({ id }: { id?: string }) {
  const { data: ledger, isError: noLedger } = useLedger()
  const { data: view, isError: noGoals } = useGoals()
  if (ledger && view) {
    const goal = view.goals.find((row) => row.id === id)
    return goal ? <GoalPage key={goal.id} ledger={ledger} goal={goal} /> : <Goals ledger={ledger} view={view} />
  }
  return (
    <>
      <PageHeader title={t.nav.goals} />
      {(noLedger || noGoals) && <EmptyState title={t.failure.loadTitle} body={t.failure.loadBody} />}
    </>
  )
}

const open = ({ id }: GoalRow) => go('goals', id)

function Goals({ ledger, view }: { ledger: Ledger; view: GoalsView }) {
  const { create, reserve, complete, actions, dialogs } = useGoalActions(ledger, view.goals)
  useHotkeys('ctrl+n', create, { preventDefault: true, enabled: noDialog })
  const active = view.goals.filter(({ status }) => status === 'ACTIVE').sort(byDate)
  const rest = view.goals.filter(({ status }) => status !== 'ACTIVE')
  const card = (goal: GoalRow) => ({
    of: goal,
    label: goal.name,
    onOpen: () => open(goal),
    actions: [{ label: t.account.open, icon: ExternalLink, keys: { label: t.key.enter, key: 'Enter' }, run: () => open(goal) }, ...actions(goal)],
  })
  return (
    <>
      <PageHeader title={t.nav.goals}><Button onClick={create}><Plus />{t.common.new}</Button></PageHeader>
      {view.goals.length === 0 ? (
        <EmptyState title={t.goal.emptyTitle} body={t.goal.emptyBody}><Button onClick={create}><Plus />{t.goal.new}</Button></EmptyState>
      ) : (
        <div className="@container min-h-0 flex-1 overflow-y-auto p-4 pt-3">
          <div className="mb-4 grid items-center gap-x-3 gap-y-4 @xl:grid-cols-2">
            <Total view={view} />
            {view.accounts.length > 0 && <Accounts ledger={ledger} view={view} />}
          </div>
          <div className="grid gap-3 @xl:grid-cols-2">
            {active.map((goal) => (
              <ItemCard key={goal.id} {...card(goal)} className="overflow-hidden p-0 focus-visible:border-ring">
                <GoalFill goal={goal} head={<GoalName goal={goal} />} action={<Next goal={goal} onReserve={reserve} onComplete={complete} />} />
              </ItemCard>
            ))}
          </div>
          {rest.length > 0 && (
            <>
              <h2 className="mt-5 mb-1.5 text-xs text-muted-foreground">{t.goal.rest}</h2>
              <div className="grid gap-3 @xl:grid-cols-2">
                {rest.map((goal) => (
                  <ItemCard key={goal.id} {...card(goal)} className="border-transparent bg-foreground/4 px-4 py-2.5">
                    <div className="flex min-h-6 items-center justify-between gap-3">
                      <GoalName goal={goal} />
                      <span className="shrink-0 text-muted-foreground tabular-nums transition-[padding] group-focus-within:pr-7 group-hover:pr-7 group-has-[[data-state=open]]:pr-7">
                        {goal.status === 'PAUSED' && `${money(goal.savedCents)} `}{goal.status === 'PAUSED' ? t.goal.of(money(goal.targetCents)) : money(goal.targetCents)} · {t.goal.is[goal.status]}
                      </span>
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

/** What is put aside of all that is aimed for, and what it takes each month. */
const Total = ({ view: { savedCents, targetCents, monthlyCents } }: { view: GoalsView }) => (
  <div className="tabular-nums">
    <h2 className="text-muted-foreground">{t.goal.held}</h2>
    <Amount cents={savedCents} className="block text-4xl leading-tight font-semibold tracking-tight whitespace-nowrap" />
    <p className="text-muted-foreground">{t.goal.of(money(targetCents))}{monthlyCents > 0 && <> · {t.goal.need.toLowerCase()} <Amount cents={monthlyCents} className="font-medium text-foreground" /> {t.goal.aMonth}</>}</p>
  </div>
)

const hatched = 'bg-[repeating-linear-gradient(135deg,color-mix(in_oklab,var(--foreground)_22%,transparent)_0_3px,transparent_3px_6px)]'

/** Each account with money put aside in it, parted by what it is for, and what is still free to put aside. */
function Accounts({ ledger, view: { accounts, goals } }: { ledger: Ledger; view: GoalsView }) {
  const goalOf = new Map(goals.map((goal) => [goal.id, goal]))
  // As the bars have them.
  const shown = [...new Set(accounts.flatMap((account) => account.goals.map(({ goalId }) => goalId)))].flatMap((id) => goalOf.get(id) ?? [])
  return (
    <div className="grid min-w-0 gap-2.5 tabular-nums">
      {accounts.map(({ id, freeCents, goals: held }) => {
        const account = ledger.accountOf.get(id)
        return (
          <div key={id}>
            <div className="mb-1.5 flex items-center justify-between gap-3">
              <Button variant="ghost" size="sm" className="-ml-2 min-w-0 px-2 font-normal" onClick={() => go('accounts', id)}><DotName color={account?.color ?? NO_COLOR}>{account?.name}</DotName></Button>
              <span className="shrink-0 text-muted-foreground" title={freeCents < 0 ? t.goal.short(money(-freeCents)) : undefined}><Amount cents={freeCents} className={cn('font-semibold', freeCents < 0 ? 'text-destructive' : 'text-foreground')} /> {t.goal.freeToReserve}</span>
            </div>
            <div className="flex h-3.5 gap-0.5 overflow-hidden rounded-full" aria-hidden>
              {held.map(({ goalId, cents }) => {
                const goal = goalOf.get(goalId)
                return <span key={goalId} className="min-w-1" style={{ flexGrow: cents, background: goal?.color ?? NO_COLOR }} title={`${goal?.name}: ${money(cents)}`} />
              })}
              {freeCents > 0 && <span className={cn('min-w-1', hatched)} style={{ flexGrow: freeCents }} title={`${t.goal.free}: ${money(freeCents)}`} />}
            </div>
          </div>
        )
      })}
      <ul className="flex flex-wrap gap-x-4 gap-y-1 text-xs">
        {shown.map(({ id, name, color }) => <li key={id}><DotName color={color ?? NO_COLOR}>{name}</DotName></li>)}
        {accounts.some(({ freeCents }) => freeCents > 0) && <li className="flex items-center gap-1.5"><span className={cn('h-2.5 w-4 rounded-sm', hatched)} />{t.goal.free}</li>}
      </ul>
    </div>
  )
}
