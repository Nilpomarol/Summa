package com.gestorfinances.desktop

import com.gestorfinances.app.data.repository.AnalysisBucket
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Test
import org.junit.Assert.assertEquals

class AnalysisIntervalTest {
    private val today = LocalDate.of(2026, 12, 16)
    private fun date(text: String) = LocalDate.parse(text)

    @Test
    fun presetsEndTodayOrFollowTheQuarter() {
        assertEquals(AnalysisInterval(date("2026-09-17"), today), IntervalPreset.LAST_3_MONTHS.interval(today))
        assertEquals(AnalysisInterval(date("2026-10-01"), date("2026-12-31")), IntervalPreset.THIS_QUARTER.interval(today))
        assertEquals(AnalysisInterval(date("2026-07-01"), date("2026-09-30")), IntervalPreset.LAST_QUARTER.interval(today))
    }

    @Test
    fun aLongIntervalIsCutIntoMonthsAndAShortOneIntoWeeks() {
        val months = intervalBuckets(AnalysisInterval(date("2026-09-17"), today), today)
        assertEquals(AnalysisBucket.MONTH, months.first().bucket)
        assertEquals(date("2026-09-17") to date("2026-10-01"), months.first().fromDate to months.first().toDateExclusive)
        assertEquals(date("2026-12-01") to date("2026-12-17"), months.last().fromDate to months.last().toDateExclusive)

        // Wednesday 2 to Tuesday 15 December: the first week runs to the Monday after.
        val weeks = intervalBuckets(AnalysisInterval(date("2026-12-02"), date("2026-12-15")), today)
        assertEquals(
            listOf(date("2026-12-02"), date("2026-12-07"), date("2026-12-14")),
            weeks.map { it.fromDate },
        )
        assertEquals(date("2026-12-16"), weeks.last().toDateExclusive)
    }

    @Test
    fun aRunningIntervalIsComparedForTheDaysItHasHad() {
        val quarter = IntervalPreset.THIS_QUARTER.interval(today)
        val activity = listOf(YearMonth.of(2025, 10), YearMonth.of(2026, 9))
        // 1 October to 16 December is 77 days; the 77 before it end on 30 September.
        val previous = intervalComparisonRanges(quarter, today, activity, Comparison.Usual).single()
        assertEquals(date("2026-07-16") to date("2026-10-01"), previous.fromDate to previous.toDateExclusive)
        val lastYear = intervalComparisonRanges(quarter, today, activity, Comparison.LastYear).single()
        assertEquals(date("2025-10-01") to date("2025-12-17"), lastYear.fromDate to lastYear.toDateExclusive)
        assertEquals(emptyList<Any>(), intervalComparisonRanges(quarter, today, listOf(YearMonth.of(2026, 12)), Comparison.LastYear))
    }
}
