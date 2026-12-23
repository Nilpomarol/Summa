package com.gestorfinances.app.ui.tags

import com.gestorfinances.app.di.AppContainer
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.Composable

/** This page visit's ViewModel, scoped to its navigation entry. */
@Composable
fun tagsViewModel(appContainer: AppContainer): TagsViewModel = viewModel {
    TagsViewModel(
        tagRepository = appContainer.tagRepository,
        tripRepository = appContainer.tripRepository,
        categoryRepository = appContainer.categoryRepository,
        movementRepository = appContainer.movementRepository,
        tripAnalysisRepository = appContainer.tripAnalysisRepository,
    )
}
