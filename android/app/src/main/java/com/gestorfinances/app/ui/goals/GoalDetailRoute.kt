package com.gestorfinances.app.ui.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gestorfinances.app.R
import com.gestorfinances.app.ui.common.DeleteUndoHandler
import com.gestorfinances.app.ui.common.InlineFailureBanner
import com.gestorfinances.app.ui.common.PageHeaderRow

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

    state.completeCandidate?.let { GoalCompleteDialog(goal = it, viewModel = viewModel) }

    state.archiveCandidate?.let {
        GoalArchiveDialog(viewModel = viewModel) { undo ->
            onDeleteCommitted(undo)
            onBack()
        }
    }
}
