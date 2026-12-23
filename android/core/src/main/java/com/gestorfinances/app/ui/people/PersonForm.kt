package com.gestorfinances.app.ui.people

import com.gestorfinances.app.data.repository.AccountSummary
import com.gestorfinances.app.data.repository.PersonDraft
import com.gestorfinances.app.data.repository.PersonRepository
import com.gestorfinances.app.data.repository.PersonSummary
import com.gestorfinances.app.data.repository.SettlementDirection
import com.gestorfinances.app.data.repository.SettlementDraft
import com.gestorfinances.app.domain.rules.SettlementScope
import com.gestorfinances.app.ui.common.formatEuroInput
import com.gestorfinances.app.ui.common.parseEuroCents
import com.gestorfinances.app.ui.common.parseIsoDateOrNull
import com.gestorfinances.app.ui.movements.MovementProblem
import java.time.LocalDate
import java.util.UUID
import kotlin.math.abs
import kotlinx.serialization.Serializable

/** What keeps a person form from being saved; the interface words it. */
enum class PersonProblem { PERSON_NAME_REQUIRED }

/** Identifies which field a person-form validation error belongs to. */
enum class PersonFormField {
    NAME,
}

@Serializable
data class PersonFormState(
    val id: String? = null,
    val name: String = "",
    val notes: String = "",
    val color: String? = null,
    val problem: PersonProblem? = null,
    val errorField: PersonFormField? = null,
    val errorMessage: String? = null,
)

fun PersonSummary.toFormState(): PersonFormState =
    PersonFormState(
        id = id,
        name = name,
        notes = notes.orEmpty(),
        color = color,
    )

sealed interface PersonSave {
    data class Invalid(val problem: PersonProblem, val field: PersonFormField) : PersonSave
    data class Ready(val draft: PersonDraft) : PersonSave
}

fun PersonFormState.check(): PersonSave =
    if (name.isBlank()) {
        PersonSave.Invalid(PersonProblem.PERSON_NAME_REQUIRED, PersonFormField.NAME)
    } else {
        PersonSave.Ready(PersonDraft(id = id ?: UUID.randomUUID().toString(), name = name.trim(), avatar = null, color = color, notes = notes.trim().ifBlank { null }))
    }

fun PersonRepository.save(form: PersonFormState, draft: PersonDraft, at: String) =
    if (form.id == null) create(draft, createdAt = at) else update(draft, updatedAt = at)

/** Identifies which field a settlement-form validation error belongs to. */
enum class SettlementFormField {
    AMOUNT,
    ACCOUNT,
    DATE,
}

@Serializable
data class SettlementFormState(
    val personId: String,
    val personName: String,
    val outstandingCents: Long,
    val direction: SettlementDirection,
    val scope: SettlementScope = SettlementScope.ALL,
    /** Set when correcting a recorded settlement instead of adding one. */
    val id: String? = null,
    val amount: String = "",
    val accountId: String? = null,
    val date: String = "",
    val notes: String = "",
    val problem: MovementProblem? = null,
    val errorField: SettlementFormField? = null,
    val errorMessage: String? = null,
)

/** Paying off all that is pending with this person, whoever owes it; null when nothing is. */
fun PersonSummary.settlementForm(accounts: List<AccountSummary>, today: LocalDate): SettlementFormState? {
    if (balanceCents == 0L) return null
    return SettlementFormState(
        personId = id,
        personName = name,
        outstandingCents = abs(balanceCents),
        direction = if (balanceCents > 0L) SettlementDirection.PERSON_TO_USER else SettlementDirection.USER_TO_PERSON,
        amount = formatEuroInput(abs(balanceCents)),
        accountId = (accounts.firstOrNull { it.isDefault } ?: accounts.firstOrNull())?.id,
        date = today.toString(),
    )
}

sealed interface SettlementSave {
    data class Invalid(val problem: MovementProblem, val field: SettlementFormField) : SettlementSave
    data class Ready(val draft: SettlementDraft) : SettlementSave
}

/** Whether the form can be saved, with the [accounts] there are. More than what is pending is allowed: it is left in favour of who pays. */
fun SettlementFormState.check(accounts: List<AccountSummary>): SettlementSave {
    val cents = parseEuroCents(amount, allowNegative = false)
    val day = parseIsoDateOrNull(date.trim())
    val account = accounts.firstOrNull { it.id == accountId }
    return when {
        cents == null -> SettlementSave.Invalid(MovementProblem.AMOUNT_REQUIRED, SettlementFormField.AMOUNT)
        cents <= 0L -> SettlementSave.Invalid(MovementProblem.AMOUNT_POSITIVE, SettlementFormField.AMOUNT)
        account == null -> SettlementSave.Invalid(MovementProblem.ACCOUNT_REQUIRED, SettlementFormField.ACCOUNT)
        date.isBlank() -> SettlementSave.Invalid(MovementProblem.DATE_REQUIRED, SettlementFormField.DATE)
        day == null -> SettlementSave.Invalid(MovementProblem.DATE_INVALID, SettlementFormField.DATE)
        else -> SettlementSave.Ready(
            SettlementDraft(
                id = id ?: UUID.randomUUID().toString(),
                personId = personId,
                direction = direction,
                scope = scope,
                amountCents = cents,
                accountId = account.id,
                date = day.toString(),
                notes = notes.trim().ifBlank { null },
            ),
        )
    }
}
