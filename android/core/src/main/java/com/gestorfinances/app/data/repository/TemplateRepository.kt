package com.gestorfinances.app.data.repository

import com.gestorfinances.app.data.db.TemplatesQueries
import com.gestorfinances.app.domain.rules.CustomRecurrenceUnit
import com.gestorfinances.app.domain.rules.RecurrenceFrequency
import com.gestorfinances.app.domain.rules.SettlementScope
import com.gestorfinances.app.domain.rules.SplitCalculator
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class TemplateStatus(val dbValue: String) {
    ACTIVE("active"),
    PAUSED("paused"),
    ENDED("ended"),
    ;

    companion object {
        fun fromDb(value: String): TemplateStatus =
            entries.firstOrNull { it.dbValue == value } ?: error("Unknown template status: $value")
    }
}

/**
 * `templates.split_config` payload (shared/schemas/templates.split_config.schema.json): the
 * carried-forward split that pre-fills each shared-recurring occurrence. Persisted as JSON text.
 */
@Serializable
data class TemplateSplitConfig(
    @SerialName("entry_method") val entryMethod: String,
    val payer: String,
    val lines: List<TemplateSplitConfigLine>,
)

@Serializable
data class TemplateSplitConfigLine(
    val party: String,
    @SerialName("owed_amount_cents") val owedAmountCents: Long,
)

data class TemplateDraft(
    val id: String,
    val type: MovementType,
    val amountCents: Long?,
    val accountId: String,
    val destAccountId: String?,
    val categoryId: String?,
    val tripId: String? = null,
    val tagId: String? = null,
    val personId: String? = null,
    val settlementDirection: SettlementDirection? = null,
    val settlementScope: SettlementScope? = null,
    val name: String?,
    val payee: String?,
    val notes: String?,
    val splitConfig: TemplateSplitConfig?,
    val frequency: RecurrenceFrequency,
    val intervalCount: Long?,
    val customUnit: CustomRecurrenceUnit?,
    val dayOfMonth: Long?,
    val weekday: Long?,
    val nextDueDate: String,
    val amountIsVariable: Boolean,
    val amountFlexCents: Long?,
    val dateFlexDays: Long?,
    val leadNotificationDays: Long?,
    val status: TemplateStatus = TemplateStatus.ACTIVE,
    val expectedRefundCents: Long? = null,
)

data class TemplateSummary(
    val id: String,
    val type: MovementType,
    val amountCents: Long?,
    val accountId: String,
    val accountName: String,
    val destAccountId: String?,
    val destAccountName: String?,
    val categoryId: String?,
    val categoryName: String?,
    val tripId: String? = null,
    val tripName: String? = null,
    val tagId: String? = null,
    val tagName: String? = null,
    val personId: String? = null,
    val personName: String? = null,
    val settlementDirection: SettlementDirection? = null,
    val settlementScope: SettlementScope? = null,
    val name: String?,
    val payee: String?,
    val notes: String?,
    val splitConfig: TemplateSplitConfig?,
    val frequency: RecurrenceFrequency,
    val intervalCount: Long?,
    val customUnit: CustomRecurrenceUnit?,
    val dayOfMonth: Long?,
    val weekday: Long?,
    val nextDueDate: String,
    val amountIsVariable: Boolean,
    val amountFlexCents: Long?,
    val dateFlexDays: Long?,
    val leadNotificationDays: Long?,
    val status: TemplateStatus,
    val createdAt: String,
    val updatedAt: String,
    val archivedAt: String?,
    /** The average of its last three occurrences; null before the first. */
    val recentAmountCents: Long? = null,
    val expectedRefundCents: Long? = null,
) {
    /**
     * What an occurrence is expected to come to: a fixed amount as set, an approximate one as its
     * recent occurrences average (its own estimate until there are any). Null when nothing is known.
     */
    val expectedAmountCents: Long?
        get() = if (amountIsVariable) recentAmountCents ?: amountCents else amountCents

    /** How many days an occurrence may come early or late around its date. */
    val marginDays: Long get() = (dateFlexDays ?: 0L).coerceAtLeast(0L)
}

class TemplateRepository(
    private val queries: TemplatesQueries,
) {
    fun suggestedRefund(id: String): Long? =
        queries.recentRefunds(id).executeAsList().takeIf { it.size == 2 }?.minOrNull()?.takeIf { it > 0 }

    fun listActive(): List<TemplateSummary> =
        queries.activeTemplates(::mapTemplateSummary).executeAsList()

    fun getActive(id: String): TemplateSummary? =
        queries.templateById(id, ::mapTemplateSummary).executeAsOneOrNull()

    /** An income is allocated between members only in a shared account; in a personal one it is
     * the owner's, as [MovementRepository] requires of each occurrence. */
    private fun validateIncomeAllocation(draft: TemplateDraft) {
        if (draft.type != MovementType.INCOME || draft.splitConfig == null) return
        require(queries.accountOwnershipKind(draft.accountId).executeAsOneOrNull() == AccountOwnershipKind.SHARED.dbValue) {
            "Only an income into a shared account can be allocated between members."
        }
    }

    fun create(
        draft: TemplateDraft,
        createdAt: String,
    ) {
        validate(draft)
        validateIncomeAllocation(draft)
        queries.insertTemplate(
            id = draft.id,
            type = draft.type.dbValue,
            amount_cents = draft.amountCents,
            account_id = draft.accountId,
            dest_account_id = draft.destAccountId,
            category_id = draft.categoryId,
            trip_id = draft.tripId,
            tag_id = draft.tagId,
            person_id = draft.personId,
            settlement_direction = draft.settlementDirection?.dbValue,
            settlement_scope = draft.settlementScope?.dbValue,
            name = draft.name,
            payee = draft.payee,
            notes = draft.notes,
            split_config = draft.splitConfig?.encode(),
            frequency = draft.frequency.toDbValue(),
            interval_count = draft.intervalCount,
            custom_unit = draft.customUnit?.toDbValue(),
            day_of_month = draft.dayOfMonth,
            weekday = draft.weekday,
            next_due_date = draft.nextDueDate,
            expected_refund_cents = draft.expectedRefundCents,
            amount_is_variable = draft.amountIsVariable.toDbLong(),
            amount_flex_cents = draft.amountFlexCents,
            date_flex_days = draft.dateFlexDays,
            lead_notification_days = draft.leadNotificationDays,
            status = draft.status.dbValue,
            created_at = createdAt,
            updated_at = createdAt,
        )
    }

    fun update(
        draft: TemplateDraft,
        updatedAt: String,
    ) {
        validate(draft)
        validateIncomeAllocation(draft)
        queries.updateTemplate(
            id = draft.id,
            type = draft.type.dbValue,
            amount_cents = draft.amountCents,
            account_id = draft.accountId,
            dest_account_id = draft.destAccountId,
            category_id = draft.categoryId,
            trip_id = draft.tripId,
            tag_id = draft.tagId,
            person_id = draft.personId,
            settlement_direction = draft.settlementDirection?.dbValue,
            settlement_scope = draft.settlementScope?.dbValue,
            name = draft.name,
            payee = draft.payee,
            notes = draft.notes,
            split_config = draft.splitConfig?.encode(),
            frequency = draft.frequency.toDbValue(),
            interval_count = draft.intervalCount,
            custom_unit = draft.customUnit?.toDbValue(),
            day_of_month = draft.dayOfMonth,
            weekday = draft.weekday,
            next_due_date = draft.nextDueDate,
            expected_refund_cents = draft.expectedRefundCents,
            amount_is_variable = draft.amountIsVariable.toDbLong(),
            amount_flex_cents = draft.amountFlexCents,
            date_flex_days = draft.dateFlexDays,
            lead_notification_days = draft.leadNotificationDays,
            status = draft.status.dbValue,
            updated_at = updatedAt,
        )
    }

    fun setStatus(
        id: String,
        status: TemplateStatus,
        updatedAt: String,
    ) {
        queries.setTemplateStatus(status = status.dbValue, updated_at = updatedAt, id = id)
    }

    /** Sets a fixed item's amount; its stored split is proportional and scales with it. */
    fun updateAmount(id: String, amountCents: Long, updatedAt: String) {
        require(amountCents > 0L) { "Template amount must be positive." }
        queries.updateTemplateAmount(amount_cents = amountCents, updated_at = updatedAt, id = id)
    }

    fun advanceCursor(
        id: String,
        nextDueDate: String,
        updatedAt: String,
    ) {
        queries.advanceTemplateCursor(next_due_date = nextDueDate, updated_at = updatedAt, id = id)
    }

    fun archive(
        id: String,
        archivedAt: String,
    ) {
        queries.archiveTemplate(id = id, archived_at = archivedAt, updated_at = archivedAt)
    }

    fun restore(id: String, deletedAt: String, restoredAt: String) {
        queries.restoreTemplate(id = id, archived_at = deletedAt, updated_at = restoredAt)
    }

    fun restoreActiveStatusAfterDelete(id: String, deletedAt: String, restoredAt: String) {
        queries.restoreTemplateStatusAfterDelete(id = id, deleted_at = deletedAt, updated_at = restoredAt)
    }

    fun updateCursorIfUnchanged(
        id: String,
        expectedDueDate: String,
        expectedUpdatedAt: String,
        nextDueDate: String,
        updatedAt: String,
    ): Boolean = queries.updateTemplateCursorIfUnchanged(
        id = id,
        expected_due_date = expectedDueDate,
        expected_updated_at = expectedUpdatedAt,
        next_due_date = nextDueDate,
        updated_at = updatedAt,
    ).value == 1L
}

private val templateJson = Json { encodeDefaults = true }

private fun TemplateSplitConfig.encode(): String = templateJson.encodeToString(this)

private fun decodeSplitConfig(raw: String?): TemplateSplitConfig? =
    raw?.takeIf { it.isNotBlank() }?.let { templateJson.decodeFromString<TemplateSplitConfig>(it) }

/**
 * Converts a resolved split write into the template's carried-forward split shape. A template can
 * only be created from [ExpenseKind.PERSONAL]/[ExpenseKind.SHARED]/[ExpenseKind.FOR_OTHER] (DEBT
 * has no template support), so the user is always the payer. Returns null when the movement itself
 * has no split (plain personal expense/income/transfer) — [occurrenceSplit] then has nothing to
 * carry forward.
 */
fun MovementSplitWrite.toTemplateSplitConfig(): TemplateSplitConfig? {
    val draft = (this as? MovementSplitWrite.Replace)?.draft ?: return null
    return TemplateSplitConfig(
        entryMethod = draft.entryMethod.dbValue,
        payer = "user",
        lines = draft.lines.map { line ->
            TemplateSplitConfigLine(
                party = line.personId ?: "user",
                owedAmountCents = line.owedAmountCents,
            )
        },
        )
    }

/**
 * The one rule for what a template's stored split means for an occurrence of [amountCents]: each
 * line's owed amount is a weight rescaled to the occurrence total by [SplitCalculator.rescale]
 * (`shared/golden/template_split_rescale.json`), so it is unchanged when the lines already add up
 * to that total. The confirm preview, the confirmed movement's split, and every recurring figure
 * (Recurring totals, the budget forecast) take their shares from here. Null when the config is
 * malformed (unknown payer or entry method); an occurrence then carries no split at all.
 */
fun TemplateSplitConfig.occurrenceSplit(amountCents: Long): MovementSplitDraft? {
    val method = SplitEntryMethod.entries.firstOrNull { it.dbValue == entryMethod } ?: return null
    val payerIndex = lines.indexOfFirst { it.party == payer }
    if (payerIndex < 0) return null
    val rescaled = SplitCalculator.rescale(
        weightsCents = lines.map { it.owedAmountCents },
        totalCents = amountCents,
        payerIndex = payerIndex,
    )
    if (!rescaled.valid) return null
    return MovementSplitDraft(
        entryMethod = method,
        lines = lines.zip(rescaled.sharesCents).map { (line, share) ->
            if (line.party == "user") {
                SplitLineDraft(SplitParticipantKind.USER, personId = null, owedAmountCents = share)
            } else {
                SplitLineDraft(SplitParticipantKind.PERSON, personId = line.party, owedAmountCents = share)
            }
        },
    )
}

/** The owner's line of [occurrenceSplit]; null when the config is malformed or has no owner line. */
fun TemplateSplitConfig.userShareCents(amountCents: Long): Long? =
    occurrenceSplit(amountCents)?.lines?.firstOrNull { it.participantKind == SplitParticipantKind.USER }?.owedAmountCents

/** A template's split as its occurrences carry it: only an expense or an income has one. */
val TemplateSummary.occurrenceSplitConfig: TemplateSplitConfig?
    get() = splitConfig.takeIf { type == MovementType.EXPENSE || type == MovementType.INCOME }

/**
 * What an occurrence of [amountCents] counts as the owner's own actual expense or income: the
 * owner's share when the occurrence carries a split, the whole amount otherwise. Account flow is
 * a different figure and always moves the whole amount.
 */
fun TemplateSummary.userOccurrenceAmountCents(amountCents: Long): Long =
    occurrenceSplitConfig?.userShareCents(amountCents) ?: amountCents

/** Mirrors the templates CHECK constraints so app code fails fast with a clear message. */
private fun validate(draft: TemplateDraft) {
    require(draft.expectedRefundCents == null || (draft.type == MovementType.EXPENSE && draft.expectedRefundCents > 0))
    require(
        draft.type == MovementType.EXPENSE ||
            draft.type == MovementType.INCOME ||
            draft.type == MovementType.TRANSFER ||
            draft.type == MovementType.SETTLEMENT,
    ) {
        "Templates support expense, income, transfer, and settlement only."
    }
    val isSettlement = draft.type == MovementType.SETTLEMENT
    require(isSettlement == (draft.personId != null)) {
        "A settlement template needs a person; other types must not set one."
    }
    require(isSettlement == (draft.settlementDirection != null)) {
        "A settlement template needs a direction; other types must not set one."
    }
    require(isSettlement == (draft.settlementScope != null)) {
        "A settlement template needs a scope; other types must not set one."
    }
    require(!isSettlement || (draft.tripId == null && draft.splitConfig == null)) {
        "A settlement template carries no trip or split."
    }
    require((draft.type == MovementType.TRANSFER) == (draft.destAccountId != null)) {
        "A transfer template needs a destination account; other types must not set one."
    }
    require(draft.destAccountId == null || draft.destAccountId != draft.accountId) {
        "A transfer template's destination must differ from its origin."
    }
    require(draft.categoryId == null || draft.type == MovementType.EXPENSE || draft.type == MovementType.INCOME) {
        "Only expense and income templates carry a category."
    }
    require(draft.tagId == null || draft.tripId != null) {
        "A template tag requires a trip."
    }
    require(draft.amountIsVariable || draft.amountCents != null) {
        "A fixed-amount template needs an amount."
    }
    require(draft.amountCents == null || draft.amountCents > 0L) {
        "Template amount must be positive."
    }
    val isCustom = draft.frequency == RecurrenceFrequency.CUSTOM
    require(isCustom == (draft.intervalCount != null && draft.customUnit != null)) {
        "Custom frequency needs an interval and unit; other frequencies must not set them."
    }
    require(draft.intervalCount == null || draft.intervalCount > 0L) {
        "Interval count must be positive."
    }
    require(draft.dayOfMonth == null || draft.dayOfMonth in 1L..31L) {
        "Day of month must be between 1 and 31."
    }
    require(draft.weekday == null || draft.weekday in 0L..6L) {
        "Weekday must be between 0 and 6."
    }
    require(draft.amountFlexCents == null || draft.amountFlexCents >= 0L) {
        "Amount flexibility must be non-negative."
    }
    require(draft.dateFlexDays == null || draft.dateFlexDays >= 0L) {
        "Date flexibility must be non-negative."
    }
    require(draft.leadNotificationDays == null || draft.leadNotificationDays >= 0L) {
        "Lead notification days must be non-negative."
    }
}

@Suppress("LongParameterList")
private fun mapTemplateSummary(
    id: String,
    type: String,
    amountCents: Long?,
    accountId: String,
    accountName: String,
    destAccountId: String?,
    destAccountName: String?,
    categoryId: String?,
    categoryName: String?,
    tripId: String?,
    tripName: String?,
    tagId: String?,
    tagName: String?,
    personId: String?,
    personName: String?,
    settlementDirection: String?,
    settlementScope: String?,
    name: String?,
    payee: String?,
    notes: String?,
    splitConfig: String?,
    frequency: String,
    intervalCount: Long?,
    customUnit: String?,
    dayOfMonth: Long?,
    weekday: Long?,
    nextDueDate: String,
    expectedRefundCents: Long?,
    amountIsVariable: Long,
    amountFlexCents: Long?,
    dateFlexDays: Long?,
    leadNotificationDays: Long?,
    status: String,
    createdAt: String,
    updatedAt: String,
    archivedAt: String?,
    recentAmountCents: Long?,
): TemplateSummary =
    TemplateSummary(
        id = id,
        type = MovementType.fromDb(type),
        amountCents = amountCents,
        accountId = accountId,
        accountName = accountName,
        destAccountId = destAccountId,
        destAccountName = destAccountName,
        categoryId = categoryId,
        categoryName = categoryName,
        tripId = tripId,
        tripName = tripName,
        tagId = tagId,
        tagName = tagName,
        personId = personId,
        personName = personName,
        settlementDirection = settlementDirection?.let(SettlementDirection::fromDb),
        settlementScope = settlementScope?.let(SettlementScope::fromDb),
        name = name,
        payee = payee,
        notes = notes,
        splitConfig = decodeSplitConfig(splitConfig),
        frequency = recurrenceFrequencyFromDb(frequency),
        intervalCount = intervalCount,
        customUnit = customUnitFromDb(customUnit),
        dayOfMonth = dayOfMonth,
        weekday = weekday,
        nextDueDate = nextDueDate,
        expectedRefundCents = expectedRefundCents,
        amountIsVariable = amountIsVariable != 0L,
        amountFlexCents = amountFlexCents,
        dateFlexDays = dateFlexDays,
        leadNotificationDays = leadNotificationDays,
        status = TemplateStatus.fromDb(status),
        createdAt = createdAt,
        updatedAt = updatedAt,
        archivedAt = archivedAt,
        recentAmountCents = recentAmountCents,
    )

private fun RecurrenceFrequency.toDbValue(): String =
    when (this) {
        RecurrenceFrequency.WEEKLY -> "weekly"
        RecurrenceFrequency.FORTNIGHTLY -> "fortnightly"
        RecurrenceFrequency.MONTHLY -> "monthly"
        RecurrenceFrequency.YEARLY -> "yearly"
        RecurrenceFrequency.CUSTOM -> "custom"
    }

private fun recurrenceFrequencyFromDb(value: String): RecurrenceFrequency =
    when (value) {
        "weekly" -> RecurrenceFrequency.WEEKLY
        "fortnightly" -> RecurrenceFrequency.FORTNIGHTLY
        "monthly" -> RecurrenceFrequency.MONTHLY
        "yearly" -> RecurrenceFrequency.YEARLY
        "custom" -> RecurrenceFrequency.CUSTOM
        else -> error("Unknown template frequency: $value")
    }

private fun CustomRecurrenceUnit.toDbValue(): String =
    when (this) {
        CustomRecurrenceUnit.DAYS -> "days"
        CustomRecurrenceUnit.WEEKS -> "weeks"
        CustomRecurrenceUnit.MONTHS -> "months"
        CustomRecurrenceUnit.YEARS -> "years"
    }

private fun customUnitFromDb(value: String?): CustomRecurrenceUnit? =
    when (value) {
        null -> null
        "days" -> CustomRecurrenceUnit.DAYS
        "weeks" -> CustomRecurrenceUnit.WEEKS
        "months" -> CustomRecurrenceUnit.MONTHS
        "years" -> CustomRecurrenceUnit.YEARS
        else -> error("Unknown template custom unit: $value")
    }

private fun Boolean.toDbLong(): Long = if (this) 1L else 0L
