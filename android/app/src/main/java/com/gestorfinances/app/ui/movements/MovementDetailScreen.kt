package com.gestorfinances.app.ui.movements

import org.jetbrains.compose.resources.stringResource
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import com.gestorfinances.app.R
import com.gestorfinances.app.data.repository.MovementSummary
import com.gestorfinances.app.ui.common.DestructiveTextButton
import com.gestorfinances.app.ui.common.AppModalBottomSheet
import com.gestorfinances.app.ui.common.DeleteUndoHandler
import com.gestorfinances.app.ui.common.rememberFormDismissGuard

private const val MovementDetailSheetMaxHeightFraction = 0.88f

/**
 * Movement detail sheet, opened through [MovementSheets] since a movement can be viewed from any
 * screen. [onBack] closes the sheet;
 * "Edit" and "Add refund" are local swaps within this same page — refund reuses
 * `state.detailMovement` (kept set while the refund form is open, see
 * [MovementsViewModel.onAddRefundClicked]) so cancelling it reveals the detail content again,
 * and archiving successfully calls [onBack] itself (via `onArchiveConfirmed`'s `onSuccess`).
 */
@Composable
fun MovementDetailScreen(
    viewModel: MovementsViewModel,
    onBack: () -> Unit,
    onEdit: (MovementSummary) -> Unit,
    onDeleteCommitted: DeleteUndoHandler = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()
    val refundForm = state.refundForm
    val movement = state.detailMovement
    val requestRefundDismissal = refundForm?.let { form ->
        rememberFormDismissGuard(
            formKey = form.expenseId,
            currentValue = form,
            hasMeaningfulChanges = { initial, current ->
                initial.copy(errorRes = null, errorField = null, errorMessage = null) !=
                    current.copy(errorRes = null, errorField = null, errorMessage = null)
            },
            onDiscard = viewModel::onRefundDismissed,
        )::requestDismiss
    }

    if (refundForm != null) {
        // System/gesture back must reveal the movement detail again, not close the whole
        // detail sheet, so this nested swap needs its own handler (mirrors TripFormScreen nested
        // in TripDetailScreen, SettlementScreen nested in PersonDetailScreen).
        BackHandler(onBack = requireNotNull(requestRefundDismissal))
    }

    AppModalBottomSheet(
        onDismissRequest = requestRefundDismissal ?: onBack,
        modifier = modifier,
        maxHeightFraction = MovementDetailSheetMaxHeightFraction,
    ) {
        when {
            refundForm != null -> RefundFormContent(
                form = refundForm,
                expense = movement,
                accounts = state.accounts,
                onFormChange = viewModel::onRefundFormChanged,
                onBack = requireNotNull(requestRefundDismissal),
                onSave = viewModel::onRefundSaveClicked,
                onDelete = viewModel::onRefundDeleteClicked,
            )
            movement != null -> MovementDetailContent(
                movement = movement,
                refunds = state.detailRefunds,
                accounts = state.accounts,
                split = state.detailSplit,
                people = state.people,
                onEdit = { onEdit(movement) },
                onArchive = { viewModel.onArchiveClicked(movement) },
                onAddRefund = { viewModel.onAddRefundClicked(movement) },
                onRefundClick = { viewModel.onRefundClicked(movement, it) },
            )
            else -> Unit
        }
    }

    state.archiveCandidate?.let { candidate ->
        var revertDueDate by remember(candidate) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = viewModel::onArchiveDismissed,
            title = { Text(text = stringResource(R.string.movement_archive_confirm_title)) },
            text = {
                Column {
                    Text(text = stringResource(R.string.movement_archive_warning))
                    if (candidate.activeRefundCount > 0) {
                        Text(
                            text = pluralStringResource(
                                R.plurals.movement_archive_refunds_warning,
                                candidate.activeRefundCount,
                                candidate.activeRefundCount,
                            ),
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    if (candidate.revertibleTemplateId != null) {
                        val label = candidate.movement.name?.takeIf { it.isNotBlank() }
                            ?: candidate.movement.payee.orEmpty()
                        Row(
                            modifier = Modifier
                                .padding(top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = revertDueDate, onCheckedChange = { revertDueDate = it })
                            Text(text = stringResource(R.string.movement_archive_revert_due_checkbox, label))
                        }
                    }
                }
            },
            confirmButton = {
                DestructiveTextButton(
                    onClick = {
                        viewModel.onArchiveConfirmed(revertDueDate = revertDueDate) { undo ->
                            onDeleteCommitted(undo)
                            onBack()
                        }
                    },
                ) {
                    Text(text = stringResource(R.string.common_archive))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::onArchiveDismissed) {
                    Text(text = stringResource(R.string.common_cancel))
                }
            },
        )
    }
}
