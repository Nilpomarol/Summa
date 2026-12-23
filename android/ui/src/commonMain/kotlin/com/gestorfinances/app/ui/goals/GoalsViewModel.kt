package com.gestorfinances.app.ui.goals

import com.gestorfinances.app.ui.common.DeleteUndoHandler
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gestorfinances.ui.resources.Res
import com.gestorfinances.ui.resources.failure_load_goals
import com.gestorfinances.ui.resources.failure_save_goal
import com.gestorfinances.ui.resources.failure_save_goal_allocation
import com.gestorfinances.ui.resources.goal_delete_allocation_invalid
import com.gestorfinances.ui.resources.goal_funding_conflict
import org.jetbrains.compose.resources.StringResource
import com.gestorfinances.app.data.repository.AccountAllocation
import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.AccountSummary
import com.gestorfinances.app.data.repository.GoalAllocation
import com.gestorfinances.app.data.repository.GoalRepository
import com.gestorfinances.app.data.repository.GoalFundingConflictException
import com.gestorfinances.app.data.repository.GoalStatus
import com.gestorfinances.app.data.repository.GoalSummary
import com.gestorfinances.app.data.repository.NegativeGoalAllocationException
import com.gestorfinances.app.domain.rules.GoalFundingMode
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class GoalsViewModel(
    private val goalRepository: GoalRepository,
    private val accountRepository: AccountRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val today: () -> LocalDate = { LocalDate.now() },
) : ViewModel() {
    private val _state = MutableStateFlow(GoalsUiState())
    val state: StateFlow<GoalsUiState> = _state.asStateFlow()

    fun onScreenShown() {
        refresh()
    }

    fun onAddClicked() {
        _state.value = _state.value.copy(form = GoalFormState(today = today().toString()))
    }

    fun onEditClicked(goal: GoalSummary) {
        _state.value = _state.value.copy(form = goal.toFormState())
    }

    fun onFormChanged(form: GoalFormState) {
        if (_state.value.form?.isSaving == true) return
        _state.value = _state.value.copy(
            form = form.copy(problem = null, errorField = null, errorMessage = null),
        )
    }

    fun onFormDismissed() {
        if (_state.value.form?.isSaving == true) return
        _state.value = _state.value.copy(form = null)
    }

    /** Opens the goal's page: the goals (for its summary) and its reservations load together. */
    fun onGoalOpened(goalId: String) {
        if (_state.value.detail?.goalId != goalId) {
            _state.value = _state.value.copy(detail = GoalDetailState(goalId = goalId))
        }
        refresh()
    }

    fun onStatusChanged(goal: GoalSummary, status: GoalStatus) {
        val now = Instant.now().toString()
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching { goalRepository.setStatus(goal.id, status, updatedAt = now) }
            }
            result.fold(
                onSuccess = { refresh() },
                onFailure = { _state.value = _state.value.copy(detail = _state.value.detail?.copy(errorRes = Res.string.failure_save_goal)) },
            )
        }
    }

    /**
     * Completes a goal. A goal still holding reserved money asks first whether to release it, since
     * the money is usually spent on what it was saved for; otherwise it completes straight away.
     */
    fun onCompleteClicked(goal: GoalSummary) {
        val holdsReservations = _state.value.detail?.reservations.orEmpty().values.any { it > 0L }
        if (goal.fundingMode == GoalFundingMode.ALLOCATIONS && holdsReservations) {
            _state.value = _state.value.copy(completeCandidate = goal)
        } else {
            complete(goal, release = false)
        }
    }

    fun onCompleteDismissed() {
        _state.value = _state.value.copy(completeCandidate = null)
    }

    fun onCompleteConfirmed(release: Boolean) {
        val goal = _state.value.completeCandidate ?: return
        _state.value = _state.value.copy(completeCandidate = null)
        complete(goal, release)
    }

    private fun complete(goal: GoalSummary, release: Boolean) {
        val now = Instant.now().toString()
        val releaseOn = today().toString().takeIf { release }
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching { goalRepository.complete(goal.id, releaseOn = releaseOn, updatedAt = now) }
            }
            result.fold(
                onSuccess = { refresh() },
                onFailure = { showDetailFailure(it) },
            )
        }
    }

    fun onArchiveClicked(goal: GoalSummary) {
        _state.value = _state.value.copy(archiveCandidate = goal)
    }

    fun onArchiveDismissed() {
        _state.value = _state.value.copy(archiveCandidate = null)
    }

    fun onArchiveConfirmed(onSuccess: DeleteUndoHandler = {}) {
        val goal = _state.value.archiveCandidate ?: return
        val now = Instant.now().toString()
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching { goalRepository.archive(goal.id, archivedAt = now) }
            }
            result.fold(
                onSuccess = {
                    _state.value = _state.value.copy(archiveCandidate = null)
                    refresh()
                    onSuccess { undoDelete(goal.id, deletedAt = now) }
                },
                onFailure = {
                    _state.value = _state.value.copy(
                        archiveCandidate = null,
                        errorMessage = it.diagnostic(),
                    )
                },
            )
        }
    }

    private suspend fun undoDelete(goalId: String, deletedAt: String): Boolean {
        val restoredAt = Instant.now().toString()
        val result = withContext(ioDispatcher) {
            runCatching { goalRepository.restore(goalId, deletedAt, restoredAt) }
        }
        result.fold(
            onSuccess = { refresh() },
            onFailure = { _state.value = _state.value.copy(errorMessage = it.diagnostic()) },
        )
        return result.isSuccess
    }

    fun onSaveClicked() {
        val form = _state.value.form ?: return
        if (form.isSaving) return
        val draft = when (val save = form.check()) {
            is GoalSave.Invalid -> {
                _state.value = _state.value.copy(form = form.copy(problem = save.problem, errorField = save.field))
                return
            }
            is GoalSave.Ready -> save.draft
        }
        _state.value = _state.value.copy(form = form.copy(isSaving = true))
        val now = Instant.now().toString()
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { runCatching { goalRepository.save(form, draft, now) } }
            result.fold(
                onSuccess = { problem ->
                    _state.value = _state.value.copy(form = problem?.let { form.copy(problem = it) })
                    if (problem == null) refresh()
                },
                onFailure = { _state.value = _state.value.copy(form = form.copy(errorMessage = it.diagnostic())) },
            )
        }
    }

    fun onAddAllocationClicked(goal: GoalSummary, release: Boolean = false) {
        _state.value = _state.value.copy(
            allocationForm = goal.newAllocation(release, _state.value.accounts, _state.value.dedicatedAccountIds, _state.value.detail?.reservations.orEmpty(), today()),
        )
    }

    fun onEditAllocationClicked(allocation: GoalAllocation) {
        _state.value = _state.value.copy(allocationForm = allocation.toFormState())
    }

    fun onAllocationFormChanged(form: AllocationFormState) {
        if (_state.value.allocationForm?.isSaving == true) return
        _state.value = _state.value.copy(
            allocationForm = form.copy(
                problem = null,
                errorField = null,
                errorMessage = null,
                overAllocation = null,
            ),
        )
    }

    fun onAllocationFormDismissed() {
        if (_state.value.allocationForm?.isSaving == true) return
        _state.value = _state.value.copy(allocationForm = null)
    }

    /** Deletes the reservation being edited, from its sheet, with Undo. */
    fun onDeleteAllocationClicked(allocation: GoalAllocation, onSuccess: DeleteUndoHandler) {
        if (_state.value.allocationForm?.isSaving == true) return
        val now = Instant.now().toString()
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching { goalRepository.archiveAllocation(allocation.id, archivedAt = now) }
            }
            result.fold(
                onSuccess = {
                    // The root Undo snackbar must be reachable above the page, not behind a sheet.
                    _state.value = _state.value.copy(allocationForm = null)
                    refresh()
                    onSuccess {
                        val restored = withContext(ioDispatcher) {
                            runCatching { goalRepository.restoreAllocation(allocation.id, now, Instant.now().toString()) }
                        }
                        restored.onSuccess { refresh() }.onFailure(::showDetailFailure)
                        restored.isSuccess
                    }
                },
                onFailure = { showDetailFailure(it) },
            )
        }
    }

    private fun showDetailFailure(failure: Throwable) {
        val error = when (failure) {
            is NegativeGoalAllocationException -> Res.string.goal_delete_allocation_invalid
            is GoalFundingConflictException -> Res.string.goal_funding_conflict
            else -> Res.string.failure_save_goal_allocation
        }
        val detail = _state.value.detail
        _state.value = if (detail != null) {
            _state.value.copy(detail = detail.copy(errorRes = error))
        } else {
            _state.value.copy(actionErrorRes = error)
        }
    }

    /**
     * Saves an allocation. Reserving more than the account still holds stays valid — an account
     * value can legitimately drop after the plan was made — so the first attempt surfaces a
     * dismissible warning and a second confirms it.
     */
    fun onSaveAllocationClicked(confirmOverAllocation: Boolean = false) {
        val form = _state.value.allocationForm ?: return
        if (form.isSaving) return
        val draft = when (val save = form.check()) {
            is AllocationSave.Invalid -> {
                _state.value = _state.value.copy(allocationForm = form.copy(problem = save.problem, errorField = save.field))
                return
            }
            is AllocationSave.Ready -> save.draft
        }
        _state.value = _state.value.copy(allocationForm = form.copy(isSaving = true))
        val now = Instant.now().toString()
        viewModelScope.launch {
            val warningResult = if (confirmOverAllocation) {
                Result.success(null)
            } else {
                withContext(ioDispatcher) {
                    runCatching {
                        goalRepository.overAllocationWarning(
                            accountId = draft.accountId,
                            amountCents = draft.amountCents,
                            replacingAllocationId = form.id,
                        )
                    }
                }
            }
            if (warningResult.isFailure) {
                _state.value = _state.value.copy(allocationForm = form.copy(errorMessage = warningResult.exceptionOrNull()!!.diagnostic()))
                return@launch
            }
            val warning = warningResult.getOrNull()
            if (warning != null) {
                _state.value = _state.value.copy(
                    allocationForm = form.copy(overAllocation = warning),
                )
                return@launch
            }

            val result = withContext(ioDispatcher) { runCatching { goalRepository.save(form, draft, now) } }
            result.fold(
                onSuccess = { problem ->
                    _state.value = _state.value.copy(
                        allocationForm = problem?.let { form.copy(problem = it, errorField = AllocationFormField.AMOUNT.takeIf { _ -> it == GoalProblem.RELEASE_TOO_LARGE }) },
                    )
                    if (problem == null) refresh()
                },
                onFailure = { _state.value = _state.value.copy(allocationForm = form.copy(errorMessage = it.diagnostic())) },
            )
        }
    }

    private fun refresh() {
        viewModelScope.launch {
            _state.value = _state.value.copy(isLoading = _state.value.goals.isEmpty(), errorMessage = null, actionErrorRes = null)
            val result = withContext(ioDispatcher) {
                runCatching {
                    val goals = goalRepository.listActive()
                    LoadedGoalData(
                        goals = goals,
                        accounts = accountRepository.listActive(),
                        accountAllocations = goalRepository.accountAllocations(),
                        dedicatedAccountIds = goalRepository.dedicatedAccountIds(),
                        fundingAccounts = goals.associate { goal -> goal.id to goalRepository.accountReservations(goal.id).filterValues { it > 0L }.keys },
                    )
                }
            }
            _state.value = result.fold(
                onSuccess = { loaded ->
                    _state.value.copy(
                        goals = loaded.goals,
                        accounts = loaded.accounts,
                        accountAllocations = loaded.accountAllocations.associateBy { it.accountId },
                        dedicatedAccountIds = loaded.dedicatedAccountIds,
                        fundingAccounts = loaded.fundingAccounts,
                        today = today(),
                        isLoading = false,
                    )
                },
                onFailure = {
                    _state.value.copy(isLoading = false, errorMessage = it.diagnostic())
                },
            )
            _state.value.detail?.let { refreshDetail(it.goalId) }
        }
    }

    private fun refreshDetail(goalId: String) {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching { goalRepository.allocations(goalId) to goalRepository.accountReservations(goalId) }
            }
            result.fold(
                onSuccess = { allocations ->
                    val detail = _state.value.detail ?: return@fold
                    if (detail.goalId != goalId) return@fold
                    _state.value = _state.value.copy(detail = detail.copy(allocations = allocations.first, reservations = allocations.second, isLoading = false, errorRes = null))
                },
                onFailure = { _state.value = _state.value.copy(detail = _state.value.detail?.copy(isLoading = false, errorRes = Res.string.failure_load_goals)) },
            )
        }
    }
}

data class GoalsUiState(
    val goals: List<GoalSummary> = emptyList(),
    val accounts: List<AccountSummary> = emptyList(),
    val accountAllocations: Map<String, AccountAllocation> = emptyMap(),
    val dedicatedAccountIds: Set<String> = emptySet(),
    val today: LocalDate = LocalDate.now(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val form: GoalFormState? = null,
    val allocationForm: AllocationFormState? = null,
    val detail: GoalDetailState? = null,
    val archiveCandidate: GoalSummary? = null,
    val completeCandidate: GoalSummary? = null,
    val actionErrorRes: StringResource? = null,
    /** For each goal, the accounts it reserves money in. */
    val fundingAccounts: Map<String, Set<String>> = emptyMap(),
) {
    val activeGoals: List<GoalSummary> get() = goals.filter { it.status == GoalStatus.ACTIVE }
    val pausedGoals: List<GoalSummary> get() = goals.filter { it.status == GoalStatus.PAUSED }
    val completedGoals: List<GoalSummary> get() = goals.filter { it.status == GoalStatus.COMPLETED }

    /** Money still free in the accounts goals reserve from, from the canonical per-account figures. */
    val freeInReservedAccountsCents: Long
        get() = accountAllocations.values.filter { it.allocatedCents != 0L }.sumOf { it.unallocatedCents }
}

/** The open goal page and the reservations loaded for it. */
data class GoalDetailState(
    val goalId: String,
    val reservations: Map<String, Long> = emptyMap(),
    val allocations: List<GoalAllocation> = emptyList(),
    val errorRes: StringResource? = null,
    val isLoading: Boolean = true,
)

private data class LoadedGoalData(
    val goals: List<GoalSummary>,
    val accounts: List<AccountSummary>,
    val accountAllocations: List<AccountAllocation>,
    val dedicatedAccountIds: Set<String>,
    val fundingAccounts: Map<String, Set<String>>,
)

private fun Throwable.diagnostic(): String = message ?: javaClass.simpleName
