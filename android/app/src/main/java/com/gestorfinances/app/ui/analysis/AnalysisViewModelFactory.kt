package com.gestorfinances.app.ui.analysis

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gestorfinances.app.di.AppContainer
import com.gestorfinances.app.ui.navigation.Route

/** This page visit's ViewModel, starting from the account or category [route] was opened with. */
@Composable
fun analysisViewModel(appContainer: AppContainer, route: Route.Analysis): AnalysisViewModel = viewModel {
    AnalysisViewModel(
        analysisRepository = appContainer.analysisRepository,
        accountRepository = appContainer.accountRepository,
        categoryRepository = appContainer.categoryRepository,
    ).apply {
        if (route.accountId != null && route.accountName != null) setAccountFilter(route.accountId, route.accountName)
        route.categoryId?.let(::openCategoryOnLoad)
    }
}
