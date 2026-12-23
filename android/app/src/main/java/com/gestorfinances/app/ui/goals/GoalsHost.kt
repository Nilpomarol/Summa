package com.gestorfinances.app.ui.goals

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gestorfinances.app.data.repository.GoalAllocation
import com.gestorfinances.app.di.AppContainer
import com.gestorfinances.app.ui.common.rememberFormDismissGuard

/** This page visit's ViewModel, scoped to its navigation entry. */
@Composable
fun goalsViewModel(appContainer: AppContainer): GoalsViewModel = viewModel {
    GoalsViewModel(
        goalRepository = appContainer.goalRepository,
        accountRepository = appContainer.accountRepository,
    )
}

/** The reserve/release sheet over a goal page, guarding unsaved changes. */
@Composable
internal fun AllocationFormHost(
    form: AllocationFormState,
    state: GoalsUiState,
    viewModel: GoalsViewModel,
    onDelete: (GoalAllocation) -> Unit,
) {
    val requestFormDismissal = rememberFormDismissGuard(
        formKey = form.id ?: "new-allocation",
        currentValue = form,
        hasMeaningfulChanges = { initial, current -> initial.compareValues() != current.compareValues() },
        onDiscard = viewModel::onAllocationFormDismissed,
    )::requestDismiss
    BackHandler(onBack = requestFormDismissal)
    val editing = state.detail?.allocations?.firstOrNull { it.id == form.id }
    AllocationFormSheet(
        form = form,
        goal = state.goals.firstOrNull { it.id == form.goalId },
        accounts = state.accounts.filter { it.id !in state.dedicatedAccountIds },
        accountAllocations = state.accountAllocations,
        reservations = state.detail?.reservations.orEmpty(),
        editingAllocation = editing,
        onFormChange = viewModel::onAllocationFormChanged,
        onDismiss = requestFormDismissal,
        onSave = { viewModel.onSaveAllocationClicked() },
        onConfirmOverAllocation = { viewModel.onSaveAllocationClicked(confirmOverAllocation = true) },
        onDelete = editing?.let { { onDelete(it) } },
    )
}
