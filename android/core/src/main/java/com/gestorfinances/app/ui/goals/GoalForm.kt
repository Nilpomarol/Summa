package com.gestorfinances.app.ui.goals

import com.gestorfinances.app.data.repository.AccountSummary
import com.gestorfinances.app.data.repository.GoalAllocation
import com.gestorfinances.app.data.repository.GoalAllocationDraft
import com.gestorfinances.app.data.repository.GoalDraft
import com.gestorfinances.app.data.repository.GoalFundingConflictException
import com.gestorfinances.app.data.repository.GoalRepository
import com.gestorfinances.app.data.repository.GoalSummary
import com.gestorfinances.app.data.repository.NegativeGoalAllocationException
import com.gestorfinances.app.data.repository.OverAllocationWarning
import com.gestorfinances.app.domain.rules.GoalFundingMode
import com.gestorfinances.app.ui.common.formatEuroInput
import com.gestorfinances.app.ui.common.parseEuroCents
import java.time.LocalDate
import java.util.UUID
import kotlin.math.abs
import kotlinx.serialization.Serializable

/** What keeps a goal, or money put aside for it, from being saved; the interface words it. */
enum class GoalProblem { GOAL_NAME_REQUIRED, GOAL_TARGET_POSITIVE, GOAL_ACCOUNT_REQUIRED, GOAL_FUNDING_CONFLICT, ALLOCATION_AMOUNT, ALLOCATION_DATE, RELEASE_TOO_LARGE }

enum class GoalFormField { NAME, TARGET, ACCOUNT }

@Serializable
data class GoalFormState(
    val id: String? = null,
    val name: String = "",
    val target: String = "",
    val targetDate: String = "",
    val accountId: String? = null,
    val fundingMode: GoalFundingMode = GoalFundingMode.ALLOCATIONS,
    val icon: String = "",
    val color: String = "",
    val notes: String = "",
    val today: String = "",
    val showOptional: Boolean = false,
    val isSaving: Boolean = false,
    val problem: GoalProblem? = null,
    val errorField: GoalFormField? = null,
    val errorMessage: String? = null,
)

fun GoalSummary.toFormState(): GoalFormState =
    GoalFormState(
        id = id,
        name = name,
        target = formatEuroInput(targetAmountCents),
        targetDate = targetDate.orEmpty(),
        accountId = accountId,
        fundingMode = fundingMode,
        icon = icon.orEmpty(),
        color = color.orEmpty(),
        notes = notes.orEmpty(),
    )

sealed interface GoalSave {
    data class Invalid(val problem: GoalProblem, val field: GoalFormField) : GoalSave
    data class Ready(val draft: GoalDraft) : GoalSave
}

fun GoalFormState.check(): GoalSave {
    val cents = parseEuroCents(target, allowNegative = false)
    return when {
        name.isBlank() -> GoalSave.Invalid(GoalProblem.GOAL_NAME_REQUIRED, GoalFormField.NAME)
        cents == null || cents <= 0L -> GoalSave.Invalid(GoalProblem.GOAL_TARGET_POSITIVE, GoalFormField.TARGET)
        fundingMode == GoalFundingMode.DEDICATED_ACCOUNT && accountId == null -> GoalSave.Invalid(GoalProblem.GOAL_ACCOUNT_REQUIRED, GoalFormField.ACCOUNT)
        else -> GoalSave.Ready(
            GoalDraft(
                id = id ?: UUID.randomUUID().toString(),
                name = name.trim(),
                targetAmountCents = cents,
                targetDate = targetDate.ifBlank { null },
                accountId = accountId,
                fundingMode = fundingMode,
                icon = icon.ifBlank { null },
                color = color.ifBlank { null },
                notes = notes.ifBlank { null },
            ),
        )
    }
}

/** Creates or corrects the goal; says what is wrong when its account is already spoken for. */
fun GoalRepository.save(form: GoalFormState, draft: GoalDraft, at: String): GoalProblem? =
    refused { if (form.id == null) create(draft, createdAt = at) else update(draft, updatedAt = at) }

enum class AllocationFormField { ACCOUNT, AMOUNT, DATE }

/** Money put aside for a goal in an account, or given back when it is a [release]. */
@Serializable
data class AllocationFormState(
    val id: String? = null,
    val goalId: String,
    val accountId: String? = null,
    val date: String = "",
    val amount: String = "",
    val notes: String = "",
    val problem: GoalProblem? = null,
    val errorField: AllocationFormField? = null,
    val errorMessage: String? = null,
    val overAllocation: OverAllocationWarning? = null,
    val release: Boolean = false,
    val isSaving: Boolean = false,
)

/** Starts where the goal usually puts money aside, or where it has some to give back. [dedicated] accounts hold nothing aside. */
fun GoalSummary.newAllocation(release: Boolean, accounts: List<AccountSummary>, dedicated: Set<String>, reservations: Map<String, Long>, today: LocalDate): AllocationFormState =
    AllocationFormState(
        goalId = id,
        release = release,
        accountId = if (release) reservations.entries.firstOrNull { it.value > 0L }?.key else accountId ?: accounts.firstOrNull { it.id !in dedicated }?.id,
        date = today.toString(),
    )

fun GoalAllocation.toFormState(): AllocationFormState =
    AllocationFormState(
        id = id,
        goalId = goalId,
        accountId = accountId,
        date = date,
        amount = formatEuroInput(abs(amountCents)),
        release = amountCents < 0,
        notes = notes.orEmpty(),
    )

sealed interface AllocationSave {
    data class Invalid(val problem: GoalProblem, val field: AllocationFormField) : AllocationSave
    data class Ready(val draft: GoalAllocationDraft) : AllocationSave
}

fun AllocationFormState.check(): AllocationSave {
    val cents = parseEuroCents(amount, allowNegative = false)
    return when {
        accountId == null -> AllocationSave.Invalid(GoalProblem.GOAL_ACCOUNT_REQUIRED, AllocationFormField.ACCOUNT)
        cents == null || cents == 0L -> AllocationSave.Invalid(GoalProblem.ALLOCATION_AMOUNT, AllocationFormField.AMOUNT)
        date.isBlank() -> AllocationSave.Invalid(GoalProblem.ALLOCATION_DATE, AllocationFormField.DATE)
        else -> AllocationSave.Ready(
            GoalAllocationDraft(
                id = id ?: UUID.randomUUID().toString(),
                goalId = goalId,
                accountId = accountId,
                date = date,
                amountCents = if (release) -cents else cents,
                notes = notes.ifBlank { null },
            ),
        )
    }
}

/** Puts the money aside or gives it back, or corrects when it was; says what is wrong when the goal has less than that, or the account is spoken for. */
fun GoalRepository.save(form: AllocationFormState, draft: GoalAllocationDraft, at: String): GoalProblem? =
    refused { if (form.id == null) allocate(draft, createdAt = at) else updateAllocation(draft, updatedAt = at) }

/** Takes out money put aside, or given back, as if it had not been; says what is wrong when what came after needs it. */
fun GoalRepository.removeAllocation(id: String, at: String): GoalProblem? = refused { archiveAllocation(id, archivedAt = at) }

private fun refused(write: () -> Unit): GoalProblem? = try {
    write()
    null
} catch (_: NegativeGoalAllocationException) {
    GoalProblem.RELEASE_TOO_LARGE
} catch (_: GoalFundingConflictException) {
    GoalProblem.GOAL_FUNDING_CONFLICT
}
