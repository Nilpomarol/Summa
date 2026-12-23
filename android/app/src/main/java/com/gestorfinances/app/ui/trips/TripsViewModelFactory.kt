package com.gestorfinances.app.ui.trips

import com.gestorfinances.app.di.AppContainer
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.Composable

/** This page visit's ViewModel, scoped to its navigation entry. */
@Composable
fun tripsViewModel(appContainer: AppContainer): TripsViewModel = viewModel {
    TripsViewModel(
        tripRepository = appContainer.tripRepository,
        tripAnalysisRepository = appContainer.tripAnalysisRepository,
        movementRepository = appContainer.movementRepository,
        accountRepository = appContainer.accountRepository,
        budgetRepository = appContainer.budgetRepository,
        tagRepository = appContainer.tagRepository,
    )
}
