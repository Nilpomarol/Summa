package com.gestorfinances.app.ui.movements

import com.gestorfinances.app.data.repository.MovementDraft
import com.gestorfinances.app.data.repository.PersonDraft
import com.gestorfinances.app.data.repository.PersonRepository
import com.gestorfinances.app.data.repository.PersonSummary
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.data.repository.TemplateStatus
import com.gestorfinances.app.data.repository.TemplateSummary
import com.gestorfinances.app.domain.rules.RecurrenceFrequency
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The create/edit movement form, from an opened form to a saved or abandoned one: field changes,
 * and what [MovementSaver] finds wrong or asks about before it writes.
 *
 * It owns only the form. Accounts, people, and the other lists it validates against are read from
 * [references], the ledger's loaded data; [onSaved] tells the ledger a save changed the data.
 */
class MovementEditor(
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val saver: MovementSaver,
    private val personRepository: PersonRepository,
    private val templateRepository: TemplateRepository?,
    private val references: () -> MovementReferences,
    private val onSaved: (MovementDraft) -> Unit,
    private val onPeopleChanged: (List<PersonSummary>) -> Unit,
) {
    private val _form = MutableStateFlow<MovementFormState?>(null)
    val form: StateFlow<MovementFormState?> = _form.asStateFlow()

    /** Set synchronously when a write is launched and cleared when it finishes, so a second tap
     * before the first save completes cannot submit the same movement again. */
    private var saveInFlight = false

    /** Active recurring items, loaded as a new form opens, to recognise the movement as one of them. */
    private var templates: List<TemplateSummary> = emptyList()

    /** Shows [form]; the ledger opens it once it has the data a new or edited form starts from. */
    fun open(form: MovementFormState) {
        _form.value = form
        val repository = templateRepository ?: return
        if (!form.isNew) return
        scope.launch {
            templates = withContext(ioDispatcher) { runCatching { repository.listActive() }.getOrDefault(emptyList()) }
            _form.value?.let { _form.value = currentReferences().withRecurringMatch(it) }
        }
    }

    private fun currentReferences() = references().copy(templates = templates)

    fun onFormChanged(form: MovementFormState) {
        _form.value = currentReferences().edited(_form.value, form)
    }

    fun onTripSelected(tripId: String?) {
        val form = _form.value ?: return
        onFormChanged(form.copy(tripId = tripId))
    }

    fun onTagSelected(tagId: String?) {
        val form = _form.value ?: return
        onFormChanged(form.copy(tagId = tagId))
    }

    fun onSharedToggled(enabled: Boolean) {
        val form = _form.value ?: return
        onFormChanged(form.copy(expenseKind = if (enabled) ExpenseKind.SHARED else ExpenseKind.PERSONAL))
    }

    fun onSplitEditorChanged(splitEditor: SplitEditorState) {
        val form = _form.value ?: return
        onFormChanged(form.copy(splitEditor = splitEditor, removeExistingSplit = false))
    }

    fun onOtherPersonSelected(personId: String?) {
        val form = _form.value ?: return
        onFormChanged(form.copy(forOtherPersonId = personId))
    }

    /** "La meva part" of an expense someone else paid: all of it, or a split with the payer in it. */
    fun onPayerSplitToggled(enabled: Boolean) {
        val form = _form.value ?: return
        onFormChanged(form.copy(payerSplit = enabled))
    }

    fun onRecurringToggled(enabled: Boolean) {
        val form = _form.value ?: return
        onFormChanged(form.copy(isRecurring = enabled, showOptional = true))
    }

    fun onRecurringFrequencyChanged(frequency: RecurrenceFrequency) {
        val form = _form.value ?: return
        onFormChanged(form.copy(recurringFrequency = frequency))
    }

    fun onOptionalToggled() {
        val form = _form.value ?: return
        _form.value = form.copy(showOptional = !form.showOptional)
    }

    fun onCreatePersonInSplit(name: String) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        scope.launch {
            val now = Instant.now().toString()
            val personId = UUID.randomUUID().toString()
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
                onSuccess = { newPeople ->
                    val form = _form.value ?: return@fold
                    onPeopleChanged(newPeople)
                    onFormChanged(form.copy(splitEditor = form.splitEditor?.withPersonToggled(personId)))
                },
                onFailure = {
                    _form.value = _form.value?.copy(errorMessage = it.message ?: it.javaClass.simpleName)
                },
            )
        }
    }

    fun onFormDismissed() {
        _form.value = null
    }

    /** Shows a failure of work done for the form, such as creating a category from it. */
    fun showFailure(error: Throwable) {
        _form.value = _form.value?.copy(errorMessage = error.message ?: error.javaClass.simpleName)
    }

    /** "Revisa" -- dismisses the pending warning without saving, restoring the normal Save button
     *. It ends the save attempt, so its answers are dropped too. */
    fun onWarningDismissed() {
        val form = _form.value ?: return
        _form.value = form.copy(duplicateWarning = false, pendingDataLossWarning = null, saveDecisions = SaveDecisions())
    }

    /** Starts a save attempt with nothing answered yet. */
    fun onSaveClicked() = attemptSave(SaveDecisions())

    /** Save anyway after the duplicate warning (never block — warn). */
    fun onDuplicateOverrideClicked() = continueSave { it.copy(duplicateAccepted = true) }

    /** Accepts the [DataLossWarning.SPLIT_REMOVED] warning (data-loss protection — never block, warn). */
    fun onSplitRemovalAcceptedClicked() = continueSave { it.copy(splitRemovalAccepted = true) }

    /** "Finalitza la plantilla" choice on the [DataLossWarning.RECURRING_STOP] banner: the template is marked [TemplateStatus.ENDED] atomically with this save. */
    fun onRecurrenceStopEndClicked() = continueSave { it.copy(recurrenceStop = RecurrenceStopChoice.END_SERIES) }

    /** "Només desvincula aquest moviment" choice on the same banner: the old behavior -- this
     * movement is detached (`templateId = null` on save, already computed from `form.isRecurring`
     * being false) while the template itself keeps running untouched. */
    fun onRecurrenceStopUnlinkClicked() = continueSave { it.copy(recurrenceStop = RecurrenceStopChoice.DETACH) }

    /** Records one answer to the warning being shown and carries on with the same save attempt,
     * so the next unanswered question (if any) is asked and no answered one comes back. */
    private fun continueSave(answer: (SaveDecisions) -> SaveDecisions) {
        val form = _form.value ?: return
        attemptSave(answer(form.saveDecisions))
    }

    private fun attemptSave(decisions: SaveDecisions) {
        if (saveInFlight) return
        // Only the warning this attempt raises next is shown.
        val form = _form.value?.copy(saveDecisions = decisions, duplicateWarning = false, pendingDataLossWarning = null)
            ?: return
        _form.value = when (val save = saver.check(form, references())) {
            is MovementSave.Invalid -> form.copy(
                problem = save.problem,
                errorField = save.field,
                showOptional = form.showOptional || save.field in listOf(MovementFormField.TAG, MovementFormField.PERSON, MovementFormField.SPLIT, MovementFormField.INCOME_OWNER),
            )
            is MovementSave.Ask -> form.copy(
                duplicateWarning = save.question == SaveQuestion.DUPLICATE,
                pendingDataLossWarning = when (save.question) {
                    SaveQuestion.SPLIT_REMOVED -> DataLossWarning.SPLIT_REMOVED
                    SaveQuestion.RECURRING_STOP -> DataLossWarning.RECURRING_STOP
                    SaveQuestion.DUPLICATE -> null
                },
                problem = null,
                errorField = null,
                errorMessage = null,
            )
            is MovementSave.Ready -> return launchSave(form, save.draft, save.write)
        }
    }

    private fun launchSave(form: MovementFormState, draft: MovementDraft, write: () -> Unit) {
        saveInFlight = true
        _form.value = form.copy(isSaving = true)
        scope.launch {
            val result = withContext(ioDispatcher) { runCatching(write) }
            saveInFlight = false
            result.fold(
                onSuccess = {
                    _form.value = null
                    onSaved(draft)
                },
                onFailure = {
                    _form.value = form.copy(isSaving = false, errorMessage = it.message ?: it.javaClass.simpleName)
                },
            )
        }
    }
}
