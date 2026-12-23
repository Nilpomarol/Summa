import { useEffect, useRef } from 'react'
import { invoke, isTauri } from '@tauri-apps/api/core'
import { keepPreviousData, MutationCache, QueryCache, QueryClient, useMutation, useQuery } from '@tanstack/react-query'
import { toast } from 'sonner'
import { t } from '@/strings'

// What the Kotlin service sends and takes: android/server/.../Ledger.kt, AccountBook.kt and the other books beside them, which these types mirror.

export type MovementType = 'expense' | 'income' | 'transfer' | 'settlement' | 'refund' | 'contribution'

export type Movement = {
  id: string
  type: MovementType
  date: string
  name: string | null
  payee: string | null
  notes: string | null
  /** Where the money left from, and `destAccountId` where it went. */
  accountId: string | null
  destAccountId: string | null
  categoryId: string | null
  tripId: string | null
  tagId: string | null
  recurring: boolean
  /** The recurring item it is a payment of. */
  templateId: string | null
  oneTime: boolean
  shared: boolean
  withdrawal: boolean
  /** The person who paid the expense, when it was not the owner. */
  payerId: string | null
  peopleIds: string[]
  refundsId: string | null
  /** The amount as recorded; always positive. */
  amountCents: number
  refundedCents: number
  /** What it came to for the owner, signed: their own share once refunds are taken off. */
  figureCents: number
  /** The whole of it once refunds are taken off; always positive. */
  totalCents: number
}

/** `archived` things are sent because a movement still names them, not to be chosen. */
export type Named = { id: string; name: string; archived: boolean }
export type Account = Named & { color: string | null; shared: boolean; memberIds: string[] }
export type Category = Named & { color: string | null; icon: string | null; parentId: string | null; types: MovementType[] }
export type Tag = Named & { tripIds: string[] }

/** What came in and went out for the owner, both positive, and the difference. */
type Totals = { incomeCents: number; expenseCents: number; netCents: number }

type LedgerView = {
  movements: Movement[]
  accounts: Account[]
  categories: Category[]
  trips: Named[]
  tags: Tag[]
  people: Named[]
}

/** What can be chosen: everything not archived, and [current], which is already. */
export const inUse = <T extends Named>(list: T[], current?: string | null) => list.filter(({ id, archived }) => !archived || id === current)

const byId = <T extends Named>(list: T[]) => new Map<string | null, T>(list.map((item) => [item.id, item]))

const withLookups = (view: LedgerView) => ({
  ...view,
  accountOf: byId(view.accounts),
  categoryOf: byId(view.categories),
  tripOf: byId(view.trips),
  tagOf: byId(view.tags),
  personOf: byId(view.people),
})

export type Ledger = ReturnType<typeof withLookups>

export type SaveQuestion = 'SPLIT_REMOVED' | 'RECURRING_STOP' | 'DUPLICATE'

/** What the service found wrong, or has to have answered, before writing anything; neither when it is done. */
export type Outcome = { problem: keyof typeof t.problem | null; field: string | null; question: SaveQuestion | 'DUE_AGAIN' | 'STILL_HOLDS' | null }

export type SplitMethod = 'EQUAL' | 'EXACT' | 'PERCENTAGE'
export type Frequency = 'WEEKLY' | 'FORTNIGHTLY' | 'MONTHLY' | 'YEARLY' | 'CUSTOM'
export type SaveDecisions = { splitRemovalAccepted: boolean; recurrenceStop: 'END_SERIES' | 'DETACH' | null; duplicateAccepted: boolean }

/** The owner among the people of a split, as the service names them. */
export const ME = '__user__'

/** Who an expense or an income is shared with, and the shares typed, by person. */
export type SplitEditor = { method: SplitMethod; selectedPersonIds: string[]; exactAmounts: Record<string, string>; percentages: Record<string, string> }

/**
 * The movement form (core's MovementFormState), with amounts as typed: the service reads them. It
 * travels whole, so what is not named here goes back as it came.
 */
export type MovementForm = {
  movementId: string | null
  type: 'EXPENSE' | 'INCOME' | 'TRANSFER'
  amount: string
  date: string
  name: string
  payee: string
  notes: string
  accountId: string | null
  destinationAccountId: string | null
  categoryId: string | null
  tripId: string | null
  tagId: string | null
  isOneTime: boolean
  /** Only the owner's, shared, all for someone else, or paid by someone else. Null: not said yet. */
  expenseKind: 'PERSONAL' | 'SHARED' | 'FOR_OTHER' | 'DEBT' | null
  /** Who it was for, or who paid it. */
  forOtherPersonId: string | null
  /** What someone else paid is shared, instead of all the owner's. */
  payerSplit: boolean
  splitEditor: SplitEditor | null
  isRecurring: boolean
  recurringFrequency: Frequency
  templateId: string | null
  templateStatus: string | null
  /** The recurring item a new movement looks like a payment of. */
  recurringMatch: { templateId: string; name: string; dueDate: string; fixedAmountCents: number | null } | null
  linkToRecurring: boolean
  updateRecurringAmount: boolean
  /** Its further details are in sight. */
  showOptional: boolean
  saveDecisions: SaveDecisions
}

/** The form and what its figures come to: the amount, and each one's share or how far the shares are from it. */
export type FormView = {
  form: MovementForm
  amountCents: number | null
  shares: {
    valid: boolean
    sharesCentsByParticipantId: Record<string, number>
    deltaCents: number | null
    deltaBasisPoints: number | null
    problem: keyof typeof t.problem | null
  } | null
}

/** [id] is that of the one corrected. */
export type RefundInput = { expenseId: string; id: string | null; amount: string; actualAmount: string; accountId: string | null; date: string; notes: string }

/** A refund of a [shared] expense or not, and what of the expense is left to return without it. */
export type RefundView = { form: RefundInput; shared: boolean; leftCents: number }

export type AccountType = 'BANK' | 'CASH' | 'SAVINGS' | 'INVESTMENT' | 'OTHER'

/** What there was at the end of a month (`YYYY-MM`); the last one is what there is now. */
export type BalancePoint = { month: string; cents: number }

export type AccountRow = {
  id: string
  name: string
  type: AccountType
  icon: string | null
  color: string | null
  shared: boolean
  /** The one a new movement starts in, always listed first. */
  default: boolean
  balanceCents: number
  /** The owner's part of it. */
  ownerCents: number
  /** How much of what the owner holds is here. */
  worthBasisPoints: number
  low: boolean
  /** Kept for goals, and what that leaves; null when no goal has anything here. */
  reservedCents: number | null
  freeCents: number | null
  monthCents: number
  lastDate: string | null
}

export type AccountsView = { accounts: AccountRow[]; netWorthCents: number; monthChangeCents: number; history: BalancePoint[] }

/** What the movement [id] did to the account and what it left, unless they do not add up to its balance. */
export type StatementEntry = { id: string; deltaCents: number; balanceCents: number | null; /** The owner's part, when it is not all of it. */ ownCents: number | null }

export type Statement = {
  history: BalancePoint[]
  /** The owner has no name. */
  members: { name: string | null; ownershipBasisPoints: number; expenseBasisPoints: number }[]
  goals: { id: string; name: string; icon: string | null; color: string | null; /** It has the whole account. */ dedicated: boolean; reservedCents: number }[]
  entries: StatementEntry[]
}

/** What entered an account and what left it, both positive. */
type Flow = { inCents: number; outCents: number; netCents: number }

/** The owner has no [personId]. Percentages are as typed. */
export type AccountMember = { personId: string | null; name: string; enabled: boolean; ownershipPercent: string; defaultExpensePercent: string }

/** The account form (core's AccountFormState); as with a movement's, what is not named here goes back as it came. */
export type AccountForm = {
  id: string | null
  name: string
  startingBalance: string
  type: AccountType
  colorHex: string | null
  iconKey: string | null
  isDefault: boolean
  lowBalanceThreshold: string
  ownershipKind: 'PERSONAL' | 'SHARED'
  members: AccountMember[]
  equalShares: boolean
  separateExpenses: boolean
}

/** The form and what its percentages come to: null when one cannot be read. */
export type AccountFormView = {
  form: AccountForm
  ownershipBasisPoints: number | null
  expenseBasisPoints: number | null
  ownerBasisPoints: number | null
  balanceCents: number | null
}

/** Money a member puts into a shared account, or takes out of it. */
export type ContributionForm = {
  sharedAccountId: string
  id: string | null
  direction: 'IN' | 'OUT'
  amount: string
  date: string
  /** The member, or null for the owner. */
  personId: string | null
  /** The owner's account at the other side, or null when it is none of theirs. */
  sourceAccountId: string | null
  name: string
  notes: string
}

/** What was spent, or came in; [averageCents] is a month of this year's. */
/** By the month looked at: what it came to, its whole year, a month of the twelve before it, and the last twelve with this one. */
export type CategoryFigures = { monthCents: number; yearCents: number; averageCents: number; history: BalancePoint[] }

/** How its limit goes this month, or this year when [yearly]. */
export type CategoryBudget = { spentCents: number; limitCents: number; yearly: boolean }

/** One with others inside has theirs in its figures too. With no [id], what has no category. */
export type CategoryRow = {
  id: string | null
  name: string | null
  icon: string | null
  color: string | null
  parentId: string | null
  figures: CategoryFigures
  /** Its part of the year's total. */
  shareBasisPoints: number
  budget: CategoryBudget | null
}

/** [total] counts everything, whatever its category or with none. */
export type CategorySection = { total: CategoryFigures; rows: CategoryRow[] }

/** The category form (core's CategoryFormState); as with a movement's, what is not named here goes back as it came. */
export type CategoryForm = { id: string | null; name: string; kind: 'EXPENSE' | 'INCOME' | 'BOTH'; parentId: string | null; colorHex: string | null; iconKey: string | null }

/** The form with the categories it can go inside, or null when it has others inside and cannot go in any. */
export type CategoryFormView = { form: CategoryForm; parentIds: string[] | null }

/** The most to spend in a category, each month or, when [yearly], each year; [id] is null while it has none. */
export type LimitForm = { id: string | null; categoryId: string; amount: string; yearly: boolean }

/** A month against its plan. One that is over keeps its limits, but not what was then set aside. */
export type BudgetMonth = {
  /** This one, or one to come. */
  open: boolean
  spentCents: number
  /** The recurring payments still to come. */
  dueCents: number
  /** Null while there is no plan. */
  limitCents: number | null
  /** Those gone over first, then those that take the most, and the yearly ones. */
  limits: BudgetLimit[]
  /** All that has no monthly limit of its own, against what the others leave of the month's. */
  rest: { spentCents: number; limitCents: number | null; dueCents: number; /** Those that took something, the most first. */ categories: { categoryId: string | null; spentCents: number; dueCents: number }[] }
  /** What is spent besides the recurring payments, and what the limit has for it once they are paid. */
  daily: {
    spentCents: number
    plannedCents: number | null
    /** With the movements each went on. */
    weeks: { first: string; last: string; spentCents: number; budgetCents: number | null; over: boolean; current: boolean; toCome: boolean; spending: { id: string; date: string; cents: number }[] }[]
  }
  due: Bill[]
  /** What is set aside for month by month. */
  later: Bill[]
  saving: {
    /** What was saved or, while the month is open, what will be if all of the limit is spent. */
    cents: number
    plannedCents: number | null
    /** Spent in what the plan does not count. */
    outsideCents: number
    /** What trips still plan for the month, outside the plan. */
    tripsCents: number
  }
}
/** A recurring payment still to come. [id] is that of its recurring item; [cents] is null while it is not known. */
export type Bill = { id: string; name: string | null; payee: string | null; categoryId: string | null; date: string; cents: number | null; approximate: boolean; asideCents: number | null }
export type BudgetLimit = { categoryId: string; spentCents: number; limitCents: number; yearly: boolean; dueCents: number; overlaps: boolean }

/** The last months, this one at their end, against the limits of each. The averages are of those that are over. */
export type BudgetMonths = { months: string[]; averageCents: number; limitCents: number | null; total: MonthsRow; limits: MonthsRow[]; rest: MonthsRow; fixed: MonthsRow }
export type MonthsRow = { categoryId: string | null; cells: { cents: number; over: boolean }[]; averageCents: number; limitCents: number | null }

/** The plan being set: what comes in less the target is the limit. [limits] are offered only with the first one. */
export type PlanForm = { id: string | null; income: string; target: string; limit: string; trips: boolean; extraordinary: boolean; limits: { categoryId: string; picked: boolean; amount: string }[] }
export type PlanFormView = { form: PlanForm; fixedCents: number; dailyCents: number | null; weekCents: number | null; savingCents: number | null; limitsCents: number }

export type TripType = 'TRIP' | 'CELEBRATION' | 'OTHER'

/** A trip as tags are compared over it: [days] once it has both its dates, and [cents] all it has cost. */
export type SheetTrip = { id: string; name: string; type: TripType; icon: string | null; color: string | null; startDate: string | null; days: number | null; finished: boolean; cents: number }

/** What was spent with it, ever. It can be used everywhere, on one type of trip or only on one. */
export type TagRow = {
  id: string
  name: string
  /** Its category's when it has none of its own, as its colour. */
  icon: string | null
  color: string | null
  tripId: string | null
  tripName: string | null
  tripType: TripType | null
  categoryName: string | null
  totalCents: number
  movements: number
  lastDate: string | null
  /** The last one first; one that is gone comes at the end, without its trip nor what is told with it. */
  trips: { trip: SheetTrip | null; cents: number; perDayCents: number | null; shareBasisPoints: number | null }[]
  /** Over the trips that are still there: on each, on each of their days, and its part of what they cost. */
  perTripCents: number
  perDayCents: number
  shareBasisPoints: number
  /** There is a trip to put a new movement in. */
  takesMovements: boolean
}

/** What a tag came to on each trip of its sheet, none where it was not used, and on all of them. */
export type SheetRow = { id: string | null; cells: ({ cents: number; perDayCents: number } | null)[]; totalCents: number; perTripCents: number; perDayCents: number }

/** The trips of one type, the first one first, against the tags for them; then what had no tag; and the same by category. */
export type TagSheet = { type: TripType; trips: SheetTrip[]; rows: SheetRow[]; untagged: SheetRow; categories: SheetRow[] }

/** The tags, the ones most was spent with first, and a sheet for each type of trip there is something of. */
export type TagsView = { tags: TagRow[]; sheets: TagSheet[] }

/** The tag form (core's TagFormState): empty are the icon and the colour it has not been given. */
export type TagForm = { id: string | null; name: string; icon: string; color: string; tripId: string | null; tripType: TripType | null; categoryId: string | null }

export type TripStatus = 'ACTIVE' | 'PLANNED' | 'FINISHED'

export type TripRow = {
  id: string
  name: string
  type: TripType
  status: TripStatus
  icon: string | null
  color: string | null
  startDate: string | null
  endDate: string | null
  /** How many it lasts, when its dates say so. */
  days: number | null
  /** How many are left for it to start, or which of its days today is; neither once it is over. */
  startsIn: number | null
  day: number | null
  notes: string | null
  totalCents: number
  perDayCents: number | null
  /** With what is left of it for each of the days left, today among them, while there are both. */
  budget: { spentCents: number; limitCents: number; daysLeft: number | null; leftPerDayCents: number | null } | null
  /** The tags that can be used on it alone. */
  ownTags: string[]
}

export type TripsView = { trips: TripRow[] }

/** One day of a trip, the [ordinal]th when it has a start; or all there was before it, or after. */
export type TripSlot = { moment: 'BEFORE' | 'DAY' | 'AFTER'; from: string; to: string; ordinal: number | null; cents: number }

/** What one category or tag came to on a trip, or none of them without [id], and in each of its slots on the trip's own page. */
export type TripPart = { id: string | null; name: string | null; icon: string | null; color: string | null; cents: number; slotCents: number[]; /** On a trip's own page, counted as the whole trip's is. */ perDayCents: number }

export type TripDetail = {
  totalCents: number
  perDayCents: number
  /** What each day has come to so far, while it is under way. */
  soFarPerDayCents: number | null
  beforeCents: number
  afterCents: number
  /** What its budget leaves for each day or, without one, what each has come to so far. */
  lineCents: number
  lineIsBudget: boolean
  /** Something in it is marked as extraordinary. */
  hasOneTime: boolean
  slots: TripSlot[]
  categories: TripPart[]
  tags: TripPart[]
}

/** The trip form (core's TripFormState) with its budget as it is typed: empty are the dates, the icon, the colour, the notes and the budget it has not been given. */
export type TripForm = { id: string | null; name: string; type: TripType; status: TripStatus; startDate: string; endDate: string; icon: string; color: string; notes: string; defaultAccountId: string | null; budget: string }

/** What they owe the owner, or the owner them when negative. */
export type PersonRow = { id: string; name: string; color: string | null; notes: string | null; balanceCents: number; lastDate: string | null; /** Movements between them. */ entries: number; pending: PendingItem[]; /** Paid ahead, for any debt and for recurring ones only, with the balance's sign. */ creditCents: number; recurringCreditCents: number }

/** What others owe and what the owner does, both positive. */
export type PeopleView = { owedCents: number; owesCents: number; people: PersonRow[] }

/** Something not yet settled, or only in part. Its amounts have the balance's sign: with one person there can be some owed each way. */
export type PendingItem = { id: string; type: 'USER_PAID' | 'PERSON_PAID' | 'SETTLEMENT_IN' | 'SETTLEMENT_OUT'; title: string | null; date: string; remainingCents: number; totalCents: number }

export type PersonDetail = {
  /** What the movement [id] did to the balance and what it left, unless they do not add up to it. */
  entries: { id: string; deltaCents: number; balanceCents: number | null }[]
}

/** The person form (core's PersonFormState). */
export type PersonForm = { id: string | null; name: string; notes: string; color: string | null }

/** The form that pays what is pending (core's SettlementFormState), whoever owes it. */
export type SettlementForm = {
  /** That of the one corrected. */
  id: string | null
  personId: string
  personName: string
  outstandingCents: number
  direction: 'PERSON_TO_USER' | 'USER_TO_PERSON'
  scope: 'ALL' | 'RECURRING'
  amount: string
  accountId: string | null
  date: string
  notes: string
}

/** The form of a payment, with the colour of who it is with, and what is pending without it. */
export type SettlementView = { form: SettlementForm; color: string | null; pending: PendingItem[] }

/** What a payment would do: how much of each thing pending it settles, and what is left after it, or paid over it when negative. */
export type Cover = { covered: { id: string; cents: number }[]; leftCents: number; /** What one for recurring debt only could settle. */ recurringCents: number }

export type GoalStatus = 'ACTIVE' | 'PAUSED' | 'COMPLETED'

export type GoalRow = {
  id: string
  name: string
  icon: string | null
  color: string | null
  status: GoalStatus
  notes: string | null
  /** All that its account holds counts for it, instead of what is put aside. */
  dedicated: boolean
  /** Where its money is. */
  accountIds: string[]
  targetCents: number
  savedCents: number
  remainingCents: number
  progressBasisPoints: number
  targetDate: string | null
  reached: boolean
  /** Its date has passed and it was not reached. */
  overdue: boolean
  /** What it takes each month, this one included, to be there by its date. */
  monthlyCents: number | null
  months: number | null
}

/** What the active goals come to and take each month, and the accounts with money put aside in them, which hold less than that when [freeCents] is negative. */
export type GoalsView = {
  savedCents: number
  targetCents: number
  monthlyCents: number
  goals: GoalRow[]
  accounts: { id: string; freeCents: number; goals: { goalId: string; cents: number }[] }[]
}

/** [heldCents] is what the goal held after it, unless they do not add up to what it holds. */
export type AllocationRow = { id: string; accountId: string; accountName: string; date: string; notes: string | null; amountCents: number; heldCents: number | null }

export type GoalDetail = {
  history: BalancePoint[] | null
  allocations: AllocationRow[]
  /** What it holds in each, and what the account lacks to cover all that is put aside in it. */
  accounts: { accountId: string; cents: number; missingCents: number }[]
}

/** The goal form (core's GoalFormState). [icon], [color] and [targetDate] are empty when it has none. */
export type GoalForm = {
  id: string | null
  name: string
  target: string
  targetDate: string
  accountId: string | null
  fundingMode: 'ALLOCATIONS' | 'DEDICATED_ACCOUNT'
  icon: string
  color: string
  notes: string
}

/** [takenAccountIds] are dedicated to another goal. */
export type GoalFormView = { form: GoalForm; takenAccountIds: string[] }

/** Money put aside for a goal, or given back when it is a [release] (core's AllocationFormState). */
export type AllocationForm = { id: string | null; goalId: string; accountId: string | null; date: string; amount: string; notes: string; release: boolean }

/** [accounts]: what can still be put aside in each, and what the goal can give back from it, the money being corrected left out. */
export type AllocationFormView = { form: AllocationForm; accounts: { id: string; freeCents: number; heldCents: number }[] }

export type RecurringStatus = 'ACTIVE' | 'PAUSED' | 'ENDED'
export type RecurringType = 'expense' | 'income' | 'transfer' | 'settlement'
export type RecurringUnit = 'DAYS' | 'WEEKS' | 'MONTHS' | 'YEARS'

export type RecurringRow = {
  id: string
  type: RecurringType
  status: RecurringStatus
  name: string | null
  payee: string | null
  notes: string | null
  accountId: string
  destAccountId: string | null
  categoryId: string | null
  tripId: string | null
  tagId: string | null
  personId: string | null
  frequency: Frequency
  interval: number | null
  unit: RecurringUnit | null
  dayOfMonth: number | null
  nextDate: string
  /** Until its next date, or since when negative. */
  days: number
  /** How many it may come early or late. */
  marginDays: number
  /** How many occurrences are to be recorded by now, and whether the first should have come already. */
  due: number
  late: boolean
  /** What an occurrence is expected to come to for the owner, and in all; not known until there is one. */
  amountCents: number | null
  totalCents: number | null
  approximate: boolean
  /** What it comes to for the owner in a year, and a month's part of it, while it goes on. */
  yearlyCents: number | null
  monthlyCents: number | null
  payments: number
  /** How its occurrences of this month stand. */
  thisMonth: 'NONE' | 'PAID' | 'PENDING' | 'PARTIALLY_PAID'
  /** The dates after its next one: those due too, and some to come. */
  following: string[]
}

/** What the active expenses come to by the year, and a month's part of it. */
/** What goes on in a category, or of a type that has none, comes to a month. */
export type RecurringGroup = { type: RecurringType; categoryId: string | null; monthlyCents: number }

export type RecurringView = { monthlyCents: number; yearlyCents: number; groups: RecurringGroup[]; items: RecurringRow[] }

/** An occurrence of item `id`: recorded as `movementId`, or not yet, and then `due` when it should be. */
export type MonthEntry = { id: string; date: string; cents: number | null; movementId: string | null; due: boolean }

/** What was paid and received in a month (`YYYY-MM`) and what is still to be. The `entries` leave out the one each item with something due waits for first, which its row tells. */
export type RecurringMonth = { month: string; paidCents: number; dueCents: number; receivedCents: number; dueIncomeCents: number; categories: CategoryMonth[]; entries: MonthEntry[] }

/** What a category's recurring expenses came to in a month, and what they still will. */
export type CategoryMonth = { categoryId: string | null; paidCents: number; dueCents: number }

/** Payments in a row alike: at the same price, `changeCents` more than before, or else in the same `year`. */
export type PaymentStage = { priceCents: number | null; changeCents: number | null; year: number | null; totalCents: number; payments: { id: string; date: string; cents: number }[] }

/** Every payment of an item, the oldest first. */
export type Payments = { totalCents: number; stages: PaymentStage[] }

/** The form of a recurring item (core's TemplateFormState); as with a movement's, what is not named here goes back as it came. */
export type TemplateForm = {
  id: string | null
  type: Uppercase<RecurringType>
  amount: string
  /** Each time comes to something else, and the amount is only an estimate. */
  amountIsVariable: boolean
  refund: string
  suggestedRefund: number | null
  accountId: string | null
  destinationAccountId: string | null
  categoryId: string | null
  tripId: string | null
  tagId: string | null
  personId: string | null
  settlementDirection: SettlementForm['direction']
  settlementScope: SettlementForm['scope']
  name: string
  payee: string
  notes: string
  frequency: Frequency
  dayOfMonth: string
  /** From 0, a Monday. */
  weekday: number | null
  intervalCount: string
  customUnit: RecurringUnit
  nextDueDate: string
  dateFlex: string
  sharing: 'PERSONAL' | 'SHARED' | 'FOR_OTHER' | null
  splitEditor: SplitEditor | null
  sharingPersonId: string | null
  showOptional: boolean
}

/** With its first `dates` and, once it could be saved, what a year of it is. */
export type TemplateFormView = { form: TemplateForm; amountCents: number | null; shares: FormView['shares']; dates: string[]; yearlyCents: number | null }

/** The form that records an occurrence (core's ConfirmPromptState). */
export type OccurrenceForm = {
  templateId: string
  templateName: string
  accountName: string
  amount: string
  date: string
  settlementPersonName: string | null
  /** What each occurrence comes to when that does not change, which a different amount may replace. */
  fixedAmountCents: number | null
  updateAmount: boolean
  pendingCount: number
  dueDate: string
  type: TemplateForm['type']
}

/** The form and how what it says is divided; the owner has no `personId`. It was expected to come to `expectedCents`, an `average` of the last ones or what the item says. */
export type OccurrenceView = { form: OccurrenceForm; shares: { personId: string | null; cents: number }[]; expectedCents: number | null; average: boolean; lastCents: number | null; differenceCents: number | null }

/** Something the history repeats that could be followed. */
export type DetectedRow = {
  type: RecurringType
  name: string | null
  payee: string | null
  categoryId: string | null
  accountId: string
  frequency: Frequency
  occurrences: number
  amountCents: number | null
  totalCents: number | null
  approximate: boolean
  /** It corrects an item there is already, which came to `beforeCents`. */
  update: boolean
  beforeCents: number | null
  /** It has not come for a while. */
  ended: boolean
}

/** What this computer remembers about the app, and where its data is. */
export type SettingsView = {
  backupFolder: string | null
  backupOnClose: boolean
  lastBackupAt: string | null
  lastBackupDays: number | null
  /** There is none, or it is too old to count on. */
  backupDue: boolean
  /** The last one made on closing could not be written. */
  backupFailed: boolean
  databaseFile: string
  safetyCopy: string
  schemaVersion: number
  /** The backups in the folder, the newest first; none while it cannot be reached. */
  copies: BackupCopy[]
}
export type BackupCopy = { name: string; at: string; bytes: number }
/** How sync with the phone stands; without a [code] it is off. */
export type PhoneView = {
  code: string | null
  /** Why this computer cannot listen: another program has the port, or something else. */
  problem: 'PORT' | 'OTHER' | null
  /** The phone is there right now, in step. */
  connected: boolean
  lastAt: string | null
  /** With the window closed, from the tray. */
  keepListening: boolean
  /** Goes up each time the phone's changes are written here. */
  arrived: number
}
/** A backup ready to replace the data and when it was made, or what is wrong with it. */
export type Restore = { problem: Outcome['problem']; at: string | null }

/** In the app through its window, which knows where the service is; in a browser through Vite's proxy. */
async function ask<T>(path: string, body?: unknown): Promise<T> {
  if (isTauri()) return invoke<T>('api', { path, body })
  const response = await fetch(`/api/${path}`, body === undefined ? undefined : { method: 'POST', body: JSON.stringify(body) })
  if (!response.ok) throw new Error(`${path}: ${response.status} ${await response.text()}`)
  return response.json()
}

/** Every write is followed by reading the ledger again, so what shows is always what was saved. */
export const queryClient: QueryClient = new QueryClient({
  // A write here or on the phone reads it all again; by itself only the day changes, so going from page to page asks for nothing.
  defaultOptions: { queries: { staleTime: 5 * 60_000 } },
  // What fails may be the service itself, which only asking for how it started tells.
  queryCache: new QueryCache({ onError: (_, { queryKey }) => { if (queryKey[0] !== 'start') void askStart() } }),
  mutationCache: new MutationCache({
    onSuccess: () => queryClient.invalidateQueries(),
    onError: (error) => { console.error(error); toast.error(t.failure.save); void askStart() },
  }),
})

const askStart = () => queryClient.invalidateQueries({ queryKey: ['start'] })

/** Whether there is any data, or why it does not open. */
export type StartView = { state: 'READY' | 'FIRST' | 'NEWER' | 'BROKEN'; detail: string | null; databaseFile: string; copies: BackupCopy[] }
export const useStart = () => useQuery({ queryKey: ['start'], queryFn: () => ask<StartView>('start'), retry: false })
/** Starts the service anew, and reads everything again from it. */
export const restartService = async () => {
  if (isTauri()) await invoke('restart').catch(console.error)
  await queryClient.invalidateQueries()
}

export const useLedger = () => useQuery({ queryKey: ['ledger'], queryFn: () => ask<LedgerView>('ledger'), select: withLookups })

/** What some movements come to, together, by month (`YYYY-MM`) and by day. The last answer stands until the next one is here. */
export const useTotals = (ids: string[]) => useQuery({
  queryKey: ['totals', ids],
  queryFn: () => ask<{ all: Totals; months: Record<string, Totals>; days: Record<string, Totals> }>('movements/totals', { ids }),
  placeholderData: keepPreviousData,
})

/** What a new movement starts with; [personId] paid it for the owner. */
export type Starts = { accountId?: string; categoryId?: string; tagId?: string; tripId?: string; personId?: string }
/** The form of a movement to correct, or of a new one, which starts with what it says. Nothing is written until it is saved. */
export const openForm = (what: { id?: string } & Starts) => ask<FormView>('movements/form/open', what)
/** The form after an edit, with what follows from it. */
export const editForm = (before: MovementForm, after: MovementForm) => ask<FormView>('movements/form/edit', { before, after })

/** What only Inici tells. `account` is where the one it leads with comes from, each of the last days up to today, and where what is known takes it. */
export type HomeView = {
  account: {
    id: string
    /** Without what is recorded for later. */
    balanceCents: number
    past: number[]
    days: number
    ahead: AheadItem[]
    /** The next money to come in, and the least there will be before it; null when nothing takes it lower. */
    income: AheadItem | null
    lowest: { cents: number; date: string } | null
  } | null
  warnings: Warning[]
}
export type AheadItem = { date: string; name: string | null; cents: number | null; approximate: boolean; leftCents: number; templateId: string | null; movementId: string | null }
/** Told until it passes or it is put away by its `key`. `id` is the account or the category it is about. */
export type Warning = { key: string; kind: 'SHORT' | 'UNKNOWN' | 'LIMIT' | 'FIT' | 'PACE' | 'REVIEW' | 'BACKUP'; id: string | null; cents: number; date: string | null; uncertain: boolean }
export const useHome = (accountId: string | null) => useQuery({ queryKey: ['home', accountId], queryFn: () => ask<HomeView>('home', { accountId }), placeholderData: keepPreviousData })

export const useAccounts = () => useQuery({ queryKey: ['accounts'], queryFn: () => ask<AccountsView>('accounts') })
export const useStatement = (id: string) => useQuery({ queryKey: ['statement', id], queryFn: () => ask<Statement>('accounts/statement', { id }) })
/** What some of an account's movements come to in it, together and by month. */
export const useFlow = (id: string, ids: string[]) => useQuery({
  queryKey: ['flow', id, ids],
  queryFn: () => ask<{ all: Flow; months: Record<string, Flow> }>('accounts/flow', { id, ids }),
  placeholderData: keepPreviousData,
})

/** The form of an account to change, or of a new one; [color] is for one that has none yet. */
export const openAccount = (what: { id?: string; color: string }) => ask<AccountFormView>('accounts/form/open', what)
export const editAccount = (before: AccountForm, after: AccountForm) => ask<AccountFormView>('accounts/form/edit', { before, after })
/** What goes with an account: how many recurring items stop, and the goals that count on its money. */
export const askArchive = (id: string) => ask<{ recurring: number; goals: string[] }>('accounts/archive/ask', { id })
export const openRefund = (id: string) => ask<RefundView>('movements/refund/open', { id })
export const openContribution = (id: string) => ask<ContributionForm>('contributions/open', { id })

/** [month] is the one looked at. */
export const useCategories = (month: string) => useQuery({
  queryKey: ['categories', month], queryFn: () => ask<{ expense: CategorySection; income: CategorySection }>('categories', { month }), placeholderData: keepPreviousData,
})
export type MovementCents = { id: string; cents: number }
export type ActualKind = 'RECURRING' | 'VARIABLE' | 'TRIP' | 'ONE_OFF'
export type AnalysisMonth = { month: string; spentCents: number; incomeCents: number; savedCents: number; savedBasisPoints: number | null; worthCents: number; /** In the same month of the year compared with. */ beforeCents: number | null }
/** A category, those inside it in it, or a trip, or what has neither; [months] go with the ones drawn. */
export type AnalysisRow = {
  key: string
  categoryId: string | null
  tripId: string | null
  tripType: TripType | null
  name: string | null
  icon: string | null
  color: string | null
  cents: number
  shareBasisPoints: number
  beforeCents: number | null
  averageCents: number
  months: number[]
  concepts: ConceptRow[]
  /** Those inside it, and what is of itself beside theirs; empty when nothing parts it. */
  inside: AnalysisRow[]
}
export type AnalysisView = {
  firstMonth: string
  /** Not over yet, so what it is compared with is counted up to the same day. */
  running: boolean
  spentCents: number
  incomeCents: number
  /** Of all that was spent, when it is looked at by one account. */
  shareBasisPoints: number
  /** Null when there is nothing to compare with. */
  before: { months: number; spentCents: number; incomeCents: number } | null
  months: AnalysisMonth[]
  averageCents: number
  kinds: { kind: ActualKind; cents: number; beforeCents: number | null; averageCents: number; months: number[] }[]
  /** What of each kind went on each row. */
  flows: { kind: ActualKind; key: string; cents: number }[]
  rows: AnalysisRow[]
  income: AnalysisRow[]
  /** Added up day by day, or month by month in a year; [now] as far as it has gone. */
  pace: { steps: number; now: number[]; before: number[] | null }
  biggest: MovementCents[]
  biggestBasisPoints: number
  recurring: { templateId: string; movementId: string; cents: number }[]
  /** From Monday. */
  weekdays: number[]
  worthCents: number
  worthChangeCents: number
  accounts: { id: string; cents: number }[]
  yearSaved: number[]
  yearSavedBefore: number[] | null
}

/** What movements called the same came to in a category over a year; [name] is null for those called nothing. */
export type ConceptRow = { name: string | null; movements: number; cents: number }
/** What the most of a category goes on, or comes from, in the year of [month]. */
export const useConcepts = (id: string | null, income: boolean, month: string) => useQuery({
  queryKey: ['concepts', id, income, month.slice(0, 4)], queryFn: () => ask<ConceptRow[]>('categories/concepts', { id, income, month }), placeholderData: keepPreviousData,
})
/** The form of a category to change, or of a new one, for a use or inside another if it says which; [color] is for one that has none yet. */
export const openCategory = (what: { id?: string; parentId?: string; kind?: CategoryForm['kind']; color: string }) => ask<CategoryFormView>('categories/form/open', what)
export const editCategory = (before: CategoryForm, after: CategoryForm) => ask<CategoryFormView>('categories/form/edit', { before, after })
export const openLimit = (id: string) => ask<LimitForm>('categories/limit/open', { id })
/** What goes with a category, and how many inside it come out. */
export const askArchiveCategory = (id: string) => ask<{ recurring: number; budgets: number; inside: number }>('categories/archive/ask', { id })

export const useBudgetMonth = (month: string) => useQuery({ queryKey: ['budgets', month], queryFn: () => ask<BudgetMonth>('budgets/month', { month }), placeholderData: keepPreviousData })
export const useBudgetMonths = () => useQuery({ queryKey: ['budgets'], queryFn: () => ask<BudgetMonths>('budgets/months') })
/** The form of the plan there is, or of a first one. */
export const openPlan = () => ask<PlanFormView>('budgets/plan/open')
export const editPlan = (before: PlanForm, after: PlanForm) => ask<PlanFormView>('budgets/plan/edit', { before, after })

/** [period] is a month (`YYYY-MM`) or a year (`YYYY`), and [compare] another one, or `average` for a month. */
export type AnalysisInput = { period: string; compare: string | null; accountId: string | null }
/** With what was asked, because the last answer stands until the next one is here. */
export const useAnalysis = (input: AnalysisInput) => useQuery({ queryKey: ['analysis', input], queryFn: async () => ({ of: input, view: await ask<AnalysisView>('analysis', input) }), placeholderData: keepPreviousData })
/** What a figure of Anàlisi is made of: a row's, by its [key], or all that was spent. */
export type AnalysisMovementsInput = { period: string; accountId: string | null; key: string | null; income: boolean }
export const useAnalysisMovements = (input: AnalysisMovementsInput) => useQuery({ queryKey: ['analysis-movements', input], queryFn: () => ask<MovementCents[]>('analysis/movements', input) })

export const useTags = () => useQuery({ queryKey: ['tags'], queryFn: () => ask<TagsView>('tags') })
/** The form of a tag to change, or of a new one. */
export const openTag = (what: { id?: string }) => ask<TagForm>('tags/form/open', what)

export const useTrips = () => useQuery({ queryKey: ['trips'], queryFn: () => ask<TripsView>('trips') })
/** A trip day by day and by what it went on, or it without what is marked as extraordinary. */
export const useTrip = (id: string, withoutOneTime: boolean) => useQuery({
  queryKey: ['trip', id, withoutOneTime],
  queryFn: () => ask<TripDetail>('trips/detail', { id, withoutOneTime }),
  placeholderData: keepPreviousData,
})
/** The form of a trip to change, or of a new one. */
export const openTrip = (what: { id?: string }): Promise<TripForm> => ask<{ form: Omit<TripForm, 'budget'>; budget: string }>('trips/form/open', what).then(({ form, budget }) => ({ ...form, budget }))

export const usePeople = () => useQuery({ queryKey: ['people'], queryFn: () => ask<PeopleView>('people') })
/** What there is between a person and the owner, and how it came to be. */
export const usePerson = (id: string) => useQuery({ queryKey: ['person', id], queryFn: () => ask<PersonDetail>('people/detail', { id }) })
/** The last answer stands until the next one is here. */
export const useCover = (form: SettlementForm) => useQuery({ queryKey: ['cover', form.personId, form.id, form.amount, form.date, form.scope], queryFn: () => ask<Cover>('people/settlement/cover', form), placeholderData: keepPreviousData })
/** The form of a person to change, or of a new one. */
export const openPerson = (what: { id?: string }) => ask<PersonForm>('people/form/open', what)
export const openSettlement = (personId: string) => ask<SettlementView>('people/settlement/open', { id: personId })
/** The form of a settlement already made, to correct it. */
export const correctSettlement = (id: string) => ask<SettlementView>('people/settlement/correct', { id })

export const useGoals = () => useQuery({ queryKey: ['goals'], queryFn: () => ask<GoalsView>('goals') })
/** What a goal has held and where its money is. */
export const useGoal = (id: string) => useQuery({ queryKey: ['goal', id], queryFn: () => ask<GoalDetail>('goals/detail', { id }) })
/** The form of a goal to change, or of a new one. */
export const openGoal = (what: { id?: string }) => ask<GoalFormView>('goals/form/open', what)
/** Money already put aside, by [id], or new one for [goalId], given back when it is a [release]. */
export type AllocationStart = { id?: string; goalId?: string; release?: boolean }
export const openAllocation = (what: AllocationStart) => ask<AllocationFormView>('goals/allocation/open', what)

export const useRecurring = () => useQuery({ queryKey: ['recurring'], queryFn: () => ask<RecurringView>('recurring') })
export const useRecurringMonth = (month: string) => useQuery({ queryKey: ['recurring', month], queryFn: () => ask<RecurringMonth>('recurring/month', { month }), placeholderData: keepPreviousData })
export const askPayments = (id: string) => ask<Payments>('recurring/payments', { id })
export const usePayments = (id: string) => useQuery({ queryKey: ['payments', id], queryFn: () => askPayments(id) })
/** The form of a recurring item to change, or of a new one. */
export const openTemplate = (what: { id?: string }) => ask<TemplateFormView>('recurring/form/open', what)
export const editTemplate = (before: TemplateForm, after: TemplateForm) => ask<TemplateFormView>('recurring/form/edit', { before, after })
/** The form that records what is due of an item or, when nothing is, its next occurrence ahead of its date. */
export const openOccurrence = (id: string) => ask<OccurrenceView>('recurring/occurrence/open', { id })
export const editOccurrence = (_: OccurrenceForm, after: OccurrenceForm) => ask<OccurrenceView>('recurring/occurrence/edit', after)
/** Movements of no item that could be the occurrence an item waits for or, when `past`, payments it had before; one for each date it was expected on is suggested. */
export const askCandidates = (id: string, past: boolean) => ask<{ ids: string[]; suggestedIds: string[] }>(past ? 'recurring/past' : 'recurring/recorded', { id })
/** Looks through the history for what repeats. */
export const detectRecurring = () => ask<DetectedRow[]>('recurring/detect', {})

export const useSettings = () => useQuery({ queryKey: ['settings'], queryFn: () => ask<SettingsView>('settings') })
/** In Windows' explorer: where the backups go, or where the data is. */
export const openFolder = (backups: boolean) => ask('settings/folder', { backups }).catch(() => toast.error(t.failure.loadBody))
/** One picked in Windows' own window, opened at [folder]; null when it is closed without one. */
export const pickFolder = (folder: string) => ask<{ folder: string | null }>('settings/folder/pick', { folder }).then((picked) => picked.folder, () => { toast.error(t.failure.loadBody); return null })
/** Has the service check a backup, one of the folder's by its name or any other file; nothing is replaced until it is accepted. */
export const openRestore = async (file: File | string) => {
  if (typeof file === 'string') return ask<Restore>('settings/restore/open', { name: file })
  const content = await new Promise<string>((done, failed) => {
    const reader = new FileReader()
    reader.onload = () => done((reader.result as string).split(',')[1] ?? '')
    reader.onerror = () => failed(reader.error)
    reader.readAsDataURL(file)
  })
  return ask<Restore>('settings/restore/open', { name: file.name, modifiedMillis: file.lastModified, content })
}
export const discardRestore = () => ask('settings/restore/discard', {}).catch(() => {})

/** Asked again and again while sync is on: it is how the pages learn that the phone has changed something. */
export const usePhone = () => useQuery({ queryKey: ['phone'], queryFn: () => ask<PhoneView>('phone'), refetchInterval: ({ state }) => (state.data?.code ? 2000 : false) })
/** Reads every page again once the phone's changes are in. A form that is open keeps what is typed in it. */
export function useArrivals() {
  const arrived = usePhone().data?.arrived
  const seen = useRef(arrived)
  useEffect(() => {
    if (seen.current !== undefined && arrived !== seen.current) void queryClient.invalidateQueries()
    seen.current = arrived
  }, [arrived])
}

const useWrite = <Input, Answer = Outcome>(path: string) => useMutation({ mutationFn: (input: Input) => ask<Answer>(path, input) })

export const useChooseBackup = () => useWrite<{ folder: string; onClose: boolean }>('settings/backup')
export const useBackUp = () => useWrite<object, Pick<Outcome, 'problem'> & { file: string | null }>('settings/backup/now')
export const useNewCode = () => useWrite<object>('phone/code')
export const useStopSync = () => useWrite<object>('phone/stop')
export const useKeepListening = () => useWrite<{ on: boolean }>('phone/keep')
export const useOpenAgain = () => useWrite<object>('start/again')
/** The first account, and the names of the categories that come with it. */
export const useBegin = () => useWrite<{ name: string; startingBalance: string; color: string; categories: typeof t.start.categories }>('start/first')
export const useRestore = () => useWrite<object>('settings/restore')
export const useSaveMovement = () => useWrite<MovementForm>('movements/save')
export const useRefund = () => useWrite<RefundInput>('movements/refund')
export const useDuplicate = () => useWrite<{ id: string }>('movements/duplicate')
/** Puts movements under one category, trip, tag or account, or under none. */
export type FiledBy = 'CATEGORY' | 'TRIP' | 'TAG' | 'ACCOUNT'
export const useFile = () => useWrite<{ ids: string[]; by: FiledBy; to: string | null }>('movements/file')
export const useDeleteMovements = () => useWrite<{ ids: string[]; rewind?: boolean }>('movements/delete')
export const useSaveAccount = () => useWrite<AccountForm>('accounts/save')
export const useOrderAccounts = () => useWrite<{ ids: string[] }>('accounts/order')
export const useArchiveAccount = () => useWrite<{ id: string }>('accounts/archive')
export const useSaveCategory = () => useWrite<CategoryForm>('categories/save')
export const useArchiveCategory = () => useWrite<{ id: string }>('categories/archive')
export const useSaveLimit = () => useWrite<LimitForm>('categories/limit/save')
export const useRemoveLimit = () => useWrite<{ id: string }>('categories/limit/remove')
export const useSavePlan = () => useWrite<PlanForm>('budgets/plan/save')
export const useSaveTag = () => useWrite<TagForm>('tags/save')
export const useArchiveTag = () => useWrite<{ id: string }>('tags/archive')
export const useSaveTrip = () => useMutation({ mutationFn: ({ budget, ...form }: TripForm) => ask<Outcome>('trips/save', { form, budget }) })
/** With no amount, takes it away. */
export const useSaveTripBudget = () => useWrite<{ id: string; amount: string }>('trips/budget')
export const useArchiveTrip = () => useWrite<{ id: string }>('trips/archive')
export const useSavePerson = () => useWrite<PersonForm>('people/save')
export const useArchivePerson = () => useWrite<{ id: string }>('people/archive')
export const useSettle = () => useWrite<SettlementForm>('people/settlement/save')
export const useSaveGoal = () => useWrite<GoalForm>('goals/save')
export const useSetGoalStatus = () => useWrite<{ id: string; status: GoalStatus }>('goals/status')
/** [release] answers whether the money it still holds is given back; null until it has been asked. */
export const useCompleteGoal = () => useWrite<{ id: string; release: boolean | null }>('goals/complete')
export const useArchiveGoal = () => useWrite<{ id: string }>('goals/archive')
export const useSaveAllocation = () => useWrite<AllocationForm>('goals/allocation/save')
export const useArchiveAllocation = () => useWrite<{ id: string }>('goals/allocation/archive')
export const useSaveContribution = () => useWrite<ContributionForm>('contributions/save')
export const useSaveTemplate = () => useWrite<TemplateForm>('recurring/save')
export const useSetRecurringStatus = () => useWrite<{ id: string; status: RecurringStatus }>('recurring/status')
export const useArchiveRecurring = () => useWrite<{ id: string }>('recurring/archive')
export const useSaveOccurrence = () => useWrite<OccurrenceForm>('recurring/occurrence/save')
/** Passes over the next occurrence, or over every one due. */
export const useSkip = () => useWrite<{ id: string; all?: boolean }>('recurring/skip')
/** Makes movements payments of an item; `asNext` when it is the one it was waiting for. */
export const useLink = () => useWrite<{ id: string; movementIds: string[]; asNext?: boolean }>('recurring/link')
/** Follows some of what was last detected, by their place in it. */
export const useFollow = () => useWrite<{ picked: number[] }>('recurring/follow')
export const useUndo = () => useWrite<Record<string, never>>('undo')
export const useCreatePerson = () => useWrite<{ name: string }, { id: string }>('people/create')
export const useCreateCategory = () => useWrite<{ name: string; type: MovementForm['type']; icon: string | null; color: string }, { id: string }>('categories/create')
