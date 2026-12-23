package com.gestorfinances.app.domain.rules

import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test

class MonthPlanTest {
    @Test
    fun paceRequiresTwoDistinctConsecutiveObservations() {
        var state: PaceObservation? = null
        fun observe(day: Int, left: Long): SpendingIssue? {
            val (issue, next) = spendingIssue(LocalDate.of(2026, 6, day), 60000, left, state)
            state = next
            return issue
        }
        for (day in 1..8) assertNull(observe(day, 1000))
        assertNull(observe(8, 1000))
        assertNull(observe(10, 1000))
        assertEquals(SpendingIssue.PACE, observe(11, 1000))
        assertEquals(SpendingIssue.PACE, observe(11, 1000))
        assertNull(observe(12, 19000))
        assertNull(observe(13, 1000))
        assertEquals(SpendingIssue.EXHAUSTED, observe(13, 0))
        assertEquals(SpendingIssue.FIT, spendingIssue(LocalDate.of(2026, 6, 1), 0, -100, null).first)
        assertNull(spendingIssue(LocalDate.of(2026, 7, 1), 60000, 50, state).first)
    }

    @Test
    fun clippedWeeksRepriceTheRemainingMonth() {
        val first = LocalDate.of(2026, 6, 1)
        val spending = listOf(first to 18000L)
        assertEquals(14000L, weekLeft(first, 60000, emptyList()))
        assertEquals(-4000L, weekLeft(first, 60000, spending))
        assertEquals(42000L * 7 / 23, weekLeft(first.plusWeeks(1), 60000, spending))
        assertEquals(42000L, weekLeft(first.plusWeeks(4), 60000, spending))
        assertEquals(43000L, weekLeft(first.plusWeeks(4), 60000, spending + (first to -1000L)))
        assertEquals(100L, weekLeft(LocalDate.of(2026, 2, 1), 2800, emptyList()))
        assertEquals(-101L, weekLeft(LocalDate.of(2024, 2, 29), -101, emptyList()))
    }

    @Test
    fun weeksShareWhatEachOpensWithOverTheDaysToCome() {
        val month = YearMonth.of(2026, 12)
        fun day(day: Int) = month.atDay(day)
        val spending = listOf(day(3) to 13000L, day(9) to 14600L, day(15) to 6400L)
        val weeks = planWeeks(month, day(19), 60000, spending)
        assertEquals(listOf(1 to 6, 7 to 13, 14 to 20, 21 to 27, 28 to 31), weeks.map { it.first.dayOfMonth to it.last.dayOfMonth })
        assertEquals(listOf(13000L, 14600L, 6400L, 0L, 0L), weeks.map { it.spentCents })
        // The weeks to come share what is left once this one uses its whole allowance.
        assertEquals(listOf(11612L, 13160L, 12600L, 12600L, 7200L), weeks.map { it.allowanceCents })
        assertEquals(listOf(true, true, false, false, false), weeks.map { it.over })
        assertEquals(6200L, weekLeft(day(19), 60000, spending))
        // Going over this week takes it from the next ones.
        assertEquals(listOf(11200L, 6400L),
            planWeeks(month, day(19), 60000, spending + (day(19) to 8400L)).takeLast(2).map { it.allowanceCents })
        // Without a limit the weeks only say what was spent.
        assertTrue(planWeeks(month, day(19), null, spending).all { it.allowanceCents == null && !it.over })
        // A month that starts on a Monday, and one of exactly four weeks.
        assertEquals(5, planWeeks(YearMonth.of(2026, 6), day(19), 1, emptyList()).size)
        assertEquals(4, planWeeks(YearMonth.of(2027, 2), day(19), 1, emptyList()).size)
    }

    @Test
    fun tripBudgetLeftFallsInAMonthByTheDaysStillToCome() {
        val october = YearMonth.of(2026, 10)
        val start = LocalDate.of(2026, 10, 28)
        val end = LocalDate.of(2026, 11, 3)
        // Seven days, four of them in October.
        assertEquals(400L, tripBudgetLeftIn(october, LocalDate.of(2026, 10, 1), 700L, start, end))
        assertEquals(300L, tripBudgetLeftIn(YearMonth.of(2026, 11), LocalDate.of(2026, 10, 1), 700L, start, end))
        // Under way on the 30th: five days to come, two of them in October.
        assertEquals(200L, tripBudgetLeftIn(october, LocalDate.of(2026, 10, 30), 500L, start, end))
        // Over, overspent, or in another month: nothing.
        assertEquals(0L, tripBudgetLeftIn(october, LocalDate.of(2026, 11, 4), 700L, start, end))
        assertEquals(0L, tripBudgetLeftIn(october, LocalDate.of(2026, 10, 1), -50L, start, end))
        assertEquals(0L, tripBudgetLeftIn(YearMonth.of(2026, 9), LocalDate.of(2026, 9, 1), 700L, start, end))
        // Without an end date it lasts its one day.
        assertEquals(700L, tripBudgetLeftIn(october, LocalDate.of(2026, 10, 1), 700L, start, null))
    }
}
