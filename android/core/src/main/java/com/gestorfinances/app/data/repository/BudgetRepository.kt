package com.gestorfinances.app.data.repository

import com.gestorfinances.app.data.db.BudgetsQueries
import com.gestorfinances.app.domain.rules.MonthPlan
import com.gestorfinances.app.domain.rules.PlanPart
import com.gestorfinances.app.domain.rules.PlanWeek
import com.gestorfinances.app.domain.rules.RecurringAdvancer
import com.gestorfinances.app.domain.rules.buildMonthPlan
import com.gestorfinances.app.domain.rules.toRecurrenceRule
import com.gestorfinances.app.domain.rules.tripBudgetLeftIn
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Default alert band when a budget defines no explicit threshold. */
const val DEFAULT_BUDGET_ALERT_PERCENT = 80L

enum class BudgetStatus { OK, WARN, OVER }

enum class BudgetScope(val dbValue: String) {
    OVERALL_MONTH("overall_month"),
    CATEGORY("category"),
    TRIP("trip"),
    ;

    companion object {
        fun fromDb(value: String): BudgetScope =
            entries.firstOrNull { it.dbValue == value } ?: error("Unknown budget scope: $value")
    }
}

enum class BudgetPeriod(val dbValue: String) {
    MONTHLY("monthly"),
    YEARLY("yearly"),
    ONE_OFF("one_off"),
    ;

    companion object {
        fun fromDb(value: String): BudgetPeriod =
            entries.firstOrNull { it.dbValue == value } ?: error("Unknown budget period: $value")
    }
}

data class BudgetDraft(
    val id: String,
    val categoryId: String?,
    val limitAmountCents: Long,
    val alertThresholdPercent: Long?,
    val tripId: String? = null,
    val scope: BudgetScope = if (tripId != null) BudgetScope.TRIP else BudgetScope.CATEGORY,
    val period: BudgetPeriod = if (scope == BudgetScope.TRIP) BudgetPeriod.ONE_OFF else BudgetPeriod.MONTHLY,
    val includeTripExpenses: Boolean = true,
    val includeExtraordinaryExpenses: Boolean = true,
    val savingTargetCents: Long? = null,
)

data class BudgetSummary(
    val id: String,
    val scope: BudgetScope,
    val categoryId: String?,
    val categoryName: String?,
    val categoryIcon: String? = null,
    val categoryColor: String? = null,
    val tripId: String?,
    val tripName: String?,
    val period: BudgetPeriod,
    val limitAmountCents: Long,
    val alertThresholdPercent: Long?,
    val includeTripExpenses: Boolean = true,
    val includeExtraordinaryExpenses: Boolean = true,
    val savingTargetCents: Long? = null,
) {
    val displayName: String?
        get() = when (scope) {
            BudgetScope.OVERALL_MONTH -> null
            BudgetScope.CATEGORY -> categoryName
            BudgetScope.TRIP -> tripName
        }
}

/** A budget paired with its evaluated actual spend for a period. */
data class BudgetEvaluation(
    val budget: BudgetSummary,
    val actualCents: Long,
) {
    val remainingCents: Long get() = budget.limitAmountCents - actualCents
    val status: BudgetStatus
        get() {
            val threshold = budget.alertThresholdPercent ?: DEFAULT_BUDGET_ALERT_PERCENT
            return when {
                actualCents > budget.limitAmountCents -> BudgetStatus.OVER
                actualCents * 100 >= budget.limitAmountCents * threshold -> BudgetStatus.WARN
                else -> BudgetStatus.OK
            }
        }
}

/** Raised when a reusable budget rule would duplicate an active rule with the same scope. */
class DuplicateActiveBudgetException : IllegalArgumentException()

/**
 * Raised when a monthly category limit would overlap another: a category and its parent (or a
 * child) cannot both be compartments of the monthly plan, or their spending would count twice.
 */
class OverlappingCompartmentException : IllegalArgumentException()

/** Which spending the monthly plan counts; set on its monthly total and shared by every part. */
data class PlanInclusions(
    val includeTripExpenses: Boolean,
    val includeExtraordinaryExpenses: Boolean,
)

/** Trips have budgets of their own, so a plan without a monthly total leaves them out. */
val DefaultPlanInclusions = PlanInclusions(includeTripExpenses = false, includeExtraordinaryExpenses = true)

/**
 * The monthly plan for [month]: its monthly total (if set), the monthly category limits acting as
 * its compartments, and how every part is going. [overlappingBudgetIds] are compartments saved
 * before overlaps were refused, which the page asks the owner to resolve.
 */
data class BudgetMonthPlan(
    val total: BudgetSummary?,
    val compartments: List<BudgetSummary>,
    val plan: MonthPlan,
    val inclusions: PlanInclusions,
    val overlappingBudgetIds: Set<String>,
    val rest: PlanRest = PlanRest(plan.total, emptyList()),
) {
    /** What the month brings: what its plan was set for or, without a goal, what is expected. */
    val expectedIncomeCents: Long
        get() = total?.savingTargetCents?.plus(total.limitAmountCents) ?: plan.regularIncomeCents.takeIf { it > 0L } ?: plan.actualIncomeCents

    /**
     * What an [open] month keeps if all of its limit is spent, less [tripsToComeCents] of the plans
     * of trips it does not count; one that is over, what it kept.
     */
    fun savingCents(open: Boolean, tripsToComeCents: Long): Long {
        if (!open) return plan.realisedSavingCents
        // A yearly payment made this month leaves it whole, however little of it the month was to set aside.
        val fixed = plan.commitmentsCents + maxOf(plan.provisionCents, plan.periodicActualCents)
        // Once the day to day has gone over its part, that is what is spent.
        return expectedIncomeCents - fixed - maxOf(plan.ordinaryBudgetCents ?: 0L, plan.ordinaryCents) - plan.excludedCents - tripsToComeCents
    }

    /** The saving the month was set for. */
    fun savingGoalCents(open: Boolean): Long? = if (open) total?.let { expectedIncomeCents - it.limitAmountCents } else total?.savingTargetCents
}

/**
 * All that has no monthly limit of its own, against what the others leave of the month's. Its
 * [categories] are those that took something, the most first, each with the ones inside it.
 */
data class PlanRest(val part: PlanPart, val categories: List<Pair<String?, PlanPart>>)

private fun restOf(compartments: List<BudgetSummary>, plan: MonthPlan, parents: Map<String, String?>): PlanRest {
    val limited = compartments.map { it.categoryId }.toSet()
    // One that overlaps another is counted in it.
    val own = compartments.filter { parents[it.categoryId] !in limited }
    val parts = own.map { plan.compartments.getValue(it.id) }
    val total = plan.total
    return PlanRest(
        PlanPart(
            total.plannedCents?.let { limit -> maxOf(0L, limit - own.sumOf { it.limitAmountCents }) },
            total.actualCents - parts.sumOf { it.actualCents },
            total.dueCents - parts.sumOf { it.dueCents },
        ),
        plan.categories.entries.filter { (id) -> id !in limited && parents[id] !in limited }.groupBy({ (id) -> parents[id] ?: id }, { it.value })
            .map { (id, inside) -> id to PlanPart(null, inside.sumOf { it.actualCents }, inside.sumOf { it.dueCents }) }
            .filter { (_, part) -> part.actualCents != 0L || part.dueCents != 0L }.sortedByDescending { (_, part) -> part.actualCents },
    )
}

/**
 * What recent months spent, per month on average: for each category (a parent including its
 * subcategories), as a limit would count it, and [ordinaryCents] of all but recurring payments,
 * which the plan counts at what they are due to cost. The plan's suggestions start from these.
 */
data class RecentSpending(
    val byCategory: Map<String, Long>,
    val ordinaryCents: Long,
)

/** Historical included spending by month, all of it and by category (a parent including its subcategories). */
data class SpendingHistory(
    val months: List<YearMonth>,
    val byCategory: Map<String, List<Long>>,
    val total: List<Long>,
)


/**
 * This month's recurring money, the owner's share: what recurring payments and income have
 * recorded (canonical actual expense and income, trips and one-offs included) and what is still
 * due at their expected amounts (overdue included).
 */
data class RecurringMonth(
    val paidExpenseCents: Long,
    val dueExpenseCents: Long,
    val receivedIncomeCents: Long,
    val dueIncomeCents: Long,
    /** The expenses by category, what comes to the most first. */
    val categories: List<RecurringCategoryMonth>,
)

data class RecurringCategoryMonth(val categoryId: String?, val paidCents: Long, val dueCents: Long)

private data class PlanSpendRow(val categoryId: String?, val recurring: Boolean, val cents: Long)

class BudgetRepository(
    internal val queries: BudgetsQueries,
) {
    /** This week, and what the expense just saved takes from the saving because the plan leaves it out. */
    fun savedExpense(id: String, today: LocalDate, templates: TemplateRepository): Pair<PlanWeek?, Long?> =
        queries.transactionWithResult {
            val month = YearMonth.from(today)
            val plan = monthPlan(month, today, templates.listActive(), emptyMap())
            val row = queries.planDetails(month.atDay(1).toString(), month.atEndOfMonth().toString())
                .executeAsList().find { it.id == id }
            val excluded = row?.takeIf {
                (!plan.inclusions.includeTripExpenses && it.trip_id != null) ||
                    (!plan.inclusions.includeExtraordinaryExpenses && it.is_one_time != 0L)
            }
            plan.plan.weekOn(today) to excluded?.net
        }

    fun listActive(): List<BudgetSummary> =
        queries.activeBudgets(::mapBudgetSummary).executeAsList()

    fun getActive(id: String): BudgetSummary? =
        queries.budgetById(id, ::mapBudgetSummary).executeAsOneOrNull()

    /** Sum of actual expenses, with refunds netted, for a category over [fromDate, toDate]. */
    fun actualForCategory(
        categoryId: String,
        fromDate: String,
        toDate: String,
        includeTripExpenses: Boolean = true,
        includeExtraordinaryExpenses: Boolean = true,
    ): Long =
        queries.budgetActualForCategory(
            category_id = categoryId,
            from_date = fromDate,
            to_date = toDate,
            include_trip_expenses = includeTripExpenses.toDbLong(),
            include_extraordinary_expenses = includeExtraordinaryExpenses.toDbLong(),
        ).executeAsOne()

    /** Sum of actual expenses, with refunds netted, for a trip over [fromDate, toDate]. */
    fun actualForTrip(
        tripId: String,
        fromDate: String,
        toDate: String,
    ): Long =
        queries.budgetActualForTrip(
            trip_id = tripId,
            from_date = fromDate,
            to_date = toDate,
        ).executeAsOne()

    fun actualOverall(
        fromDate: String,
        toDate: String,
        includeTripExpenses: Boolean = true,
        includeExtraordinaryExpenses: Boolean = true,
    ): Long =
        queries.budgetActualOverall(
            from_date = fromDate,
            to_date = toDate,
            include_trip_expenses = includeTripExpenses.toDbLong(),
            include_extraordinary_expenses = includeExtraordinaryExpenses.toDbLong(),
        ).executeAsOne()

    fun evaluateAll(
        fromDate: String,
        toDate: String,
    ): List<BudgetEvaluation> =
        listActive().map { budget ->
            BudgetEvaluation(
                budget = budget,
                actualCents = actualForBudget(budget, fromDate = fromDate, toDate = toDate),
            )
        }

    /**
     * How each category's own budget goes, by category: its part of this month's plan, measured as the
     * plan measures it, or else its yearly limit.
     */
    fun categoryEvaluations(today: LocalDate, categoryParentById: Map<String, String?>): Map<String, BudgetEvaluation> {
        val month = YearMonth.from(today)
        val chosen = evaluateAll(fromDate = month.atDay(1).toString(), toDate = month.atEndOfMonth().toString())
            .filter { it.budget.scope == BudgetScope.CATEGORY && it.budget.categoryId != null }
            .groupBy { requireNotNull(it.budget.categoryId) }
            .mapValues { (_, own) -> own.minBy { it.budget.period != BudgetPeriod.MONTHLY } }
        if (chosen.values.none { it.budget.period == BudgetPeriod.MONTHLY }) return chosen
        val parts = monthPlan(month, today, templates = emptyList(), categoryParentById = categoryParentById).plan.compartments
        return chosen.mapValues { (_, evaluation) -> evaluation.copy(actualCents = parts[evaluation.budget.id]?.actualCents ?: evaluation.actualCents) }
    }

    /** Current commitments and category limits, or a closed month with its versioned caps. */
    fun monthPlan(
        month: YearMonth,
        today: LocalDate,
        templates: List<TemplateSummary>,
        categoryParentById: Map<String, String?>,
    ): BudgetMonthPlan {
        val budgets = if (month.isBefore(YearMonth.from(today))) planBudgetsIn(month) else listActive()
        val total = budgets.firstOrNull { it.scope == BudgetScope.OVERALL_MONTH }
        val compartments = budgets.filter { it.scope == BudgetScope.CATEGORY && it.period == BudgetPeriod.MONTHLY }
        val inclusions = total?.let { PlanInclusions(it.includeTripExpenses, it.includeExtraordinaryExpenses) }
            ?: DefaultPlanInclusions
        val byCategory = compartments.associateBy { requireNotNull(it.categoryId) }
        val start = if (month == YearMonth.from(today)) minOf(today.minusDays(29), month.atDay(1)) else month.atDay(1)
        val rows = queries.planDetails(start.toString(), month.atEndOfMonth().toString()).executeAsList()
        val plan = buildMonthPlan(month, today, total?.limitAmountCents, inclusions, compartments,
            categoryParentById, rows, templates, incomeIn(month))
        val overlapping = compartments.flatMap { budget ->
            val parent = categoryParentById[budget.categoryId]?.let(byCategory::get)
            if (parent != null) listOf(budget.id, parent.id) else emptyList()
        }.toSet()
        return BudgetMonthPlan(
            total = total,
            compartments = compartments,
            plan = plan,
            inclusions = inclusions,
            overlappingBudgetIds = overlapping,
            rest = restOf(compartments, plan, categoryParentById),
        )
    }

    /** Recent spending per month, over the [BUDGET_HISTORY_MONTHS] months before [month]. */
    fun recentSpending(
        month: YearMonth,
        categoryParentById: Map<String, String?>,
        inclusions: PlanInclusions,
    ): RecentSpending {
        val totals = mutableMapOf<String, Long>()
        var ordinary = 0L
        planSpend(
            month.minusMonths(BUDGET_HISTORY_MONTHS.toLong()).atDay(1),
            month.minusMonths(1).atEndOfMonth(),
            inclusions,
        ).forEach { row ->
            if (!row.recurring) ordinary += row.cents
            val categoryId = row.categoryId ?: return@forEach
            totals.merge(categoryId, row.cents, Long::plus)
            categoryParentById[categoryId]?.let { parent -> totals.merge(parent, row.cents, Long::plus) }
        }
        return RecentSpending(
            byCategory = totals.mapValues { it.value / BUDGET_HISTORY_MONTHS },
            ordinaryCents = ordinary / BUDGET_HISTORY_MONTHS,
        )
    }

    /** The [count] months before [month], each split as [SpendingHistory] describes. */
    fun spendingHistory(
        month: YearMonth,
        count: Int,
        categoryParentById: Map<String, String?>,
        inclusions: PlanInclusions,
    ): SpendingHistory {
        val months = (count downTo 1).map { month.minusMonths(it.toLong()) }
        val byCategory = mutableMapOf<String, LongArray>()
        val total = LongArray(count)
        months.forEachIndexed { index, historical ->
            planSpend(historical.atDay(1), historical.atEndOfMonth(), inclusions).forEach { row ->
                total[index] += row.cents
                val categoryId = row.categoryId
                val parent = categoryId?.let(categoryParentById::get)
                categoryId?.let { byCategory.getOrPut(it) { LongArray(count) }[index] += row.cents }
                parent?.let { byCategory.getOrPut(it) { LongArray(count) }[index] += row.cents }
            }
        }
        return SpendingHistory(
            months = months,
            byCategory = byCategory.mapValues { it.value.toList() },
            total = total.toList(),
        )
    }

    /**
     * Sets up the monthly plan in one go: its total (replacing the limit of an existing one) and
     * its first partides. Any rule a budget breaks undoes the whole plan.
     */
    fun createPlan(total: BudgetDraft, partides: List<BudgetDraft>, createdAt: String) = queries.transaction {
        val existing = listActive().firstOrNull { it.scope == BudgetScope.OVERALL_MONTH }
        if (existing == null) create(total, createdAt) else update(total.copy(id = existing.id), createdAt)
        partides.forEach { create(it, createdAt) }
    }

    /** Unspent trip plans only. Recorded trip spending is already in actuals. */
    fun tripSpendingIn(month: YearMonth, today: LocalDate, trips: List<TripSummary>): Long {
        val budgets = listActive().filter { it.scope == BudgetScope.TRIP }.associateBy { it.tripId }
        val toCome = trips.sumOf { trip ->
            val budget = budgets[trip.id]
            val start = trip.startDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            if (budget == null || start == null || trip.status == TripStatus.FINISHED) return@sumOf 0L
            tripBudgetLeftIn(
                month = month,
                today = today,
                remainingCents = budget.limitAmountCents - trip.totalActualCents,
                start = start,
                end = trip.endDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            )
        }
        return toCome
    }

    fun recurringMonth(month: YearMonth, today: LocalDate, templates: List<TemplateSummary>): RecurringMonth {
        val everything = PlanInclusions(includeTripExpenses = true, includeExtraordinaryExpenses = true)
        val paid = planSpend(month.atDay(1), month.atEndOfMonth(), everything).filter { it.recurring }.groupBy { it.categoryId }.mapValues { (_, rows) -> rows.sumOf { it.cents } }
        val received = queries.planIncome(month.atDay(1).toString(), month.atEndOfMonth().toString()) { recurring, cents -> recurring to cents }
            .executeAsList()
            .filter { it.first == 1L }
            .sumOf { it.second }
        val active = templates.filter { it.status == TemplateStatus.ACTIVE }
        val due = { type: MovementType -> active.filter { it.type == type }.groupBy { it.categoryId }.mapValues { (_, items) -> items.sumOf { dueInMonth(it, month, today).first } } }
        val dueExpense = due(MovementType.EXPENSE)
        return RecurringMonth(
            paidExpenseCents = paid.values.sum(),
            dueExpenseCents = dueExpense.values.sum(),
            receivedIncomeCents = received,
            dueIncomeCents = due(MovementType.INCOME).values.sum(),
            categories = (paid.keys + dueExpense.keys)
                .map { RecurringCategoryMonth(it, paid[it] ?: 0L, dueExpense[it] ?: 0L) }
                .filter { it.paidCents + it.dueCents > 0L }
                .sortedByDescending { it.paidCents + it.dueCents },
        )
    }

    private fun incomeIn(month: YearMonth): Long =
        queries.planIncome(month.atDay(1).toString(), month.atEndOfMonth().toString()) { _, cents -> cents }
            .executeAsList()
            .sum()

    /**
     * The owner's share of [template]'s occurrences still due in [month] (overdue ones included),
     * and of those falling on [today] or later, each at its expected amount; one with no amount to
     * go on counts nothing. Income is expected at the amount the template itself states, even when
     * that is approximate: what came in lately does not change what is due to come in.
     */
    private fun dueInMonth(template: TemplateSummary, month: YearMonth, today: LocalDate): Pair<Long, Long> {
        val stated = template.amountCents.takeIf { template.type == MovementType.INCOME }
        val amount = stated ?: template.expectedAmountCents ?: return 0L to 0L
        val cursor = runCatching { LocalDate.parse(template.nextDueDate) }.getOrNull() ?: return 0L to 0L
        val dueDates = runCatching {
            RecurringAdvancer.advance(template.toRecurrenceRule(), cursor, month.atEndOfMonth()).dueDates
        }.getOrDefault(emptyList()).filterNot { it.isBefore(month.atDay(1)) }
        val share = template.userOccurrenceAmountCents(amount)
        return share * dueDates.size to share * dueDates.count { !it.isBefore(today) }
    }

    private fun planSpend(from: LocalDate, to: LocalDate, inclusions: PlanInclusions): List<PlanSpendRow> =
        queries.planSpend(
            from_date = from.toString(),
            to_date = to.toString(),
            include_trip_expenses = inclusions.includeTripExpenses.toDbLong(),
            include_extraordinary_expenses = inclusions.includeExtraordinaryExpenses.toDbLong(),
        ) { categoryId, recurring, cents -> PlanSpendRow(categoryId, recurring == 1L, cents) }.executeAsList()

    /** The monthly plan's budgets as [month] had them (see `budgetsAsOfMonth`). */
    private fun planBudgetsIn(month: YearMonth): List<BudgetSummary> =
        queries.budgetsAsOfMonth(month.toString()) { id, scope, categoryId, categoryName, categoryIcon, categoryColor, limit, trips, extraordinary, target, fromMonth ->
            BudgetSummary(
                id = id,
                scope = BudgetScope.fromDb(scope),
                categoryId = categoryId,
                categoryName = categoryName,
                categoryIcon = categoryIcon,
                categoryColor = categoryColor,
                tripId = null,
                tripName = null,
                period = BudgetPeriod.MONTHLY,
                limitAmountCents = requireNotNull(limit),
                alertThresholdPercent = null,
                includeTripExpenses = trips != 0L,
                includeExtraordinaryExpenses = extraordinary != 0L,
                // Pre-plan months inherit the first limits, never a retroactive saving goal.
                savingTargetCents = target.takeIf { fromMonth <= month.toString() },
            )
        }.executeAsList()

    /**
     * Writes what the budget is from the month of [at] on, so the months before keep the plan they
     * had: its values while it is a live monthly budget, or its leaving the plan (archived, or made
     * yearly). A change within a month replaces that month's version. Budgets that were never part
     * of the monthly plan keep no versions.
     */
    private fun recordVersion(id: String, at: String) {
        val budget = queries.budgetVersionSource(id).executeAsOneOrNull() ?: return
        val inPlan = budget.archived_at == null && budget.period == BudgetPeriod.MONTHLY.dbValue
        if (!inPlan && queries.budgetVersionCount(id).executeAsOne() == 0L) return
        queries.upsertBudgetVersion(
            budget_id = id,
            from_month = localMonthOf(at),
            category_id = budget.category_id,
            limit_amount_cents = budget.limit_amount_cents.takeIf { inPlan },
            include_trip_expenses = budget.include_trip_expenses,
            include_extraordinary_expenses = budget.include_extraordinary_expenses,
            saving_target_cents = budget.saving_target_cents.takeIf { inPlan },
        )
    }

    fun create(
        draft: BudgetDraft,
        createdAt: String,
    ) = queries.transaction {
        validate(draft)
        requireNoDuplicate(draft)
        requireNoOverlap(draft)
        queries.insertBudget(
            id = draft.id,
            scope = draft.scope.dbValue,
            category_id = draft.categoryId,
            trip_id = draft.tripId,
            period = draft.period.dbValue,
            limit_amount_cents = draft.limitAmountCents,
            alert_threshold_percent = draft.alertThresholdPercent,
            include_trip_expenses = draft.includeTripExpenses.toDbLong(),
            include_extraordinary_expenses = draft.includeExtraordinaryExpenses.toDbLong(),
            saving_target_cents = draft.savingTargetCents,
            created_at = createdAt,
            updated_at = createdAt,
        )
        recordVersion(draft.id, createdAt)
    }

    fun update(
        draft: BudgetDraft,
        updatedAt: String,
    ) = queries.transaction {
        validate(draft)
        requireNoDuplicate(draft)
        requireNoOverlap(draft)
        queries.updateBudget(
            id = draft.id,
            scope = draft.scope.dbValue,
            category_id = draft.categoryId,
            trip_id = draft.tripId,
            period = draft.period.dbValue,
            limit_amount_cents = draft.limitAmountCents,
            alert_threshold_percent = draft.alertThresholdPercent,
            include_trip_expenses = draft.includeTripExpenses.toDbLong(),
            include_extraordinary_expenses = draft.includeExtraordinaryExpenses.toDbLong(),
            saving_target_cents = draft.savingTargetCents,
            updated_at = updatedAt,
        )
        recordVersion(draft.id, updatedAt)
    }

    fun archive(
        id: String,
        archivedAt: String,
    ) = queries.transaction {
        queries.archiveBudget(id = id, archived_at = archivedAt, updated_at = archivedAt)
        recordVersion(id, archivedAt)
    }

    fun restore(id: String, deletedAt: String, restoredAt: String) = queries.transaction {
        queries.restoreBudget(id = id, archived_at = deletedAt, updated_at = restoredAt)
        recordVersion(id, restoredAt)
    }

    private fun requireNoDuplicate(draft: BudgetDraft) {
        val duplicate = listActive().any { existing ->
            existing.id != draft.id &&
                when (draft.scope) {
                    BudgetScope.OVERALL_MONTH -> existing.scope == BudgetScope.OVERALL_MONTH
                    BudgetScope.CATEGORY ->
                        existing.scope == BudgetScope.CATEGORY &&
                            existing.categoryId == draft.categoryId &&
                            existing.period == draft.period
                    BudgetScope.TRIP -> existing.scope == BudgetScope.TRIP && existing.tripId == draft.tripId
                }
        }
        if (duplicate) throw DuplicateActiveBudgetException()
    }

    private fun requireNoOverlap(draft: BudgetDraft) {
        if (draft.scope != BudgetScope.CATEGORY || draft.period != BudgetPeriod.MONTHLY) return
        val categoryId = requireNotNull(draft.categoryId)
        val otherCompartments = listActive()
            .filter { it.id != draft.id && it.scope == BudgetScope.CATEGORY && it.period == BudgetPeriod.MONTHLY }
            .mapNotNull { it.categoryId }
            .toSet()
        val parent = queries.categoryParent(categoryId).executeAsOneOrNull()?.parent_id
        val children = queries.categoryChildren(categoryId).executeAsList()
        if (parent in otherCompartments || children.any { it in otherCompartments }) {
            throw OverlappingCompartmentException()
        }
    }
}

private fun BudgetRepository.actualForBudget(
    budget: BudgetSummary,
    fromDate: String,
    toDate: String,
): Long =
    when (budget.scope) {
        BudgetScope.OVERALL_MONTH -> actualOverall(
            fromDate = fromDate,
            toDate = toDate,
            includeTripExpenses = budget.includeTripExpenses,
            includeExtraordinaryExpenses = budget.includeExtraordinaryExpenses,
        )
        BudgetScope.CATEGORY -> actualForCategory(
            categoryId = requireNotNull(budget.categoryId),
            fromDate = budget.periodStart(fromDate),
            toDate = toDate,
            includeTripExpenses = budget.includeTripExpenses,
            includeExtraordinaryExpenses = budget.includeExtraordinaryExpenses,
        )
        // TRIP-scope budgets are one-off: they track a trip's whole life, not the
        // caller-supplied period. Evaluate them fully unbounded, matching how
        // TripAnalysisRepository's trip-scoped queries filter by trip_id alone with no date
        // bound — so advance-booking spend recorded before the trip's own start_date (or
        // after its end_date) still counts.
        BudgetScope.TRIP -> actualForTrip(
            tripId = requireNotNull(budget.tripId),
            fromDate = TRIP_BUDGET_RANGE_START,
            toDate = TRIP_BUDGET_RANGE_END,
        )
    }

private const val BUDGET_HISTORY_MONTHS = 3
private const val TRIP_BUDGET_RANGE_START = "0001-01-01"
private const val TRIP_BUDGET_RANGE_END = "9999-12-31"

private fun Boolean.toDbLong(): Long = if (this) 1L else 0L

/** The owner's calendar month ("2026-10") a UTC instant falls in. */
private fun localMonthOf(instant: String): String =
    YearMonth.from(Instant.parse(instant).atZone(ZoneId.systemDefault())).toString()

private fun BudgetSummary.periodStart(referenceStart: String): String =
    when (period) {
        BudgetPeriod.YEARLY -> "${referenceStart.take(4)}-01-01"
        BudgetPeriod.MONTHLY, BudgetPeriod.ONE_OFF -> referenceStart
    }

private fun validate(draft: BudgetDraft) {
    require(draft.savingTargetCents == null || (draft.scope == BudgetScope.OVERALL_MONTH && draft.savingTargetCents in 0..(Long.MAX_VALUE - draft.limitAmountCents)))
    when (draft.scope) {
        BudgetScope.OVERALL_MONTH -> {
            require(draft.categoryId == null && draft.tripId == null) { "An overall budget has no category or trip." }
            require(draft.period == BudgetPeriod.MONTHLY) { "An overall budget must be monthly." }
        }
        BudgetScope.CATEGORY -> {
            require(!draft.categoryId.isNullOrBlank()) { "A category budget needs a category." }
            require(draft.tripId == null) { "A category budget cannot reference a trip." }
            require(draft.period in setOf(BudgetPeriod.MONTHLY, BudgetPeriod.YEARLY)) {
                "A category budget must be monthly or yearly."
            }
        }
        BudgetScope.TRIP -> {
            require(!draft.tripId.isNullOrBlank()) { "A trip budget needs a trip." }
            require(draft.categoryId == null) { "A trip budget cannot reference a category." }
            require(draft.period == BudgetPeriod.ONE_OFF) { "A trip budget must be one-off." }
        }
    }
    require(draft.limitAmountCents > 0L) { "Budget limit must be positive." }
    require(draft.alertThresholdPercent == null || draft.alertThresholdPercent in 1L..100L) {
        "Alert threshold must be between 1 and 100."
    }
}

private fun mapBudgetSummary(
    id: String,
    scope: String,
    categoryId: String?,
    categoryName: String?,
    categoryIcon: String?,
    categoryColor: String?,
    tripId: String?,
    tripName: String?,
    period: String,
    limitAmountCents: Long,
    alertThresholdPercent: Long?,
    includeTripExpenses: Long,
    includeExtraordinaryExpenses: Long,
    savingTargetCents: Long?,
    createdAt: String,
    updatedAt: String,
    archivedAt: String?,
): BudgetSummary =
    BudgetSummary(
        id = id,
        scope = BudgetScope.fromDb(scope),
        categoryId = categoryId,
        categoryName = categoryName,
        categoryIcon = categoryIcon,
        categoryColor = categoryColor,
        tripId = tripId,
        tripName = tripName,
        period = BudgetPeriod.fromDb(period),
        limitAmountCents = limitAmountCents,
        alertThresholdPercent = alertThresholdPercent,
        includeTripExpenses = includeTripExpenses != 0L,
        includeExtraordinaryExpenses = includeExtraordinaryExpenses != 0L,
        savingTargetCents = savingTargetCents,
    )
