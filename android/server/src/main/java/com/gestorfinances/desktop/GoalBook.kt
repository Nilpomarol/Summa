package com.gestorfinances.desktop

import com.gestorfinances.app.data.db.GestorDatabase
import com.gestorfinances.app.data.repository.AccountOwnershipKind
import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.AccountSummary
import com.gestorfinances.app.data.repository.AnalysisRepository
import com.gestorfinances.app.data.repository.GoalAllocation
import com.gestorfinances.app.data.repository.GoalRepository
import com.gestorfinances.app.data.repository.GoalStatus
import com.gestorfinances.app.data.repository.GoalSummary
import com.gestorfinances.app.domain.rules.GoalFundingMode
import com.gestorfinances.app.ui.goals.AllocationFormState
import com.gestorfinances.app.ui.goals.AllocationSave
import com.gestorfinances.app.ui.goals.GoalFormState
import com.gestorfinances.app.ui.goals.GoalProblem
import com.gestorfinances.app.ui.goals.GoalSave
import com.gestorfinances.app.ui.goals.check
import com.gestorfinances.app.ui.goals.newAllocation
import com.gestorfinances.app.ui.goals.removeAllocation
import com.gestorfinances.app.ui.goals.save
import com.gestorfinances.app.ui.goals.toFormState
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.serialization.Serializable

// What crosses to the interface, which mirrors these in desktop/src/data/api.ts.

@Serializable
data class GoalRow(
    val id: String,
    val name: String,
    val icon: String?,
    val color: String?,
    val status: GoalStatus,
    val notes: String?,
    /** All that its account holds counts for it, instead of what is put aside. */
    val dedicated: Boolean,
    /** Where its money is. */
    val accountIds: List<String>,
    val targetCents: Long,
    val savedCents: Long,
    val remainingCents: Long,
    /** How far it is, in basis points. */
    val progressBasisPoints: Long,
    val targetDate: String?,
    val reached: Boolean,
    /** Its date has passed and it was not reached. */
    val overdue: Boolean,
    /** What it takes each month, this one included, to be there by its date. */
    val monthlyCents: Long?,
    val months: Int?,
)

/** An account with money put aside in it, and for which goals. [freeCents] is negative when it holds less than that. */
@Serializable
data class ReservingAccount(val id: String, val freeCents: Long, val goals: List<HeldFor>)

@Serializable
data class HeldFor(val goalId: String, val cents: Long)

/** What the active goals come to; [monthlyCents] is what all those with a date take each month. */
@Serializable
data class GoalsView(
    val savedCents: Long,
    val targetCents: Long,
    val monthlyCents: Long,
    val goals: List<GoalRow>,
    val accounts: List<ReservingAccount>,
)

/** [heldCents] is what the goal held after it, unless they do not add up to what it holds. */
@Serializable
data class AllocationRow(val id: String, val accountId: String, val accountName: String, val date: String, val notes: String?, val amountCents: Long, val heldCents: Long?)

/** What the goal holds in an account; [missingCents] is what the account lacks to cover all that is put aside in it. */
@Serializable
data class HeldIn(val accountId: String, val cents: Long, val missingCents: Long)

@Serializable
data class GoalDetail(val history: List<BalancePoint>?, val allocations: List<AllocationRow>, val accounts: List<HeldIn>)

/** [takenAccountIds] are dedicated to another goal. */
@Serializable
data class GoalFormView(val form: GoalFormState, val takenAccountIds: List<String>)

/** What can still be put aside in an account, and what the goal can give back from it, the money being corrected left out. */
@Serializable
data class AllocationAccount(val id: String, val freeCents: Long, val heldCents: Long)

@Serializable
data class AllocationFormView(val form: AllocationFormState, val accounts: List<AllocationAccount>)

/** Money already put aside, by [id], or new one for [goalId], given back when it is a [release]. */
@Serializable
data class AllocationInput(val id: String? = null, val goalId: String? = null, val release: Boolean = false)

@Serializable
data class GoalStatusInput(val id: String, val status: GoalStatus)

/** [release] answers whether the money it still holds is given back; null until it has been asked. */
@Serializable
data class CompleteInput(val id: String, val release: Boolean? = null)

/** What the interface asks about goals, answered by the rules of `:core`. [undoing] is the ledger's. */
class GoalBook(database: GestorDatabase, private val undoing: ArrayDeque<() -> Unit>) {
    private val goals = GoalRepository(database.goalsQueries, database.analysisQueries)
    private val accounts = AccountRepository(database.accountsQueries, database.sharedAccountsQueries)
    private val analysis = AnalysisRepository(database.analysisQueries, database.analysisInsightsQueries)

    fun view(): GoalsView {
        val all = goals.listActive()
        val active = all.filter { it.status == GoalStatus.ACTIVE }
        val rows = all.map { it.toRow() }
        return GoalsView(
            savedCents = active.sumOf { it.savedCents },
            targetCents = active.sumOf { it.targetAmountCents },
            monthlyCents = rows.filter { it.status == GoalStatus.ACTIVE }.sumOf { it.monthlyCents ?: 0L },
            goals = rows,
            accounts = goals.accountAllocations().filter { it.allocatedCents != 0L }.map { account ->
                ReservingAccount(account.accountId, account.unallocatedCents, goals.accountGoalReservations(account.accountId).filter { it.reservedCents > 0L }.map { HeldFor(it.goalId, it.reservedCents) })
            },
        )
    }

    private fun GoalSummary.toRow(): GoalRow {
        val progress = progress(LocalDate.now())
        val dedicated = fundingMode == GoalFundingMode.DEDICATED_ACCOUNT
        return GoalRow(
            id = id,
            name = name,
            icon = icon,
            color = color,
            status = status,
            notes = notes,
            dedicated = dedicated,
            accountIds = if (dedicated) listOfNotNull(accountId) else goals.accountReservations(id).filterValues { it > 0L }.keys.toList(),
            targetCents = targetAmountCents,
            savedCents = savedCents,
            remainingCents = remainingCents,
            progressBasisPoints = savedCents.partOf(targetAmountCents),
            targetDate = targetDate,
            reached = progress.reached,
            overdue = progress.overdue,
            monthlyCents = progress.monthlyPaceCents.takeIf { !progress.reached && !progress.overdue },
            months = progress.monthsRemaining.takeIf { !progress.reached && !progress.overdue },
        )
    }

    fun detail(id: String): GoalDetail {
        val goal = stored(id)
        val allocations = goals.allocations(id).sortedWith(compareByDescending<GoalAllocation> { it.date }.thenByDescending { it.createdAt })
        var held = goal.savedCents.takeIf { saved -> saved == allocations.sumOf { it.amountCents } }
        val free = goals.accountAllocations().associate { it.accountId to it.unallocatedCents }
        return GoalDetail(
            history = historyOf(goal, allocations),
            allocations = allocations.map { AllocationRow(it.id, it.accountId, it.accountName, it.date, it.notes, it.amountCents, held).also { row -> held = held?.minus(row.amountCents) } },
            accounts = goals.accountReservations(id).filterValues { it != 0L }.map { (account, cents) -> HeldIn(account, cents, (-(free[account] ?: 0L)).coerceAtLeast(0L)) },
        )
    }

    private fun months() = YearMonth.now().let { lastMonths(it) + it }

    /** What it held at the end of each month. A shared account's is not known, since the owner's part of it is only what it is today. */
    private fun historyOf(goal: GoalSummary, allocations: List<GoalAllocation>): List<BalancePoint>? {
        if (goal.fundingMode == GoalFundingMode.ALLOCATIONS) {
            return months().map { month -> BalancePoint(month.toString(), allocations.filter { it.date <= month.atEndOfMonth().toString() }.sumOf { it.amountCents }) }
        }
        val account: AccountSummary = goal.accountId?.let(accounts::getActive) ?: return null
        return analysis.balancesOf(account).takeIf { account.ownershipKind != AccountOwnershipKind.SHARED }
    }

    /** The form of the goal, or of a new one. */
    fun open(id: String?): GoalFormView = GoalFormView(
        form = id?.let { stored(it).toFormState() } ?: GoalFormState(),
        takenAccountIds = goals.dedicatedAccountIds(excludingGoalId = id).toList(),
    )

    fun save(form: GoalFormState): Outcome = when (val save = form.check()) {
        is GoalSave.Invalid -> Outcome(problem = save.problem.name, field = save.field.name)
        is GoalSave.Ready -> goals.save(form, save.draft, now())?.told() ?: Outcome()
    }

    fun setStatus(input: GoalStatusInput) {
        stored(input.id)
        goals.setStatus(input.id, input.status, updatedAt = now())
    }

    /** Money still put aside is usually spent on what it was for, so whether to give it back is asked first. */
    fun complete(input: CompleteInput): Outcome {
        val holds = stored(input.id).fundingMode == GoalFundingMode.ALLOCATIONS && goals.accountReservations(input.id).values.any { it > 0L }
        if (holds && input.release == null) return Outcome(question = "STILL_HOLDS")
        goals.complete(input.id, releaseOn = LocalDate.now().toString().takeIf { holds && input.release == true }, updatedAt = now())
        return Outcome()
    }

    fun archive(id: String) {
        stored(id)
        val at = now()
        goals.archive(id, archivedAt = at)
        undoing.addLast { goals.restore(id, deletedAt = at, restoredAt = now()) }
    }

    fun openAllocation(input: AllocationInput): AllocationFormView {
        val known = input.id?.let(::storedAllocation)
        val goal = stored(requireNotNull(known?.goalId ?: input.goalId) { "It is for no goal." })
        val taken = goals.dedicatedAccountIds()
        val held = goals.accountReservations(goal.id)
        val all = accounts.listActive()
        val free = goals.accountAllocations().associate { it.accountId to it.unallocatedCents }
        return AllocationFormView(
            form = known?.toFormState() ?: goal.newAllocation(input.release, all, taken, held, LocalDate.now()),
            accounts = all.filter { it.id !in taken }.map {
                val corrected = known?.takeIf { allocation -> allocation.accountId == it.id }?.amountCents ?: 0L
                AllocationAccount(it.id, (free[it.id] ?: 0L) + corrected, (held[it.id] ?: 0L) - corrected)
            },
        )
    }

    fun save(form: AllocationFormState): Outcome = when (val save = form.check()) {
        is AllocationSave.Invalid -> Outcome(problem = save.problem.name, field = save.field.name)
        is AllocationSave.Ready -> goals.save(form, save.draft, now())?.told() ?: Outcome()
    }

    fun archiveAllocation(id: String): Outcome {
        val at = now()
        // Money given back since needs it to have been there.
        goals.removeAllocation(id, at)?.let { return Outcome(problem = "ALLOCATION_NEEDED") }
        undoing.addLast { goals.restoreAllocation(id, deletedAt = at, restoredAt = now()) }
        return Outcome()
    }

    private fun GoalProblem.told() = Outcome(problem = name, field = if (this == GoalProblem.RELEASE_TOO_LARGE) "AMOUNT" else "ACCOUNT")

    private fun storedAllocation(id: String): GoalAllocation = requireNotNull(goals.allocation(id)) { "No such money put aside." }

    private fun stored(id: String): GoalSummary = requireNotNull(goals.get(id)?.takeIf { it.archivedAt == null }) { "No such goal." }
}
