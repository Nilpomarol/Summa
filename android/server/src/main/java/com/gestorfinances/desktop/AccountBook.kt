package com.gestorfinances.desktop

import com.gestorfinances.app.data.db.GestorDatabase
import com.gestorfinances.app.data.repository.AccountLedgerEntry
import com.gestorfinances.app.data.repository.AccountOwnershipKind
import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.AccountSummary
import com.gestorfinances.app.data.repository.AnalysisBucket
import com.gestorfinances.app.data.repository.AnalysisRepository
import com.gestorfinances.app.data.repository.ContributionDirection
import com.gestorfinances.app.data.repository.GoalRepository
import com.gestorfinances.app.data.repository.MovementRepository
import com.gestorfinances.app.data.repository.PersonRepository
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.ui.accounts.AccountArchiving
import com.gestorfinances.app.ui.accounts.AccountFormState
import com.gestorfinances.app.ui.accounts.AccountSave
import com.gestorfinances.app.ui.accounts.ContributionFormState
import com.gestorfinances.app.ui.accounts.ContributionSave
import com.gestorfinances.app.ui.accounts.basisPointTotal
import com.gestorfinances.app.ui.accounts.check
import com.gestorfinances.app.ui.accounts.edited
import com.gestorfinances.app.ui.accounts.newAccountForm
import com.gestorfinances.app.ui.accounts.save
import com.gestorfinances.app.ui.accounts.toFormState
import com.gestorfinances.app.ui.common.parseEuroCents
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlinx.serialization.Serializable

// What crosses to the interface, which mirrors these in desktop/src/data/api.ts.

/** [history] is net worth at the end of each of the last twelve months, oldest first, and now. */
@Serializable
data class AccountsView(val accounts: List<AccountRow>, val netWorthCents: Long, val monthChangeCents: Long, val history: List<BalancePoint>)

/** What there was at the end of [month] (`YYYY-MM`), or there is now when it is this one. */
@Serializable
data class BalancePoint(val month: String, val cents: Long)

@Serializable
data class AccountRow(
    val id: String,
    val name: String,
    val type: String,
    val icon: String?,
    val color: String?,
    val shared: Boolean,
    /** The one a new movement starts in, always listed first. */
    val default: Boolean,
    val balanceCents: Long,
    /** The owner's part of it, which is what counts as theirs. */
    val ownerCents: Long,
    /** How much of what the owner holds is here; an account in the red holds none of it. */
    val worthBasisPoints: Long,
    /** Under the balance it was set to warn at. */
    val low: Boolean,
    /** Kept for goals, and what that leaves; null when no goal has anything here. */
    val reservedCents: Long?,
    val freeCents: Long?,
    /** What came in less what went out this month. */
    val monthCents: Long,
    /** The last day anything moved in it, up to today. */
    val lastDate: String?,
)

/** One account's page, beside its [AccountRow]. */
@Serializable
data class StatementView(
    val history: List<BalancePoint>,
    val members: List<MemberItem>,
    val goals: List<GoalItem>,
    /** Newest first. */
    val entries: List<StatementEntry>,
)

/** [name] is null for the owner. */
@Serializable
data class MemberItem(val name: String?, val ownershipBasisPoints: Long, val expenseBasisPoints: Long)

/** A goal with money in the account: all of it when [dedicated]. */
@Serializable
data class GoalItem(val id: String, val name: String, val icon: String?, val color: String?, val dedicated: Boolean, val reservedCents: Long)

/** What the movement [id] did to the account. */
@Serializable
data class StatementEntry(
    val id: String,
    val deltaCents: Long,
    /** What it left; null in an account whose movements do not add up to its balance, where it would mislead. */
    val balanceCents: Long?,
    /** The owner's part, when it is not the whole of it. */
    val ownCents: Long?,
)

@Serializable
data class FlowInput(val id: String, val ids: List<String>)

/** What entered an account and what left it, both positive. */
@Serializable
data class Flow(val inCents: Long, val outCents: Long, val netCents: Long)

@Serializable
data class FlowView(val all: Flow, val months: Map<String, Flow>)

/** The account to change, or none for a new one; [color] is for one that has none yet. */
@Serializable
data class AccountOpenInput(val id: String? = null, val color: String)

@Serializable
data class AccountEditInput(val before: AccountFormState, val after: AccountFormState)

/** The form with what its percentages come to: null when one cannot be read. */
@Serializable
data class AccountFormView(
    val form: AccountFormState,
    val ownershipBasisPoints: Long?,
    val expenseBasisPoints: Long?,
    /** The owner's own percentage, and the balance it is a share of. */
    val ownerBasisPoints: Long?,
    val balanceCents: Long?,
)

/** What going takes with it, told before it is confirmed. */
@Serializable
data class ArchiveView(val recurring: Int, val goals: List<String>)

@Serializable
data class OrderInput(val ids: List<String>)

/** What the interface asks about accounts, answered by the rules of `:core`. [undoing] is the ledger's: what was done last goes first, whatever it was. */
class AccountBook(database: GestorDatabase, private val undoing: ArrayDeque<() -> Unit>) {
    private val accounts = AccountRepository(database.accountsQueries, database.sharedAccountsQueries)
    private val movements = MovementRepository(database.movementsQueries, database.splitsQueries)
    private val people = PersonRepository(database.peopleQueries)
    private val goals = GoalRepository(database.goalsQueries, database.analysisQueries)
    private val analysis = AnalysisRepository(database.analysisQueries, database.analysisInsightsQueries)
    private val archiving = AccountArchiving(accounts, movements, TemplateRepository(database.templatesQueries), goals)

    fun view(): AccountsView {
        val all = accounts.listActive()
        val allocations = goals.accountAllocations().associateBy { it.accountId }
        val today = LocalDate.now()
        val month = YearMonth.from(today)
        val thisMonth = analysis.accountFlowOverTime(month.atDay(1).toString(), month.plusMonths(1).atDay(1).toString(), AnalysisBucket.MONTH)
            .groupBy { it.accountId }
        val days = analysis.accountFlowOverTime(EVER, today.plusDays(1).toString(), AnalysisBucket.DAY).groupBy { it.accountId }
        val held = all.sumOf { it.ownerValueCents.coerceAtLeast(0L) }
        val netWorth = all.sumOf { it.ownerValueCents }
        val ends = lastMonths(month)
        val values = analysis.valueAtMonthEnds(ends.first(), ends.last())
        val past = ends.map { BalancePoint(it.toString(), values[it].orEmpty().values.sum()) }
        return AccountsView(
            accounts = all.map { account ->
                val reserved = allocations[account.id]?.takeIf { it.allocatedCents != 0L }
                AccountRow(
                    id = account.id,
                    name = account.name,
                    type = account.type.name,
                    icon = account.icon,
                    color = account.color,
                    shared = account.ownershipKind == AccountOwnershipKind.SHARED,
                    default = account.isDefault,
                    balanceCents = account.currentBalanceCents,
                    ownerCents = account.ownerValueCents,
                    worthBasisPoints = if (held > 0L) account.ownerValueCents.coerceAtLeast(0L) * 10_000L / held else 0L,
                    low = account.lowBalanceThresholdCents?.let { account.currentBalanceCents < it } ?: false,
                    reservedCents = reserved?.allocatedCents,
                    freeCents = reserved?.unallocatedCents,
                    monthCents = thisMonth[account.id].orEmpty().sumOf { it.deltaCents },
                    lastDate = days[account.id]?.maxOf { it.bucket },
                )
            },
            netWorthCents = netWorth,
            monthChangeCents = netWorth - past.last().cents,
            history = past + BalancePoint(month.toString(), netWorth),
        )
    }

    fun statement(id: String): StatementView {
        val account = stored(id)
        val entries = entriesOf(id)
        return StatementView(
            history = analysis.balancesOf(account),
            members = account.members.map { MemberItem(it.personName, it.ownershipBasisPoints, it.defaultExpenseBasisPoints) },
            goals = goals.accountGoalReservations(id).map { GoalItem(it.goalId, it.name, it.icon, it.color, it.dedicated, it.reservedCents) },
            entries = entries.withBalances(account),
        )
    }

    /** What some of an account's movements come to in it, together and by month (`YYYY-MM`). */
    fun flow(input: FlowInput): FlowView {
        val ids = input.ids.toSet()
        val counted = entriesOf(input.id).filter { it.movement.id in ids }
        return FlowView(counted.flow(), counted.groupBy { it.movement.date.take(7) }.mapValues { it.value.flow() })
    }

    private fun entriesOf(id: String): List<AccountLedgerEntry> =
        movements.listActiveForAccount(id).sortedWith(compareByDescending<AccountLedgerEntry> { it.movement.date }.thenByDescending { it.movement.createdAt })

    fun open(input: AccountOpenInput): AccountFormView {
        val known = people.listActive()
        return viewOf(input.id?.let { stored(it).toFormState(known, input.color) } ?: newAccountForm(accounts.listActive(), known, input.color))
    }

    /** The form after an edit, with what follows from it for its members. */
    fun edit(input: AccountEditInput): AccountFormView = viewOf(input.before.edited(input.after))

    private fun viewOf(form: AccountFormState) = AccountFormView(
        form = form,
        ownershipBasisPoints = form.members.basisPointTotal { it.ownershipPercent },
        expenseBasisPoints = form.members.basisPointTotal { it.defaultExpensePercent },
        ownerBasisPoints = form.members.filter { it.personId == null }.basisPointTotal { it.ownershipPercent },
        balanceCents = form.currentBalanceCents ?: parseEuroCents(form.startingBalance, allowNegative = true),
    )

    fun save(form: AccountFormState): Outcome = when (val save = form.check()) {
        is AccountSave.Invalid -> save.told()
        is AccountSave.Ready -> accounts.save(form, save.draft, now())?.told() ?: Outcome()
    }

    private fun AccountSave.Invalid.told() = Outcome(problem = problem.name, field = field.name)

    /** Every account there is, in the order they are to be listed. */
    fun reorder(input: OrderInput) {
        require(input.ids.toSet() == accounts.listActive().map { it.id }.toSet()) { "These are not the accounts there are." }
        accounts.reorder(input.ids, now())
    }

    fun archiveCandidate(id: String): ArchiveView =
        archiving.candidate(stored(id)).let { ArchiveView(it.activeTemplateCount, it.goalNames) }

    fun archive(id: String) {
        val gone = archiving.archive(stored(id))
        undoing.addLast { archiving.undo(gone) }
    }

    fun openContribution(id: String): ContributionFormState =
        requireNotNull(accounts.getContribution(id)) { "No such contribution." }.toFormState()

    fun save(form: ContributionFormState): Outcome = when (val save = form.check()) {
        is ContributionSave.Invalid -> Outcome(problem = save.problem.name, field = save.field.name)
        is ContributionSave.Ready -> Outcome().also { accounts.save(form, save.draft, now()) }
    }

    private fun stored(id: String): AccountSummary = requireNotNull(accounts.getActive(id)) { "No such account." }
}

internal const val EVER = "0001-01-01"

internal fun now() = Instant.now().toString()

/** The twelve before [month], oldest first. */
internal fun lastMonths(month: YearMonth) = (12L downTo 1L).map(month::minusMonths)

private fun List<AccountLedgerEntry>.flow(): Flow {
    val entered = sumOf { it.deltaCents.coerceAtLeast(0L) }
    val left = -sumOf { it.deltaCents.coerceAtMost(0L) }
    return Flow(entered, left, entered - left)
}

/** Newest first, counted back from the account's canonical balance when the whole ledger adds up to it. */
private fun List<AccountLedgerEntry>.withBalances(account: AccountSummary): List<StatementEntry> {
    val reconciles = account.startingBalanceCents + sumOf { it.deltaCents } == account.currentBalanceCents
    var balance = account.currentBalanceCents
    return map { (movement, delta) ->
        StatementEntry(
            id = movement.id,
            deltaCents = delta,
            balanceCents = balance.takeIf { reconciles },
            ownCents = movement.userShareCents.takeIf { movement.isShared && it != abs(delta) },
        ).also { balance -= delta }
    }
}
