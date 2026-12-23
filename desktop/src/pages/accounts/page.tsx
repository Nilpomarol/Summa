import { useMemo, useState, type ReactNode } from 'react'
import { ArrowUpDown, ExternalLink, Plus, Star, TriangleAlert, Users } from 'lucide-react'
import { useHotkeys } from 'react-hotkeys-hook'
import { Amount, IconTile, Marker, NO_COLOR } from '@/components/cells'
import { Changes } from '@/components/charts'
import { ItemCard } from '@/components/item-card'
import { Lead } from '@/components/lead'
import { OrderPopover } from '@/components/order-popover'
import { EmptyState, PageHeader } from '@/components/page'
import { Button } from '@/components/ui/button'
import { useAccounts, useLedger, useOrderAccounts, type AccountRow, type AccountsView, type Ledger } from '@/data/api'
import { noDialog } from '@/hooks/use-undoing'
import { percent, shortDate } from '@/lib/format'
import { accountIconOf } from '@/lib/icons'
import { go } from '@/lib/place'
import { cn } from '@/lib/utils'
import { t } from '@/strings'
import { AccountPage } from './account-page'
import { useAccountActions } from './use-account-actions'

/** The accounts, or one of them. One that is gone leaves the list in its place. */
export function AccountsPage({ id }: { id?: string }) {
  const { data: ledger, isError: noLedger } = useLedger()
  const { data: view, isError: noAccounts } = useAccounts()
  if (ledger && view) {
    const account = view.accounts.find((row) => row.id === id)
    return account ? <AccountPage key={account.id} ledger={ledger} account={account} /> : <Accounts ledger={ledger} view={view} />
  }
  return (
    <>
      <PageHeader title={t.nav.accounts} />
      {(noLedger || noAccounts) && <EmptyState title={t.failure.loadTitle} body={t.failure.loadBody} />}
    </>
  )
}

const open = ({ id }: AccountRow) => go('accounts', id)

function Accounts({ ledger, view }: { ledger: Ledger; view: AccountsView }) {
  const { create, actions, dialogs } = useAccountActions(ledger)
  useHotkeys('ctrl+n', create, { preventDefault: true, enabled: noDialog })
  const { mutate: saveOrder } = useOrderAccounts()
  /** While they are being dragged, and until that order is the saved one. */
  const [order, setOrder] = useState<string[] | null>(null)
  const accounts = useMemo(
    () => (order ? order.flatMap((id) => view.accounts.filter((account) => account.id === id)) : view.accounts),
    [order, view.accounts],
  )
  return (
    <>
      <PageHeader title={t.nav.accounts}>
        {accounts.length > 2 && (
          <OrderPopover
            button={<Button variant="ghost" className="text-muted-foreground"><ArrowUpDown />{t.order.run}</Button>}
            items={accounts.map((account) => ({ id: account.id, label: account.name, fixed: account.default, content: <Name account={account} /> }))}
            onOrder={setOrder}
            onDone={(ids) => saveOrder({ ids }, { onSettled: () => setOrder(null) })}
          />
        )}
        <Button onClick={create}><Plus />{t.common.new}</Button>
      </PageHeader>
      {accounts.length === 0 ? (
        <EmptyState title={t.account.emptyTitle} body={t.account.emptyBody}><Button onClick={create}><Plus />{t.account.new}</Button></EmptyState>
      ) : (
        <div className="@container min-h-0 flex-1 overflow-y-auto">
          <Lead
            label={t.account.netWorth}
            cents={view.netWorthCents}
            changeCents={view.monthChangeCents}
            small
            chart={(asTable) => <Changes label={t.account.netWorth} history={view.history} asTable={asTable} />}
          />
          <div className="grid gap-3 p-4 @xl:grid-cols-2">
            {accounts.map((account) => (
              <ItemCard
                key={account.id}
                of={account}
                label={account.name}
                onOpen={() => open(account)}
                actions={[{ label: t.account.open, icon: ExternalLink, keys: { label: t.key.enter, key: 'Enter' }, run: () => open(account) }, ...actions(account)]}
                className="overflow-hidden p-0 focus-visible:border-ring"
              >
                <AccountCard account={account} />
              </ItemCard>
            ))}
          </div>
        </div>
      )}
      {dialogs}
    </>
  )
}

const Name = ({ account, large }: { account: AccountRow; /** At the head of its card. */ large?: boolean }) => (
  <span className={cn('flex min-w-0 items-center', large ? 'gap-2.5 text-[15px]' : 'gap-2')}>
    <IconTile medium={large} icon={accountIconOf(account.icon)} color={account.color ?? NO_COLOR} />
    <span className="truncate font-medium" title={account.name}>{account.name}</span>
    {account.default && <Marker icon={Star} label={t.account.default} className="text-muted-foreground" />}
    {account.shared && <Marker icon={Users} label={t.mark.shared} className="text-shared" />}
    {account.low && <Marker icon={TriangleAlert} label={t.account.low} className="text-alert" />}
  </span>
)

const Fact = ({ label, children }: { label: string; children: ReactNode }) => (
  <div className="flex items-baseline justify-between gap-3">
    <dt className="truncate text-foreground/75">{label}</dt><dd className="shrink-0 tabular-nums">{children}</dd>
  </div>
)

/** The whole of it in the account's colour: its balance first and largest, and what there is to say of it below. */
function AccountCard({ account }: { account: AccountRow }) {
  const { type, balanceCents, monthCents, lastDate, shared, ownerCents, reservedCents, freeCents, worthBasisPoints } = account
  return (
    <div className="flex-1 px-4 py-3" style={{ background: `color-mix(in oklab, ${account.color ?? NO_COLOR} 22%, var(--card))` }}>
      <div className="pr-8"><Name account={account} large /></div>
      <Amount cents={balanceCents} className="mt-1.5 block text-3xl leading-tight font-semibold tracking-tight whitespace-nowrap tabular-nums" />
      <p className="text-foreground/75 tabular-nums">{t.account.ofWorth(t.account.type[type], percent(worthBasisPoints))}</p>
      <dl className="mt-4 grid gap-1">
        <Fact label={t.account.month}><Amount cents={monthCents} signed className={cn(monthCents > 0 && 'text-income')} /></Fact>
        {shared && <Fact label={t.account.yourShare}><Amount cents={ownerCents} /></Fact>}
        {reservedCents !== null && <Fact label={t.account.reserved}><Amount cents={reservedCents} /></Fact>}
        {!shared && reservedCents === null && <Fact label={t.account.lastDate}>{lastDate ? shortDate(lastDate) : '—'}</Fact>}
        <Fact label={t.account.free}><Amount cents={freeCents ?? ownerCents} /></Fact>
      </dl>
    </div>
  )
}
