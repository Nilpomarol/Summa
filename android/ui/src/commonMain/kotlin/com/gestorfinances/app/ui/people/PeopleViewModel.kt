package com.gestorfinances.app.ui.people

import com.gestorfinances.app.ui.common.DeleteUndoHandler
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.AccountSummary
import com.gestorfinances.app.data.repository.MovementRepository
import com.gestorfinances.app.data.repository.MovementSummary
import com.gestorfinances.app.data.repository.PersonBalanceItem
import com.gestorfinances.app.data.repository.PersonRepository
import com.gestorfinances.app.data.repository.PersonSummary
import com.gestorfinances.app.notifications.NotificationRefresher
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PeopleViewModel(
    private val personRepository: PersonRepository,
    private val movementRepository: MovementRepository,
    private val accountRepository: AccountRepository,
    private val notificationRefresher: NotificationRefresher = NotificationRefresher.NoOp,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val _state = MutableStateFlow(PeopleUiState())
    val state: StateFlow<PeopleUiState> = _state.asStateFlow()

    /** A save under way: a second tap on the button must not record it twice. */
    private var saving = false

    /** Set while a settlement is being written, so a repeated tap cannot record it twice. */
    private var settlementSaveInFlight = false

    fun onScreenShown() {
        refreshPeople()
    }

    fun onAddClicked() {
        _state.value = _state.value.copy(form = PersonFormState())
    }

    fun onEditClicked(person: PersonSummary) {
        _state.value = _state.value.copy(form = person.toFormState())
    }

    fun onSettleUpClicked(person: PersonSummary) {
        val form = person.settlementForm(_state.value.accounts, LocalDate.now()) ?: return
        _state.value = _state.value.copy(settlementForm = form)
    }

    fun onSettlementFormChanged(form: SettlementFormState) {
        _state.value = _state.value.copy(
            settlementForm = form.copy(problem = null, errorField = null, errorMessage = null),
        )
    }

    fun onSettlementDismissed() {
        _state.value = _state.value.copy(settlementForm = null)
    }

    fun onSettlementSaveClicked() {
        if (settlementSaveInFlight) return
        val form = _state.value.settlementForm ?: return
        val draft = when (val save = form.check(_state.value.accounts)) {
            is SettlementSave.Invalid -> {
                _state.value = _state.value.copy(settlementForm = form.copy(problem = save.problem, errorField = save.field))
                return
            }
            is SettlementSave.Ready -> save.draft
        }
        val now = Instant.now().toString()

        settlementSaveInFlight = true
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching { movementRepository.createSettlement(draft, createdAt = now) }
            }
            settlementSaveInFlight = false
            result.fold(
                onSuccess = {
                    _state.value = _state.value.copy(settlementForm = null)
                    refreshPeople()
                    refreshNotifications()
                    // Saving reveals the person page again, which must show the settled balance.
                    reloadOpenDetail()
                },
                onFailure = {
                    _state.value = _state.value.copy(
                        settlementForm = form.copy(errorMessage = it.message ?: it.javaClass.simpleName),
                    )
                },
            )
        }
    }

    /** Opens the person page: [personId]'s balance, breakdown, and the accounts a settlement can use. */
    fun onPersonDetailOpened(personId: String) {
        refreshPeople()
        loadDetail(personId)
    }

    private fun reloadOpenDetail() {
        _state.value.detail?.person?.id?.let(::loadDetail)
    }

    /** A reload keeps the figures already shown rather than flashing a loading state. */
    private fun loadDetail(personId: String) {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching {
                    val person = requireNotNull(personRepository.getActive(personId)) { "Person not found." }
                    val items = personRepository.balanceItemsForPerson(personId)
                    val history = items.mapNotNull { item ->
                        movementRepository.getActive(item.sourceId)?.let { movement ->
                            PersonHistoryEntry(item, movement)
                        }
                    }
                    PersonDetailState(person = person, items = items, history = history)
                }
            }
            _state.value = result.fold(
                onSuccess = { _state.value.copy(detail = it, detailErrorMessage = null) },
                onFailure = { _state.value.copy(detailErrorMessage = it.message ?: it.javaClass.simpleName) },
            )
        }
    }

    fun onCopyMessageClicked() {
        val detail = _state.value.detail ?: return
        val message = buildPersonDebtMessage(detail.items, detail.person.balanceCents)
        _state.value = _state.value.copy(detail = detail.copy(copyMessage = message))
    }

    fun onCopyMessageHandled() {
        val detail = _state.value.detail ?: return
        _state.value = _state.value.copy(detail = detail.copy(copyMessage = null))
    }

    fun onArchiveClicked(person: PersonSummary) {
        _state.value = _state.value.copy(archiveCandidate = person)
    }

    fun onArchiveDismissed() {
        _state.value = _state.value.copy(archiveCandidate = null)
    }

    fun onArchiveConfirmed(onSuccess: DeleteUndoHandler = {}) {
        val person = _state.value.archiveCandidate ?: return
        val now = Instant.now().toString()
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching { personRepository.archive(person.id, archivedAt = now) }
            }
            result.fold(
                onSuccess = {
                    _state.value = _state.value.copy(archiveCandidate = null)
                    refreshPeople()
                    onSuccess { undoDelete(person.id, deletedAt = now) }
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

    private suspend fun undoDelete(personId: String, deletedAt: String): Boolean {
        val restoredAt = Instant.now().toString()
        val result = withContext(ioDispatcher) {
            runCatching { personRepository.restore(personId, deletedAt, restoredAt) }
        }
        result.fold(
            onSuccess = {
                refreshPeople()
                refreshNotifications()
            },
            onFailure = { _state.value = _state.value.copy(errorMessage = it.message ?: it.javaClass.simpleName) },
        )
        return result.isSuccess
    }

    fun onFormChanged(form: PersonFormState) {
        _state.value = _state.value.copy(form = form)
    }

    fun onFormDismissed() {
        _state.value = _state.value.copy(form = null)
    }

    fun onSaveClicked() {
        val form = _state.value.form ?: return
        val draft = when (val save = form.check()) {
            is PersonSave.Invalid -> {
                _state.value = _state.value.copy(form = form.copy(problem = save.problem, errorField = save.field))
                return
            }
            is PersonSave.Ready -> save.draft
        }
        val now = Instant.now().toString()

        if (saving) return
        saving = true
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { runCatching { personRepository.save(form, draft, now) } }
            result.fold(
                onSuccess = {
                    _state.value = _state.value.copy(form = null)
                    refreshPeople()
                    reloadOpenDetail()
                },
                onFailure = {
                    _state.value = _state.value.copy(
                        form = form.copy(errorMessage = it.message ?: it.javaClass.simpleName),
                    )
                },
            )
        }.invokeOnCompletion { saving = false }
    }

    private fun refreshPeople() {
        viewModelScope.launch {
            // Only a first load shows as loading: a reload keeps the list on screen.
            _state.value = _state.value.copy(isLoading = _state.value.people.isEmpty(), errorMessage = null)
            val result = withContext(ioDispatcher) {
                runCatching {
                    LoadedPeopleData(
                        people = personRepository.listActive(),
                        accounts = accountRepository.listActive(),
                    )
                }
            }
            _state.value = result.fold(
                onSuccess = {
                    _state.value.copy(
                        people = it.people,
                        accounts = it.accounts,
                        isLoading = false,
                    )
                },
                onFailure = {
                    _state.value.copy(
                        isLoading = false,
                        errorMessage = it.message ?: it.javaClass.simpleName,
                    )
                },
            )
        }
    }

    private fun refreshNotifications() {
        viewModelScope.launch {
            withContext(ioDispatcher) {
                runCatching { notificationRefresher.refreshNotifications() }
            }
        }
    }
}

data class PeopleUiState(
    val people: List<PersonSummary> = emptyList(),
    val accounts: List<AccountSummary> = emptyList(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val form: PersonFormState? = null,
    val settlementForm: SettlementFormState? = null,
    /** The person page, once loaded. */
    val detail: PersonDetailState? = null,
    val detailErrorMessage: String? = null,
    val archiveCandidate: PersonSummary? = null,
)

data class PersonHistoryEntry(
    val item: PersonBalanceItem,
    val movement: MovementSummary,
)

data class PersonDetailState(
    val person: PersonSummary,
    val items: List<PersonBalanceItem> = emptyList(),
    val history: List<PersonHistoryEntry> = emptyList(),
    val copyMessage: PersonDebtMessage? = null,
)

private data class LoadedPeopleData(
    val people: List<PersonSummary>,
    val accounts: List<AccountSummary>,
)

val PeopleUiState.totalOwedToUserCents: Long
    get() = people.filter { it.balanceCents > 0L }.sumOf { it.balanceCents }

val PeopleUiState.totalUserOwesCents: Long
    get() = people.filter { it.balanceCents < 0L }.sumOf { -it.balanceCents }

val PeopleUiState.netBalanceCents: Long
    get() = people.sumOf { it.balanceCents }
