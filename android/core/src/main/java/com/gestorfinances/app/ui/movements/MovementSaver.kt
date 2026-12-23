package com.gestorfinances.app.ui.movements

import com.gestorfinances.app.data.repository.AccountOwnershipKind
import com.gestorfinances.app.data.repository.AccountSummary
import com.gestorfinances.app.data.repository.CategoryRecord
import com.gestorfinances.app.data.repository.ExpenseFunding
import com.gestorfinances.app.data.repository.MovementDraft
import com.gestorfinances.app.data.repository.MovementRepository
import com.gestorfinances.app.data.repository.MovementSplitDraft
import com.gestorfinances.app.data.repository.MovementSplitWrite
import com.gestorfinances.app.data.repository.MovementSummary
import com.gestorfinances.app.data.repository.MovementType
import com.gestorfinances.app.data.repository.PersonSummary
import com.gestorfinances.app.data.repository.RefundDraft
import com.gestorfinances.app.data.repository.SplitEntryMethod
import com.gestorfinances.app.data.repository.SplitLineDraft
import com.gestorfinances.app.data.repository.SplitParticipantKind
import com.gestorfinances.app.data.repository.SplitRepository
import com.gestorfinances.app.data.repository.TagSummary
import com.gestorfinances.app.data.repository.TemplateDraft
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.data.repository.TemplateStatus
import com.gestorfinances.app.data.repository.TemplateSummary
import com.gestorfinances.app.data.repository.TripSummary
import com.gestorfinances.app.data.repository.supports
import com.gestorfinances.app.data.repository.toTemplateSplitConfig
import com.gestorfinances.app.domain.rules.DuplicateDetector
import com.gestorfinances.app.domain.rules.DuplicateMovement
import com.gestorfinances.app.domain.rules.RecurrenceFrequency
import com.gestorfinances.app.domain.rules.RecurrenceRule
import com.gestorfinances.app.domain.rules.RecurringAdvancer
import com.gestorfinances.app.domain.rules.RecurringMatcher
import com.gestorfinances.app.domain.rules.toRecurrenceRule
import com.gestorfinances.app.ui.common.parseEuroCents
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** The active records a form chooses from, and is checked against. */
data class MovementReferences(
    val accounts: List<AccountSummary>,
    val categories: List<CategoryRecord>,
    val people: List<PersonSummary>,
    val trips: List<TripSummary>,
    val tags: List<TagSummary>,
    val movements: List<MovementSummary>,
    /** The active recurring items a new movement may turn out to be a payment of. */
    val templates: List<TemplateSummary> = emptyList(),
) {
    fun isSharedAccount(accountId: String?): Boolean =
        accountId != null && accounts.firstOrNull { it.id == accountId }?.ownershipKind == AccountOwnershipKind.SHARED
}

/** Something valid but risky about a save, asked once and answered in [SaveDecisions]. */
enum class SaveQuestion {
    SPLIT_REMOVED,
    RECURRING_STOP,
    DUPLICATE,
}

sealed interface MovementSave {
    data class Invalid(val problem: MovementProblem, val field: MovementFormField) : MovementSave
    data class Ask(val question: SaveQuestion) : MovementSave
    class Ready(val draft: MovementDraft, val write: () -> Unit) : MovementSave
}

/**
 * Whether a movement form can be saved and what saving it writes, for the phone and the desktop
 * alike. It holds no state: a form goes in with the answers given so far, and what comes out is
 * what is wrong, the next question, or the write.
 */
class MovementSaver(
    private val movementRepository: MovementRepository,
    private val splitRepository: SplitRepository?,
    private val templateRepository: TemplateRepository?,
) {
    /** What saving [form] comes to, with the answers it carries in [MovementFormState.saveDecisions]. */
    fun check(form: MovementFormState, references: MovementReferences): MovementSave {
        val decisions = form.saveDecisions
        val amount = parseEuroCents(form.amount, allowNegative = false)
        val date = parseDate(form.date)
        val activeAccountIds = references.accounts.map { it.id }.toSet()
        val activePersonIds = references.people.map { it.id }.toSet()
        val category = form.categoryId?.let { categoryId ->
            references.categories.firstOrNull { it.id == categoryId }
        }
        val tag = form.tagId?.let { tagId ->
            references.tags.firstOrNull { it.id == tagId }
        }
        val trip = form.tripId?.let { tripId ->
            references.trips.firstOrNull { it.id == tripId }
        }
        // Ignore selections retained from a previous type. Only expenses can have an external payer.
        val incomeOnSharedAccount = form.type == MovementType.INCOME && references.isSharedAccount(form.accountId)
        val kind = when {
            form.type == MovementType.EXPENSE -> form.expenseKind
            incomeOnSharedAccount -> form.expenseKind?.takeUnless { it == ExpenseKind.DEBT }
            else -> null
        }
        val crossesOwnership = form.type == MovementType.TRANSFER &&
            references.isSharedAccount(form.accountId) != references.isSharedAccount(form.destinationAccountId)
        val paidByPerson = kind == ExpenseKind.DEBT
        val isRecurring = form.isRecurring && !paidByPerson
        // A new movement recognised as a recurring item's pending occurrence is saved as that occurrence.
        val occurrenceOf = form.recurringMatch?.takeIf { form.linkToRecurring && form.isNew && !isRecurring && !paidByPerson }
        // The owner advances the money of a split they paid; the payer does when someone else paid.
        val effectiveSplitEditor = when {
            kind == ExpenseKind.SHARED -> form.splitEditor?.copy(payerParticipantId = USER_PARTICIPANT_ID)
            paidByPerson && form.payerSplit -> form.splitEditor
            else -> null
        }
        val splitDraft = effectiveSplitEditor?.toMovementSplitDraft(amount)
        val preservedPayerAmountCents = form.preservedPayerAmountCents.takeIf { paidByPerson && !form.payerSplit }

        val invalid = when {
            amount == null -> MovementProblem.AMOUNT_REQUIRED to MovementFormField.AMOUNT
            amount <= 0L -> MovementProblem.AMOUNT_POSITIVE to MovementFormField.AMOUNT
            form.date.isBlank() -> MovementProblem.DATE_REQUIRED to MovementFormField.DATE
            date == null -> MovementProblem.DATE_INVALID to MovementFormField.DATE
            !form.type.hasForm ->
                MovementProblem.TYPE_WITHOUT_FORM to MovementFormField.TYPE
            // A refund only ever refers to an expense.
            form.hasActiveRefunds && form.type != MovementType.EXPENSE ->
                MovementProblem.REFUNDED_EXPENSE_TYPE to MovementFormField.TYPE
            paidByPerson && (form.forOtherPersonId == null || form.forOtherPersonId !in activePersonIds) ->
                MovementProblem.PERSON_REQUIRED to MovementFormField.PERSON
            // The form cannot rebuild a stored split it keeps, so it does not guess one for a new total.
            preservedPayerAmountCents != null && amount != preservedPayerAmountCents ->
                MovementProblem.PRESERVED_PAYER_AMOUNT to MovementFormField.AMOUNT
            !paidByPerson && (form.accountId == null || form.accountId !in activeAccountIds) ->
                MovementProblem.ACCOUNT_REQUIRED to MovementFormField.ACCOUNT
            form.type == MovementType.TRANSFER &&
                (form.destinationAccountId == null || form.destinationAccountId !in activeAccountIds) ->
                MovementProblem.DESTINATION_REQUIRED to MovementFormField.DESTINATION_ACCOUNT
            form.type == MovementType.TRANSFER && form.accountId == form.destinationAccountId ->
                MovementProblem.TRANSFER_SAME_ACCOUNT to MovementFormField.DESTINATION_ACCOUNT
            // Contributions and withdrawals are created from the shared account.
            crossesOwnership ->
                MovementProblem.SHARED_TRANSFER to if (references.isSharedAccount(form.accountId)) {
                    MovementFormField.ACCOUNT
                } else {
                    MovementFormField.DESTINATION_ACCOUNT
                }
            category != null && !category.supports(form.type) ->
                MovementProblem.CATEGORY_INVALID to MovementFormField.CATEGORY
            form.tagId != null && (form.tripId == null || tag == null || !tag.supportsTrip(trip)) ->
                MovementProblem.TAG_NEEDS_TRIP to MovementFormField.TAG
            // Landing in a shared account never decides whose income it is.
            incomeOnSharedAccount && kind == null ->
                MovementProblem.INCOME_OWNER to MovementFormField.INCOME_OWNER
            kind == ExpenseKind.FOR_OTHER && (form.forOtherPersonId == null || form.forOtherPersonId !in activePersonIds) ->
                MovementProblem.PERSON_REQUIRED to MovementFormField.PERSON
            effectiveSplitEditor != null && splitDraft == null ->
                (effectiveSplitEditor.calculation(amount).problem ?: MovementProblem.SPLIT_RECONCILE) to
                    MovementFormField.SPLIT
            else -> null
        }

        if (invalid != null) return MovementSave.Invalid(invalid.first, invalid.second)

        requireNotNull(amount)
        requireNotNull(date)
        val splitWrite = form.splitWrite(kind, amount, splitDraft)
        form.nextQuestion(splitWrite, paidByPerson, isRecurring, amount, date, references)?.let { return MovementSave.Ask(it) }

        val now = Instant.now().toString()
        // A new recurring movement seeds a template and links to it, so the saved movement reads as
        // recurring (🔁) and future occurrences are scheduled.
        // We also allow toggling recurrence ON for an existing movement that wasn't recurring.
        val isNewRecurrence = isRecurring && form.templateId == null
        val recurringTemplateId = if (isNewRecurrence && templateRepository != null) {
            UUID.randomUUID().toString()
        } else {
            form.templateId.takeIf { isRecurring }
        }

        val draft = MovementDraft(
            id = form.movementId ?: UUID.randomUUID().toString(),
            type = form.type,
            amountCents = amount,
            date = date.toString(),
            accountId = if (paidByPerson) null else requireNotNull(form.accountId),
            destinationAccountId = form.destinationAccountId.takeIf { form.type == MovementType.TRANSFER },
            categoryId = form.categoryId.takeIf { form.type != MovementType.TRANSFER },
            tripId = form.tripId.takeIf { form.type != MovementType.TRANSFER },
            tagId = form.tagId.takeIf { form.type != MovementType.TRANSFER },
            name = form.name.nullIfBlank(),
            payee = form.payee.nullIfBlank(),
            notes = form.notes.nullIfBlank(),
            isOneTime = form.type == MovementType.EXPENSE && form.isOneTime,
            splitWrite = splitWrite,
            templateId = recurringTemplateId ?: occurrenceOf?.templateId,
            expenseFunding = if (form.type == MovementType.EXPENSE && !paidByPerson && references.isSharedAccount(form.accountId)) {
                ExpenseFunding.SHARED_ACCOUNT
            } else {
                ExpenseFunding.OWNER
            },
            payerPersonId = form.forOtherPersonId.takeIf { paidByPerson },
        )

        return MovementSave.Ready(draft) {
            movementRepository.runInTransaction {
                // Template first so the movement's template_id FK resolves, both writes atomic.
                if (isNewRecurrence && recurringTemplateId != null) {
                    // draft.splitWrite is KeepExisting when the user toggled "make recurring" on
                    // an already-shared movement without touching the split editor. Read the
                    // movement's current split so the new template still carries it forward.
                    val splitForTemplate = resolveSplitForTemplateCarryForward(form, draft.splitWrite)
                    createQuickTemplate(
                        recurringTemplateId,
                        form,
                        amount,
                        date,
                        now,
                        splitForTemplate,
                    )
                }
                // "Finalitza la plantilla" ends the template atomically with this movement save.
                if (decisions.recurrenceStop == RecurrenceStopChoice.END_SERIES && form.templateId != null) {
                    requireNotNull(templateRepository) { "template repository unavailable" }
                        .setStatus(form.templateId, TemplateStatus.ENDED, updatedAt = now)
                }
                // The occurrence it is no longer comes due, unless the item moved on meanwhile.
                occurrenceOf?.let { match ->
                    val repository = requireNotNull(templateRepository) { "template repository unavailable" }
                    val template = repository.getActive(match.templateId)
                    if (template != null && template.nextDueDate == match.dueDate) {
                        val next = RecurringAdvancer.nextOccurrence(template.toRecurrenceRule(), LocalDate.parse(template.nextDueDate))
                        repository.advanceCursor(template.id, next.toString(), updatedAt = now)
                    }
                    if (form.updateRecurringAmount && match.fixedAmountCents != null && amount != match.fixedAmountCents) {
                        repository.updateAmount(match.templateId, amount, updatedAt = now)
                    }
                }
                if (form.movementId == null) {
                    movementRepository.create(draft, createdAt = now)
                } else {
                    movementRepository.update(draft, updatedAt = now)
                }
            }
        }
    }

    /** Resolve the validated split once so the warning and the write cannot disagree. */
    private fun MovementFormState.splitWrite(
        kind: ExpenseKind?,
        amountCents: Long,
        split: MovementSplitDraft?,
    ): MovementSplitWrite = when {
        kind == ExpenseKind.DEBT && !payerSplit && preservedPayerAmountCents != null ->
            MovementSplitWrite.KeepExisting
        split != null -> MovementSplitWrite.Replace(split)
        kind == ExpenseKind.DEBT -> MovementSplitWrite.Replace(
            MovementSplitDraft(
                entryMethod = SplitEntryMethod.EXACT,
                lines = listOf(SplitLineDraft(SplitParticipantKind.USER, null, amountCents)),
            ),
        )
        kind == ExpenseKind.FOR_OTHER -> MovementSplitWrite.Replace(
            MovementSplitDraft(
                entryMethod = SplitEntryMethod.EXACT,
                lines = listOf(
                    SplitLineDraft(SplitParticipantKind.USER, null, 0L),
                    SplitLineDraft(SplitParticipantKind.PERSON, requireNotNull(forOtherPersonId), amountCents),
                ),
            ),
        )
        // An untouched shared split must survive editing even without an open split editor.
        isNew || kind == ExpenseKind.SHARED -> MovementSplitWrite.KeepExisting
        else -> MovementSplitWrite.Remove
    }

    /** Ask one question per attempt, retaining answers to earlier ones. */
    private fun MovementFormState.nextQuestion(
        splitWrite: MovementSplitWrite,
        paidByPerson: Boolean,
        recurring: Boolean,
        amountCents: Long,
        movementDate: LocalDate,
        references: MovementReferences,
    ): SaveQuestion? = when {
        existingSplit && splitWrite == MovementSplitWrite.Remove && !saveDecisions.splitRemovalAccepted -> SaveQuestion.SPLIT_REMOVED
        !recurring && templateId != null && saveDecisions.recurrenceStop == null -> SaveQuestion.RECURRING_STOP
        !paidByPerson && !saveDecisions.duplicateAccepted && isDuplicate(this, amountCents, movementDate, references.movements) ->
            SaveQuestion.DUPLICATE
        else -> null
    }

    /**
     * [splitWrite] carries no split data when it's [MovementSplitWrite.KeepExisting] — that value
     * only means "don't touch the movement's split," which is fine for the movement's own write
     * but leaves [createQuickTemplate] with nothing to persist into a brand-new template. When
     * that happens for an edit of an already-shared movement, read the split that's actually
     * there so the template being created alongside it still carries it forward.
     */
    private fun resolveSplitForTemplateCarryForward(
        form: MovementFormState,
        splitWrite: MovementSplitWrite,
    ): MovementSplitWrite {
        if (splitWrite !is MovementSplitWrite.KeepExisting) return splitWrite
        val movementId = form.movementId ?: return splitWrite
        val existing = splitRepository?.getForMovement(movementId) ?: return splitWrite
        return MovementSplitWrite.Replace(existing)
    }

    private fun createQuickTemplate(
        templateId: String,
        form: MovementFormState,
        amountCents: Long,
        date: LocalDate,
        createdAt: String,
        splitWrite: MovementSplitWrite,
    ) {
        val repo = templateRepository ?: return
        val dayOfMonth: Long? = when (form.recurringFrequency) {
            RecurrenceFrequency.MONTHLY, RecurrenceFrequency.YEARLY -> date.dayOfMonth.toLong()
            else -> null
        }
        val nextDue = if (form.recurringFrequency == RecurrenceFrequency.CUSTOM) {
            // The quick form does not expose a custom interval yet. Preserve its defensive
            // fallback until that frequency can supply a complete custom rule.
            date.plusMonths(1)
        } else {
            RecurringAdvancer.nextOccurrence(
                RecurrenceRule(
                    frequency = form.recurringFrequency,
                    dayOfMonth = dayOfMonth?.toInt(),
                ),
                date,
            )
        }
        val draft = TemplateDraft(
            id = templateId,
            type = form.type,
            amountCents = amountCents,
            accountId = requireNotNull(form.accountId),
            destAccountId = form.destinationAccountId.takeIf { form.type == MovementType.TRANSFER },
            categoryId = form.categoryId.takeIf { form.type != MovementType.TRANSFER },
            tripId = form.tripId.takeIf { form.type != MovementType.TRANSFER },
            tagId = form.tagId.takeIf { form.type != MovementType.TRANSFER },
            name = form.name.nullIfBlank(),
            payee = form.payee.nullIfBlank(),
            notes = form.notes.nullIfBlank(),
            splitConfig = splitWrite.toTemplateSplitConfig(),
            frequency = form.recurringFrequency,
            intervalCount = null,
            customUnit = null,
            dayOfMonth = dayOfMonth,
            weekday = null,
            nextDueDate = nextDue.toString(),
            amountIsVariable = false,
            amountFlexCents = null,
            dateFlexDays = null,
            leadNotificationDays = null,
            status = TemplateStatus.ACTIVE,
        )
        repo.create(draft, createdAt = createdAt)
    }

    // Warn (never block) when an active movement matches account + amount + date(±1) + name.
    private fun isDuplicate(
        form: MovementFormState,
        amountCents: Long,
        date: LocalDate,
        movements: List<MovementSummary>,
    ): Boolean {
        val accountId = form.accountId ?: return false
        val candidateName = form.name.trim().ifEmpty { form.payee.trim() }
        if (candidateName.isEmpty()) return false
        val candidate = DuplicateMovement(accountId, amountCents, date, candidateName)
        return movements.any { existing ->
            if (existing.id == form.movementId) return@any false
            val existingDate = parseDate(existing.date) ?: return@any false
            DuplicateDetector.isDuplicate(
                existing = DuplicateMovement(
                    accountId = existing.accountId.orEmpty(),
                    amountCents = existing.amountCents,
                    date = existingDate,
                    name = existing.name ?: existing.payee ?: "",
                ),
                candidate = candidate,
            )
        }
    }
}

/**
 * The form after an edit took it from [previous] to [next]. A form keeps every entered value for its
 * whole life whatever the type or kind (a switch to TRANSFER and back must not lose a split): values
 * the final type cannot carry are stripped when [MovementSaver] builds the draft, and a stored split
 * it cannot carry is asked about. What changes here is what follows from the edit ([withConsequences]),
 * the sharing a shared account starts with, a category or tag the form can no longer have, the
 * recurring item it looks like, and the errors, warnings and answers of the last save.
 */
fun MovementReferences.edited(previous: MovementFormState?, edit: MovementFormState): MovementFormState {
    val next = if (previous == null) edit else withConsequences(previous, edit)
    val account = next.accountId?.let { id -> accounts.firstOrNull { it.id == id } }
    val form = if (
        next.type == MovementType.EXPENSE &&
        account?.ownershipKind == AccountOwnershipKind.SHARED &&
        (previous?.accountId != next.accountId || next.expenseKind != ExpenseKind.SHARED)
    ) {
        next.copy(
            expenseKind = ExpenseKind.SHARED,
            splitEditor = account.defaultExpenseSplitEditor(),
            showOptional = true,
            removeExistingSplit = false,
        )
    } else if (
        next.type == MovementType.INCOME &&
        account?.ownershipKind == AccountOwnershipKind.SHARED &&
        (previous?.type != MovementType.INCOME || previous?.accountId != next.accountId)
    ) {
        // Arriving at an income on a shared account asks whose it is afresh, rather than
        // inheriting the expense form's split or another account's answer.
        next.copy(
            expenseKind = null,
            splitEditor = account.defaultExpenseSplitEditor(),
            forOtherPersonId = null,
            removeExistingSplit = false,
            showOptional = true,
        )
    } else {
        next
    }
    val category = form.categoryId?.let { id -> categories.firstOrNull { it.id == id } }
    val tag = form.tagId?.let { id -> tags.firstOrNull { it.id == id } }
    val trip = form.tripId?.let { id -> trips.firstOrNull { it.id == id } }
    val edited = form.copy(
        categoryId = if (category != null && !category.supports(form.type)) null else form.categoryId,
        tagId = if (form.tripId == null || tag == null || !tag.supportsTrip(trip)) null else form.tagId,
        problem = null,
        errorField = null,
        errorMessage = null,
        duplicateWarning = false,
        pendingDataLossWarning = null,
        saveDecisions = SaveDecisions(),
    )
    return withRecurringMatch(edited)
}

/** What choosing a trip, whose expense it is, who paid or how it is divided brings with it. */
private fun MovementReferences.withConsequences(previous: MovementFormState, next: MovementFormState): MovementFormState {
    var form = next
    // The trip's account replaces only the app default a new form starts with, never one the
    // person picked or the page the form was opened from preset.
    if (form.isNew && form.tripId != previous.tripId && form.accountId == defaultAccountId(accounts)) {
        val tripAccountId = trips.firstOrNull { it.id == form.tripId }?.defaultAccountId
        if (accounts.any { it.id == tripAccountId }) form = form.copy(accountId = tripAccountId)
    }
    if (form.expenseKind != previous.expenseKind) {
        form = when (form.expenseKind) {
            ExpenseKind.SHARED -> form.copy(
                splitEditor = (form.splitEditor ?: SplitEditorState()).withPayer(USER_PARTICIPANT_ID),
                removeExistingSplit = false,
            )
            // The split is kept, hidden, so sharing it again finds it as it was.
            ExpenseKind.PERSONAL -> form.copy(removeExistingSplit = form.existingSplit)
            else -> form
        }
    }
    // Whoever is chosen as having paid takes part in the split, and advances it. A stored split may
    // leave them out, and stays so through any other edit.
    val payer = form.forOtherPersonId.takeIf { form.expenseKind == ExpenseKind.DEBT && form.payerSplit }
    val payerChosen = payer != previous.forOtherPersonId.takeIf { previous.expenseKind == ExpenseKind.DEBT && previous.payerSplit }
    if (payer != null && payerChosen) form = form.copy(splitEditor = form.splitEditor.withPayerPerson(payer))
    val before = previous.splitEditor ?: return form
    return form.copy(splitEditor = form.splitEditor?.adjustedFrom(before, parseEuroCents(form.amount, allowNegative = false)))
}

/**
 * Looks for the recurring item a new movement is the pending occurrence of, so saving can link
 * it as that occurrence (offered ticked, and kept unticked once the person unticks it).
 */
fun MovementReferences.withRecurringMatch(form: MovementFormState): MovementFormState {
    val amount = parseEuroCents(form.amount, allowNegative = false)?.takeIf { it > 0L }
    val date = parseDate(form.date)
    val paidByPerson = form.type == MovementType.EXPENSE && form.expenseKind == ExpenseKind.DEBT
    val match = if (form.isNew && form.templateId == null && !form.isRecurring && !paidByPerson && amount != null && date != null) {
        RecurringMatcher.pendingOccurrenceOf(
            templates = templates,
            type = form.type,
            accountId = form.accountId,
            destinationAccountId = form.destinationAccountId,
            categoryId = form.categoryId,
            amountCents = amount,
            date = date,
        )
    } else {
        null
    }
    val same = match?.id == form.recurringMatch?.templateId
    return form.copy(
        recurringMatch = match?.let {
            RecurringMatchSuggestion(
                templateId = it.id,
                name = it.name ?: it.payee ?: it.categoryName.orEmpty(),
                dueDate = it.nextDueDate,
                fixedAmountCents = it.amountCents.takeIf { _ -> !it.amountIsVariable },
            )
        },
        linkToRecurring = !same || form.linkToRecurring,
        updateRecurringAmount = same && form.updateRecurringAmount,
    )
}

sealed interface RefundSave {
    data class Invalid(val problem: MovementProblem, val field: RefundFormField) : RefundSave
    data class Ready(val draft: RefundDraft) : RefundSave
}

/** Returning more than is left is unusual, not wrong: the form warns of it and it saves. */
fun RefundFormState.check(accounts: List<AccountSummary>): RefundSave {
    val amount = parseEuroCents(amount, allowNegative = false)
    val ownShareTyped = expenseIsShared && actualAmount.isNotBlank()
    val actual = if (ownShareTyped) parseEuroCents(actualAmount, allowNegative = false) else null
    val day = parseDate(date)
    val account = accountId?.takeIf { id -> accounts.any { it.id == id } }
    return when {
        amount == null -> RefundSave.Invalid(MovementProblem.AMOUNT_REQUIRED, RefundFormField.AMOUNT)
        amount <= 0L -> RefundSave.Invalid(MovementProblem.AMOUNT_POSITIVE, RefundFormField.AMOUNT)
        account == null -> RefundSave.Invalid(MovementProblem.ACCOUNT_REQUIRED, RefundFormField.ACCOUNT)
        date.isBlank() -> RefundSave.Invalid(MovementProblem.DATE_REQUIRED, RefundFormField.DATE)
        day == null -> RefundSave.Invalid(MovementProblem.DATE_INVALID, RefundFormField.DATE)
        ownShareTyped && actual == null -> RefundSave.Invalid(MovementProblem.AMOUNT_REQUIRED, RefundFormField.ACTUAL_AMOUNT)
        actual != null && actual > amount -> RefundSave.Invalid(MovementProblem.REFUND_ACTUAL_OVER, RefundFormField.ACTUAL_AMOUNT)
        else -> RefundSave.Ready(
            RefundDraft(
                id = refundId ?: UUID.randomUUID().toString(),
                refundsExpenseId = expenseId,
                amountCents = amount,
                accountId = account,
                date = day.toString(),
                name = null,
                payee = null,
                notes = notes.nullIfBlank(),
                actualRefundCents = actual,
            ),
        )
    }
}
