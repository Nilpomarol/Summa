package com.gestorfinances.app.data.repository

import com.gestorfinances.app.data.db.AnalysisInsightsQueries
import com.gestorfinances.app.data.db.AnalysisQueries
import java.time.YearMonth

data class AnalysisPeriodTotals(
    val netWorthCents: Long,
    val actualIncomeCents: Long,
    val actualExpenseCents: Long,
    val netActualCents: Long,
    val accountFlowCents: Long,
    val savingsRateBasisPoints: Long,
)

data class AnalysisCategoryTotal(
    val rowKind: AnalysisBreakdownKind = AnalysisBreakdownKind.CATEGORY,
    val categoryId: String?,
    val categoryName: String?,
    val categoryIcon: String?,
    val categoryColor: String?,
    val tripId: String? = null,
    val tripName: String? = null,
    val expenseCents: Long,
    val incomeCents: Long,
    val netCents: Long,
)

data class AnalysisIncomeExpenseBucket(
    val bucket: String,
    val incomeCents: Long,
    val expenseCents: Long,
    val netCents: Long,
    val savingsRateBasisPoints: Long,
)

data class AnalysisAccountFlowBucket(
    val bucket: String,
    val accountId: String?,
    val accountName: String,
    val deltaCents: Long,
    val bucketDeltaCents: Long,
)

/** What one movement comes to for the owner, refunds taken off. */
data class MovementActual(val movementId: String, val date: String, val incomeCents: Long, val expenseCents: Long)

/** How an expense came about: a recurring payment, part of a trip, marked as extraordinary, or none of them. */
enum class ActualKind(val dbValue: String) { RECURRING("recurring"), VARIABLE("variable"), TRIP("trip"), ONE_OFF("one_off") }

/** One canonical expense, refund (negative) or income; [movementId] is the expense a refund belongs to. */
data class ActualRow(
    val movementId: String,
    val date: String,
    val categoryId: String?,
    val tripId: String?,
    val templateId: String?,
    val kind: ActualKind,
    val incomeCents: Long,
    val expenseCents: Long,
)

enum class AnalysisBucket(val queryValue: String) {
    DAY("day"),
    MONTH("month"),
    YEAR("year"),
}

enum class AnalysisOneTimeMode(val queryValue: String) {
    INCLUDE("include"),
    EXCLUDE("exclude"),
    ONLY("only"),
}

enum class AnalysisCategoryNature(val queryValue: String) {
    FIXED("fixed"),
    VARIABLE("variable"),
}

enum class AnalysisBreakdownKind {
    CATEGORY,
    TRIP,
    ;

    companion object {
        fun fromDb(value: String): AnalysisBreakdownKind =
            when (value) {
                "trip" -> TRIP
                else -> CATEGORY
            }
    }
}

/** A period's expense by how it came about: recurring items, ordinary variable spending, one-offs. */
data class AnalysisSpendingByKind(
    val recurringCents: Long,
    val variableCents: Long,
    val oneOffCents: Long,
) {
    val totalCents: Long get() = recurringCents + variableCents + oneOffCents
}

class AnalysisRepository(
    private val queries: AnalysisQueries,
    private val insights: AnalysisInsightsQueries,
) {
    fun spendingByKind(fromDate: String, toDate: String, accountId: String? = null): AnalysisSpendingByKind {
        val byKind = insights.analysisSpendingByKind(from_date = fromDate, to_date = toDate, account_id = accountId) { kind, cents -> kind to cents }
            .executeAsList()
            .toMap()
        return AnalysisSpendingByKind(
            recurringCents = byKind["recurring"] ?: 0L,
            variableCents = byKind["variable"] ?: 0L,
            oneOffCents = byKind["one_off"] ?: 0L,
        )
    }

    /** The owner's net worth at the end of [asOf] (one account's value when [accountId] is set). */
    fun netWorthAt(asOf: String, accountId: String? = null): Long =
        insights.analysisNetWorthAt(as_of = asOf, account_id = accountId).executeAsOne()

    /** What the owner's part of each account came to at the end of each month from [first] to [last], by account; a month's sum is its net worth. */
    fun valueAtMonthEnds(first: YearMonth, last: YearMonth): Map<YearMonth, Map<String, Long>> =
        insights.analysisValueAtMonthEnds(first_month = first.toString(), last_month = last.toString()).executeAsList()
            .groupBy { YearMonth.parse(it.month) }
            .mapValues { (_, accounts) -> accounts.associate { it.account_id to it.value_cents } }

    fun actualByMovement(): List<MovementActual> =
        insights.analysisActualByMovement { id, date, income, expense -> MovementActual(id, date.orEmpty(), income, expense) }.executeAsList()

    fun actualRows(accountId: String? = null): List<ActualRow> =
        insights.analysisActualRows(account_id = accountId) { movementId, date, categoryId, tripId, templateId, kind, income, expense ->
            ActualRow(movementId, date.orEmpty(), categoryId, tripId, templateId, ActualKind.entries.first { it.dbValue == kind }, income ?: 0L, expense ?: 0L)
        }.executeAsList()

    /**
     * The month the records begin in, which averages count from: the first one something was spent in.
     * What was there before is often entered as an income with a date long gone, and says nothing of the months between.
     */
    fun recordedSince(all: List<ActualRow> = actualRows()): YearMonth? =
        all.filter { it.expenseCents > 0L }.minOfOrNull { it.date }?.let { YearMonth.parse(it.take(7)) } ?: activityMonths().minOrNull()

    fun activityMonths(): List<YearMonth> =
        queries.analysisActivityMonths().executeAsList().mapNotNull { month ->
            runCatching { YearMonth.parse(month) }.getOrNull()
        }

    fun periodTotals(
        fromDate: String,
        toDate: String,
        oneTimeMode: AnalysisOneTimeMode = AnalysisOneTimeMode.INCLUDE,
        categoryNature: AnalysisCategoryNature? = null,
        accountId: String? = null,
        categoryId: String? = null,
    ): AnalysisPeriodTotals =
        queries.analysisPeriodTotals(
            from_date = fromDate,
            to_date = toDate,
            one_time_mode = oneTimeMode.queryValue,
            category_nature = categoryNature?.queryValue,
            account_id = accountId,
            category_id = categoryId,
            mapper = ::mapPeriodTotals,
        ).executeAsOne()

    fun actualBreakdown(
        fromDate: String,
        toDate: String,
        oneTimeMode: AnalysisOneTimeMode = AnalysisOneTimeMode.INCLUDE,
        categoryNature: AnalysisCategoryNature? = null,
        groupTrips: Boolean = true,
        accountId: String? = null,
        categoryId: String? = null,
    ): List<AnalysisCategoryTotal> =
        queries.analysisActualBreakdown(
            from_date = fromDate,
            to_date = toDate,
            account_id = accountId,
            category_id = categoryId,
            one_time_mode = oneTimeMode.queryValue,
            category_nature = categoryNature?.queryValue,
            group_trips = if (groupTrips) 1L else 0L,
            mapper = ::mapBreakdownTotal,
        ).executeAsList()

    fun actualByCategory(
        fromDate: String,
        toDate: String,
        oneTimeMode: AnalysisOneTimeMode = AnalysisOneTimeMode.INCLUDE,
        categoryNature: AnalysisCategoryNature? = null,
        accountId: String? = null,
        categoryId: String? = null,
    ): List<AnalysisCategoryTotal> =
        queries.analysisActualByCategory(
            from_date = fromDate,
            to_date = toDate,
            one_time_mode = oneTimeMode.queryValue,
            category_nature = categoryNature?.queryValue,
            account_id = accountId,
            category_id = categoryId,
            mapper = ::mapCategoryTotal,
        ).executeAsList()

    fun incomeVsExpense(
        fromDate: String,
        toDate: String,
        oneTimeMode: AnalysisOneTimeMode = AnalysisOneTimeMode.INCLUDE,
        categoryNature: AnalysisCategoryNature? = null,
        bucket: AnalysisBucket = AnalysisBucket.DAY,
        accountId: String? = null,
        categoryId: String? = null,
    ): List<AnalysisIncomeExpenseBucket> =
        queries.analysisIncomeVsExpense(
            from_date = fromDate,
            to_date = toDate,
            one_time_mode = oneTimeMode.queryValue,
            category_nature = categoryNature?.queryValue,
            account_id = accountId,
            category_id = categoryId,
            bucket = bucket.queryValue,
            mapper = ::mapIncomeExpenseBucket,
        ).executeAsList()

    fun accountFlowOverTime(
        fromDate: String,
        toDate: String,
        bucket: AnalysisBucket = AnalysisBucket.DAY,
        accountId: String? = null,
    ): List<AnalysisAccountFlowBucket> =
        queries.analysisAccountFlowOverTime(
            from_date = fromDate,
            to_date = toDate,
            account_id = accountId,
            bucket = bucket.queryValue,
            mapper = ::mapAccountFlowBucket,
        ).executeAsList()

}

private fun mapPeriodTotals(
    netWorthCents: Long,
    actualIncomeCents: Long,
    actualExpenseCents: Long,
    netActualCents: Long,
    accountFlowCents: Long,
    savingsRateBasisPoints: Long,
): AnalysisPeriodTotals =
    AnalysisPeriodTotals(
        netWorthCents = netWorthCents,
        actualIncomeCents = actualIncomeCents,
        actualExpenseCents = actualExpenseCents,
        netActualCents = netActualCents,
        accountFlowCents = accountFlowCents,
        savingsRateBasisPoints = savingsRateBasisPoints,
    )
private fun mapBreakdownTotal(
    rowKind: String,
    categoryId: String?,
    categoryName: String?,
    categoryKind: String?,
    categoryNature: String?,
    categoryIcon: String?,
    categoryColor: String?,
    tripId: String?,
    tripName: String?,
    expenseCents: Long?,
    incomeCents: Long?,
    netCents: Long?,
): AnalysisCategoryTotal =
    AnalysisCategoryTotal(
        rowKind = AnalysisBreakdownKind.fromDb(rowKind),
        categoryId = categoryId,
        categoryName = categoryName,
        categoryIcon = categoryIcon,
        categoryColor = categoryColor,
        tripId = tripId,
        tripName = tripName,
        expenseCents = expenseCents ?: 0L,
        incomeCents = incomeCents ?: 0L,
        netCents = netCents ?: 0L,
    )

private fun mapCategoryTotal(
    categoryId: String?,
    categoryName: String?,
    categoryKind: String?,
    categoryNature: String?,
    categoryIcon: String?,
    categoryColor: String?,
    expenseCents: Long?,
    incomeCents: Long?,
    netCents: Long?,
): AnalysisCategoryTotal =
    AnalysisCategoryTotal(
        rowKind = AnalysisBreakdownKind.CATEGORY,
        categoryId = categoryId,
        categoryName = categoryName,
        categoryIcon = categoryIcon,
        categoryColor = categoryColor,
        expenseCents = expenseCents ?: 0L,
        incomeCents = incomeCents ?: 0L,
        netCents = netCents ?: 0L,
    )

private fun mapIncomeExpenseBucket(
    bucket: String,
    incomeCents: Long?,
    expenseCents: Long?,
    netCents: Long?,
    savingsRateBasisPoints: Long?,
): AnalysisIncomeExpenseBucket =
    AnalysisIncomeExpenseBucket(
        bucket = bucket,
        incomeCents = incomeCents ?: 0L,
        expenseCents = expenseCents ?: 0L,
        netCents = netCents ?: 0L,
        savingsRateBasisPoints = savingsRateBasisPoints ?: 0L,
    )

private fun mapAccountFlowBucket(
    bucket: String,
    accountId: String?,
    accountName: String,
    deltaCents: Long?,
    bucketDeltaCents: Long?,
): AnalysisAccountFlowBucket =
    AnalysisAccountFlowBucket(
        bucket = bucket,
        accountId = accountId,
        accountName = accountName,
        deltaCents = deltaCents ?: 0L,
        bucketDeltaCents = bucketDeltaCents ?: 0L,
    )
