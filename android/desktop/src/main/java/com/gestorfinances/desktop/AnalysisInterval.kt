package com.gestorfinances.desktop

import com.gestorfinances.app.data.repository.AnalysisBucket
import com.gestorfinances.app.data.repository.AnalysisRepository
import com.gestorfinances.app.data.repository.CategoryRecord
import com.gestorfinances.app.ui.analysis.AnalysisPage
import com.gestorfinances.app.ui.analysis.AnalysisPeriodRange
import com.gestorfinances.app.ui.common.rollUpToParents
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** Any span of days the analysis is asked about, both ends included. */
data class AnalysisInterval(val from: LocalDate, val to: LocalDate) {
    /** The part that has happened: up to today while the interval runs. */
    fun effectiveTo(today: LocalDate): LocalDate = if (from > today) to else minOf(to, today)

    /** It goes on past today, so its figures are still growing. */
    fun isRunning(today: LocalDate): Boolean = today >= from && today < to
}

/** The ready-made intervals offered beside the two dates. */
enum class IntervalPreset { LAST_3_MONTHS, LAST_6_MONTHS, LAST_12_MONTHS, THIS_QUARTER, LAST_QUARTER }

internal fun IntervalPreset.interval(today: LocalDate): AnalysisInterval {
    val quarterStart = YearMonth.of(today.year, (today.monthValue - 1) / 3 * 3 + 1).atDay(1)
    return when (this) {
        IntervalPreset.LAST_3_MONTHS -> AnalysisInterval(today.minusMonths(3).plusDays(1), today)
        IntervalPreset.LAST_6_MONTHS -> AnalysisInterval(today.minusMonths(6).plusDays(1), today)
        IntervalPreset.LAST_12_MONTHS -> AnalysisInterval(today.minusMonths(12).plusDays(1), today)
        IntervalPreset.THIS_QUARTER -> AnalysisInterval(quarterStart, quarterStart.plusMonths(3).minusDays(1))
        IntervalPreset.LAST_QUARTER -> AnalysisInterval(quarterStart.minusMonths(3), quarterStart.minusDays(1))
    }
}

/**
 * The bars an interval is drawn in, cut at its ends: calendar months, or weeks from Monday when
 * it is too short for months to say much.
 */
internal fun intervalBuckets(interval: AnalysisInterval, today: LocalDate): List<AnalysisPeriodRange> {
    val end = interval.effectiveTo(today).plusDays(1)
    val monthly = ChronoUnit.DAYS.between(interval.from, end) >= WEEKLY_UP_TO_DAYS
    val buckets = mutableListOf<AnalysisPeriodRange>()
    var start = interval.from
    while (start < end) {
        val next = if (monthly) {
            YearMonth.from(start).plusMonths(1).atDay(1)
        } else {
            start.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
        }
        buckets += AnalysisPeriodRange(start, minOf(next, end), if (monthly) AnalysisBucket.MONTH else AnalysisBucket.DAY)
        start = next
    }
    return buckets
}

/**
 * The periods an interval is compared with: the interval of the same length just before it, or
 * its dates a year earlier, both as long as the part of it that has happened. None without activity.
 */
internal fun intervalComparisonRanges(
    interval: AnalysisInterval,
    today: LocalDate,
    activityMonths: List<YearMonth>,
    choice: Comparison,
): List<AnalysisPeriodRange> {
    val end = interval.effectiveTo(today).plusDays(1)
    val range = if (choice == Comparison.LastYear) {
        AnalysisPeriodRange(interval.from.minusYears(1), end.minusYears(1), AnalysisBucket.DAY)
    } else {
        val days = ChronoUnit.DAYS.between(interval.from, end)
        AnalysisPeriodRange(interval.from.minusDays(days), interval.from, AnalysisBucket.DAY)
    }
    val first = YearMonth.from(range.fromDate)
    val last = YearMonth.from(range.toDateExclusive.minusDays(1))
    return if (activityMonths.any { it in first..last }) listOf(range) else emptyList()
}

/** A bar of an interval's chart: its days, and what came in and went out in them. */
internal class IntervalBar(val range: AnalysisPeriodRange, val incomeCents: Long, val expenseCents: Long, val netWorthCents: Long)

/** An interval's figures: the page the month and year views show (as far as it applies), and its bars. */
internal class IntervalAnalysis(val page: AnalysisPage, val bars: List<IntervalBar>)

internal fun loadIntervalAnalysis(
    analysis: AnalysisRepository,
    categories: List<CategoryRecord>,
    interval: AnalysisInterval,
    accountId: String?,
    today: LocalDate,
): IntervalAnalysis {
    val from = interval.from.toString()
    val to = interval.effectiveTo(today).plusDays(1).toString()
    val breakdown = analysis.actualBreakdown(fromDate = from, toDate = to, groupTrips = true, accountId = accountId)
        .rollUpToParents(categories.associateBy { it.id })
    val daily = analysis.incomeVsExpense(fromDate = from, toDate = to, bucket = AnalysisBucket.DAY, accountId = accountId)
        .mapNotNull { bucket -> runCatching { LocalDate.parse(bucket.bucket) }.getOrNull()?.let { it to bucket } }
    val bars = intervalBuckets(interval, today).map { range ->
        val days = daily.filter { (day, _) -> day >= range.fromDate && day < range.toDateExclusive }.map { it.second }
        IntervalBar(
            range = range,
            incomeCents = days.sumOf { it.incomeCents },
            expenseCents = days.sumOf { it.expenseCents },
            netWorthCents = analysis.netWorthAt(range.toDateExclusive.minusDays(1).toString(), accountId),
        )
    }
    val page = AnalysisPage(
        totals = analysis.periodTotals(fromDate = from, toDate = to, accountId = accountId),
        usualExpenseCents = null,
        periodIsRunning = interval.isRunning(today),
        baselineKind = null,
        categories = breakdown.filter { it.expenseCents > 0L }.sortedByDescending { it.expenseCents },
        incomeCategories = breakdown.filter { it.incomeCents > 0L }.sortedByDescending { it.incomeCents },
        usualByCategory = emptyMap(),
        byKind = analysis.spendingByKind(fromDate = from, toDate = to, accountId = accountId),
        pace = null,
        trend = emptyList(),
        netWorth = emptyList(),
    )
    return IntervalAnalysis(page, bars)
}

/** How many months an interval's amounts are spread over, once it is long enough for that to mean something. */
internal fun intervalMonths(interval: AnalysisInterval, today: LocalDate): Double? {
    val days = ChronoUnit.DAYS.between(interval.from, interval.effectiveTo(today).plusDays(1))
    return (days / DAYS_PER_MONTH).takeIf { days >= WEEKLY_UP_TO_DAYS }
}

/** Below this many days an interval is drawn in weeks. */
private const val WEEKLY_UP_TO_DAYS = 62L

private const val DAYS_PER_MONTH = 365.25 / 12
