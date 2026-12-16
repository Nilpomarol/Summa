package com.gestorfinances.app.ui.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gestorfinances.app.R
import com.gestorfinances.app.ui.common.DeleteUndoHandler
import com.gestorfinances.app.ui.common.DestructiveTextButton
import com.gestorfinances.app.ui.common.InlineFailureBanner
import com.gestorfinances.app.ui.common.PageHeaderRow
import com.gestorfinances.app.ui.common.formatEuroCents

/** A goal's own page: what it holds against its target, the pace to get there, and its reservations. */
@Composable
fun GoalDetailPage(
    goalId: String,
    onBack: () -> Unit,
    viewModel: GoalsViewModel,
    /** Changes after every movement write, so the page reloads while it stays visible. */
    dataVersion: Long,
    onOpenAccount: (accountId: String) -> Unit,
    onDeleteCommitted: DeleteUndoHandler,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()

    LaunchedEffect(viewModel, goalId, dataVersion) {
        viewModel.onGoalOpened(goalId)
    }

    val goal = state.goals.firstOrNull { it.id == goalId }
    val detail = state.detail
    if (goal == null || detail == null) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PageHeaderRow(onBack = onBack)
            if (state.errorMessage != null) {
                InlineFailureBanner(
                    messageRes = R.string.failure_load_goals,
                    onRetry = { viewModel.onGoalOpened(goalId) },
                )
            }
        }
    } else {
        GoalDetailContent(
            goal = goal,
            detail = detail,
            state = state,
            onBack = onBack,
            onRetry = { viewModel.onGoalOpened(goalId) },
            onEdit = { viewModel.onEditClicked(goal) },
            onStatusChange = { viewModel.onStatusChanged(goal, it) },
            onComplete = { viewModel.onCompleteClicked(goal) },
            onArchive = { viewModel.onArchiveClicked(goal) },
            onReserve = { viewModel.onAddAllocationClicked(goal) },
            onRelease = { viewModel.onAddAllocationClicked(goal, release = true) },
            onEditAllocation = viewModel::onEditAllocationClicked,
            onOpenAccount = onOpenAccount,
            modifier = modifier,
        )
    }

    GoalFormSheet(state = state, viewModel = viewModel)
    state.allocationForm?.let { form ->
        AllocationFormHost(
            form = form,
            state = state,
            viewModel = viewModel,
            onDelete = { viewModel.onDeleteAllocationClicked(it, onDeleteCommitted) },
        )
    }

    state.completeCandidate?.let { candidate ->
        AlertDialog(
            onDismissRequest = viewModel::onCompleteDismissed,
            title = { Text(text = stringResource(R.string.goal_complete_title)) },
            text = { Text(text = stringResource(R.string.goal_complete_body, formatEuroCents(candidate.savedCents))) },
            confirmButton = {
                TextButton(onClick = { viewModel.onCompleteConfirmed(release = true) }) {
                    Text(text = stringResource(R.string.goal_complete_release))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.onCompleteConfirmed(release = false) }) {
                    Text(text = stringResource(R.string.goal_complete_keep))
                }
            },
        )
    }

    state.archiveCandidate?.let {
        AlertDialog(
            onDismissRequest = viewModel::onArchiveDismissed,
            title = { Text(text = stringResource(R.string.goal_archive_confirm_title)) },
            text = { Text(text = stringResource(R.string.goal_archive_warning)) },
            confirmButton = {
                DestructiveTextButton(
                    onClick = {
                        viewModel.onArchiveConfirmed { undo ->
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
