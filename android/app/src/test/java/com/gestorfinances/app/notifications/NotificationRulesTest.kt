package com.gestorfinances.app.notifications

import com.gestorfinances.app.data.repository.BudgetEvaluation
import com.gestorfinances.app.data.repository.BudgetPeriod
import com.gestorfinances.app.data.repository.BudgetScope
import com.gestorfinances.app.data.repository.BudgetStatus
import com.gestorfinances.app.data.repository.BudgetSummary
import com.gestorfinances.app.data.repository.MovementType
import com.gestorfinances.app.data.repository.TemplateStatus
import com.gestorfinances.app.data.repository.TemplateSummary
import com.gestorfinances.app.domain.rules.RecurrenceFrequency
import com.gestorfinances.app.domain.rules.SpendingIssue
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationRulesTest {
    @Test
    fun spendingIsDeliveredOnlyOncePerEpisodeAndDay() {
        val day = LocalDate.of(2026, 3, 10)
        val pace = SpendingIssue.PACE
        val exhausted = SpendingIssue.EXHAUSTED
        assertTrue(shouldDeliverSpending(pace, null, null, day))
        assertTrue(!shouldDeliverSpending(pace, pace, null, day))
        assertTrue(!shouldDeliverSpending(pace, null, day.toString(), day))
        assertTrue(!shouldDeliverSpending(null, null, day.toString(), day.plusDays(1)))
        assertTrue(!shouldDeliverSpending(SpendingIssue.FIT, null, null, day))
        assertTrue(shouldDeliverSpending(pace, null, day.toString(), day.plusDays(1)))
        // Running out is said once more after a pace warning, even that same day, and only once.
        assertTrue(shouldDeliverSpending(exhausted, pace, day.toString(), day))
        assertTrue(!shouldDeliverSpending(exhausted, exhausted, day.toString(), day.plusDays(1)))
        assertTrue(!shouldDeliverSpending(pace, exhausted, day.toString(), day.plusDays(1)))
    }

    @Test
    fun recurringCandidatesFireAtTheStartOfTheMarginAndSkipPausedOrAlreadyFired() {
        val dueDate = LocalDate.parse("2026-02-10")
        val firedKey = recurringReminderKey("fired", dueDate)

        val candidates = recurringReminderCandidates(
            settings = NotificationSettings(recurringLeadDays = 1, recurringDueTodayEnabled = false, recurringOverdueEnabled = false),
            templates = listOf(
                template("active", dueDate.toString(), marginDays = 3),
                template("paused", dueDate.toString(), status = TemplateStatus.PAUSED),
                template("fired", dueDate.toString()),
            ),
            today = LocalDate.parse("2026-02-01"),
            alreadyFired = { it == firedKey },
        )

        assertEquals(1, candidates.size)
        assertEquals("active", candidates.single().template.id)
        assertEquals(LocalDate.parse("2026-02-07"), candidates.single().triggerDate)
    }

    @Test
    fun anOccurrenceIsRemindedAheadOnItsDayAndOnceMissed() {
        val settings = NotificationSettings(recurringLeadDays = 2)
        val item = listOf(template("rent", "2026-02-10", marginDays = 1))
        fun stages(today: String, fired: Set<String> = emptySet()) =
            recurringReminderCandidates(settings, item, LocalDate.parse(today)) { it in fired }
                .map { it.kind to it.triggerDate.toString() }

        assertEquals(
            listOf(
                RecurringReminderKind.ADVANCE to "2026-02-08",
                RecurringReminderKind.DUE to "2026-02-10",
                RecurringReminderKind.OVERDUE to "2026-02-13",
            ),
            stages("2026-02-01"),
        )
        // Opening the app late gives only the reminder that still makes sense.
        assertEquals(
            listOf(RecurringReminderKind.DUE to "2026-02-10", RecurringReminderKind.OVERDUE to "2026-02-13"),
            stages("2026-02-10"),
        )
        assertEquals(listOf(RecurringReminderKind.OVERDUE to "2026-02-13"), stages("2026-02-20"))
        assertTrue(stages("2026-02-20", fired = setOf("rent:2026-02-10:overdue")).isEmpty())
    }

    @Test
    fun eachRecurringReminderCanBeTurnedOff() {
        val item = listOf(template("rent", "2026-02-10"))
        val today = LocalDate.parse("2026-02-01")
        val none = NotificationSettings(recurringLeadDays = 0, recurringDueTodayEnabled = false, recurringOverdueEnabled = false)

        assertTrue(recurringReminderCandidates(none, item, today) { false }.isEmpty())
        assertEquals(
            listOf(RecurringReminderKind.DUE),
            recurringReminderCandidates(none.copy(recurringDueTodayEnabled = true), item, today) { false }.map { it.kind },
        )
        assertEquals("rent:2026-02-10", occurrenceKeyOf("rent:2026-02-10:overdue"))
    }

    @Test
    fun monthlyWatchesNeverNotify() {
        val month = YearMonth.parse("2026-03")
        val warn = BudgetEvaluation(budget("warn", limit = 10_000, threshold = 80), actualCents = 9_000)
        val over = BudgetEvaluation(budget("over", limit = 10_000, threshold = 80), actualCents = 11_000)
        val ok = BudgetEvaluation(budget("ok", limit = 10_000, threshold = 80), actualCents = 2_000)

        val candidates = budgetAlertCandidates(
            evaluations = listOf(warn, over, ok),
            month = month,
            liveTripIds = emptySet(),
            alreadyFired = { it == "warn:2026-03:WARN" },
        )

        assertTrue(candidates.isEmpty())
    }

    @Test
    fun aTripBudgetAlertsOnceForTheTripAndNeverOnceTheTripIsOver() {
        fun tripBudget(tripId: String) = budget("budget-$tripId", limit = 10_000, threshold = 80)
            .copy(scope = BudgetScope.TRIP, categoryId = null, tripId = tripId, tripName = tripId)
        val evaluations = listOf("running", "finished").map { BudgetEvaluation(tripBudget(it), actualCents = 11_000) }
        val fired = mutableSetOf<String>()
        fun alerts(month: String) = budgetAlertCandidates(evaluations, YearMonth.parse(month), setOf("running")) { it in fired }

        val first = alerts("2026-03")
        assertEquals(listOf("budget-running"), first.map { it.evaluation.budget.id })
        fired += first.map { it.key }

        assertTrue("the same alert must not come back next month", alerts("2026-04").isEmpty())
    }

    @Test
    fun yearlyLimitsNeverNotify() {
        val yearly = BudgetEvaluation(budget("gifts", limit = 10_000, threshold = 80).copy(period = BudgetPeriod.YEARLY), actualCents = 11_000)
        val fired = mutableSetOf<String>()
        fun alerts(month: String) = budgetAlertCandidates(listOf(yearly), YearMonth.parse(month), emptySet()) { it in fired }

        fired += alerts("2026-03").map { it.key }
        assertTrue(fired.isEmpty())
    }

    private fun template(
        id: String,
        nextDueDate: String,
        marginDays: Long? = null,
        status: TemplateStatus = TemplateStatus.ACTIVE,
    ): TemplateSummary =
        TemplateSummary(
            id = id,
            type = MovementType.EXPENSE,
            amountCents = 1_000,
            accountId = "checking",
            accountName = "Compte",
            destAccountId = null,
            destAccountName = null,
            categoryId = null,
            categoryName = null,
            name = id,
            payee = null,
            notes = null,
            splitConfig = null,
            frequency = RecurrenceFrequency.MONTHLY,
            intervalCount = null,
            customUnit = null,
            dayOfMonth = 10,
            weekday = null,
            nextDueDate = nextDueDate,
            amountIsVariable = false,
            amountFlexCents = null,
            dateFlexDays = marginDays,
            leadNotificationDays = null,
            status = status,
            createdAt = NOW,
            updatedAt = NOW,
            archivedAt = null,
        )

    private fun budget(
        id: String,
        limit: Long,
        threshold: Long?,
    ): BudgetSummary =
        BudgetSummary(
            id = id,
            scope = BudgetScope.CATEGORY,
            categoryId = "food",
            categoryName = "Menjar",
            tripId = null,
            tripName = null,
            period = BudgetPeriod.MONTHLY,
            limitAmountCents = limit,
            alertThresholdPercent = threshold,
        )

    private companion object {
        const val NOW = "2026-01-01T00:00:00Z"
    }
}
