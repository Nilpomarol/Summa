package com.gestorfinances.app.notifications

import com.gestorfinances.app.data.repository.BudgetEvaluation
import com.gestorfinances.app.data.repository.BudgetScope
import com.gestorfinances.app.data.repository.BudgetSummary
import com.gestorfinances.app.data.repository.BudgetStatus
import com.gestorfinances.app.data.repository.TemplateStatus
import com.gestorfinances.app.data.repository.TemplateSummary
import com.gestorfinances.app.domain.rules.SpendingIssue
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeParseException

/** When a recurring item's occurrence is worth a reminder: ahead of it, on its day, once missed. */
internal enum class RecurringReminderKind { ADVANCE, DUE, OVERDUE }

internal data class RecurringReminderCandidate(
    val template: TemplateSummary,
    val dueDate: LocalDate,
    val triggerDate: LocalDate,
    val kind: RecurringReminderKind,
    val key: String,
) {
    /** Shared by the occurrence's reminders, so a later one replaces an earlier one still showing. */
    val occurrenceKey: String get() = recurringReminderKey(template.id, dueDate)
}

internal data class BudgetAlertCandidate(
    val evaluation: BudgetEvaluation,
    val month: YearMonth,
    val status: BudgetStatus,
    val key: String,
)

/**
 * The reminders still to give for each active item's next occurrence: ahead of its date (at the
 * start of its window, or the usual notice if that is earlier), on its date, and once its window
 * has passed unrecorded. A reminder whose moment has gone while a later one is already due is
 * skipped, so opening the app late never fires them all at once.
 */
internal fun recurringReminderCandidates(
    settings: NotificationSettings,
    templates: List<TemplateSummary>,
    today: LocalDate,
    alreadyFired: (String) -> Boolean,
): List<RecurringReminderCandidate> =
    templates.flatMap { template ->
        if (template.status != TemplateStatus.ACTIVE) return@flatMap emptyList()
        val dueDate = parseDate(template.nextDueDate) ?: return@flatMap emptyList()
        val leadDays = settings.recurringLeadDays.toLong()
        val stages = listOfNotNull(
            (RecurringReminderKind.ADVANCE to dueDate.minusDays(maxOf(template.marginDays, leadDays))).takeIf { leadDays > 0 },
            (RecurringReminderKind.DUE to dueDate).takeIf { settings.recurringDueTodayEnabled },
            (RecurringReminderKind.OVERDUE to dueDate.plusDays(template.marginDays + OVERDUE_GRACE_DAYS))
                .takeIf { settings.recurringOverdueEnabled },
        )
        stages.mapIndexedNotNull { index, (kind, triggerDate) ->
            val superseded = stages.drop(index + 1).any { (_, later) -> !later.isAfter(today) }
            val key = recurringReminderKey(template.id, dueDate, kind)
            if (superseded || alreadyFired(key)) null
            else RecurringReminderCandidate(template, dueDate, triggerDate, kind, key)
        }
    }

/** Days after an item's window closes before saying it was missed: time to record it first. */
private const val OVERDUE_GRACE_DAYS = 2L

internal fun budgetAlertCandidates(
    evaluations: List<BudgetEvaluation>,
    month: YearMonth,
    liveTripIds: Set<String>,
    alreadyFired: (String) -> Boolean,
): List<BudgetAlertCandidate> =
    evaluations.mapNotNull { evaluation ->
        val status = evaluation.status
        if (status == BudgetStatus.OK) return@mapNotNull null
        val budget = evaluation.budget
        if (budget.scope != BudgetScope.TRIP || budget.tripId !in liveTripIds) return@mapNotNull null
        val key = budgetAlertKey(budget, status)
        if (alreadyFired(key)) return@mapNotNull null
        BudgetAlertCandidate(
            evaluation = evaluation,
            month = month,
            status = status,
            key = key,
        )
    }

/**
 * One notice per episode and at most one a day, except that running out is always worth saying once
 * even after the pace warning: [delivered] is the worst issue the episode has already given.
 */
internal fun shouldDeliverSpending(issue: SpendingIssue?, delivered: SpendingIssue?, lastDay: String?, today: LocalDate): Boolean = when {
    issue != SpendingIssue.PACE && issue != SpendingIssue.EXHAUSTED -> false
    delivered == null -> lastDay != today.toString()
    else -> issue == SpendingIssue.EXHAUSTED && delivered == SpendingIssue.PACE
}

/** The ahead-of-date reminder keeps the plain occurrence key it has always had. */
internal fun recurringReminderKey(
    templateId: String,
    dueDate: LocalDate,
    kind: RecurringReminderKind = RecurringReminderKind.ADVANCE,
): String = when (kind) {
    RecurringReminderKind.ADVANCE -> "$templateId:$dueDate"
    RecurringReminderKind.DUE -> "$templateId:$dueDate:due"
    RecurringReminderKind.OVERDUE -> "$templateId:$dueDate:overdue"
}

/** The occurrence a reminder key belongs to, whichever of its reminders it is. */
internal fun occurrenceKeyOf(reminderKey: String): String =
    reminderKey.removeSuffix(":due").removeSuffix(":overdue")

private fun budgetAlertKey(budget: BudgetSummary, status: BudgetStatus) = budget.id + ":trip:" + status.name

private fun parseDate(raw: String): LocalDate? =
    try {
        LocalDate.parse(raw)
    } catch (_: DateTimeParseException) {
        null
    }
