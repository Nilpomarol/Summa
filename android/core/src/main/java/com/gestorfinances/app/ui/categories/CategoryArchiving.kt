package com.gestorfinances.app.ui.categories

import com.gestorfinances.app.data.repository.BudgetRepository
import com.gestorfinances.app.data.repository.CategoryRecord
import com.gestorfinances.app.data.repository.CategoryRepository
import com.gestorfinances.app.data.repository.MovementRepository
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.data.repository.TemplateStatus
import java.time.Instant

data class CategoryArchiveCandidate(
    val category: CategoryRecord,
    val activeTemplateCount: Int,
    val budgetCount: Int,
    val childCount: Int,
)

/** A category gone, with what bringing it back takes. */
class ArchivedCategory(
    internal val categoryId: String,
    internal val deletedAt: String,
    internal val pausedTemplateIds: List<String>,
    internal val archivedBudgetIds: List<String>,
    internal val movedChildIds: List<String>,
)

/**
 * Takes a category out of use, for the phone and the desktop alike, and brings it back: its recurring
 * items pause, its budgets go with it and the categories inside it come out to the first level.
 */
class CategoryArchiving(
    private val categoryRepository: CategoryRepository,
    private val movementRepository: MovementRepository,
    private val templateRepository: TemplateRepository,
    private val budgetRepository: BudgetRepository,
) {
    private fun activeTemplateIds(categoryId: String): List<String> =
        templateRepository.listActive().filter { it.status == TemplateStatus.ACTIVE && it.categoryId == categoryId }.map { it.id }

    private fun budgetIds(categoryId: String): List<String> =
        budgetRepository.listActive().filter { it.categoryId == categoryId }.map { it.id }

    private fun children(categoryId: String): List<CategoryRecord> =
        categoryRepository.listActive().filter { it.parentId == categoryId }

    /** What going takes with it, to be told before it is confirmed. */
    fun candidate(category: CategoryRecord): CategoryArchiveCandidate =
        CategoryArchiveCandidate(
            category = category,
            activeTemplateCount = activeTemplateIds(category.id).size,
            budgetCount = budgetIds(category.id).size,
            childCount = children(category.id).size,
        )

    fun archive(category: CategoryRecord): ArchivedCategory {
        val now = Instant.now().toString()
        val templates = activeTemplateIds(category.id)
        val budgets = budgetIds(category.id)
        val children = children(category.id)
        movementRepository.runInTransaction {
            templates.forEach { templateRepository.setStatus(it, TemplateStatus.PAUSED, updatedAt = now) }
            budgets.forEach { budgetRepository.archive(it, archivedAt = now) }
            children.forEach { categoryRepository.update(it.toFormState().copy(parentId = null).toDraft(), updatedAt = now) }
            categoryRepository.archive(category.id, archivedAt = now)
        }
        return ArchivedCategory(category.id, now, templates, budgets, children.map { it.id })
    }

    fun undo(archived: ArchivedCategory) {
        val restoredAt = Instant.now().toString()
        movementRepository.runInTransaction {
            categoryRepository.restore(archived.categoryId, archived.deletedAt, restoredAt)
            archived.movedChildIds.forEach {
                categoryRepository.restoreParentAfterDelete(id = it, parentId = archived.categoryId, deletedAt = archived.deletedAt, restoredAt = restoredAt)
            }
            archived.archivedBudgetIds.forEach { budgetRepository.restore(it, archived.deletedAt, restoredAt) }
            archived.pausedTemplateIds.forEach {
                templateRepository.restoreActiveStatusAfterDelete(id = it, deletedAt = archived.deletedAt, restoredAt = restoredAt)
            }
        }
    }
}
