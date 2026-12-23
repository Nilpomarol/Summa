package com.gestorfinances.app.ui.categories

import com.gestorfinances.app.data.repository.CategoryDraft
import com.gestorfinances.app.data.repository.CategoryKind
import com.gestorfinances.app.data.repository.CategoryNature
import com.gestorfinances.app.data.repository.CategoryRecord
import com.gestorfinances.app.data.repository.CategoryRepository
import java.util.UUID
import kotlinx.serialization.Serializable

/** What keeps a category form from being saved; the interface words it. */
enum class CategoryProblem { CATEGORY_NAME_REQUIRED, PARENT_INVALID, PARENT_HAS_CHILDREN }

/** Identifies which field a category-form validation error belongs to. */
enum class CategoryFormField {
    NAME,
    PARENT,
}

@Serializable
data class CategoryFormState(
    val id: String? = null,
    val name: String = "",
    val kind: CategoryKind = CategoryKind.EXPENSE,
    val nature: CategoryNature = CategoryNature.VARIABLE,
    val parentId: String? = null,
    val colorHex: String? = null,
    val iconKey: String? = null,
    val displayOrder: Long = 0,
    val problem: CategoryProblem? = null,
    val errorField: CategoryFormField? = null,
    val errorMessage: String? = null,
)

/** A new category goes after the others; one inside [parent] starts with its use. */
fun newCategoryForm(
    categories: List<CategoryRecord>,
    colorHex: String,
    kind: CategoryKind = CategoryKind.EXPENSE,
    parent: CategoryRecord? = null,
): CategoryFormState =
    CategoryFormState(
        kind = parent?.kind ?: kind,
        parentId = parent?.id,
        colorHex = colorHex,
        displayOrder = (categories.maxOfOrNull { it.displayOrder } ?: -1L) + 1L,
    )

fun CategoryRecord.toFormState(): CategoryFormState =
    CategoryFormState(
        id = id,
        name = name,
        kind = kind,
        nature = nature,
        parentId = parentId,
        colorHex = color,
        iconKey = icon,
        displayOrder = displayOrder,
    )

/** The form as the person left it in [next]: a parent of another use would no longer fit. */
fun CategoryFormState.edited(next: CategoryFormState): CategoryFormState =
    if (next.kind != kind) next.copy(parentId = null) else next

/** The categories this one can go inside, or null when it has others inside and so cannot go in any. */
fun CategoryFormState.possibleParents(categories: List<CategoryRecord>): List<CategoryRecord>? {
    if (id != null && categories.any { it.parentId == id }) return null
    val kinds = when (kind) {
        CategoryKind.EXPENSE -> setOf(CategoryKind.EXPENSE, CategoryKind.BOTH)
        CategoryKind.INCOME -> setOf(CategoryKind.INCOME, CategoryKind.BOTH)
        CategoryKind.BOTH -> setOf(CategoryKind.BOTH)
    }
    return categories.filter { it.parentId == null && it.id != id && it.kind in kinds }
}

sealed interface CategorySave {
    data class Invalid(val problem: CategoryProblem, val field: CategoryFormField) : CategorySave
    data class Ready(val draft: CategoryDraft) : CategorySave
}

/** Whether the form can be saved beside the [categories] there are. */
fun CategoryFormState.check(categories: List<CategoryRecord>): CategorySave {
    val parent = parentId?.let { wanted -> categories.firstOrNull { it.id == wanted } }
    return when {
        name.isBlank() -> CategorySave.Invalid(CategoryProblem.CATEGORY_NAME_REQUIRED, CategoryFormField.NAME)
        parentId != null && (parent == null || parent.parentId != null || parent.id == id) ->
            CategorySave.Invalid(CategoryProblem.PARENT_INVALID, CategoryFormField.PARENT)
        parentId != null && id != null && categories.any { it.parentId == id } ->
            CategorySave.Invalid(CategoryProblem.PARENT_HAS_CHILDREN, CategoryFormField.PARENT)
        else -> CategorySave.Ready(toDraft())
    }
}

internal fun CategoryFormState.toDraft(): CategoryDraft =
    CategoryDraft(
        id = id ?: UUID.randomUUID().toString(),
        name = name.trim(),
        kind = kind,
        nature = nature,
        parentId = parentId,
        icon = iconKey,
        color = colorHex,
        displayOrder = displayOrder,
    )

fun CategoryRepository.save(form: CategoryFormState, draft: CategoryDraft, at: String) =
    if (form.id == null) create(draft, createdAt = at) else update(draft, updatedAt = at)
