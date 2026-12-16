package com.gestorfinances.app.ui.budgets

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gestorfinances.app.di.AppContainer

/** Scoped to this navigation entry. */
@Composable
fun budgetsViewModel(appContainer: AppContainer): BudgetsViewModel = viewModel {
    BudgetsViewModel(
        budgetRepository = appContainer.budgetRepository,
        categoryRepository = appContainer.categoryRepository,
        tripRepository = appContainer.tripRepository,
        templateRepository = appContainer.templateRepository,
        analysisRepository = appContainer.analysisRepository,
        notificationRefresher = appContainer.notificationCoordinator,
    )
}
