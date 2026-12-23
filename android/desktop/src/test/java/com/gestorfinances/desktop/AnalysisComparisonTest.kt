package com.gestorfinances.desktop

import com.gestorfinances.app.data.repository.AnalysisCategoryTotal
import com.gestorfinances.app.ui.analysis.AnalysisScope
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Test

class AnalysisComparisonTest {
    private val activity = (1..12).map { YearMonth.of(2025, it) } + (1..12).map { YearMonth.of(2026, it) }

    private fun ranges(scope: AnalysisScope, month: YearMonth, today: LocalDate, choice: Comparison, months: List<YearMonth> = activity) =
        comparisonRanges(scope, month, month.year, today, months, choice).map { it.fromDate.toString() to it.toDateExclusive.toString() }

    @Test
    fun runningMonthMeetsOtherMonthsUpToTheSameDay() {
        val today = LocalDate.of(2026, 12, 16)
        val december = YearMonth.of(2026, 12)
        assertEquals(
            listOf("2026-11-01" to "2026-11-17", "2026-10-01" to "2026-10-17", "2026-09-01" to "2026-09-17"),
            ranges(AnalysisScope.MONTH, december, today, Comparison.Usual),
        )
        assertEquals(listOf("2025-12-01" to "2025-12-17"), ranges(AnalysisScope.MONTH, december, today, Comparison.LastYear))
        assertEquals(listOf("2026-11-01" to "2026-11-17"), ranges(AnalysisScope.MONTH, december, today, Comparison.PreviousMonth))
    }

    @Test
    fun aShorterMonthIsTakenWhole() {
        val today = LocalDate.of(2026, 3, 31)
        assertEquals(
            listOf("2026-02-01" to "2026-03-01"),
            ranges(AnalysisScope.MONTH, YearMonth.of(2026, 3), today, Comparison.Month(YearMonth.of(2026, 2))),
        )
    }

    @Test
    fun closedPeriodsAreTakenWholeAndOnlyWithActivity() {
        val today = LocalDate.of(2026, 12, 16)
        assertEquals(
            listOf("2025-06-01" to "2025-07-01"),
            ranges(AnalysisScope.MONTH, YearMonth.of(2026, 6), today, Comparison.LastYear),
        )
        assertEquals(
            emptyList<Pair<String, String>>(),
            ranges(AnalysisScope.MONTH, YearMonth.of(2026, 6), today, Comparison.LastYear, months = listOf(YearMonth.of(2026, 6))),
        )
    }

    @Test
    fun aYearMeetsTheChosenYearUpToTheSameDayAndAMonthChoiceFallsBack() {
        val today = LocalDate.of(2026, 12, 16)
        val year = YearMonth.of(2026, 12)
        assertEquals(listOf("2025-01-01" to "2025-12-17"), ranges(AnalysisScope.YEAR, year, today, Comparison.Year(2025)))
        assertEquals(listOf("2025-01-01" to "2025-12-17"), ranges(AnalysisScope.YEAR, year, today, Comparison.LastYear))
        assertEquals(Comparison.Usual, Comparison.Month(year).fitting(AnalysisScope.MONTH, year, 2026))
    }

    @Test
    fun changesRankEveryMoveIncludingRowsThePeriodNoLongerHas() {
        fun row(id: String, cents: Long) = AnalysisCategoryTotal(categoryId = id, categoryName = id, categoryIcon = null, categoryColor = null, expenseCents = cents, incomeCents = 0L, netCents = -cents)
        val then = ComparisonFigures(
            expenseCents = 0L,
            incomeCents = 0L,
            byRow = mapOf("category:food" to 10_000L, "category:gym" to 4_000L, "category:rent" to 50_000L),
            rows = mapOf("category:gym" to row("gym", 4_000L)),
        )
        val changes = categoryChanges(listOf(row("food", 25_000L), row("rent", 50_000L), row("gifts", 1_000L)), then)
        assertEquals(listOf("food" to 15_000L, "gym" to -4_000L, "gifts" to 1_000L), changes.map { it.row.categoryId to it.deltaCents })
    }
}
