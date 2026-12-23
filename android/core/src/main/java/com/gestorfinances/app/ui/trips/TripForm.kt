package com.gestorfinances.app.ui.trips

import com.gestorfinances.app.data.repository.AccountSummary
import com.gestorfinances.app.data.repository.TripDraft
import com.gestorfinances.app.data.repository.TripRepository
import com.gestorfinances.app.data.repository.TripStatus
import com.gestorfinances.app.data.repository.TripSummary
import com.gestorfinances.app.data.repository.TripType
import com.gestorfinances.app.ui.common.parseIsoDateOrNull
import java.util.UUID
import kotlinx.serialization.Serializable

/** What keeps a trip form from being saved; the interface words it. */
enum class TripProblem { TRIP_NAME_REQUIRED, START_DATE_INVALID, END_DATE_INVALID, DATE_ORDER, ACCOUNT_REQUIRED }

/** Identifies which field a trip-form validation error belongs to. */
enum class TripFormField {
    NAME,
    START_DATE,
    END_DATE,
    ACCOUNT,
}

@Serializable
data class TripFormState(
    val id: String? = null,
    val name: String = "",
    val type: TripType = TripType.TRIP,
    val status: TripStatus = TripStatus.ACTIVE,
    val startDate: String = "",
    val endDate: String = "",
    val icon: String = "",
    val color: String = "",
    val notes: String = "",
    val defaultAccountId: String? = null,
    val problem: TripProblem? = null,
    val errorField: TripFormField? = null,
    val errorMessage: String? = null,
)

fun TripSummary.toFormState(): TripFormState =
    TripFormState(
        id = id,
        name = name,
        type = type,
        status = status,
        startDate = startDate.orEmpty(),
        endDate = endDate.orEmpty(),
        icon = icon.orEmpty(),
        color = color.orEmpty(),
        notes = notes.orEmpty(),
        defaultAccountId = defaultAccountId,
    )

sealed interface TripSave {
    data class Invalid(val problem: TripProblem, val field: TripFormField) : TripSave
    data class Ready(val draft: TripDraft) : TripSave
}

/** Whether the form can be saved, with the [accounts] there are. Either date can be missing. */
fun TripFormState.check(accounts: List<AccountSummary>): TripSave {
    val start = parseIsoDateOrNull(startDate.trim())
    val end = parseIsoDateOrNull(endDate.trim())
    return when {
        name.isBlank() -> TripSave.Invalid(TripProblem.TRIP_NAME_REQUIRED, TripFormField.NAME)
        startDate.isNotBlank() && start == null -> TripSave.Invalid(TripProblem.START_DATE_INVALID, TripFormField.START_DATE)
        endDate.isNotBlank() && end == null -> TripSave.Invalid(TripProblem.END_DATE_INVALID, TripFormField.END_DATE)
        start != null && end != null && end < start -> TripSave.Invalid(TripProblem.DATE_ORDER, TripFormField.END_DATE)
        defaultAccountId != null && accounts.none { it.id == defaultAccountId } -> TripSave.Invalid(TripProblem.ACCOUNT_REQUIRED, TripFormField.ACCOUNT)
        else -> TripSave.Ready(
            TripDraft(
                id = id ?: UUID.randomUUID().toString(),
                name = name.trim(),
                type = type,
                status = status,
                startDate = start?.toString(),
                endDate = end?.toString(),
                icon = icon.trim().ifBlank { null },
                color = color.trim().ifBlank { null },
                notes = notes.trim().ifBlank { null },
                defaultAccountId = defaultAccountId,
            ),
        )
    }
}

fun TripRepository.save(form: TripFormState, draft: TripDraft, at: String) =
    if (form.id == null) create(draft, createdAt = at) else update(draft, updatedAt = at)
