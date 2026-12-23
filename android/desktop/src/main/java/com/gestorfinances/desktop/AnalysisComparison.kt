package com.gestorfinances.desktop

import com.gestorfinances.app.data.repository.AnalysisBucket
import com.gestorfinances.app.data.repository.AnalysisCategoryTotal
import com.gestorfinances.app.data.repository.AnalysisRepository
import com.gestorfinances.app.data.repository.CategoryRecord
import com.gestorfinances.app.ui.analysis.AnalysisPeriodRange
import com.gestorfinances.app.ui.analysis.AnalysisScope
import com.gestorfinances.app.ui.analysis.rowKey
import com.gestorfinances.app.ui.common.rollUpToParents
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

/** What the analysed period is measured against, as chosen beside it. */
sealed interface Comparison {
    /** The phone's: the typical month (up to three earlier months with activity), or the year before. */
    data object Usual : Comparison
    data object PreviousMonth : Comparison
    /** The same period a year earlier: the month, or an interval's dates. */
    data object LastYear : Comparison
    data class Month(val month: YearMonth) : Comparison
    data class Year(val year: Int) : Comparison
}

/** The choice as it applies to this period: one made for the other scope, or for the period itself, is the usual. */
internal fun Comparison.fitting(scope: AnalysisScope, month: YearMonth, year: Int): Comparison =
    when (this) {
        Comparison.Usual -> this
        Comparison.PreviousMonth, Comparison.LastYear -> if (scope == AnalysisScope.MONTH) this else Comparison.Usual
        is Comparison.Month -> if (scope == AnalysisScope.MONTH && this.month != month) this else Comparison.Usual
        is Comparison.Year -> if (scope == AnalysisScope.YEAR && this.year != year) this else Comparison.Usual
    }

/**
 * The periods [choice] stands for, averaged into the comparison: each cut at the same day as the
 * analysed period when that one is still running, so a half month meets half months. None when
 * they have no activity to compare with.
 */
internal fun comparisonRanges(
    scope: AnalysisScope,
    month: YearMonth,
    year: Int,
    today: LocalDate,
    activityMonths: List<YearMonth>,
    choice: Comparison,
): List<AnalysisPeriodRange> =
    when (scope) {
        AnalysisScope.MONTH -> {
            val months = when (val fitting = choice.fitting(scope, month, year)) {
                Comparison.Usual -> activityMonths.filter { it < month }.sortedDescending().take(TYPICAL_MONTHS)
                Comparison.PreviousMonth -> listOf(month.minusMonths(1))
                Comparison.LastYear -> listOf(month.minusYears(1))
                is Comparison.Month -> listOf(fitting.month)
                is Comparison.Year -> emptyList()
            }.filter { it in activityMonths }
            val runningDay = today.dayOfMonth.takeIf { YearMonth.from(today) == month }
            months.map { other ->
                val end = other.plusMonths(1).atDay(1)
                AnalysisPeriodRange(
                    fromDate = other.atDay(1),
                    toDateExclusive = runningDay?.let { minOf(other.atDay(1).plusDays(it.toLong()), end) } ?: end,
                    bucket = AnalysisBucket.DAY,
                )
            }
        }
        AnalysisScope.YEAR -> {
            val other = when (val fitting = choice.fitting(scope, month, year)) {
                is Comparison.Year -> fitting.year
                else -> year - 1
            }
            if (activityMonths.none { it.year == other }) {
                emptyList()
            } else {
                val end = LocalDate.of(other + 1, 1, 1)
                val sameDay = if (today.year == year) {
                    val sameMonth = YearMonth.of(other, today.month)
                    sameMonth.atDay(minOf(today.dayOfMonth, sameMonth.lengthOfMonth())).plusDays(1)
                } else {
                    end
                }
                listOf(AnalysisPeriodRange(LocalDate.of(other, 1, 1), minOf(sameDay, end), AnalysisBucket.MONTH))
            }
        }
    }

/** The comparison's figures: each an average over its periods, as canonical queries give them. */
internal data class ComparisonFigures(
    val expenseCents: Long,
    val incomeCents: Long,
    /** Each row's spending, by [rowKey]. */
    val byRow: Map<String, Long>,
    /** Each row as the comparison had it, for one the analysed period has nothing in. */
    val rows: Map<String, AnalysisCategoryTotal>,
)

internal fun loadComparison(
    analysis: AnalysisRepository,
    categories: List<CategoryRecord>,
    ranges: List<AnalysisPeriodRange>,
    accountId: String?,
): ComparisonFigures? {
    if (ranges.isEmpty()) return null
    val byId = categories.associateBy { it.id }
    var expense = 0L
    var income = 0L
    val byRow = HashMap<String, Long>()
    val rows = HashMap<String, AnalysisCategoryTotal>()
    ranges.forEach { range ->
        val from = range.fromDate.toString()
        val to = range.toDateExclusive.toString()
        val totals = analysis.periodTotals(fromDate = from, toDate = to, accountId = accountId)
        expense += totals.actualExpenseCents
        income += totals.actualIncomeCents
        analysis.actualBreakdown(fromDate = from, toDate = to, groupTrips = true, accountId = accountId)
            .rollUpToParents(byId)
            .forEach { row ->
                byRow.merge(row.rowKey(), row.expenseCents, Long::plus)
                rows.putIfAbsent(row.rowKey(), row)
            }
    }
    val count = ranges.size
    return ComparisonFigures(expense / count, income / count, byRow.mapValues { it.value / count }, rows)
}

/** One row's spending in the analysed period against the comparison. */
internal data class CategoryChange(val row: AnalysisCategoryTotal, val nowCents: Long, val thenCents: Long) {
    val deltaCents: Long get() = nowCents - thenCents
}

/** Every row that moved, the biggest move first, including one the period no longer has. */
internal fun categoryChanges(now: List<AnalysisCategoryTotal>, then: ComparisonFigures): List<CategoryChange> {
    val current = now.associateBy { it.rowKey() }
    return (current.keys + then.byRow.keys).mapNotNull { key ->
        val row = current[key] ?: then.rows[key] ?: return@mapNotNull null
        CategoryChange(row, current[key]?.expenseCents ?: 0L, then.byRow[key] ?: 0L)
    }.filter { it.deltaCents != 0L }.sortedByDescending { abs(it.deltaCents) }
}

private const val TYPICAL_MONTHS = 3
