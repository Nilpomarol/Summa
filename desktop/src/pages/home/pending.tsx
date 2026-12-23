import { useEffect, useState, type ReactNode } from 'react'
import { ArchiveRestore, CalendarCheck, Check, ChartPie, Gauge, X, type LucideIcon } from 'lucide-react'
import { Amount, IconTile, NO_COLOR, PersonTile } from '@/components/cells'
import { Button } from '@/components/ui/button'
import type { AccountRow, Ledger, PersonRow, RecurringRow, Warning } from '@/data/api'
import { isoDate, monthName, shortDate } from '@/lib/format'
import { accountIconOf, iconOf, personColor } from '@/lib/icons'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { Way } from '@/pages/people/parts'
import { usePersonActions } from '@/pages/people/use-person-actions'
import { Expected, nameOf, NextDate, RecurringTile } from '@/pages/recurring/parts'
import { useRecurringActions } from '@/pages/recurring/use-recurring-actions'
import { t } from '@/strings'
import { Row, useHomeLook } from './parts'

/** The most at first sight. */
const MOST = 6
const said = t.home.warning

/** The warnings still to be told. One that passes is forgotten, so it is told again if it comes back. */
export function useWarnings(all: Warning[]) {
  const dismissed = useHomeLook((state) => state.dismissed)
  useEffect(() => {
    const kept = dismissed.filter((key) => all.some((one) => one.key === key))
    if (kept.length !== dismissed.length) useHomeLook.setState({ dismissed: kept })
  }, [all, dismissed])
  return all.filter(({ key }) => !dismissed.includes(key))
}

/** What waits for the owner: what is to be recorded, what to look at, and who owes whom. */
export function Pending({ ledger, due, warnings, accounts, people, className }: { ledger: Ledger; due: RecurringRow[]; warnings: Warning[]; accounts: AccountRow[]; people: PersonRow[]; className?: string }) {
  const { record, recording, dialogs } = useRecurringActions(ledger)
  const { settle, dialogs: settling } = usePersonActions(ledger, people)
  const [all, setAll] = useState(false)
  const rows: ReactNode[] = [
    ...due.map((item) => (
      <Row
        key={item.id} tile={<RecurringTile item={item} ledger={ledger} medium />} title={nameOf(item, ledger)} note={<NextDate item={item} />} onOpen={() => go('recurring', item.id)}
        end={<span className="font-medium"><Expected item={item} cents={item.amountCents} /></span>}
        action={<Button size="sm" variant="outline" className="w-20" disabled={recording !== undefined} onClick={() => record(item)}>{t.recurring.register}</Button>}
      />
    )),
    ...warnings.map((warning) => <WarningRow key={warning.key} warning={warning} ledger={ledger} account={accounts.find(({ id }) => id === warning.id)} />),
    ...people.map((person) => {
      const first = person.pending.map(({ date }) => date).toSorted()[0]
      return (
        <Row
          key={person.id} tile={<PersonTile medium name={person.name} color={personColor(person)} />} title={person.name} onOpen={() => go('people', person.id)}
          note={<><Way cents={person.balanceCents} className="align-bottom" />{first && ` · ${t.home.since(shortDate(first))}`}</>}
          end={<Amount cents={Math.abs(person.balanceCents)} className={cn('font-medium', person.balanceCents > 0 ? 'text-income' : 'text-debt')} />}
          action={<Button size="sm" variant="outline" className="w-20" onClick={() => settle(person)}>{person.balanceCents > 0 ? t.person.settle : t.person.pay}</Button>}
        />
      )
    }),
  ]
  const hidden = rows.length > MOST ? rows.length - MOST + 1 : 0
  return (
    <section className={cn('rounded-xl border bg-card p-4', className)}>
      {rows.length === 0 ? <p className="flex items-center gap-2"><Check className="size-4 text-income" /><span className="font-semibold">{t.home.allSet}</span><span className="text-muted-foreground">{t.home.nothingPending}</span></p> : (
        <>
          <h2 className="mb-1 flex gap-2 font-semibold">{t.home.pending}<span className="font-normal text-muted-foreground tabular-nums">{rows.length}</span></h2>
          <ul>{all ? rows : rows.slice(0, rows.length - hidden)}</ul>
          {hidden > 0 && <Button variant="ghost" size="sm" className="-ml-2 text-muted-foreground" onClick={() => setAll(!all)}>{all ? t.home.less : t.home.more(hidden)}</Button>}
        </>
      )}
      {dialogs}
      {settling}
    </section>
  )
}

function WarningRow({ warning, ledger, account }: { warning: Warning; ledger: Ledger; account?: AccountRow }) {
  const { key, cents } = warning
  const { tile, title, note, open, tone } = tellWarning(warning, ledger, account)
  return (
    <Row
      // Last month closed with something saved is news, and no warning.
      warns={warning.kind !== 'REVIEW' || cents < 0}
      tile={tile} title={title} note={note} onOpen={open}
      end={tone && <Amount cents={Math.abs(cents)} className={cn('font-medium', tone)} />}
      action={<span className="flex w-20 justify-end"><Button size="icon-sm" variant="ghost" className="text-foreground/75" aria-label={`${t.home.dismiss}: ${title}`} title={t.home.dismiss} onClick={() => useHomeLook.setState(({ dismissed }) => ({ dismissed: [...dismissed, key] }))}><X /></Button></span>}
    />
  )
}

/** What a warning says and where it leads; [tone] colours its figure, when it has one. */
function tellWarning({ kind, id, cents, date, uncertain }: Warning, ledger: Ledger, account?: AccountRow): { tile: ReactNode; title: string; note: string; open: () => void; tone?: string } {
  const alert = (icon: LucideIcon, color = 'var(--chart-4)') => <IconTile medium icon={icon} color={color} />
  const accountTile = alert(accountIconOf(account?.icon), account?.color ?? NO_COLOR)
  const category = ledger.categoryOf.get(id)
  switch (kind) {
    case 'SHORT': return { tile: accountTile, title: account?.shared ? said.shared : uncertain ? said.maybeShort : said.short, note: `${account?.name} · ${shortDate(date!)}`, open: () => go('accounts', id!), tone: 'text-destructive' }
    case 'UNKNOWN': return { tile: accountTile, title: account?.name ?? '', note: said.unknown, open: () => go('recurring') }
    case 'LIMIT': return { tile: alert(iconOf(category?.icon), category?.color ?? NO_COLOR), title: category?.name ?? t.noCategory, note: said.limit, open: () => go('budgets'), tone: 'text-destructive' }
    case 'FIT': return { tile: alert(ChartPie), title: said.fit, note: said.fitWhy, open: () => go('budgets') }
    case 'PACE': return { tile: alert(Gauge), title: said.pace, note: said.paceWhy, open: () => go('budgets') }
    case 'REVIEW': return { tile: alert(CalendarCheck, cents < 0 ? undefined : 'var(--chart-3)'), title: cents < 0 ? said.overspent : said.saved, note: monthName(date!), open: () => go('analysis'), tone: cents < 0 ? 'text-destructive' : 'text-income' }
    case 'BACKUP': return { tile: alert(ArchiveRestore), title: said.backup, note: date ? said.lastBackup(shortDate(isoDate(new Date(date)))) : said.noBackup, open: () => go('settings') }
  }
}
