import { ArrowLeftRight, ArrowRight, HandCoins, Handshake, RefreshCw, Sparkles, Undo2, Users, type LucideIcon } from 'lucide-react'
import { Amount, DotName, IconTile, Marker, NO_COLOR, TextCell, TintTag } from '@/components/cells'
import { columnsFor, type Columns } from '@/components/data-table'
import type { Ledger, Movement } from '@/data/api'
import { money, shortDate } from '@/lib/format'
import { iconOf } from '@/lib/icons'
import { cn } from '@/lib/utils'
import { t } from '@/strings'

/** What a movement with no category of its own is told by: its kind, in that kind's colour. */
export const kinds: Partial<Record<Movement['type'], { icon: LucideIcon; color: string }>> = {
  transfer: { icon: ArrowLeftRight, color: 'var(--transfer)' },
  settlement: { icon: Handshake, color: 'var(--settlement)' },
  refund: { icon: Undo2, color: 'var(--refund)' },
  contribution: { icon: HandCoins, color: 'var(--transfer)' },
}

const kindName = (m: Movement) => (m.withdrawal ? t.type.withdrawal : t.type[m.type])
/** Its marks beside its name take some room too. */
const namedWith = (m: Movement, ledger: Ledger) => titleOf(m, ledger) + '···'.repeat([m.shared, m.recurring, m.oneTime, m.refundedCents > 0].filter(Boolean).length)
export const titleOf = (m: Movement, { categoryOf }: Ledger) => m.name ?? m.payee ?? categoryOf.get(m.categoryId)?.name ?? (m.payerId ? t.type.external : kindName(m))

/** Expenses read plainly; what comes in, what is shared and what is owed each have their colour. */
export const figureColor = (m: Movement) =>
  m.type === 'income' ? 'text-income' : m.payerId ? 'text-debt' : m.type === 'expense' && m.shared ? 'text-shared' : m.type === 'contribution' ? 'text-transfer' : kinds[m.type] ? `text-${m.type}` : undefined

/** Its tile, what it is called and its marks. */
export function MovementName({ movement: m, ledger }: { movement: Movement; ledger: Ledger }) {
  const category = ledger.categoryOf.get(m.categoryId)
  const kind = kinds[m.type]
  const title = titleOf(m, ledger)
  return (
    <span className="flex min-w-0 items-center gap-2">
      <IconTile icon={kind?.icon ?? iconOf(category?.icon)} color={kind?.color ?? category?.color ?? NO_COLOR} />
      <span className="truncate font-medium" title={title}>{title}</span>
      {m.shared && <Marker icon={Users} label={t.mark.shared} className="text-shared" />}
      {m.recurring && <Marker icon={RefreshCw} label={t.mark.recurring} className="text-muted-foreground" />}
      {m.oneTime && <Marker icon={Sparkles} label={t.mark.oneTime} className="text-alert" />}
      {m.refundedCents > 0 && <Marker icon={Undo2} label={`${t.mark.refunded} ${money(m.refundedCents)}`} className="text-refund" />}
    </span>
  )
}

function Category({ movement, ledger }: { movement: Movement; ledger: Ledger }) {
  const kind = kinds[movement.type]
  const category = ledger.categoryOf.get(movement.categoryId)
  if (kind) return <span className="truncate" style={{ color: kind.color }}>{kindName(movement)}</span>
  if (!category) return <span className="truncate text-muted-foreground">{t.noCategory}</span>
  return <TintTag color={category.color ?? NO_COLOR}>{category.name}</TintTag>
}

/** Where it was, or from where to where; the person on one side of a contribution is in their own column. */
export function Accounts({ movement: { accountId, destAccountId, payerId }, ledger: { accountOf, personOf } }: { movement: Movement; ledger: Ledger }) {
  const [from, to] = [accountOf.get(accountId), accountOf.get(destAccountId)]
  if (payerId) return <TextCell>{t.paidBy(personOf.get(payerId)!.name)}</TextCell>
  return (
    <span className="flex min-w-0 items-center gap-1.5">
      {from && <DotName color={from.color ?? NO_COLOR}>{from.name}</DotName>}
      {to && <><ArrowRight className="size-3 shrink-0 text-muted-foreground" /><DotName color={to.color ?? NO_COLOR}>{to.name}</DotName></>}
    </span>
  )
}

/** What each movement did to something that has a balance, and what it left there, when that is known. */
export function effectColumns<M extends Movement & { deltaCents: number; balanceCents: number | null }>({ header, balance, left, plain }: {
  header: string
  /** With none, only what each did is told. */
  balance?: string
  /** The colour of what takes away. */
  left?: string
  /** Told without a colour. */
  plain?: (m: M) => boolean
}, balances = false): Columns<M> {
  const column = columnsFor<M>()
  return [
    column.accessor((m) => m.deltaCents, {
      id: 'delta', header, size: 112, sortDescFirst: true, enableHiding: false, meta: { align: 'end', pin: 'end' },
      cell: ({ getValue, row }) => <Amount cents={getValue()} signed className={cn('font-medium', !plain?.(row.original) && (getValue() > 0 ? 'text-income' : left))} />,
    }),
    ...(balance && balances ? [column.accessor((m) => m.balanceCents ?? undefined, {
      id: 'balance', header: balance, size: 112, enableSorting: false, enableHiding: false, meta: { align: 'end', pin: 'end' },
      cell: ({ getValue }) => getValue() !== undefined && <Amount cents={getValue()!} className="text-muted-foreground" />,
    })] : []),
  ]
}

/** Everything there is to know about a movement, with nothing left for another view. */
export function movementColumns<M extends Movement>(ledger: Ledger): Columns<M> {
  const column = columnsFor<M>()
  return [
    column.accessor((m) => titleOf(m, ledger), {
      id: 'name', header: t.field.name, size: 230, enableHiding: false, meta: { pin: 'start', grow: true, told: (m: M) => namedWith(m, ledger) },
      cell: ({ row }) => <MovementName movement={row.original} ledger={ledger} />,
    }),
    column.accessor((m) => ledger.categoryOf.get(m.categoryId)?.name ?? kindName(m), {
      id: 'category', header: t.field.category, size: 150, cell: ({ row }) => <Category movement={row.original} ledger={ledger} />,
    }),
    column.accessor((m) => ledger.accountOf.get(m.accountId)?.name, {
      id: 'account', header: t.field.account, size: 164, meta: { told: ({ accountId, destAccountId, payerId }: M) => (payerId ? t.paidBy(ledger.personOf.get(payerId)!.name) : `${ledger.accountOf.get(accountId)?.name} ${ledger.accountOf.get(destAccountId)?.name ?? ''}`) }, cell: ({ row }) => <Accounts movement={row.original} ledger={ledger} />,
    }),
    column.accessor((m) => m.date, { id: 'date', header: t.field.date, size: 92, sortDescFirst: true, meta: { whole: true, told: ({ date }: M) => shortDate(date) }, cell: ({ getValue }) => <TextCell>{shortDate(getValue())}</TextCell> }),
    column.accessor((m) => m.peopleIds.map((id) => ledger.personOf.get(id)!.name).join(', ') || undefined, {
      id: 'people', header: t.field.people, size: 110, cell: ({ getValue }) => <TextCell>{getValue()}</TextCell>,
    }),
    column.accessor((m) => ledger.tripOf.get(m.tripId)?.name, { id: 'trip', header: t.field.trip, size: 120, cell: ({ getValue }) => <TextCell>{getValue()}</TextCell> }),
    column.accessor((m) => ledger.tagOf.get(m.tagId)?.name, { id: 'tag', header: t.field.tag, size: 100, cell: ({ getValue }) => <TextCell>{getValue()}</TextCell> }),
    column.accessor((m) => m.notes ?? undefined, { id: 'notes', header: t.field.notes, size: 170, cell: ({ getValue }) => <TextCell>{getValue()}</TextCell> }),
    column.accessor((m) => m.payee ?? undefined, { id: 'payee', header: t.field.payee, size: 140, meta: { optional: true }, cell: ({ getValue }) => <TextCell>{getValue()}</TextCell> }),
    column.accessor(kindName, { id: 'type', header: t.field.type, size: 110, meta: { optional: true }, cell: ({ getValue }) => <TextCell>{getValue()}</TextCell> }),
    column.accessor((m) => m.refundedCents || undefined, {
      id: 'refunded', header: t.field.refunded, size: 104, sortDescFirst: true, meta: { align: 'end', optional: true },
      cell: ({ getValue }) => getValue() && <span className="text-refund">{money(getValue()!)}</span>,
    }),
    // Only where the owner's part is not the whole of it.
    column.accessor((m) => (m.totalCents === Math.abs(m.figureCents) ? undefined : m.totalCents), {
      id: 'total', header: t.field.total, size: 96, sortDescFirst: true, meta: { align: 'end' },
      cell: ({ getValue }) => getValue() !== undefined && <Amount cents={getValue()!} className="text-muted-foreground" />,
    }),
    column.accessor((m) => m.figureCents, {
      id: 'amount', header: t.field.amount, size: 112, sortDescFirst: true, enableHiding: false, meta: { align: 'end', pin: 'end' },
      cell: ({ row: { original: m } }) => <Amount cents={m.figureCents} signed={m.type === 'income'} className={cn('font-medium', figureColor(m))} />,
    }),
  ]
}
