package com.gestorfinances.app.ui.categories

import com.gestorfinances.app.di.AppContainer
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.Composable

/** This page visit's ViewModel, scoped to its navigation entry. */
@Composable
fun categoriesViewModel(appContainer: AppContainer): CategoriesViewModel = viewModel {
    CategoriesViewModel(
        categoryRepository = appContainer.categoryRepository,
        analysisRepository = appContainer.analysisRepository,
        movementRepository = appContainer.movementRepository,
        budgetRepository = appContainer.budgetRepository,
        templateRepository = appContainer.templateRepository,
    )
}
