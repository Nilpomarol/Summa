package com.gestorfinances.app.ui.recurring

import com.gestorfinances.app.data.repository.AccountOwnershipKind
import com.gestorfinances.app.data.repository.AccountSummary
import com.gestorfinances.app.data.repository.MovementSplitDraft
import com.gestorfinances.app.data.repository.MovementSplitWrite
import com.gestorfinances.app.data.repository.MovementType
import com.gestorfinances.app.data.repository.SettlementDirection
import com.gestorfinances.app.data.repository.SplitEntryMethod
import com.gestorfinances.app.data.repository.SplitLineDraft
import com.gestorfinances.app.data.repository.SplitParticipantKind
import com.gestorfinances.app.data.repository.TemplateDraft
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.data.repository.TemplateSplitConfig
import com.gestorfinances.app.data.repository.TemplateStatus
import com.gestorfinances.app.data.repository.TemplateSummary
import com.gestorfinances.app.data.repository.occurrenceSplit
import com.gestorfinances.app.data.repository.toTemplateSplitConfig
import com.gestorfinances.app.data.repository.supports
import com.gestorfinances.app.domain.rules.CustomRecurrenceUnit
import com.gestorfinances.app.domain.rules.RecurrenceFrequency
import com.gestorfinances.app.domain.rules.SettlementScope
import com.gestorfinances.app.ui.common.formatEuroInput
import com.gestorfinances.app.ui.common.parseEuroCents
import com.gestorfinances.app.ui.movements.ExpenseKind
import com.gestorfinances.app.ui.movements.MovementProblem
import com.gestorfinances.app.ui.movements.MovementReferences
import com.gestorfinances.app.ui.movements.SplitEditorState
import com.gestorfinances.app.ui.movements.defaultExpenseSplitEditor
import com.gestorfinances.app.ui.movements.nullIfBlank
import com.gestorfinances.app.ui.movements.parseDate
import com.gestorfinances.app.ui.movements.supportsTrip
import com.gestorfinances.app.ui.movements.toSplitEditorState
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.util.UUID

/** Identifies which field a template-form validation error belongs to. */
enum class TemplateFormField {
    AMOUNT,
    ACCOUNT,
    INCOME_OWNER,
    SPLIT,
    DESTINATION_ACCOUNT,
    PERSON,
    SCHEDULE,
    NEXT_DUE_DATE,
    DATE_FLEX,
}

@Serializable
data class TemplateFormState(
    val id: String? = null,
    val type: MovementType = MovementType.EXPENSE,
    val amount: String = "",
    val amountIsVariable: Boolean = false,
    val refund: String = "",
    val suggestedRefund: Long? = null,
    val accountId: String? = null,
    val destinationAccountId: String? = null,
    val categoryId: String? = null,
    val tripId: String? = null,
    val tagId: String? = null,
    val personId: String? = null,
    val settlementDirection: SettlementDirection = SettlementDirection.PERSON_TO_USER,
    val settlementScope: SettlementScope = SettlementScope.ALL,
    val name: String = "",
    val payee: String = "",
    val notes: String = "",
    val frequency: RecurrenceFrequency = RecurrenceFrequency.MONTHLY,
    val dayOfMonth: String = "",
    val weekday: Int? = null,
    val intervalCount: String = "",
    val customUnit: CustomRecurrenceUnit = CustomRecurrenceUnit.MONTHS,
    val nextDueDate: String = "",
    val dateFlex: String = "",
    val status: TemplateStatus = TemplateStatus.ACTIVE,
    /**
     * Who the item is for: [ExpenseKind.PERSONAL] (the owner), [ExpenseKind.SHARED] (split as
     * [splitEditor] says), or [ExpenseKind.FOR_OTHER] ([sharingPersonId], wholly). Any expense can
     * be shared; an income only within its shared account, where it stays null until answered.
     */
    val sharing: ExpenseKind? = null,
    val splitEditor: SplitEditorState? = null,
    val sharingPersonId: String? = null,
    /** True once the question was answered in this form, so the stored split is rebuilt from the
     * answer; otherwise an edit keeps the stored split exactly. */
    val sharingChosen: Boolean = false,
    val showOptional: Boolean = false,
    /** True while it is being written, so a second tap cannot create it twice. */
    val isSaving: Boolean = false,
    val problem: MovementProblem? = null,
    val errorField: TemplateFormField? = null,
    val errorMessage: String? = null,
)

sealed interface TemplateSave {
    data class Invalid(val problem: MovementProblem, val field: TemplateFormField) : TemplateSave
    data class Ready(val draft: TemplateDraft) : TemplateSave
}

/** A new item's form: on the default account, as a new movement is, from [today] on. */
fun MovementReferences.newTemplateForm(today: LocalDate): TemplateFormState {
    val form = TemplateFormState(
        nextDueDate = today.toString(),
        dayOfMonth = today.dayOfMonth.toString(),
        weekday = today.dayOfWeek.value - 1,
    )
    // Arriving at the account as an edit does settles who the expense is for.
    return accounts.firstOrNull { it.isDefault }?.let { edited(form, form.copy(accountId = it.id)) } ?: form
}

/**
 * The form after an [edit], with what follows from it: who it is for when its account or type
 * change, the split it starts with, and the fields its type cannot have.
 */
fun MovementReferences.edited(previous: TemplateFormState?, edit: TemplateFormState): TemplateFormState {
    // Arriving at another account or type asks afresh who it is for, like the movement form: one
    // account's answer never carries to another. An expense starts as the owner's own, or, on a
    // shared account, split as that account splits by default; an income there must be answered.
    val ownershipKept = previous == null || (previous.accountId == edit.accountId && previous.type == edit.type)
    val account = accounts.firstOrNull { it.id == edit.accountId }
    val trip = trips.firstOrNull { it.id == edit.tripId }
    val tag = tags.firstOrNull { it.id == edit.tagId }
    val isTransfer = edit.type == MovementType.TRANSFER
    val form = edit.copy(
        destinationAccountId = edit.destinationAccountId.takeIf { isTransfer },
        categoryId = edit.categoryId.takeIf { id ->
            edit.type.carriesLedgerDetail && categories.firstOrNull { it.id == id }?.supports(edit.type) != false
        },
        tripId = edit.tripId.takeIf { !isTransfer },
        tagId = edit.tagId.takeIf { !isTransfer && tag?.supportsTrip(trip) == true },
        problem = null,
        errorField = null,
        errorMessage = null,
    )
    if (!ownershipKept) {
        val sharedAccount = account?.ownershipKind == AccountOwnershipKind.SHARED
        val expense = edit.type == MovementType.EXPENSE && account != null
        return form.copy(
            sharing = if (!expense) null else if (sharedAccount) ExpenseKind.SHARED else ExpenseKind.PERSONAL,
            splitEditor = if (expense && sharedAccount) account.defaultExpenseSplitEditor() else null,
            sharingPersonId = null,
            sharingChosen = expense,
        )
    }
    val answered = previous != null &&
        (form.sharing != previous.sharing || form.splitEditor != previous.splitEditor || form.sharingPersonId != previous.sharingPersonId)
    // Shared starts from the account's default member shares on a shared account, and from the
    // owner alone on the owner's own, as it does in the movement form.
    val split = form.splitEditor ?: if (form.sharing != ExpenseKind.SHARED) {
        null
    } else if (account?.ownershipKind == AccountOwnershipKind.SHARED) {
        account.defaultExpenseSplitEditor()
    } else {
        SplitEditorState()
    }
    return form.copy(
        splitEditor = split,
        sharingChosen = form.sharingChosen || answered,
    )
}

/** The amount a split is entered over: a variable one's is entered as shares of [VARIABLE_AMOUNT_WEIGHT_CENTS]. */
val TemplateFormState.splitTotalCents: Long?
    get() = if (amount.isBlank()) VARIABLE_AMOUNT_WEIGHT_CENTS else parseEuroCents(amount, allowNegative = false)

/** The schedule fields [frequency] needs, filled from the first date while they are empty. */
fun TemplateFormState.withFrequencyDefaults(frequency: RecurrenceFrequency): TemplateFormState {
    val date = parseDate(nextDueDate)
    return copy(
        frequency = frequency,
        dayOfMonth = if (frequency.usesDayOfMonth() && dayOfMonth.isBlank()) date?.dayOfMonth?.toString().orEmpty() else dayOfMonth,
        weekday = if (frequency.usesWeekday() && weekday == null) date?.dayOfWeek?.value?.minus(1) else weekday,
        intervalCount = if (frequency == RecurrenceFrequency.CUSTOM && intervalCount.isBlank()) "1" else intervalCount,
    )
}

/** Whether the form can be saved, and the item it describes. */
fun TemplateFormState.check(references: MovementReferences): TemplateSave {
    // An approximate amount may be left blank: its recent occurrences give the estimate.
    val amountCents = amount.takeIf { it.isNotBlank() }?.let { parseEuroCents(it, allowNegative = false) }
    val refundCents = parseEuroCents(refund, allowNegative = false).takeIf { type == MovementType.EXPENSE }
    val nextDue = parseDate(nextDueDate)
    val account = references.accounts.firstOrNull { it.id == accountId }
    val destination = references.accounts.firstOrNull { it.id == destinationAccountId }
    val isTransfer = type == MovementType.TRANSFER
    val isSettlement = type == MovementType.SETTLEMENT
    val day = dayOfMonth.trim().toLongOrNull()
    val interval = intervalCount.trim().toLongOrNull()
    val dateFlexDays = dateFlex.trim().toLongOrNull()
    // An edit carries the stored split forward untouched (a full-row update would otherwise
    // wipe it) unless the user answers anew whose an income into a shared account is. A stored
    // split names the people of its own account and type, so it never moves to another one.
    val edited = id?.let { id -> references.templates.firstOrNull { it.id == id } }
    val existingSplitConfig = edited?.splitConfig
    val incomeOnSharedAccount = type == MovementType.INCOME && account?.ownershipKind == AccountOwnershipKind.SHARED
    // An expense can always be shared; an income only within its shared account.
    val allocationRedefined = (type == MovementType.EXPENSE || incomeOnSharedAccount) && sharingChosen
    val chosenDraft = chosenSplitDraft(amountCents)

    val invalid = when {
        type == MovementType.EXPENSE && refund.isNotBlank() && (refundCents == null || refundCents <= 0) ->
            MovementProblem.AMOUNT_POSITIVE to TemplateFormField.AMOUNT
        !amountIsVariable && amount.isBlank() -> MovementProblem.AMOUNT_OR_VARIABLE to TemplateFormField.AMOUNT
        amount.isNotBlank() && amountCents == null -> MovementProblem.AMOUNT_OR_VARIABLE to TemplateFormField.AMOUNT
        amountCents != null && amountCents <= 0L -> MovementProblem.AMOUNT_POSITIVE to TemplateFormField.AMOUNT
        account == null -> MovementProblem.ACCOUNT_REQUIRED to TemplateFormField.ACCOUNT
        existingSplitConfig != null && !allocationRedefined && (type != edited.type || accountId != edited.accountId) ->
            MovementProblem.ALLOCATION_KEPT to TemplateFormField.ACCOUNT
        // Landing in a shared account never decides whose income it is.
        incomeOnSharedAccount && sharing == null -> MovementProblem.INCOME_OWNER to TemplateFormField.INCOME_OWNER
        // An income goes to another member of its account; an expense can be for anyone.
        allocationRedefined && sharing == ExpenseKind.FOR_OTHER && if (type == MovementType.INCOME) {
            account.members.none { it.personId != null && it.personId == sharingPersonId }
        } else {
            references.people.none { it.id == sharingPersonId }
        } -> MovementProblem.PERSON_REQUIRED to TemplateFormField.PERSON
        allocationRedefined && sharing == ExpenseKind.SHARED && chosenDraft == null ->
            (splitEditor?.calculation(amountCents ?: VARIABLE_AMOUNT_WEIGHT_CENTS)?.problem ?: MovementProblem.SPLIT_RECONCILE) to
                TemplateFormField.SPLIT
        isTransfer && destinationAccountId == null -> MovementProblem.ACCOUNT_REQUIRED to TemplateFormField.DESTINATION_ACCOUNT
        isTransfer && destinationAccountId == accountId ->
            MovementProblem.TRANSFER_SAME_ACCOUNT to TemplateFormField.DESTINATION_ACCOUNT
        // Money into or out of a shared account is a contribution or withdrawal, made from that account.
        isTransfer && account.ownershipKind != destination?.ownershipKind ->
            MovementProblem.SHARED_TRANSFER to TemplateFormField.DESTINATION_ACCOUNT
        isSettlement && personId == null -> MovementProblem.SETTLEMENT_PERSON to TemplateFormField.PERSON
        frequency.usesDayOfMonth() && (day == null || day !in 1L..31L) ->
            MovementProblem.SCHEDULE_DAY to TemplateFormField.SCHEDULE
        frequency == RecurrenceFrequency.CUSTOM && (interval == null || interval <= 0L) ->
            MovementProblem.SCHEDULE_INTERVAL to TemplateFormField.SCHEDULE
        nextDueDate.isBlank() -> MovementProblem.DATE_REQUIRED to TemplateFormField.NEXT_DUE_DATE
        nextDue == null -> MovementProblem.DATE_INVALID to TemplateFormField.NEXT_DUE_DATE
        dateFlex.isNotBlank() && (dateFlexDays == null || dateFlexDays < 0L) ->
            MovementProblem.SCHEDULE_MARGIN to TemplateFormField.DATE_FLEX
        else -> null
    }
    if (invalid != null) return TemplateSave.Invalid(invalid.first, invalid.second)
    requireNotNull(account)

    val splitConfig = when {
        // Mine stores no split; Shared and another member store the allocation they describe.
        allocationRedefined -> chosenDraft?.let { MovementSplitWrite.Replace(it).toTemplateSplitConfig() }
        existingSplitConfig != null -> existingSplitConfig
        // An expense on a shared account always has a split; without a stored one it gets the
        // account's default shares, the same split the movement form gives it.
        type == MovementType.EXPENSE && account.ownershipKind == AccountOwnershipKind.SHARED ->
            account.defaultExpenseSplitConfig(amountCents)
        else -> null
    }
    val custom = frequency == RecurrenceFrequency.CUSTOM
    return TemplateSave.Ready(
        TemplateDraft(
            id = id ?: UUID.randomUUID().toString(),
            type = type,
            amountCents = amountCents,
            accountId = account.id,
            destAccountId = destinationAccountId.takeIf { isTransfer },
            categoryId = categoryId.takeIf { type.carriesLedgerDetail },
            tripId = tripId.takeIf { type.carriesLedgerDetail },
            tagId = tagId.takeIf { type.carriesLedgerDetail },
            personId = personId.takeIf { isSettlement },
            settlementDirection = settlementDirection.takeIf { isSettlement },
            settlementScope = settlementScope.takeIf { isSettlement },
            name = name.nullIfBlank(),
            payee = payee.nullIfBlank(),
            notes = notes.nullIfBlank(),
            splitConfig = splitConfig,
            frequency = frequency,
            intervalCount = interval.takeIf { custom },
            customUnit = customUnit.takeIf { custom },
            dayOfMonth = day.takeIf { frequency.usesDayOfMonth() },
            weekday = weekday?.toLong().takeIf { frequency.usesWeekday() },
            nextDueDate = requireNotNull(nextDue).toString(),
            amountIsVariable = amountIsVariable,
            expectedRefundCents = refundCents,
            // No longer edited here: kept as stored.
            amountFlexCents = edited?.amountFlexCents,
            dateFlexDays = dateFlexDays,
            leadNotificationDays = edited?.leadNotificationDays,
            status = status,
        ),
    )
}

/** Writes the item a checked [form] describes. */
fun TemplateRepository.save(form: TemplateFormState, draft: TemplateDraft, at: String) {
    if (form.id == null) create(draft, createdAt = at) else update(draft, updatedAt = at)
}

/** A variable amount's allocation is entered and stored as shares of 100 EUR, weights that
 * [com.gestorfinances.app.data.repository.occurrenceSplit] rescales to each occurrence. */
const val VARIABLE_AMOUNT_WEIGHT_CENTS = 10_000L

/** The account's default expense split as a template stores it, the same lines the movement form
 * writes for that default. */
private fun AccountSummary.defaultExpenseSplitConfig(amountCents: Long?): TemplateSplitConfig? =
    defaultExpenseSplitEditor().toMovementSplitDraft(amountCents ?: VARIABLE_AMOUNT_WEIGHT_CENTS)
        ?.let { MovementSplitWrite.Replace(it).toTemplateSplitConfig() }

/**
 * The split the answer to whose an income is describes, built as the movement form builds it:
 * Shared from the split editor, another member as owner 0 and that member the whole amount.
 * Null for Mine, and for an answer not yet complete.
 */
private fun TemplateFormState.chosenSplitDraft(amountCents: Long?): MovementSplitDraft? {
    val totalCents = amountCents ?: VARIABLE_AMOUNT_WEIGHT_CENTS
    return when (sharing) {
        ExpenseKind.SHARED -> splitEditor?.toMovementSplitDraft(totalCents)
        ExpenseKind.FOR_OTHER -> sharingPersonId?.let { memberId ->
            MovementSplitDraft(
                entryMethod = SplitEntryMethod.EXACT,
                lines = listOf(
                    SplitLineDraft(SplitParticipantKind.USER, null, 0L),
                    SplitLineDraft(SplitParticipantKind.PERSON, memberId, totalCents),
                ),
            )
        }
        else -> null
    }
}

/**
 * Whose a template's income is, as the ownership question shows it: no stored split is the owner's;
 * an owner line of nothing with one other line is that member's; anything else is shared.
 */
private fun TemplateSummary.sharingForm(): Triple<ExpenseKind, SplitEditorState?, String?> {
    val config = splitConfig ?: return Triple(ExpenseKind.PERSONAL, null, null)
    val others = config.lines.filter { it.party != "user" }
    val ownerWeight = config.lines.filter { it.party == "user" }.sumOf { it.owedAmountCents }
    if (ownerWeight == 0L && others.size == 1) return Triple(ExpenseKind.FOR_OTHER, null, others.single().party)
    val totalCents = amountCents ?: config.lines.sumOf { it.owedAmountCents }
    return Triple(ExpenseKind.SHARED, config.occurrenceSplit(totalCents)?.toSplitEditorState(totalCents), null)
}

fun RecurrenceFrequency.usesDayOfMonth(): Boolean =
    this == RecurrenceFrequency.MONTHLY || this == RecurrenceFrequency.YEARLY

fun RecurrenceFrequency.usesWeekday(): Boolean =
    this == RecurrenceFrequency.WEEKLY || this == RecurrenceFrequency.FORTNIGHTLY

/** Only an expense or an income has a category, a trip, a tag and a split. */
private val MovementType.carriesLedgerDetail: Boolean
    get() = this == MovementType.EXPENSE || this == MovementType.INCOME

fun TemplateSummary.toFormState(): TemplateFormState {
    val (sharing, splitEditor, sharingPersonId) =
        if (type.carriesLedgerDetail) sharingForm() else Triple(null, null, null)
    return TemplateFormState(
        id = id,
        type = type,
        amount = amountCents?.let(::formatEuroInput).orEmpty(),
        amountIsVariable = amountIsVariable,
        refund = expectedRefundCents?.let(::formatEuroInput).orEmpty(),
        accountId = accountId,
        destinationAccountId = destAccountId,
        categoryId = categoryId,
        tripId = tripId,
        tagId = tagId,
        personId = personId,
        settlementDirection = settlementDirection ?: SettlementDirection.PERSON_TO_USER,
        settlementScope = settlementScope ?: SettlementScope.ALL,
        name = name.orEmpty(),
        payee = payee.orEmpty(),
        notes = notes.orEmpty(),
        frequency = frequency,
        dayOfMonth = dayOfMonth?.toString().orEmpty(),
        weekday = weekday?.toInt(),
        intervalCount = intervalCount?.toString().orEmpty(),
        customUnit = customUnit ?: CustomRecurrenceUnit.MONTHS,
        nextDueDate = nextDueDate,
        dateFlex = dateFlexDays?.toString().orEmpty(),
        status = status,
        sharing = sharing,
        splitEditor = splitEditor,
        sharingPersonId = sharingPersonId,
        showOptional = tripId != null || tagId != null || !payee.isNullOrBlank() || !notes.isNullOrBlank() ||
            (type == MovementType.EXPENSE && splitConfig != null),
    )
}
