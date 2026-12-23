package com.gestorfinances.app.ui.tags

import com.gestorfinances.app.data.repository.TagDraft
import com.gestorfinances.app.data.repository.TagRepository
import com.gestorfinances.app.data.repository.TagSummary
import com.gestorfinances.app.data.repository.TripRepository
import com.gestorfinances.app.data.repository.TripSummary
import com.gestorfinances.app.data.repository.TripType
import java.time.LocalDate
import java.util.UUID
import kotlinx.serialization.Serializable

/** What keeps a tag form from being saved; the interface words it. */
enum class TagProblem { TAG_NAME_REQUIRED, TAG_TRIP_REQUIRED, TAG_SCOPE_EXCLUSIVE }

/** Identifies which field a tag-form validation error belongs to. */
enum class TagFormField {
    NAME,
    TRIP,
}

/** A tag can be used everywhere, on one [tripType] or only on [tripId]. Without a look of its own it wears its category's. */
@Serializable
data class TagFormState(
    val id: String? = null,
    val name: String = "",
    val icon: String = "",
    val color: String = "",
    val tripId: String? = null,
    val categoryId: String? = null,
    val tripType: TripType? = null,
    val problem: TagProblem? = null,
    val errorField: TagFormField? = null,
    val errorMessage: String? = null,
)

fun TagSummary.toFormState(): TagFormState =
    TagFormState(
        id = id,
        name = name,
        icon = icon.orEmpty(),
        color = color.orEmpty(),
        tripId = tripId,
        categoryId = categoryId,
        tripType = tripType,
    )

sealed interface TagSave {
    data class Invalid(val problem: TagProblem, val field: TagFormField) : TagSave
    data class Ready(val draft: TagDraft) : TagSave
}

/** Whether the form can be saved, with the [trips] there are. */
fun TagFormState.check(trips: List<TripSummary>): TagSave = when {
    name.isBlank() -> TagSave.Invalid(TagProblem.TAG_NAME_REQUIRED, TagFormField.NAME)
    tripId != null && trips.none { it.id == tripId } -> TagSave.Invalid(TagProblem.TAG_TRIP_REQUIRED, TagFormField.TRIP)
    // Mirrors the schema's CHECK (trip_id IS NULL OR trip_type IS NULL): a tag is
    // global, event-type-scoped, or trip-specific — never two of those at once.
    tripId != null && tripType != null -> TagSave.Invalid(TagProblem.TAG_SCOPE_EXCLUSIVE, TagFormField.TRIP)
    else -> TagSave.Ready(
        TagDraft(
            id = id ?: UUID.randomUUID().toString(),
            name = name.trim(),
            icon = icon.trim().ifBlank { null },
            color = color.trim().ifBlank { null },
            tripId = tripId,
            categoryId = categoryId,
            tripType = tripType,
        ),
    )
}

fun TagRepository.save(form: TagFormState, draft: TagDraft, at: String) =
    if (form.id == null) create(draft, createdAt = at) else update(draft, updatedAt = at)

/** A tagged movement needs a trip: the tag's own, or the one under way [today] if the tag fits it. */
fun TripRepository.tripForNew(tag: TagSummary, today: LocalDate): String? =
    tag.tripId ?: activeToday(today.toString())?.takeIf { trip -> tag.tripType == null || trip.type == tag.tripType }?.id
