package com.gestorfinances.app.ui.recurring

import com.gestorfinances.app.data.repository.RecurringMonth
import com.gestorfinances.app.data.repository.BudgetRepository
import com.gestorfinances.app.domain.rules.RecurringMatcher
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gestorfinances.app.data.FinancialDataRevision
import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.AccountSummary
import com.gestorfinances.app.data.repository.CategoryRecord
import com.gestorfinances.app.data.repository.CategoryRepository
import com.gestorfinances.app.data.repository.MovementRepository
import com.gestorfinances.app.data.repository.PersonDraft
import com.gestorfinances.app.data.repository.MovementSummary
import com.gestorfinances.app.data.repository.MovementType
import com.gestorfinances.app.data.repository.PersonRepository
import com.gestorfinances.app.data.repository.PersonSummary
import com.gestorfinances.app.data.repository.SplitParticipantKind
import com.gestorfinances.app.data.repository.SplitRepository
import com.gestorfinances.app.data.repository.TemplateOccurrences
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.data.repository.TemplateSplitConfig
import com.gestorfinances.app.data.repository.TemplateStatus
import com.gestorfinances.app.data.repository.TemplateSummary
import com.gestorfinances.app.data.repository.TagRepository
import com.gestorfinances.app.data.repository.TagSummary
import com.gestorfinances.app.data.repository.occurrenceSplit
import com.gestorfinances.app.data.repository.TripRepository
import com.gestorfinances.app.data.repository.TripSummary
import com.gestorfinances.app.domain.rules.DetectedRecurringCandidate
import com.gestorfinances.app.notifications.NotificationRefresher
import com.gestorfinances.app.ui.common.DeleteUndoHandler
import com.gestorfinances.app.ui.movements.ExpenseKind
import com.gestorfinances.app.ui.movements.MovementReferences
import com.gestorfinances.app.ui.movements.SplitEditorState
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class RecurringViewModel(
    private val templateRepository: TemplateRepository,
    private val accountRepository: AccountRepository,
    private val categoryRepository: CategoryRepository,
    private val tripRepository: TripRepository,
    private val tagRepository: TagRepository,
    private val movementRepository: MovementRepository,
    private val splitRepository: SplitRepository,
    private val personRepository: PersonRepository,
    private val budgetRepository: BudgetRepository? = null,
    private val notificationRefresher: NotificationRefresher = NotificationRefresher.NoOp,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val today: () -> LocalDate = { LocalDate.now() },
    private val financialDataRevision: FinancialDataRevision = FinancialDataRevision(),
) : ViewModel() {
    private val items = RecurringItems(templateRepository, movementRepository, accountRepository, splitRepository)
    private val _state = MutableStateFlow(RecurringUiState())
    val state: StateFlow<RecurringUiState> = _state.asStateFlow()

    init {
        // Any committed financial write, this view model's own or another overlay's, reloads it.
        viewModelScope.launch {
            financialDataRevision.value.drop(1).collect { onScreenShown() }
        }
    }

    /** Set synchronously while a confirmed occurrence is being written, so a repeated tap cannot
     * record the same occurrence twice. */
    private var confirmInFlight = false

    fun onScreenShown() {
        refresh()
        _state.value.historyDetail?.templateId?.let(::onDetailOpened)
    }

    fun resetForMenuNavigation() {
        historyJob?.cancel()
        _state.value = RecurringUiState()
        refresh()
    }

    fun onAddClicked() {
        _state.value = _state.value.copy(form = _state.value.references.newTemplateForm(today()))
    }

    fun onEditClicked(template: TemplateSummary) {
        _state.value = _state.value.copy(form = template.toFormState())
        if (template.type == MovementType.EXPENSE && template.expectedRefundCents == null) viewModelScope.launch {
            val suggestion = withContext(ioDispatcher) {
                runCatching { templateRepository.suggestedRefund(template.id) }.getOrNull()
            } ?: return@launch
            val form = _state.value.form ?: return@launch
            if (form.id == template.id) _state.value = _state.value.copy(form = form.copy(suggestedRefund = suggestion))
        }
    }

    private var historyJob: Job? = null

    fun onDetailOpened(templateId: String) {
        if (_state.value.templates.none { it.id == templateId }) return
        val loading = RecurringHistoryDetailState(templateId, isLoading = true)
        historyJob?.cancel()
        _state.value = _state.value.copy(historyDetail = loading)
        historyJob = viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching { movementRepository.listActiveForTemplate(templateId) }
            }
            if (_state.value.historyDetail?.templateId != templateId) return@launch
            _state.value = _state.value.copy(
                historyDetail = loading.copy(
                    isLoading = false,
                    movements = result.getOrDefault(emptyList()),
                    errorMessage = result.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName },
                ),
            )
        }
    }

    fun onHistoryDismissed(templateId: String) {
        if (_state.value.historyDetail?.templateId == templateId) {
            historyJob?.cancel()
            _state.value = _state.value.copy(historyDetail = null)
        }
    }

    fun onFormChanged(form: TemplateFormState) {
        _state.value = _state.value.copy(form = _state.value.references.edited(_state.value.form, form))
    }

    /**
     * Who the item is for: the owner, shared, or another person. Shared starts from the account's
     * default member shares on a shared account, and from the owner alone on the owner's own, as
     * it does in the movement form.
     */
    fun onSharingSelected(owner: ExpenseKind) {
        val form = _state.value.form ?: return
        onFormChanged(form.copy(sharing = owner, sharingChosen = true))
    }

    fun onSplitEditorChanged(editor: SplitEditorState) {
        val form = _state.value.form ?: return
        onFormChanged(form.copy(splitEditor = editor, sharingChosen = true))
    }

    fun onSharingPersonSelected(personId: String?) {
        val form = _state.value.form ?: return
        onFormChanged(form.copy(sharingPersonId = personId, sharingChosen = true))
    }

    /** Adds a new person to the shared income's allocation, as the movement form's split editor does. */
    fun onCreatePersonInSplit(name: String) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        val personId = UUID.randomUUID().toString()
        val now = Instant.now().toString()
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching {
                    personRepository.create(
                        PersonDraft(id = personId, name = trimmedName, avatar = null, color = null, notes = null),
                        createdAt = now,
                    )
                    personRepository.listActive()
                }
            }
            result.fold(
                onSuccess = { people ->
                    // The person exists now, whether or not this template is ever saved.
                    financialDataRevision.markChanged()
                    val form = _state.value.form
                    _state.value = _state.value.copy(
                        people = people,
                        form = form?.copy(
                            splitEditor = form.splitEditor?.withPersonToggled(personId),
                            sharingChosen = true,
                        ),
                    )
                },
                onFailure = ::showError,
            )
        }
    }

    fun onFormDismissed() {
        _state.value = _state.value.copy(form = null)
    }

    fun onPauseClicked(template: TemplateSummary) = changeStatus(template.id, TemplateStatus.PAUSED)

    fun onResumeClicked(template: TemplateSummary) = changeStatus(template.id, TemplateStatus.ACTIVE)

    fun onEndClicked(template: TemplateSummary) {
        _state.value = _state.value.copy(endCandidate = template)
    }

    fun onEndDismissed() {
        _state.value = _state.value.copy(endCandidate = null)
    }

    fun onEndConfirmed() {
        val template = _state.value.endCandidate ?: return
        _state.value = _state.value.copy(endCandidate = null)
        changeStatus(template.id, TemplateStatus.ENDED)
    }

    /** A reminder tapped before the items had loaded, to open once they have. */
    private var pendingConfirmTemplateId: String? = null

    fun onConfirmClicked(prompt: DuePrompt) {
        _state.value = _state.value.copy(confirmPrompt = prompt.confirmForm())
    }

    /**
     * Opens the confirm sheet for [templateId]'s next occurrence, as a tapped reminder asks: the
     * one already due, or the one coming if it is not due yet. Waits for the items to load.
     */
    fun onConfirmRequested(templateId: String) {
        val state = _state.value
        val template = state.templates.firstOrNull { it.id == templateId }
        if (template == null) {
            // Not loaded yet (the app is just starting): the load opens it. A stale id is dropped there.
            pendingConfirmTemplateId = templateId
            refresh()
            return
        }
        pendingConfirmTemplateId = null
        if (template.status != TemplateStatus.ACTIVE) return
        promptFor(templateId)?.let(::onConfirmClicked)
    }

    /** The confirm sheet's quieter choices, each on the prompt it was opened for. */
    fun onConfirmSkipClicked(onSkipped: DeleteUndoHandler = {}) = confirmedPrompt()?.let { onSkipClicked(it, onSkipped) }

    fun onConfirmSkipAllClicked(onSkipped: DeleteUndoHandler = {}) = confirmedPrompt()?.let { onSkipAllClicked(it, onSkipped) }

    fun onConfirmAlreadyRecordedClicked() = confirmedPrompt()?.let(::onAlreadyRecordedClicked)

    private fun confirmedPrompt(): DuePrompt? {
        val templateId = _state.value.confirmPrompt?.templateId ?: return null
        _state.value = _state.value.copy(confirmPrompt = null)
        return promptFor(templateId)
    }

    /** The item's due occurrence, or its next one when a reminder opened it ahead of its date. */
    private fun promptFor(templateId: String): DuePrompt? {
        val state = _state.value
        return state.duePrompts.firstOrNull { it.template.id == templateId }
            ?: state.templates.firstOrNull { it.id == templateId }
                ?.let { DuePrompt(template = it, dueDate = it.nextDueDate, pendingCount = 1) }
    }

    fun onConfirmFormChanged(prompt: ConfirmPromptState) {
        _state.value = _state.value.copy(
            confirmPrompt = prompt.copy(problem = null, errorField = null, errorMessage = null),
        )
    }

    fun onConfirmDismissed() {
        _state.value = _state.value.copy(confirmPrompt = null)
    }

    fun onConfirmSaveClicked() {
        if (confirmInFlight) return
        val prompt = _state.value.confirmPrompt ?: return
        val template = _state.value.templates.firstOrNull { it.id == prompt.templateId } ?: return
        val checked = when (val save = prompt.check()) {
            is ConfirmSave.Invalid -> {
                _state.value = _state.value.copy(confirmPrompt = prompt.copy(problem = save.problem, errorField = save.field))
                return
            }
            is ConfirmSave.Ready -> save
        }
        confirmInFlight = true
        _state.value = _state.value.copy(confirmPrompt = prompt.copy(isSaving = true))
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { runCatching { items.record(template, prompt, checked) } }
            confirmInFlight = false
            result.fold(
                onSuccess = {
                    _state.value = _state.value.copy(confirmPrompt = null)
                    financialDataRevision.markChanged()
                    refreshNotifications()
                },
                onFailure = {
                    _state.value = _state.value.copy(
                        confirmPrompt = prompt.copy(errorMessage = it.message ?: it.javaClass.simpleName),
                    )
                    // The item may have changed elsewhere: reload so a retry works on what is stored now.
                    refresh()
                },
            )
        }
    }

    /** Skips the occurrence; [onSkipped] is handed the way back to the date it was on. */
    fun onSkipClicked(prompt: DuePrompt, onSkipped: DeleteUndoHandler = {}) = skip(prompt.template, null, onSkipped)

    fun onSkipAllClicked(prompt: DuePrompt, onSkipped: DeleteUndoHandler = {}) = skip(prompt.template, today(), onSkipped)

    private fun skip(template: TemplateSummary, upTo: LocalDate?, onSkipped: DeleteUndoHandler) {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { runCatching { items.skip(template, upTo) } }
            result.fold(
                onSuccess = { skipped ->
                    financialDataRevision.markChanged()
                    refreshNotifications()
                    onSkipped {
                        val restored = withContext(ioDispatcher) { runCatching { items.undo(skipped) } }
                        val changed = restored.onFailure(::showError).getOrDefault(false)
                        if (changed) refreshNotifications()
                        changed
                    }
                },
                onFailure = {
                    // The item may have changed elsewhere: reload first, since the reload clears the error.
                    refresh().join()
                    showError(it)
                },
            )
        }
    }

    /** Opens the unlinked past payments that could be [template]'s, to link several at once. */
    fun onLinkPaymentsClicked(template: TemplateSummary) {
        _state.value = _state.value.copy(bulkLink = BulkLinkState(template = template))
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching {
                    val movements = movementRepository.listActive()
                    RecurringMatcher.pastCandidates(template, movements, today()) to movements.filter { it.templateId == template.id }
                }
            }
            val current = _state.value.bulkLink?.takeIf { it.template.id == template.id } ?: return@launch
            val (candidates, linked) = result.getOrDefault(emptyList<MovementSummary>() to emptyList())
            _state.value = _state.value.copy(
                bulkLink = current.copy(
                    candidates = candidates,
                    onePerOccurrenceIds = RecurringMatcher.onePerOccurrence(template, candidates, linked),
                    isLoading = false,
                    errorMessage = result.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName },
                ),
            )
        }
    }

    fun onLinkPaymentToggled(movementId: String) {
        val link = _state.value.bulkLink ?: return
        val selected = if (movementId in link.selectedIds) link.selectedIds - movementId else link.selectedIds + movementId
        _state.value = _state.value.copy(bulkLink = link.copy(selectedIds = selected))
    }

    /** Ticks one payment per expected date (or clears them, once they all are). */
    fun onLinkPaymentsMarkAllClicked() {
        val link = _state.value.bulkLink ?: return
        val selected = if (link.allMarked) emptySet() else link.onePerOccurrenceIds
        _state.value = _state.value.copy(bulkLink = link.copy(selectedIds = selected))
    }

    fun onLinkPaymentsDismissed() {
        _state.value = _state.value.copy(bulkLink = null)
    }

    /**
     * Links the picked payments to the item; any of its occurrences they already cover, up to the
     * latest of them (and its margin), no longer come due.
     */
    fun onLinkPaymentsConfirmed() {
        val link = _state.value.bulkLink ?: return
        val picked = link.candidates.filter { it.id in link.selectedIds }
        if (picked.isEmpty()) return
        val template = link.template
        _state.value = _state.value.copy(bulkLink = null)
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { runCatching { items.linkPayments(template, picked) } }
            result.fold(
                onSuccess = {
                    financialDataRevision.markChanged()
                    refreshNotifications()
                },
                onFailure = ::showError,
            )
        }
    }

    /** Opens the movements that could be [prompt]'s occurrence already recorded by hand. */
    fun onAlreadyRecordedClicked(prompt: DuePrompt) {
        _state.value = _state.value.copy(linkPicker = LinkPickerState(prompt = prompt))
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching { RecurringMatcher.recordedCandidates(prompt.template, movementRepository.listActive()) }
            }
            val picker = _state.value.linkPicker?.takeIf { it.prompt == prompt } ?: return@launch
            _state.value = _state.value.copy(
                linkPicker = picker.copy(
                    candidates = result.getOrDefault(emptyList()),
                    isLoading = false,
                    errorMessage = result.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName },
                ),
            )
        }
    }

    fun onLinkPickerDismissed() {
        _state.value = _state.value.copy(linkPicker = null)
    }

    /** Links [movement] as the picked prompt's occurrence, which then no longer comes due. */
    fun onRecordedMovementPicked(movement: MovementSummary) {
        val template = _state.value.linkPicker?.prompt?.template ?: return
        _state.value = _state.value.copy(linkPicker = null)
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { runCatching { items.linkAsNext(template, movement.id) } }
            result.fold(
                onSuccess = {
                    financialDataRevision.markChanged()
                    refreshNotifications()
                },
                onFailure = ::showError,
            )
        }
    }

    fun onDeleteClicked(template: TemplateSummary) {
        _state.value = _state.value.copy(deleteCandidate = template)
    }

    fun onDeleteDismissed() {
        _state.value = _state.value.copy(deleteCandidate = null)
    }

    fun onDeleteConfirmed(onSuccess: DeleteUndoHandler = {}) {
        val template = _state.value.deleteCandidate ?: return
        _state.value = _state.value.copy(deleteCandidate = null)
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { runCatching { items.delete(template.id) } }
            result.fold(
                onSuccess = { deleted ->
                    financialDataRevision.markChanged()
                    refreshNotifications()
                    onSuccess { undoDelete(deleted) }
                },
                onFailure = ::showError,
            )
        }
    }

    fun onSaveClicked() {
        val form = _state.value.form ?: return
        if (form.isSaving) return
        val draft = when (val save = form.check(_state.value.references)) {
            is TemplateSave.Invalid -> {
                // Who it is for sits under Més detalls: open it, or the error would not be seen.
                val hidden = save.field == TemplateFormField.PERSON || save.field == TemplateFormField.SPLIT
                _state.value = _state.value.copy(
                    form = form.copy(problem = save.problem, errorField = save.field, showOptional = form.showOptional || hidden),
                )
                return
            }
            is TemplateSave.Ready -> save.draft
        }
        val now = Instant.now().toString()
        _state.value = _state.value.copy(form = form.copy(isSaving = true))
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { runCatching { templateRepository.save(form, draft, now) } }
            result.fold(
                onSuccess = {
                    _state.value = _state.value.copy(form = null)
                    financialDataRevision.markChanged()
                    refreshNotifications()
                },
                onFailure = {
                    _state.value = _state.value.copy(
                        form = form.copy(errorMessage = it.message ?: it.javaClass.simpleName),
                    )
                },
            )
        }
    }

    private fun changeStatus(id: String, status: TemplateStatus) {
        val now = Instant.now().toString()
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching { templateRepository.setStatus(id, status, updatedAt = now) }
            }
            result.fold(
                onSuccess = {
                    financialDataRevision.markChanged()
                    refreshNotifications()
                },
                onFailure = ::showError,
            )
        }
    }

    private fun showError(throwable: Throwable) {
        _state.value = _state.value.copy(errorMessage = throwable.message ?: throwable.javaClass.simpleName)
    }

    private var refreshJob: Job? = null

    private fun refresh(): Job {
        refreshJob?.cancel()
        return viewModelScope.launch {
            _state.value = _state.value.copy(isLoading = true, errorMessage = null)
            val date = today()
            val currentMonth = YearMonth.from(date)
            val result = withContext(ioDispatcher) {
                runCatching {
                    LoadedRecurringData(
                        templates = templateRepository.listActive(),
                        accounts = accountRepository.listActive(),
                        categories = categoryRepository.listActive(),
                        trips = tripRepository.listActive(),
                        tags = tagRepository.listActive(),
                        people = personRepository.listActive(),
                        occurrenceCounts = movementRepository.countsByTemplate(currentMonth),
                    ).let { loaded ->
                        loaded to budgetRepository?.recurringMonth(currentMonth, date, loaded.templates)
                    }
                }
            }
            _state.value = result.fold(
                onSuccess = { (it, month) ->
                    _state.value.copy(
                        templates = it.templates,
                        accounts = it.accounts,
                        categories = it.categories,
                        trips = it.trips,
                        tags = it.tags,
                        people = it.people,
                        duePrompts = it.templates.toDuePrompts(date),
                        month = month,
                        today = date,
                        monthlyPaymentStates = it.templates.monthlyPaymentStates(currentMonth, it.occurrenceCounts),
                        occurrenceCounts = it.occurrenceCounts.mapValues { entry -> entry.value.total },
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
            pendingConfirmTemplateId?.let { templateId ->
                pendingConfirmTemplateId = null
                if (result.isSuccess && _state.value.templates.any { it.id == templateId }) onConfirmRequested(templateId)
            }
        }.also { refreshJob = it }
    }

    /** User-triggered, one-shot scan — never automatic/background. */
    fun onDetectRecurringClicked() {
        _state.value = _state.value.copy(isDetecting = true, errorMessage = null)
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching { items.detect(today()).map { DetectionReviewItem(it.candidate, splitConfig = it.splitConfig) } }
            }
            _state.value = result.fold(
                onSuccess = { found ->
                    _state.value.copy(
                        isDetecting = false,
                        detectionReview = DetectionReviewState(items = found),
                    )
                },
                onFailure = {
                    _state.value.copy(isDetecting = false, errorMessage = it.message ?: it.javaClass.simpleName)
                },
            )
        }
    }

    fun onDetectionItemToggled(index: Int, accepted: Boolean) {
        val review = _state.value.detectionReview ?: return
        val updated = review.items.toMutableList().also { it[index] = it[index].copy(accepted = accepted) }
        _state.value = _state.value.copy(detectionReview = review.copy(items = updated))
    }

    fun onDetectionReviewDismissed() {
        _state.value = _state.value.copy(detectionReview = null)
    }

    /** Each accepted item is applied independently (rather than aborting the whole batch on the
     * first failure) so a single bad candidate can't stop the rest from being confirmed. Any
     * failures are left checked in the review sheet (skipped/unaccepted items stay as they were)
     * so retrying only re-attempts what actually failed — an already-applied item is never
     * resubmitted, which would otherwise create a duplicate template. */
    fun onDetectionConfirmAllClicked() {
        val review = _state.value.detectionReview ?: return
        val accepted = review.items.filter { it.accepted }
        if (accepted.isEmpty()) {
            onDetectionReviewDismissed()
            return
        }
        viewModelScope.launch {
            val failures = withContext(ioDispatcher) {
                accepted.mapNotNull { item ->
                    runCatching { items.follow(item.candidate) }.exceptionOrNull()?.let { item to it }
                }
            }
            if (failures.size < accepted.size) financialDataRevision.markChanged()
            refreshNotifications()
            _state.value = _state.value.copy(
                detectionReview = if (failures.isEmpty()) {
                    null
                } else {
                    val skipped = review.items.filterNot { it.accepted }
                    DetectionReviewState(
                        items = failures.map { it.first } + skipped,
                        errorMessage = failures.joinToString("; ") { it.second.message ?: it.second.javaClass.simpleName },
                    )
                },
            )
        }
    }

    private suspend fun undoDelete(deleted: DeletedTemplate): Boolean {
        val result = withContext(ioDispatcher) { runCatching { items.undo(deleted) } }
        result.fold(
            onSuccess = {
                refreshNotifications()
            },
            onFailure = ::showError,
        )
        return result.isSuccess
    }

    private fun refreshNotifications() {
        viewModelScope.launch {
            withContext(ioDispatcher) {
                runCatching { notificationRefresher.refreshNotifications() }
            }
        }
    }
}

data class RecurringUiState(
    val templates: List<TemplateSummary> = emptyList(),
    val accounts: List<AccountSummary> = emptyList(),
    val categories: List<CategoryRecord> = emptyList(),
    val trips: List<TripSummary> = emptyList(),
    val tags: List<TagSummary> = emptyList(),
    val people: List<PersonSummary> = emptyList(),
    val duePrompts: List<DuePrompt> = emptyList(),
    /** This month's recurring money, from canonical figures; null until loaded. */
    val month: RecurringMonth? = null,
    val today: LocalDate = LocalDate.now(),
    val monthlyPaymentStates: Map<String, TemplateMonthPaymentState> = emptyMap(),
    /** Completed, linked movements per template; used only for recurrence history in the UI. */
    val occurrenceCounts: Map<String, Long> = emptyMap(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val form: TemplateFormState? = null,
    val confirmPrompt: ConfirmPromptState? = null,
    val endCandidate: TemplateSummary? = null,
    val deleteCandidate: TemplateSummary? = null,
    val isDetecting: Boolean = false,
    val detectionReview: DetectionReviewState? = null,
    val historyDetail: RecurringHistoryDetailState? = null,
    val linkPicker: LinkPickerState? = null,
    val bulkLink: BulkLinkState? = null,
) {
    /** What the item form chooses from and is checked against. */
    internal val references: MovementReferences
        get() = MovementReferences(accounts, categories, people, trips, tags, movements = emptyList(), templates = templates)

    /** True while any of this ViewModel's own dialogs (rendered by `RecurringOverlays`) is open --
     * used to make the auto-triggered due-reminders sheet step aside for them, then reappear. */
    val hasOpenDialog: Boolean get() =
        confirmPrompt != null || endCandidate != null || deleteCandidate != null ||
            form != null || detectionReview != null || linkPicker != null || bulkLink != null
}

/** Review list produced by a "Detecta periòdics" scan — nothing is created/updated
 * until the user confirms; each item is pre-checked and can be unchecked (skipped) individually. */
data class DetectionReviewState(
    val items: List<DetectionReviewItem>,
    val errorMessage: String? = null,
)

data class DetectionReviewItem(
    val candidate: DetectedRecurringCandidate,
    val accepted: Boolean = true,
    /** Read-only: the split this candidate would carry into its template, resolved purely for the
     * review-sheet preview — see [RecurringItems.detect]. */
    val splitConfig: TemplateSplitConfig? = null,
)

/** The movements that could be a due occurrence already recorded by hand, to link one as it. */
/** An item's unlinked past payments to pick from, and the ones picked. */
data class BulkLinkState(
    val template: TemplateSummary,
    val candidates: List<MovementSummary> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    /** One payment per expected date not yet covered, the nearest to it: what "mark all" ticks. */
    val onePerOccurrenceIds: Set<String> = emptySet(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
) {
    val allMarked: Boolean get() = onePerOccurrenceIds.isNotEmpty() && selectedIds == onePerOccurrenceIds
}

data class LinkPickerState(
    val prompt: DuePrompt,
    val candidates: List<MovementSummary> = emptyList(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
)

private data class LoadedRecurringData(
    val templates: List<TemplateSummary>,
    val accounts: List<AccountSummary>,
    val categories: List<CategoryRecord>,
    val trips: List<TripSummary>,
    val tags: List<TagSummary>,
    val people: List<PersonSummary>,
    val occurrenceCounts: Map<String, TemplateOccurrences>,
)

data class RecurringHistoryDetailState(
    val templateId: String,
    val movements: List<MovementSummary> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
)

/** A single row of the confirm-sheet split preview: either the user's own share, or a named
 * person's. [personName] is null for an unresolvable person id (e.g. an archived person) so the
 * UI can fall back to a generic label rather than showing a raw id. */
data class SplitPreviewLine(
    val isUser: Boolean,
    val personName: String?,
    val amountCents: Long,
)

/** Live preview of how [amountCents] would be split if confirmed now: the lines of
 * [occurrenceSplit], the very split the confirmed movement is saved with. Empty when there's
 * nothing to preview (no split, or a malformed config the occurrence won't carry). */
fun TemplateSplitConfig?.previewShares(amountCents: Long, people: List<PersonSummary>): List<SplitPreviewLine> {
    val split = this?.occurrenceSplit(amountCents) ?: return emptyList()
    return split.lines.map { line ->
        SplitPreviewLine(
            isUser = line.participantKind == SplitParticipantKind.USER,
            personName = line.personId?.let { id -> people.firstOrNull { it.id == id }?.name },
            amountCents = line.owedAmountCents,
        )
    }
}
