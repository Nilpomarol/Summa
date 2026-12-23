package com.gestorfinances.app.ui.movements

import com.gestorfinances.app.data.repository.AccountOwnershipKind
import com.gestorfinances.app.data.repository.AccountSummary
import com.gestorfinances.app.data.repository.CategoryKind
import com.gestorfinances.app.data.repository.CategoryRecord
import com.gestorfinances.app.data.repository.MovementSplitDraft
import com.gestorfinances.app.data.repository.MovementSummary
import com.gestorfinances.app.data.repository.MovementType
import com.gestorfinances.app.data.repository.SplitEntryMethod
import com.gestorfinances.app.data.repository.SplitParticipantKind
import com.gestorfinances.app.data.repository.TagSummary
import com.gestorfinances.app.data.repository.TemplateStatus
import com.gestorfinances.app.data.repository.TemplateSummary
import com.gestorfinances.app.data.repository.TripSummary
import com.gestorfinances.app.domain.rules.RecurrenceFrequency
import com.gestorfinances.app.ui.common.formatEuroInput
import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlinx.serialization.Serializable

/** What is wrong with a form. The interface words it, each app in its own way. */
enum class MovementProblem {
    AMOUNT_REQUIRED,
    AMOUNT_POSITIVE,
    DATE_REQUIRED,
    DATE_INVALID,
    TYPE_WITHOUT_FORM,
    REFUNDED_EXPENSE_TYPE,
    PERSON_REQUIRED,
    PRESERVED_PAYER_AMOUNT,
    ACCOUNT_REQUIRED,
    DESTINATION_REQUIRED,
    TRANSFER_SAME_ACCOUNT,
    SHARED_TRANSFER,
    CATEGORY_INVALID,
    TAG_NEEDS_TRIP,
    INCOME_OWNER,
    SPLIT_TOTAL,
    SPLIT_PARTICIPANT,
    SPLIT_PAYER,
    SPLIT_RECONCILE,
    REFUND_ACTUAL_OVER,

    // Only of a recurring item's.
    AMOUNT_OR_VARIABLE,
    ALLOCATION_KEPT,
    SETTLEMENT_PERSON,
    SCHEDULE_DAY,
    SCHEDULE_INTERVAL,
    SCHEDULE_MARGIN,
}

enum class ExpenseKind {
    PERSONAL,   // type 1: Jo paid, just me
    SHARED,     // type 2: Jo paid, split with others
    FOR_OTHER,  // type 3: Jo paid, the other person owes the full amount
    DEBT,       // type 4: Una altra persona paid, I owe them
}

/** Identifies which field a movement-form validation error belongs to --
 * paired with [MovementFormState.problem] so the form can highlight the offending control and
 * scroll it into view instead of only showing a message the user may have scrolled past. Kept as
 * a single field (not a list): the checks in [MovementSaver] already stops at the first
 * failing condition. */
enum class MovementFormField {
    TYPE,
    AMOUNT,
    DATE,
    ACCOUNT,
    DESTINATION_ACCOUNT,
    CATEGORY,
    TAG,
    PERSON,
    SPLIT,
    INCOME_OWNER,
}

/** The two destructive-save shapes [MovementSaver] warns about before writing
 * -- never a hard block, always a dismissible "save anyway." */
enum class DataLossWarning {
    /** An existing stored split will be removed because the final kind can't carry one. */
    SPLIT_REMOVED,
    /** Recurrence was toggled off on a movement still linked to a template: ambiguous whether the whole series should stop or just this occurrence
     * should detach -- offers both choices instead of silently doing either. */
    RECURRING_STOP,
}

/**
 * The answers the user has given to save warnings during the current save attempt: one answer
 * per question, so answering one never answers another. Save starts an attempt with none; an
 * edit to the form or "Revisa" ends it.
 */
@Serializable
data class SaveDecisions(
    val splitRemovalAccepted: Boolean = false,
    /** What happens to the series when recurrence is turned off; null until the user chooses. */
    val recurrenceStop: RecurrenceStopChoice? = null,
    val duplicateAccepted: Boolean = false,
)

enum class RecurrenceStopChoice {
    /** "Finalitza la plantilla": the template ends together with this save. */
    END_SERIES,
    /** "Només desvincula aquest moviment": the template keeps running. */
    DETACH,
}

@Serializable
data class MovementFormState(
    /** The movement being edited, whoever paid it; null while adding one. */
    val movementId: String? = null,
    val type: MovementType = MovementType.EXPENSE,
    val amount: String = "",
    val date: String = "",
    val accountId: String? = null,
    val destinationAccountId: String? = null,
    val categoryId: String? = null,
    val tripId: String? = null,
    val tagId: String? = null,
    val name: String = "",
    val payee: String = "",
    val notes: String = "",
    val isOneTime: Boolean = false,
    val existingSplit: Boolean = false,
    /** The sharing switch state. The final movement kind determines what gets written. */
    val removeExistingSplit: Boolean = false,
    val splitEditor: SplitEditorState? = null,
    val duplicateWarning: Boolean = false,
    /** Set when the save in progress would remove a stored split or stop a linked recurrence -- mirrors
     * [duplicateWarning]'s dismissible "save anyway" mechanism, never a hard block. */
    val pendingDataLossWarning: DataLossWarning? = null,
    val saveDecisions: SaveDecisions = SaveDecisions(),
    val problem: MovementProblem? = null,
    /** Which control [problem] refers to -- null for a save-time
     * failure that isn't attributable to a single field. */
    val errorField: MovementFormField? = null,
    val errorMessage: String? = null,
    val expenseKind: ExpenseKind? = null,
    val forOtherPersonId: String? = null,
    val isRecurring: Boolean = false,
    val recurringFrequency: RecurrenceFrequency = RecurrenceFrequency.MONTHLY,
    val templateId: String? = null,
    /** The linked template's status when [templateId] is set -- loaded
     * on edit so the form can reflect the template's real state; null for a new/unlinked movement. */
    val templateStatus: TemplateStatus? = null,
    /** The recurring item a new movement looks like the pending occurrence of. */
    val recurringMatch: RecurringMatchSuggestion? = null,
    /** Whether saving links the movement to [recurringMatch] as that occurrence. */
    val linkToRecurring: Boolean = true,
    /** Whether saving also sets [recurringMatch]'s fixed amount to this movement's. */
    val updateRecurringAmount: Boolean = false,
    val showOptional: Boolean = false,
    /** An expense someone else paid is split instead of the owner owing all of it. */
    val payerSplit: Boolean = false,
    /** True while this form's write is running; Save is disabled until it finishes. */
    val isSaving: Boolean = false,
    /** An edited expense that active refunds refer to, which therefore must stay an expense. */
    val hasActiveRefunds: Boolean = false,
    /** The stored amount of an edited expense someone else paid whose split is not the owner owing
     * all of it (a part, or no active line at all). Its split is saved back untouched instead of
     * the whole-amount debt a new entry records, so the amount must stay as stored. */
    val preservedPayerAmountCents: Long? = null,
) {
    /** True for a fresh "add" flow, as opposed to editing an existing movement. */
    val isNew: Boolean get() = movementId == null
}

/** The movement form edits these; the rest are corrected where they were recorded. */
val MovementType.hasForm: Boolean
    get() = this == MovementType.EXPENSE || this == MovementType.INCOME || this == MovementType.TRANSFER

/** The form of a movement to copy, as a new one: its own date, series, refunds and stored split stay with the original. */
fun MovementFormState.asNewMovement(today: LocalDate): MovementFormState = copy(
    movementId = null,
    date = today.toString(),
    existingSplit = false,
    isRecurring = false,
    templateId = null,
    templateStatus = null,
    hasActiveRefunds = false,
    preservedPayerAmountCents = null,
)

/** A recurring item a new movement is recognised as, named for the form, with the occurrence date it would fill. */
@Serializable
data class RecurringMatchSuggestion(
    val templateId: String,
    val name: String,
    val dueDate: String,
    /** Its amount when fixed, which a different amount here may replace. */
    val fixedAmountCents: Long?,
)

/** The account a new form starts on. */
fun defaultAccountId(accounts: List<AccountSummary>): String? =
    accounts.firstOrNull { it.isDefault }?.id ?: accounts.firstOrNull()?.id

fun newMovementForm(
    accounts: List<AccountSummary>,
    trips: List<TripSummary>,
    tripId: String?,
    debtPayerPersonId: String? = null,
    presetAccountId: String? = null,
    categories: List<CategoryRecord> = emptyList(),
    presetCategoryId: String? = null,
    presetTag: TagSummary? = null,
): MovementFormState {
    val category = (presetCategoryId ?: presetTag?.categoryId)?.let { id -> categories.firstOrNull { it.id == id } }
    val trip = (tripId ?: presetTag?.tripId)?.let { selectedId -> trips.firstOrNull { it.id == selectedId } }
    val accountId = presetAccountId?.takeIf { id -> accounts.any { it.id == id } }
        ?: trip?.defaultAccountId?.takeIf { id -> accounts.any { it.id == id } }
        ?: defaultAccountId(accounts)
    val account = accounts.firstOrNull { it.id == accountId }
    val sharedAccount = debtPayerPersonId == null && account?.ownershipKind == AccountOwnershipKind.SHARED
    return MovementFormState(
        type = if (category?.kind == CategoryKind.INCOME) MovementType.INCOME else MovementType.EXPENSE,
        categoryId = category?.id,
        tagId = presetTag?.id,
        accountId = accountId,
        tripId = trip?.id,
        date = LocalDate.now().toString(),
        expenseKind = when {
            debtPayerPersonId != null -> ExpenseKind.DEBT
            sharedAccount -> ExpenseKind.SHARED
            else -> ExpenseKind.PERSONAL
        },
        splitEditor = if (sharedAccount) account?.defaultExpenseSplitEditor() else null,
        forOtherPersonId = debtPayerPersonId,
        showOptional = trip?.id != null || sharedAccount || debtPayerPersonId != null,
    )
}

/** The split an expense on this shared account starts with: its members' default shares. */
fun AccountSummary.defaultExpenseSplitEditor(): SplitEditorState =
    SplitEditorState(
        method = SplitEntryMethod.PERCENTAGE,
        selectedPersonIds = members.mapNotNull { it.personId },
        percentages = members.associate { member ->
            val participantId = member.personId ?: USER_PARTICIPANT_ID
            participantId to "%d,%02d".format(
                member.defaultExpenseBasisPoints / 100,
                member.defaultExpenseBasisPoints % 100,
            )
        },
    )

/** A stored split of [amountCents] as the split editor shows it, the owner paying. */
fun MovementSplitDraft.toSplitEditorState(amountCents: Long): SplitEditorState =
    SplitEditorState(
        method = entryMethod,
        selectedPersonIds = lines.filter { it.participantKind == SplitParticipantKind.PERSON }.mapNotNull { it.personId },
        payerParticipantId = USER_PARTICIPANT_ID,
        exactAmounts = if (entryMethod == SplitEntryMethod.EXACT) {
            lines.associate { line ->
                (line.personId ?: USER_PARTICIPANT_ID) to formatEuroInput(line.owedAmountCents)
            }
        } else {
            emptyMap()
        },
        percentages = if (entryMethod == SplitEntryMethod.PERCENTAGE) {
            lines.associate { line ->
                val participantId = line.personId ?: USER_PARTICIPANT_ID
                val percentStr = line.owedPercent?.let { "%.2f".format(it).replace(".", ",") }
                    ?: if (amountCents > 0) "%.2f".format(line.owedAmountCents.toDouble() * 100.0 / amountCents).replace(".", ",") else ""
                participantId to percentStr
            }
        } else {
            emptyMap()
        },
    )

fun MovementSummary.toFormState(
    splitDraft: MovementSplitDraft? = null,
    template: TemplateSummary? = null,
): MovementFormState {
    // DEBT (type 4): an expense a person paid. No account moved and it never recurs. The owner owing
    // the whole amount is rewritten from the amount on save; a split that reconciles with the amount
    // opens in the split editor. Anything else (no active lines: the owner owes nothing, never proof
    // that they owe it all) is kept exactly as stored.
    if (paidByPerson) {
        val owesWholeAmount = splitDraft?.lines?.singleOrNull()?.let { line ->
            line.participantKind == SplitParticipantKind.USER && line.owedAmountCents == amountCents
        } == true
        val editableSplit = splitDraft?.takeIf { draft ->
            !owesWholeAmount &&
                draft.lines.any { it.participantKind == SplitParticipantKind.USER } &&
                draft.lines.sumOf { it.owedAmountCents } == amountCents
        }
        return MovementFormState(
            movementId = id,
            type = MovementType.EXPENSE,
            amount = formatEuroInput(amountCents),
            date = date,
            categoryId = categoryId,
            tripId = tripId,
            tagId = tagId,
            name = name.orEmpty(),
            payee = payee.orEmpty(),
            notes = notes.orEmpty(),
            isOneTime = isOneTime,
            expenseKind = ExpenseKind.DEBT,
            forOtherPersonId = payerId,
            payerSplit = editableSplit != null,
            splitEditor = editableSplit?.toSplitEditorState(amountCents)?.let { editor ->
                payerId?.let(editor::withPayer) ?: editor
            },
            preservedPayerAmountCents = amountCents.takeUnless { owesWholeAmount || editableSplit != null },
            // Who paid is chosen among the details, so they open with it.
            showOptional = true,
        )
    }

    val userLine = splitDraft?.lines?.firstOrNull { it.participantKind == SplitParticipantKind.USER }
    val personLines = splitDraft?.lines?.filter { it.participantKind == SplitParticipantKind.PERSON } ?: emptyList()

    // FOR_OTHER (type 3): user owes 0, exactly one person owes the full amount.
    if (userLine != null && userLine.owedAmountCents == 0L &&
        personLines.size == 1 && personLines.first().owedAmountCents == amountCents
    ) {
        val hasDetails = isOneTime || !payee.isNullOrEmpty() || !notes.isNullOrEmpty()
        return MovementFormState(
            movementId = id,
            type = type,
            amount = formatEuroInput(amountCents),
            date = date,
            accountId = accountId,
            categoryId = categoryId,
            tripId = tripId,
            tagId = tagId,
            name = name.orEmpty(),
            payee = payee.orEmpty(),
            notes = notes.orEmpty(),
            isOneTime = isOneTime,
            existingSplit = true,
            expenseKind = ExpenseKind.FOR_OTHER,
            forOtherPersonId = personLines.first().personId,
            isRecurring = isRecurring,
            templateId = templateId,
            recurringFrequency = template?.frequency ?: RecurrenceFrequency.MONTHLY,
            templateStatus = template?.status,
            showOptional = tripId != null || tagId != null || isRecurring || isShared || hasDetails,
        )
    }

    // SHARED (type 2): split exists; PERSONAL (type 1): no split.
    val splitEditor = splitDraft?.toSplitEditorState(amountCents)

    val expenseKind = when {
        type != MovementType.EXPENSE && type != MovementType.INCOME -> null
        splitEditor != null -> ExpenseKind.SHARED
        else -> ExpenseKind.PERSONAL
    }
    val hasDetails = isOneTime || !payee.isNullOrEmpty() || !notes.isNullOrEmpty()

    return MovementFormState(
        movementId = id,
        type = type,
        amount = formatEuroInput(amountCents),
        date = date,
        accountId = accountId,
        destinationAccountId = destinationAccountId,
        categoryId = categoryId,
        tripId = tripId,
        tagId = tagId,
        name = name.orEmpty(),
        payee = payee.orEmpty(),
        notes = notes.orEmpty(),
        isOneTime = isOneTime,
        existingSplit = isShared,
        splitEditor = splitEditor,
        isRecurring = isRecurring,
        templateId = templateId,
        recurringFrequency = template?.frequency ?: RecurrenceFrequency.MONTHLY,
        templateStatus = template?.status,
        expenseKind = expenseKind,
        showOptional = tripId != null || tagId != null || isRecurring || isShared || hasDetails,
    )
}

/** Identifies which field a refund-form validation error belongs to. */
enum class RefundFormField {
    AMOUNT,
    ACTUAL_AMOUNT,
    ACCOUNT,
    DATE,
}

data class RefundFormState(
    val expenseId: String,
    val expenseName: String,
    val expenseIsShared: Boolean,
    val remainingCents: Long,
    /** Set when correcting a recorded refund instead of adding one. */
    val refundId: String? = null,
    val amount: String = "",
    val actualAmount: String = "",
    val accountId: String? = null,
    val date: String = "",
    val notes: String = "",
    val problem: MovementProblem? = null,
    val errorField: RefundFormField? = null,
    val errorMessage: String? = null,
)

/** Whether the tag can be used on [trip]: its own, or of a kind it is meant for. */
fun TagSummary.supportsTrip(trip: TripSummary?): Boolean =
    trip != null && (this.tripId == trip.id || (this.tripId == null && (this.tripType == null || this.tripType == trip.type)))

fun parseDate(raw: String): LocalDate? =
    try {
        LocalDate.parse(raw.trim())
    } catch (_: DateTimeParseException) {
        null
    }

fun String.nullIfBlank(): String? =
    trim().takeIf { it.isNotEmpty() }
