package com.gestorfinances.app.ui.recurring

import com.gestorfinances.app.di.AppContainer
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.Composable

/**
 * The app-wide recurring ViewModel: the due-reminders sheet can appear over any page, so it lives
 * as long as the Activity rather than one page visit.
 */
@Composable
fun recurringViewModel(appContainer: AppContainer): RecurringViewModel = viewModel {
    RecurringViewModel(
        templateRepository = appContainer.templateRepository,
        accountRepository = appContainer.accountRepository,
        categoryRepository = appContainer.categoryRepository,
        tripRepository = appContainer.tripRepository,
        tagRepository = appContainer.tagRepository,
        movementRepository = appContainer.movementRepository,
        splitRepository = appContainer.splitRepository,
        personRepository = appContainer.personRepository,
        budgetRepository = appContainer.budgetRepository,
        notificationRefresher = appContainer.notificationCoordinator,
        financialDataRevision = appContainer.financialDataRevision,
    )
}
