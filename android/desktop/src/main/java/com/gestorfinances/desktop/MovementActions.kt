package com.gestorfinances.desktop

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.gestorfinances.app.data.repository.MovementSummary
import com.gestorfinances.app.data.repository.MovementType
import com.gestorfinances.app.data.repository.supports
import com.gestorfinances.app.ui.common.AppTextButton
import com.gestorfinances.app.ui.common.OpenDialogs
import com.gestorfinances.app.ui.movements.FormSelect
import com.gestorfinances.app.ui.movements.MovementsUiState
import com.gestorfinances.app.ui.movements.MovementsViewModel
import com.gestorfinances.app.ui.movements.buildCategorySelectOptions
import com.gestorfinances.app.ui.movements.hasForm
import com.gestorfinances.desktop.resources.Res
import com.gestorfinances.desktop.resources.key_delete
import com.gestorfinances.desktop.resources.key_enter
import com.gestorfinances.desktop.resources.movements_bulk_category
import com.gestorfinances.desktop.resources.movements_bulk_delete_title
import com.gestorfinances.desktop.resources.movements_duplicate
import com.gestorfinances.ui.resources.Res as SharedRes
import com.gestorfinances.ui.resources.common_archive
import com.gestorfinances.ui.resources.common_cancel
import com.gestorfinances.ui.resources.common_edit
import com.gestorfinances.ui.resources.common_no_category
import com.gestorfinances.ui.resources.common_save
import com.gestorfinances.ui.resources.movement_archive_warning
import com.gestorfinances.ui.resources.movement_field_category
import org.jetbrains.compose.resources.stringResource

/**
 * What can be done to movements from any table that lists them, one or several at once: the one
 * source for their right-click menu, the keys and the detail's buttons.
 */
internal class MovementActions(
    private val viewModel: MovementsViewModel,
    private val onEditContribution: (movementId: String) -> Unit,
    private val labels: Labels,
) {
    class Labels(val edit: String, val duplicate: String, val category: String, val delete: String, val enterKey: String, val deleteKey: String)

    /** Several movements waiting for their deletion to be confirmed, and those being given a category. */
    var deleting by mutableStateOf<List<MovementSummary>>(emptyList())
    var recategorizing by mutableStateOf<List<MovementSummary>>(emptyList())

    /** [onReady] runs once the form has what it needs to open. */
    fun edit(movement: MovementSummary, onReady: () -> Unit = {}) {
        if (movement.type == MovementType.CONTRIBUTION) {
            // A contribution is corrected in its shared account's own form.
            onReady()
            onEditContribution(movement.id)
        } else {
            viewModel.onEditClicked(movement, onReady)
        }
    }

    fun duplicate(movement: MovementSummary) = viewModel.onDuplicateClicked(movement)

    fun recategorize(movements: List<MovementSummary>) {
        if (categoryTypeOf(movements) != null) recategorizing = movements
    }

    fun delete(movements: List<MovementSummary>) {
        // One alone has its own questions: its refunds, its recurring series.
        if (movements.size == 1) viewModel.onArchiveClicked(movements.single()) else deleting = movements
    }

    fun menu(movements: List<MovementSummary>, inTable: Boolean = false): List<MenuAction> = buildList {
        // The keys only work where the table has a selection for them to act on.
        fun keys(text: String) = text.takeIf { inTable }
        movements.singleOrNull()?.let { movement ->
            if (movement.type.hasForm || movement.type == MovementType.CONTRIBUTION) {
                add(MenuAction(labels.edit, keys(labels.enterKey)) { edit(movement) })
            }
            if (movement.type.hasForm) add(MenuAction(labels.duplicate, keys("Ctrl+D")) { duplicate(movement) })
        }
        if (categoryTypeOf(movements) != null) add(MenuAction(labels.category) { recategorize(movements) })
        if (movements.isNotEmpty()) add(MenuAction(labels.delete, keys(labels.deleteKey), destructive = true) { delete(movements) })
    }
}

internal val LocalMovementActions = staticCompositionLocalOf<MovementActions?> { null }

/** A category belongs to expenses or to income: several movements can share one only when all are one of the two. */
internal fun categoryTypeOf(movements: List<MovementSummary>): MovementType? =
    movements.map { it.type }.distinct().singleOrNull()?.takeIf { it == MovementType.EXPENSE || it == MovementType.INCOME }

@Composable
internal fun rememberMovementActions(viewModel: MovementsViewModel, onEditContribution: (String) -> Unit): MovementActions {
    val labels = MovementActions.Labels(
        edit = stringResource(SharedRes.string.common_edit),
        duplicate = stringResource(Res.string.movements_duplicate),
        category = stringResource(Res.string.movements_bulk_category),
        delete = stringResource(SharedRes.string.common_archive),
        enterKey = stringResource(Res.string.key_enter),
        deleteKey = stringResource(Res.string.key_delete),
    )
    return remember(viewModel) { MovementActions(viewModel, onEditContribution, labels) }
}

/** What [actions] asks before it acts: whether to delete several, and which category to give. */
@Composable
internal fun MovementActionDialogs(actions: MovementActions, state: MovementsUiState, viewModel: MovementsViewModel) {
    val offerUndo = LocalDeleteUndo.current
    val deleting = actions.deleting
    if (deleting.isNotEmpty()) {
        OpenDialogs.Track()
        AlertDialog(
            onDismissRequest = { actions.deleting = emptyList() },
            title = { Text(stringResource(Res.string.movements_bulk_delete_title, deleting.size)) },
            text = { Text(stringResource(SharedRes.string.movement_archive_warning)) },
            confirmButton = {
                AppTextButton(onClick = {
                    actions.deleting = emptyList()
                    viewModel.onArchiveMany(deleting, offerUndo)
                }) { Text(stringResource(SharedRes.string.common_archive), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { AppTextButton(onClick = { actions.deleting = emptyList() }) { Text(stringResource(SharedRes.string.common_cancel)) } },
        )
    }
    val recategorizing = actions.recategorizing
    val type = categoryTypeOf(recategorizing)
    if (type != null) {
        var categoryId by remember(recategorizing) { mutableStateOf(recategorizing.map { it.categoryId }.distinct().singleOrNull()) }
        val noCategory = stringResource(SharedRes.string.common_no_category)
        OpenDialogs.Track()
        AlertDialog(
            onDismissRequest = { actions.recategorizing = emptyList() },
            title = { Text(stringResource(Res.string.movements_bulk_category)) },
            text = {
                FormSelect(
                    label = stringResource(SharedRes.string.movement_field_category),
                    options = buildCategorySelectOptions(state.categories.filter { it.supports(type) }, noCategory),
                    selectedId = categoryId,
                    onSelect = { categoryId = it },
                    placeholder = noCategory,
                )
            },
            confirmButton = {
                AppTextButton(onClick = {
                    actions.recategorizing = emptyList()
                    viewModel.onCategoryChangedForMany(recategorizing, type, categoryId)
                }) { Text(stringResource(SharedRes.string.common_save)) }
            },
            dismissButton = { AppTextButton(onClick = { actions.recategorizing = emptyList() }) { Text(stringResource(SharedRes.string.common_cancel)) } },
        )
    }
}
