package com.gestorfinances.app.ui.budgets

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gestorfinances.app.di.AppContainer

/** Scoped to this navigation entry, or to [owner]'s for a page that shares that page's month. */
@Composable
fun budgetsViewModel(
    appContainer: AppContainer,
    owner: ViewModelStoreOwner = checkNotNull(LocalViewModelStoreOwner.current),
): BudgetsViewModel = viewModel(owner) {
    BudgetsViewModel(
        budgetRepository = appContainer.budgetRepository,
        categoryRepository = appContainer.categoryRepository,
        tripRepository = appContainer.tripRepository,
        templateRepository = appContainer.templateRepository,
        analysisRepository = appContainer.analysisRepository,
        notificationRefresher = appContainer.notificationCoordinator,
        loadRestOpen = { appContainer.homePreferences.getBoolean(KEY_REST_OPEN, true) },
        saveRestOpen = { appContainer.homePreferences.edit().putBoolean(KEY_REST_OPEN, it).apply() },
    )
}

private const val KEY_REST_OPEN = "budget_rest_open"
