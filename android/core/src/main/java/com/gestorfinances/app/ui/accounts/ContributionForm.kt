package com.gestorfinances.app.ui.accounts

import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.ContributionDirection
import com.gestorfinances.app.data.repository.ContributionDraft
import com.gestorfinances.app.data.repository.SplitParticipantKind
import com.gestorfinances.app.ui.common.formatEuroInput
import com.gestorfinances.app.ui.common.parseEuroCents
import com.gestorfinances.app.ui.movements.MovementFormField
import com.gestorfinances.app.ui.movements.MovementProblem
import java.time.LocalDate
import java.util.UUID
import kotlinx.serialization.Serializable

/** Money a member puts into a shared account, or takes out of it. */
@Serializable
data class ContributionFormState(
    val sharedAccountId: String,
    /** The contribution being corrected, or null for a new one. */
    val id: String? = null,
    val direction: ContributionDirection = ContributionDirection.IN,
    val amount: String = "",
    val date: String,
    /** The member, or null for the owner. */
    val personId: String? = null,
    /** The owner's account at the other side, or null when it is none of theirs. */
    val sourceAccountId: String? = null,
    val name: String = "",
    val notes: String = "",
    val problem: MovementProblem? = null,
    val errorMessage: String? = null,
)

fun ContributionDraft.toFormState(): ContributionFormState =
    ContributionFormState(
        sharedAccountId = sharedAccountId,
        id = id,
        direction = direction,
        amount = formatEuroInput(amountCents),
        date = date,
        personId = personId,
        sourceAccountId = sourceAccountId,
        name = name.orEmpty(),
        notes = notes.orEmpty(),
    )

sealed interface ContributionSave {
    data class Invalid(val problem: MovementProblem, val field: MovementFormField) : ContributionSave
    data class Ready(val draft: ContributionDraft) : ContributionSave
}

fun ContributionFormState.check(): ContributionSave {
    val cents = parseEuroCents(amount, allowNegative = false)
    return when {
        cents == null || cents <= 0 -> ContributionSave.Invalid(MovementProblem.AMOUNT_POSITIVE, MovementFormField.AMOUNT)
        runCatching { LocalDate.parse(date) }.isFailure -> ContributionSave.Invalid(MovementProblem.DATE_INVALID, MovementFormField.DATE)
        sourceAccountId == sharedAccountId -> ContributionSave.Invalid(MovementProblem.TRANSFER_SAME_ACCOUNT, MovementFormField.ACCOUNT)
        else -> ContributionSave.Ready(
            ContributionDraft(
                id = id ?: UUID.randomUUID().toString(),
                sharedAccountId = sharedAccountId,
                direction = direction,
                contributorKind = if (personId == null) SplitParticipantKind.USER else SplitParticipantKind.PERSON,
                personId = personId,
                sourceAccountId = sourceAccountId.takeIf { personId == null },
                amountCents = cents,
                date = date,
                name = name.trim().ifEmpty { null },
                notes = notes.trim().ifEmpty { null },
            ),
        )
    }
}

/** Records what [form] checked to, or corrects the contribution it was opened from. */
fun AccountRepository.save(form: ContributionFormState, draft: ContributionDraft, at: String) =
    if (form.id == null) createContribution(draft, createdAt = at) else updateContribution(draft, updatedAt = at)
