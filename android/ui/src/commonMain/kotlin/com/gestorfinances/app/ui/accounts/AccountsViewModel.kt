package com.gestorfinances.app.ui.accounts

import com.gestorfinances.app.ui.common.DeleteUndoHandler
import com.gestorfinances.app.data.repository.PersonDraft
import kotlinx.coroutines.CoroutineDispatcher
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gestorfinances.app.data.repository.AccountAllocation
import com.gestorfinances.app.data.repository.AccountGoalReservation
import com.gestorfinances.app.data.repository.GoalRepository
import com.gestorfinances.app.data.repository.AccountLedgerEntry
import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.AccountSummary
import com.gestorfinances.app.data.repository.AccountOwnershipKind
import com.gestorfinances.app.data.repository.ContributionDirection
import com.gestorfinances.app.data.repository.MovementRepository
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.data.repository.PersonRepository
import com.gestorfinances.app.data.repository.PersonSummary
import com.gestorfinances.app.notifications.NotificationRefresher
import com.gestorfinances.app.ui.common.EntityColorPalette
import com.gestorfinances.app.ui.common.sortedByDisplayOrderThenName
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AccountsViewModel(
    private val accountRepository: AccountRepository,
    private val goalRepository: GoalRepository,
    private val movementRepository: MovementRepository,
    private val templateRepository: TemplateRepository,
    private val notificationRefresher: NotificationRefresher = NotificationRefresher.NoOp,
    private val personRepository: PersonRepository? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val archiving = AccountArchiving(accountRepository, movementRepository, templateRepository, goalRepository)
    private val _state = MutableStateFlow(AccountsUiState())
    val state: StateFlow<AccountsUiState> = _state.asStateFlow()

    /** A save under way: a second tap on the button must not record it twice. */
    private var saving = false
    private var addFormRequested = false

    /** Set while a contribution is being written, so a repeated tap cannot record it twice. */
    private var contributionSaveInFlight = false

    /** Opens the new-account form once the next load finishes, so its defaults see real data. */
    fun onAddRequested() {
        addFormRequested = true
    }

    fun onScreenShown() {
        refreshAccounts()
        reloadFlow()
    }

    fun onAddClicked() {
        _state.value = _state.value.copy(
            form = newAccountForm(_state.value.accounts, _state.value.people, EntityColorPalette.first().hex),
        )
    }

    fun onContributionClicked(account: AccountSummary) = showContributionFor(account.id)

    fun onWithdrawalClicked(account: AccountSummary) =
        showContributionFor(account.id, direction = ContributionDirection.OUT)

    /** Opens the member-money form for a shared account, in the given direction. */
    private fun showContributionFor(
        accountId: String,
        direction: ContributionDirection = ContributionDirection.IN,
    ) {
        _state.value = _state.value.copy(
            contributionForm = ContributionFormState(
                sharedAccountId = accountId,
                direction = direction,
                date = LocalDate.now().toString(),
            ),
        )
    }

    /** Opens the contribution form on an existing contribution so it can be corrected. */
    fun editContribution(id: String) {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching { requireNotNull(accountRepository.getContribution(id)) { "Contribution not found." } }
            }
            _state.value = result.fold(
                onSuccess = { recorded ->
                    _state.value.copy(contributionForm = recorded.toFormState())
                },
                onFailure = { _state.value.copy(errorMessage = it.message ?: it.javaClass.simpleName) },
            )
        }
    }

    fun onContributionFormChanged(form: ContributionFormState) {
        _state.value = _state.value.copy(contributionForm = form.copy(problem = null, errorMessage = null))
    }

    fun onContributionDismissed() {
        _state.value = _state.value.copy(contributionForm = null)
    }

    fun onContributionSaveClicked() {
        if (contributionSaveInFlight) return
        val form = _state.value.contributionForm ?: return
        val draft = when (val save = form.check()) {
            is ContributionSave.Invalid -> {
                _state.value = _state.value.copy(contributionForm = form.copy(problem = save.problem))
                return
            }
            is ContributionSave.Ready -> save.draft
        }
        val now = Instant.now().toString()
        contributionSaveInFlight = true
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { runCatching { accountRepository.save(form, draft, now) } }
            contributionSaveInFlight = false
            result.fold(
                onSuccess = {
                    _state.value = _state.value.copy(contributionForm = null)
                    refreshAccounts()
                    // The account page the form was opened over now holds different figures.
                    reloadFlow()
                },
                onFailure = { _state.value = _state.value.copy(contributionForm = form.copy(errorMessage = it.message ?: it.javaClass.simpleName)) },
            )
        }
    }

    fun onEditClicked(account: AccountSummary) {
        _state.value = _state.value.copy(form = account.toFormState(_state.value.people, EntityColorPalette.first().hex))
    }

    fun onOwnershipChanged(kind: AccountOwnershipKind) {
        val form = _state.value.form ?: return
        val members = if (form.members.isEmpty()) defaultMemberForms(_state.value.people) else form.members
        onFormChanged(form.copy(ownershipKind = kind, members = members))
    }

    /** Creates a person from the account form and adds them to it as a member. */
    fun onCreatePersonForAccount(name: String) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        viewModelScope.launch {
            val now = Instant.now().toString()
            val personId = UUID.randomUUID().toString()
            val result = withContext(ioDispatcher) {
                runCatching {
                    val people = requireNotNull(personRepository) { "Person repository is unavailable." }
                    people.create(
                        PersonDraft(id = personId, name = trimmedName, avatar = null, color = null, notes = null),
                        createdAt = now,
                    )
                    people.listActive()
                }
            }
            result.fold(
                onSuccess = { people ->
                    val form = _state.value.form ?: return@fold
                    _state.value = _state.value.copy(
                        people = people,
                        form = form.edited(
                            form.copy(
                                members = form.members + AccountMemberFormState(personId, trimmedName, true, "0,00", "0,00"),
                                problem = null,
                                errorField = null,
                            ),
                        ),
                    )
                },
                onFailure = {
                    _state.value = _state.value.copy(
                        form = _state.value.form?.copy(errorMessage = it.message ?: it.javaClass.simpleName),
                    )
                },
            )
        }
    }

    fun onMoveUpClicked(account: AccountSummary) {
        moveAccount(account, offset = -1)
    }

    fun onMoveDownClicked(account: AccountSummary) {
        moveAccount(account, offset = 1)
    }

    fun onArchiveClicked(account: AccountSummary) {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { runCatching { archiving.candidate(account) } }
            _state.value = result.fold(
                onSuccess = { candidate -> _state.value.copy(archiveCandidate = candidate) },
                onFailure = { _state.value.copy(errorMessage = it.message ?: it.javaClass.simpleName) },
            )
        }
    }

    /** The account as it stands now with its ledger and its goals: the page shows all, so all load together. */
    private fun loadFlow(accountId: String): AccountFlowDetailState =
        AccountFlowDetailState(
            account = requireNotNull(accountRepository.getActive(accountId)) { "Account not found." },
            entries = movementRepository.listActiveForAccount(accountId),
            goals = goalRepository.accountGoalReservations(accountId),
        )

    /** Reloads an open account page in place after its data changed, without a loading flash. */
    private fun reloadFlow() {
        val open = _state.value.flowDetail ?: return
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { runCatching { loadFlow(open.account.id) } }
            result.onSuccess { fresh ->
                if (_state.value.flowDetail?.account?.id == fresh.account.id) {
                    _state.value = _state.value.copy(flowDetail = fresh)
                }
            }
        }
    }

    /** Opens the account page: the account with its ledger, plus the accounts and people its forms use. */
    fun onAccountDetailOpened(accountId: String) {
        refreshAccounts()
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { runCatching { loadFlow(accountId) } }
            _state.value = result.fold(
                onSuccess = { fresh -> _state.value.copy(flowDetail = fresh) },
                onFailure = { error ->
                    val message = error.message ?: error.javaClass.simpleName
                    val open = _state.value.flowDetail
                    if (open != null) {
                        _state.value.copy(flowDetail = open.copy(errorMessage = message))
                    } else {
                        _state.value.copy(errorMessage = message)
                    }
                },
            )
        }
    }

    fun onArchiveDismissed() {
        _state.value = _state.value.copy(archiveCandidate = null)
    }

    fun onArchiveConfirmed(onSuccess: DeleteUndoHandler = {}) {
        val account = _state.value.archiveCandidate?.account ?: return
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { runCatching { archiving.archive(account) } }
            result.fold(
                onSuccess = {
                    _state.value = _state.value.copy(archiveCandidate = null)
                    refreshAccounts()
                    refreshNotifications()
                    onSuccess { undoDelete(it) }
                },
                onFailure = {
                    _state.value = _state.value.copy(
                        archiveCandidate = null,
                        errorMessage = it.message ?: it.javaClass.simpleName,
                    )
                },
            )
        }
    }

    private suspend fun undoDelete(archived: ArchivedAccount): Boolean {
        val result = withContext(ioDispatcher) { runCatching { archiving.undo(archived) } }
        result.fold(
            onSuccess = {
                refreshAccounts()
                refreshNotifications()
            },
            onFailure = { _state.value = _state.value.copy(errorMessage = it.message ?: it.javaClass.simpleName) },
        )
        return result.isSuccess
    }

    fun onFormChanged(form: AccountFormState) {
        _state.value = _state.value.copy(form = form)
    }

    fun onFormDismissed() {
        _state.value = _state.value.copy(form = null)
    }

    fun onSaveClicked() {
        val form = _state.value.form ?: return
        val draft = when (val save = form.check()) {
            is AccountSave.Invalid -> {
                _state.value = _state.value.copy(form = form.copy(problem = save.problem, errorField = save.field))
                return
            }
            is AccountSave.Ready -> save.draft
        }
        val now = Instant.now().toString()

        if (saving) return
        saving = true
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { runCatching { accountRepository.save(form, draft, now) } }
            result.fold(
                onSuccess = { refused ->
                    if (refused != null) {
                        _state.value = _state.value.copy(form = form.copy(problem = refused.problem, errorField = refused.field))
                        return@fold
                    }
                    _state.value = _state.value.copy(form = null)
                    refreshAccounts()
                    refreshNotifications()
                    reloadFlow()
                },
                onFailure = {
                    _state.value = _state.value.copy(
                        form = form.copy(errorMessage = it.message ?: it.javaClass.simpleName),
                    )
                },
            )
        }.invokeOnCompletion { saving = false }
    }

    private fun refreshAccounts() {
        viewModelScope.launch {
            // Only a first load shows as loading: a reload keeps the list on screen.
            _state.value = _state.value.copy(isLoading = _state.value.accounts.isEmpty(), errorMessage = null)
            val result = withContext(ioDispatcher) {
                runCatching {
                    val accounts = accountRepository.listActive()
                    val allocations = goalRepository.accountAllocations()
                    val people = personRepository?.listActive().orEmpty()
                    // The last twelve month ends, oldest first: the hero's trend line and this month's change.
                    val thisMonth = YearMonth.now()
                    val monthEnds = (12 downTo 1).map { back ->
                        accountRepository.netWorthAsOf(thisMonth.minusMonths(back.toLong()).atEndOfMonth().toString())
                    }
                    LoadedAccounts(accounts, allocations, people, monthEnds)
                }
            }
            _state.value = result.fold(
                onSuccess = { _state.value.copy(accounts = it.accounts, accountAllocations = it.allocations.associateBy { row -> row.accountId }, netWorthMonthEndsCents = it.netWorthMonthEndsCents, people = it.people, isLoading = false) },
                onFailure = {
                    _state.value.copy(
                        isLoading = false,
                        errorMessage = it.message ?: it.javaClass.simpleName,
                    )
                },
            )
            if (addFormRequested && result.isSuccess) {
                addFormRequested = false
                onAddClicked()
            }
        }
    }

    private fun refreshNotifications() {
        viewModelScope.launch {
            withContext(ioDispatcher) {
                runCatching { notificationRefresher.refreshNotifications() }
            }
        }
    }

    private fun moveAccount(account: AccountSummary, offset: Int) {
        val ordered = _state.value.accounts
            .sortedByDisplayOrderThenName(displayOrder = { it.displayOrder }, name = { it.name })
            .toMutableList()
        val fromIndex = ordered.indexOfFirst { it.id == account.id }
        val toIndex = (fromIndex + offset).coerceIn(0, ordered.lastIndex)
        if (fromIndex == -1 || fromIndex == toIndex) return

        val moved = ordered.removeAt(fromIndex)
        ordered.add(toIndex, moved)
        val now = Instant.now().toString()

        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching { accountRepository.reorder(ordered.map { it.id }, updatedAt = now) }
            }
            result.fold(
                onSuccess = { refreshAccounts() },
                onFailure = {
                    _state.value = _state.value.copy(errorMessage = it.message ?: it.javaClass.simpleName)
                },
            )
        }
    }
}

data class AccountsUiState(
    val accounts: List<AccountSummary> = emptyList(),
    val accountAllocations: Map<String, AccountAllocation> = emptyMap(),
    /** Net worth at each of the last twelve month ends, oldest first; the last is last month's. */
    val netWorthMonthEndsCents: List<Long> = emptyList(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val form: AccountFormState? = null,
    val archiveCandidate: AccountArchiveCandidate? = null,
    val flowDetail: AccountFlowDetailState? = null,
    val people: List<PersonSummary> = emptyList(),
    val contributionForm: ContributionFormState? = null,
)

private data class LoadedAccounts(
    val accounts: List<AccountSummary>,
    val allocations: List<AccountAllocation>,
    val people: List<PersonSummary>,
    val netWorthMonthEndsCents: List<Long>,
)

data class AccountFlowDetailState(
    val account: AccountSummary,
    val entries: List<AccountLedgerEntry> = emptyList(),
    /** The goals holding money in this account. */
    val goals: List<AccountGoalReservation> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
)
