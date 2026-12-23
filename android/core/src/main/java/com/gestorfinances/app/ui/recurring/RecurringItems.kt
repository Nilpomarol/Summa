package com.gestorfinances.app.ui.recurring

import com.gestorfinances.app.data.repository.AccountOwnershipKind
import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.ExpenseFunding
import com.gestorfinances.app.data.repository.MovementDraft
import com.gestorfinances.app.data.repository.MovementRepository
import com.gestorfinances.app.data.repository.MovementSplitWrite
import com.gestorfinances.app.data.repository.MovementSummary
import com.gestorfinances.app.data.repository.MovementType
import com.gestorfinances.app.data.repository.SettlementDraft
import com.gestorfinances.app.data.repository.SplitRepository
import com.gestorfinances.app.data.repository.TemplateDraft
import com.gestorfinances.app.data.repository.TemplateOccurrences
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.data.repository.TemplateSplitConfig
import com.gestorfinances.app.data.repository.TemplateStatus
import com.gestorfinances.app.data.repository.TemplateSummary
import com.gestorfinances.app.data.repository.occurrenceSplit
import com.gestorfinances.app.data.repository.occurrenceSplitConfig
import com.gestorfinances.app.data.repository.toTemplateSplitConfig
import com.gestorfinances.app.data.repository.userOccurrenceAmountCents
import com.gestorfinances.app.domain.rules.DetectedRecurringCandidate
import com.gestorfinances.app.domain.rules.DetectedTemplateAction
import com.gestorfinances.app.domain.rules.ExistingTemplateSignature
import com.gestorfinances.app.domain.rules.RecurrenceFrequency
import com.gestorfinances.app.domain.rules.RecurrenceRule
import com.gestorfinances.app.domain.rules.RecurringAdvancer
import com.gestorfinances.app.domain.rules.RecurringCandidateMovement
import com.gestorfinances.app.domain.rules.RecurringPatternDetector
import com.gestorfinances.app.domain.rules.toRecurrenceRule
import com.gestorfinances.app.ui.common.formatEuroInput
import com.gestorfinances.app.ui.common.parseEuroCents
import com.gestorfinances.app.ui.movements.MovementProblem
import com.gestorfinances.app.ui.movements.parseDate
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

/**
 * A virtual occurrence of an active template (not yet in the ledger) whose window has opened: it
 * is expected from [TemplateSummary.marginDays] before its date and overdue once as many have
 * passed after it.
 */
data class DuePrompt(
    val template: TemplateSummary,
    val dueDate: String,
    val pendingCount: Int,
)

/** What is due among these items, the longest awaited first. */
fun List<TemplateSummary>.toDuePrompts(today: LocalDate): List<DuePrompt> =
    filter { it.status == TemplateStatus.ACTIVE }
        .mapNotNull { template ->
            val cursor = parseDate(template.nextDueDate) ?: return@mapNotNull null
            val due = runCatching {
                RecurringAdvancer.advance(template.toRecurrenceRule(), cursor = cursor, today = today.plusDays(template.marginDays))
            }.getOrNull() ?: return@mapNotNull null
            due.dueDates.firstOrNull()?.let { first ->
                DuePrompt(template = template, dueDate = first.toString(), pendingCount = due.dueDates.size)
            }
        }
        .sortedBy { it.dueDate }

enum class TemplateMonthPaymentState {
    NONE,
    PAID,
    PENDING,
    PARTIALLY_PAID,
}

/**
 * Whether each item's occurrences this month are paid, still pending, or both: linked movements
 * dated this month are paid, occurrences left before the month ends are pending.
 */
fun List<TemplateSummary>.monthlyPaymentStates(
    month: YearMonth,
    occurrences: Map<String, TemplateOccurrences>,
): Map<String, TemplateMonthPaymentState> {
    return associate { template ->
        val cursor = parseDate(template.nextDueDate)
        val pending = if (template.status != TemplateStatus.ACTIVE || cursor == null) {
            0
        } else {
            runCatching {
                RecurringAdvancer.advance(template.toRecurrenceRule(), cursor = cursor, today = month.atEndOfMonth()).dueDates
            }.getOrDefault(emptyList()).count { YearMonth.from(it) == month }
        }
        val paid = occurrences[template.id]?.thisMonth ?: 0L
        template.id to when {
            paid > 0 && pending > 0 -> TemplateMonthPaymentState.PARTIALLY_PAID
            pending > 0 -> TemplateMonthPaymentState.PENDING
            paid > 0 -> TemplateMonthPaymentState.PAID
            else -> TemplateMonthPaymentState.NONE
        }
    }
}

/** The dates it is expected on from its next one, that included. */
fun TemplateSummary.upcomingDates(): Sequence<LocalDate> = toRecurrenceRule().datesFrom(parseDate(nextDueDate))

fun RecurrenceRule.datesFrom(first: LocalDate?): Sequence<LocalDate> = generateSequence(first) { RecurringAdvancer.nextOccurrence(this, it) }

/** How many of these dates are in the year from [today]. */
fun Sequence<LocalDate>.timesInYear(today: LocalDate): Int {
    val until = today.plusYears(1)
    return dropWhile { it.isBefore(today) }.take(MAX_YEARLY_OCCURRENCES).takeWhile { it.isBefore(until) }.count()
}

/**
 * What it comes to for the owner over the year from [today], at what each occurrence is expected
 * to be now; positive. What was due before and not yet recorded is not of this year's. Null when
 * that is not known.
 */
fun TemplateSummary.yearlyCents(today: LocalDate): Long? {
    val amount = expectedAmountCents ?: return null
    return userOccurrenceAmountCents(amount) * upcomingDates().timesInYear(today)
}

/** A daily item has 366; nothing recurs more often than that. */
private const val MAX_YEARLY_OCCURRENCES = 366

/** Cursor after materializing/skipping a single occurrence. */
private fun TemplateSummary.advancedOneStep(): String =
    RecurringAdvancer.nextOccurrence(toRecurrenceRule(), LocalDate.parse(nextDueDate)).toString()

/** Cursor after skipping the whole backlog up to [today]. */
private fun TemplateSummary.advancedToToday(today: LocalDate): String =
    RecurringAdvancer.advance(toRecurrenceRule(), cursor = LocalDate.parse(nextDueDate), today = today).newCursor.toString()

/** Identifies which field a due-payment confirm-prompt validation error belongs to. */
enum class ConfirmPromptField {
    AMOUNT,
    DATE,
}

@Serializable
data class ConfirmPromptState(
    val templateId: String,
    val templateName: String,
    val accountName: String,
    val amount: String = "",
    val date: String = "",
    /** Settlement occurrences show who is being settled with instead of a split preview. */
    val settlementPersonName: String? = null,
    val problem: MovementProblem? = null,
    val errorField: ConfirmPromptField? = null,
    val errorMessage: String? = null,
    /** Read-only: the template's carried-forward split, for a live share preview. Never edited
     * here -- [occurrenceSplit] rescales it to the confirmed amount, for the preview and the save alike. */
    val splitConfig: TemplateSplitConfig? = null,
    /** True while the occurrence is being written; the confirm action is disabled until it finishes. */
    val isSaving: Boolean = false,
    /** A fixed item's amount, which a different confirmed amount may replace. */
    val fixedAmountCents: Long? = null,
    /** Whether confirming also sets the item's amount to this occurrence's. */
    val updateAmount: Boolean = false,
    /** How many occurrences are due, so the sheet offers skipping them all when there are several. */
    val pendingCount: Int = 1,
    /** The occurrence the prompt is for, which skipping names by its month, year or day. */
    val dueDate: String = "",
    val frequency: RecurrenceFrequency = RecurrenceFrequency.MONTHLY,
    /** An income's occurrence is received ("cobrament"), not paid. */
    val type: MovementType = MovementType.EXPENSE,
) {
    /** True when confirming [amountCents] changes the item's fixed amount too. */
    fun updatesAmountTo(amountCents: Long): Boolean =
        updateAmount && fixedAmountCents != null && amountCents != fixedAmountCents
}

/** The form that records this occurrence, at what it is expected to come to. */
fun DuePrompt.confirmForm(): ConfirmPromptState = ConfirmPromptState(
    templateId = template.id,
    templateName = template.name.orEmpty(),
    accountName = template.accountName,
    amount = template.expectedAmountCents?.let(::formatEuroInput).orEmpty(),
    date = dueDate,
    settlementPersonName = template.personName,
    splitConfig = template.occurrenceSplitConfig,
    fixedAmountCents = template.amountCents.takeIf { !template.amountIsVariable },
    pendingCount = pendingCount,
    dueDate = dueDate,
    frequency = template.frequency,
    type = template.type,
)

sealed interface ConfirmSave {
    data class Invalid(val problem: MovementProblem, val field: ConfirmPromptField) : ConfirmSave
    data class Ready(val amountCents: Long, val date: String) : ConfirmSave
}

fun ConfirmPromptState.check(): ConfirmSave {
    val amountCents = parseEuroCents(amount, allowNegative = false)
    val parsedDate = parseDate(date)
    return when {
        amountCents == null -> ConfirmSave.Invalid(MovementProblem.AMOUNT_REQUIRED, ConfirmPromptField.AMOUNT)
        amountCents <= 0L -> ConfirmSave.Invalid(MovementProblem.AMOUNT_POSITIVE, ConfirmPromptField.AMOUNT)
        date.isBlank() -> ConfirmSave.Invalid(MovementProblem.DATE_REQUIRED, ConfirmPromptField.DATE)
        parsedDate == null -> ConfirmSave.Invalid(MovementProblem.DATE_INVALID, ConfirmPromptField.DATE)
        else -> ConfirmSave.Ready(amountCents, parsedDate.toString())
    }
}

/** An occurrence recorded, with what taking that back takes: the amount the item had, when recording changed it. */
class RecordedOccurrence(
    internal val movementId: String,
    internal val template: TemplateSummary,
    internal val dueDate: String,
    internal val amountBefore: Long?,
    internal val recordedAt: String,
)

/** An occurrence passed over, with what taking that back takes. */
class SkippedOccurrences(internal val template: TemplateSummary, internal val next: String, internal val skippedAt: String)

/** An item deleted, with what bringing it back takes. */
class DeletedTemplate(internal val templateId: String, internal val deletedAt: String, internal val linkedMovementIds: List<String>)

/** Something the history repeats, with the split it would carry into its item, for a preview. */
data class DetectedItem(val candidate: DetectedRecurringCandidate, val splitConfig: TemplateSplitConfig?)

/** What is done to recurring items and their occurrences, for the phone and the desktop alike. */
class RecurringItems(
    private val templates: TemplateRepository,
    private val movements: MovementRepository,
    private val accounts: AccountRepository,
    private val splits: SplitRepository,
) {
    /** By item and when it was written, when taking back what came next left it so again: taking back is a write too, and what was done before it can still be taken back. */
    private val standsSince = HashMap<Pair<String, String>, String>()

    private fun takeBack(template: TemplateSummary, next: String, writtenAt: String, dueDate: String, now: String): Boolean {
        val stamp = generateSequence(writtenAt) { standsSince[template.id to it] }.last()
        val back = templates.updateCursorIfUnchanged(template.id, next, stamp, dueDate, now)
        if (back) standsSince[template.id to template.updatedAt] = now
        return back
    }

    /**
     * Writes the occurrence [prompt] was opened for, as [checked], and moves the item on. Fails
     * when the item changed since it was read as [template], so nothing is recorded twice.
     */
    fun record(template: TemplateSummary, prompt: ConfirmPromptState, checked: ConfirmSave.Ready): RecordedOccurrence {
        val now = now()
        var recorded: RecordedOccurrence? = null
        movements.runInTransaction {
            val advanced = templates.updateCursorIfUnchanged(
                id = template.id,
                expectedDueDate = prompt.dueDate,
                expectedUpdatedAt = template.updatedAt,
                nextDueDate = template.advancedOneStep(),
                updatedAt = now,
            )
            check(advanced) { "Schedule changed during confirmation" }
            val movementId = write(template, checked, now)
            val updated = prompt.updatesAmountTo(checked.amountCents)
            if (updated) templates.updateAmount(template.id, checked.amountCents, updatedAt = now)
            recorded = RecordedOccurrence(movementId, template, prompt.dueDate, prompt.fixedAmountCents.takeIf { updated }, now)
        }
        return checkNotNull(recorded)
    }

    /** Deletes what [record] wrote and has the occurrence come due again, unless the item has changed since. */
    fun undo(recorded: RecordedOccurrence) {
        val now = now()
        movements.runInTransaction {
            movements.archive(recorded.movementId, archivedAt = now)
            val back = takeBack(recorded.template, recorded.template.advancedOneStep(), recorded.recordedAt, recorded.dueDate, now)
            if (back) recorded.amountBefore?.let { templates.updateAmount(recorded.template.id, it, updatedAt = now) }
        }
    }

    /** A settlement occurrence goes through createSettlement so it lands with the person,
     * direction and scope its template carries -- a plain movement row cannot express those. */
    private fun write(template: TemplateSummary, checked: ConfirmSave.Ready, now: String): String {
        val id = UUID.randomUUID().toString()
        if (template.type == MovementType.SETTLEMENT) {
            movements.createSettlement(
                SettlementDraft(
                    id = id,
                    personId = requireNotNull(template.personId),
                    direction = requireNotNull(template.settlementDirection),
                    scope = requireNotNull(template.settlementScope),
                    amountCents = checked.amountCents,
                    accountId = template.accountId,
                    date = checked.date,
                    name = template.name,
                    notes = template.notes,
                    templateId = template.id,
                ),
                createdAt = now,
            )
            return id
        }
        val sharedAccount = accounts.getActive(template.accountId)?.ownershipKind == AccountOwnershipKind.SHARED
        movements.create(
            MovementDraft(
                id = id,
                type = template.type,
                amountCents = checked.amountCents,
                date = checked.date,
                accountId = template.accountId,
                destinationAccountId = template.destAccountId,
                categoryId = template.categoryId,
                tripId = template.tripId,
                tagId = template.tagId,
                name = template.name,
                payee = template.payee,
                notes = template.notes,
                isOneTime = false,
                splitWrite = template.occurrenceSplitConfig?.occurrenceSplit(checked.amountCents)
                    ?.let(MovementSplitWrite::Replace)
                    ?: MovementSplitWrite.KeepExisting,
                templateId = template.id,
                expenseFunding = if (template.type == MovementType.EXPENSE && sharedAccount) ExpenseFunding.SHARED_ACCOUNT else ExpenseFunding.OWNER,
            ),
            createdAt = now,
        )
        return id
    }

    /** Passes over the next occurrence or, with [upTo], every one due by then. */
    fun skip(template: TemplateSummary, upTo: LocalDate? = null): SkippedOccurrences {
        val now = now()
        val next = if (upTo == null) template.advancedOneStep() else template.advancedToToday(upTo)
        val advanced = templates.updateCursorIfUnchanged(template.id, template.nextDueDate, template.updatedAt, next, now)
        check(advanced) { "Schedule changed during skip" }
        return SkippedOccurrences(template, next, now)
    }

    /** False when the item has changed since, and stays as it is. */
    fun undo(skipped: SkippedOccurrences): Boolean =
        takeBack(skipped.template, skipped.next, skipped.skippedAt, skipped.template.nextDueDate, now())

    /**
     * Links past payments to the item; any of its occurrences they already cover, up to the latest
     * of them (and its margin), no longer come due.
     */
    fun linkPayments(template: TemplateSummary, picked: List<MovementSummary>) {
        if (picked.isEmpty()) return
        val now = now()
        movements.runInTransaction {
            movements.linkToTemplate(picked.map { it.id }, templateId = template.id, updatedAt = now)
            val latest = picked.maxOf { LocalDate.parse(it.date) }
            val cursor = LocalDate.parse(template.nextDueDate)
            val next = RecurringAdvancer.advance(template.toRecurrenceRule(), cursor, latest.plusDays(template.marginDays)).newCursor
            if (next != cursor) templates.advanceCursor(template.id, next.toString(), updatedAt = now)
        }
    }

    /** Links a movement recorded by hand as the item's next occurrence, which then no longer comes due. */
    fun linkAsNext(template: TemplateSummary, movementId: String) {
        val now = now()
        movements.runInTransaction {
            movements.linkToTemplate(listOf(movementId), templateId = template.id, updatedAt = now)
            templates.advanceCursor(template.id, template.advancedOneStep(), updatedAt = now)
        }
    }

    /** Deleting a template (unlike ending it) severs its movements' links too, atomically: an
     * archived template is "treated as absent", so nothing should still claim a
     * relationship to it — the movements themselves are kept, just as plain non-recurring entries,
     * and become eligible for [RecurringPatternDetector] again. */
    fun delete(templateId: String): DeletedTemplate {
        val now = now()
        val linked = movements.activeMovementIdsForTemplate(templateId)
        movements.runInTransaction {
            movements.unlinkAllForTemplate(templateId, updatedAt = now)
            templates.archive(templateId, archivedAt = now)
        }
        return DeletedTemplate(templateId, now, linked)
    }

    fun undo(deleted: DeletedTemplate) {
        val restoredAt = now()
        movements.runInTransaction {
            templates.restore(deleted.templateId, deleted.deletedAt, restoredAt)
            movements.restoreTemplateLinksAfterDelete(
                movementIds = deleted.linkedMovementIds,
                templateId = deleted.templateId,
                deletedAt = deleted.deletedAt,
                restoredAt = restoredAt,
            )
        }
    }

    /** What the history repeats and no item follows yet, or follows as it no longer is. The
     * detector itself stays split-blind; the split each candidate *would* carry is resolved here,
     * separately, so a review can tell what is shared. */
    fun detect(today: LocalDate): List<DetectedItem> {
        val known = templates.listActive()
        return RecurringPatternDetector.detect(
            movements.listActive().mapNotNull { it.toRecurringCandidateMovementOrNull() },
            known.map { it.toExistingTemplateSignature() },
            today = today,
        ).map { candidate -> DetectedItem(candidate, splitOf(candidate, known.firstOrNull { it.id == candidate.matchedTemplateId })) }
    }

    /** Follows a detected item. Atomic, and re-running detection matches an already-created
     * template as an UPDATE rather than proposing a duplicate. Re-resolves the split itself (rather
     * than trusting [DetectedItem]'s) so a stale review never applies one that no longer matches. */
    fun follow(candidate: DetectedRecurringCandidate) {
        val now = now()
        val existing = candidate.matchedTemplateId?.let(templates::getActive)
        val draft = candidate.toTemplateDraft(existing, splitOf(candidate, existing))
        movements.runInTransaction {
            when (candidate.action) {
                DetectedTemplateAction.NEW -> templates.create(draft, createdAt = now)
                DetectedTemplateAction.UPDATE -> templates.update(draft, updatedAt = now)
            }
            // Link the movements that formed this pattern so they stop being re-proposed by
            // future scans and show as instances of the (now tracked) recurring template.
            movements.linkToTemplate(candidate.sourceMovementIds, templateId = draft.id, updatedAt = now)
        }
    }

    /** UPDATE: carry the matched template's split forward unchanged (it's already authoritative
     * for a template that's been shared/edited since). NEW: there's no existing template to carry
     * from, so resolve it from the most recent occurrence that formed this pattern — otherwise a
     * detected shared-recurring expense would silently become a plain personal template. */
    private fun splitOf(candidate: DetectedRecurringCandidate, matched: TemplateSummary?): TemplateSplitConfig? = when (candidate.action) {
        DetectedTemplateAction.UPDATE -> matched?.splitConfig
        DetectedTemplateAction.NEW -> candidate.sourceMovementIds.lastOrNull()
            ?.let(splits::getForMovement)
            ?.let { MovementSplitWrite.Replace(it).toTemplateSplitConfig() }
    }

    private fun now() = Instant.now().toString()
}

/** Pattern-detection candidates are scoped to EXPENSE/INCOME — a recurring
 * transfer's identity also depends on its destination account, which this detector doesn't track. */
private fun MovementSummary.toRecurringCandidateMovementOrNull(): RecurringCandidateMovement? {
    val account = accountId ?: return null
    if (type != MovementType.EXPENSE && type != MovementType.INCOME) return null
    return RecurringCandidateMovement(
        movementId = id,
        accountId = account,
        type = type,
        categoryId = categoryId,
        tripId = tripId,
        tagId = tagId,
        name = name,
        payee = payee,
        amountCents = amountCents,
        date = LocalDate.parse(date),
        templateId = templateId,
    )
}

private fun TemplateSummary.toExistingTemplateSignature(): ExistingTemplateSignature =
    ExistingTemplateSignature(
        templateId = id,
        accountId = accountId,
        type = type,
        categoryId = categoryId,
        tripId = tripId,
        tagId = tagId,
        name = name,
        payee = payee,
    )

/**
 * [existing] is the matched template being updated (null for a NEW candidate). The detector only
 * ever derives schedule/amount/status fields — [TemplateRepository.update] is a full-row overwrite
 * (see `updateTemplate` in Templates.sq), so anything it doesn't derive (notes, date flexibility,
 * the lead-notification override) must be carried forward from the existing row or confirming an
 * "Actualitza" candidate would silently wipe it. `intervalCount`/`customUnit` are deliberately NOT
 * carried forward: the detector never proposes CUSTOM frequency, and the templates CHECK constraint
 * requires both to be null whenever frequency isn't CUSTOM.
 */
private fun DetectedRecurringCandidate.toTemplateDraft(existing: TemplateSummary?, splitConfig: TemplateSplitConfig?): TemplateDraft =
    TemplateDraft(
        id = matchedTemplateId ?: UUID.randomUUID().toString(),
        type = type,
        amountCents = amountCents,
        accountId = accountId,
        destAccountId = null,
        categoryId = categoryId,
        tripId = existing?.tripId ?: tripId,
        tagId = existing?.tagId ?: tagId,
        name = name,
        payee = payee,
        notes = existing?.notes,
        expectedRefundCents = existing?.expectedRefundCents,
        splitConfig = splitConfig,
        frequency = frequency,
        intervalCount = null,
        customUnit = null,
        dayOfMonth = dayOfMonth?.toLong(),
        weekday = weekday?.toLong(),
        nextDueDate = suggestedNextDueDate.toString(),
        amountIsVariable = amountIsVariable,
        amountFlexCents = amountFlexCents,
        dateFlexDays = existing?.dateFlexDays ?: dateFlexDays?.toLong(),
        leadNotificationDays = existing?.leadNotificationDays,
        status = suggestedStatus,
    )
