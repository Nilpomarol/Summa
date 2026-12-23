package com.gestorfinances.desktop

import com.gestorfinances.app.data.db.GestorDatabase
import com.gestorfinances.app.data.repository.AnalysisRepository
import com.gestorfinances.app.data.repository.BudgetDraft
import com.gestorfinances.app.data.repository.BudgetMonthPlan
import com.gestorfinances.app.data.repository.BudgetPeriod
import com.gestorfinances.app.data.repository.BudgetRepository
import com.gestorfinances.app.data.repository.BudgetScope
import com.gestorfinances.app.data.repository.CategoryRepository
import com.gestorfinances.app.data.repository.PlanInclusions
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.data.repository.TripRepository
import com.gestorfinances.app.data.repository.supportsExpense
import com.gestorfinances.app.domain.rules.Bill
import com.gestorfinances.app.domain.rules.MonthPlan
import com.gestorfinances.app.ui.common.formatEuroInput
import com.gestorfinances.app.ui.common.parseEuroCents
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlinx.serialization.Serializable

// What crosses to the interface, which mirrors these in desktop/src/data/api.ts.

/** `YYYY-MM`. */
@Serializable
data class BudgetMonthInput(val month: String)

/** A month against its plan. One that is over keeps its limits, but not what was then set aside. */
@Serializable
data class BudgetMonthView(
    /** This one, or one to come. */
    val open: Boolean,
    /** All that counts in the plan. */
    val spentCents: Long,
    /** The recurring payments still to come. */
    val dueCents: Long,
    /** Null while there is no plan. */
    val limitCents: Long?,
    val limits: List<LimitRow>,
    /** All that has no monthly limit of its own, against what the others leave of the month's. */
    val rest: RestRow,
    val daily: DailyPart,
    val due: List<BillRow>,
    /** Paid less often than monthly, and set aside for month by month. */
    val later: List<BillRow>,
    val saving: SavingPart,
)

@Serializable
data class BillRow(
    /** Its recurring item's. */
    val id: String,
    val name: String?,
    val payee: String?,
    val categoryId: String?,
    val date: String,
    /** Less what others give back of it; null while it is not known. */
    val cents: Long?,
    val approximate: Boolean,
    /** What this month sets aside for it. */
    val asideCents: Long?,
)

/** What is spent besides the recurring payments, and what the limit has for it once they are paid. */
@Serializable
data class DailyPart(val spentCents: Long, val plannedCents: Long?, val weeks: List<WeekRow>)

@Serializable
data class WeekRow(
    val first: String,
    val last: String,
    val spentCents: Long,
    val budgetCents: Long?,
    val over: Boolean,
    val current: Boolean,
    val toCome: Boolean,
    /** What it went on, the last first. */
    val spending: List<SpendingRow>,
)

/** A movement and what it came to for the owner, less what was given back of it. */
@Serializable
data class SpendingRow(val id: String, val date: String, val cents: Long)

/** [limitCents] is null while the month has no limit. */
@Serializable
data class RestRow(val spentCents: Long, val limitCents: Long?, val dueCents: Long, /** Those that took something, the most first, each with the ones inside it. */ val categories: List<RestCategory>)

@Serializable
data class RestCategory(val categoryId: String?, val spentCents: Long, val dueCents: Long)

@Serializable
data class LimitRow(
    val categoryId: String,
    val spentCents: Long,
    val limitCents: Long,
    val yearly: Boolean,
    /** Its recurring payments still to come this month. */
    val dueCents: Long = 0,
    /** Another limit counts the same spending. */
    val overlaps: Boolean = false,
)

@Serializable
data class SavingPart(
    /** What was saved or, while the month is open, what will be if all of the limit is spent. */
    val cents: Long,
    val plannedCents: Long?,
    /** Spent in what the plan does not count. */
    val outsideCents: Long,
    /** What the budgets of trips still plan for the month, when the plan does not count them. */
    val tripsCents: Long,
)

/** The last months, and this one at their end, against the limits of each. */
@Serializable
data class BudgetMonthsView(
    val months: List<String>,
    /** A month of those that are over. */
    val averageCents: Long,
    val limitCents: Long?,
    val total: MonthsRow,
    val limits: List<MonthsRow>,
    val rest: MonthsRow,
    val fixed: MonthsRow,
)

/** [limitCents] is today's. */
@Serializable
data class MonthsRow(val categoryId: String? = null, val cells: List<MonthsCell>, val averageCents: Long, val limitCents: Long? = null)

@Serializable
data class MonthsCell(val cents: Long, val over: Boolean)

/** The plan being set: what comes in less [target] is [limit], whichever of them is typed. */
@Serializable
data class PlanForm(
    val id: String? = null,
    val income: String = "",
    val target: String = "",
    val limit: String = "",
    val trips: Boolean,
    val extraordinary: Boolean,
    /** Limits to start with, offered only with the first plan. */
    val limits: List<PlanLimit> = emptyList(),
)

@Serializable
data class PlanLimit(val categoryId: String, val picked: Boolean, val amount: String)

@Serializable
data class PlanEditInput(val before: PlanForm, val after: PlanForm)

/** The form with what each part of the month would get. */
@Serializable
data class PlanFormView(val form: PlanForm, val fixedCents: Long, val dailyCents: Long?, val weekCents: Long?, val savingCents: Long?, val limitsCents: Long)

/** What the interface asks about the monthly plan, answered by the rules of `:core`. */
class BudgetBook(database: GestorDatabase) {
    private val budgets = BudgetRepository(database.budgetsQueries)
    private val categories = CategoryRepository(database.categoriesQueries)
    private val templates = TemplateRepository(database.templatesQueries)
    private val trips = TripRepository(database.tripsQueries)
    private val analysis = AnalysisRepository(database.analysisQueries, database.analysisInsightsQueries)

    private fun parents() = categories.listActive().associate { it.id to it.parentId }

    private fun planOf(month: YearMonth, today: LocalDate): BudgetMonthPlan = budgets.monthPlan(month, today, templates.listActive(), parents())

    /** The fixed payments made, less what others are still due to give back of them. */
    private fun MonthPlan.fixedPaidCents(open: Boolean) = if (open) commitmentsCents - total.dueCents else paidCommitmentCents + periodicActualCents

    fun month(input: BudgetMonthInput): BudgetMonthView {
        val today = LocalDate.now()
        val month = YearMonth.parse(input.month)
        val open = month >= YearMonth.from(today)
        val shown = planOf(month, today)
        val plan = shown.plan
        val limit = shown.total?.limitAmountCents
        val tripsToCome = if (!open || shown.inclusions.includeTripExpenses) 0L else budgets.tripSpendingIn(month, today, trips.listActive())
        return BudgetMonthView(
            open = open,
            spentCents = plan.total.actualCents,
            dueCents = plan.total.dueCents,
            limitCents = limit,
            limits = limits(shown, month, open),
            rest = shown.rest.run { RestRow(part.actualCents, part.plannedCents, part.dueCents, categories.map { (id, own) -> RestCategory(id, own.actualCents, own.dueCents) }) },
            daily = DailyPart(
                spentCents = plan.ordinaryCents,
                plannedCents = if (open) plan.ordinaryBudgetCents else null,
                weeks = plan.weeks.map { week ->
                    WeekRow(
                        week.first.toString(), week.last.toString(), week.spentCents, week.allowanceCents?.let { week.budgetCents }, week.over,
                        current = today in week.first..week.last, toCome = week.first > today,
                        spending = plan.ordinary.filter { it.net != 0L && LocalDate.parse(it.date) in week.first..week.last }.sortedByDescending { it.date }.map { SpendingRow(it.id, it.date, it.net) },
                    )
                },
            ),
            due = plan.bills.filter { !it.paid && !it.periodic }.sortedBy { it.date }.map { it.toRow() },
            later = plan.bills.filter { !it.paid && it.periodic }.sortedBy { it.date }.map { it.toRow() },
            saving = SavingPart(
                cents = shown.savingCents(open, tripsToCome),
                plannedCents = shown.savingGoalCents(open),
                outsideCents = plan.excludedCents,
                tripsCents = tripsToCome,
            ),
        )
    }

    private fun Bill.toRow() = BillRow(
        id = template.id, name = template.name, payee = template.payee, categoryId = template.categoryId, date = date.toString(),
        cents = ownerCents?.minus(refundCents), approximate = template.amountIsVariable, asideCents = provisionCents,
    )

    /** Those gone over first, then those that take the most. */
    private fun limits(shown: BudgetMonthPlan, month: YearMonth, open: Boolean): List<LimitRow> {
        val monthly = shown.compartments.map {
            val part = shown.plan.compartments.getValue(it.id)
            LimitRow(requireNotNull(it.categoryId), part.actualCents, it.limitAmountCents, yearly = false, part.dueCents, it.id in shown.overlappingBudgetIds)
        }
        // The yearly ones keep no versions, so a month that is over does not know its own.
        val yearly = if (!open) emptyList() else budgets.evaluateAll(month.atDay(1).toString(), month.atEndOfMonth().toString())
            .filter { it.budget.scope == BudgetScope.CATEGORY && it.budget.period == BudgetPeriod.YEARLY }
            .map { LimitRow(requireNotNull(it.budget.categoryId), it.actualCents, it.budget.limitAmountCents, yearly = true) }
        return monthly.sortedWith(compareBy({ it.spentCents <= it.limitCents }, { -it.spentCents })) + yearly.sortedByDescending { it.spentCents }
    }

    private fun BudgetMonthPlan.limited() = compartments.map { it.categoryId }.toSet()

    fun months(): BudgetMonthsView {
        val today = LocalDate.now()
        val now = YearMonth.from(today)
        val first = analysis.recordedSince() ?: now
        val months = (HISTORY_MONTHS downTo 0L).map(now::minusMonths).filter { it >= first || it == now }
        val plans = months.map { planOf(it, today) }
        val current = plans.last()
        val spent = budgets.spendingHistory(now.plusMonths(1), months.size, parents(), current.inclusions)
        fun row(categoryId: String? = null, limit: Long? = null, limitOf: (BudgetMonthPlan) -> Long? = { null }, centsOf: (Int) -> Long): MonthsRow {
            val cells = plans.indices.map { at -> centsOf(at).let { cents -> MonthsCell(cents, limitOf(plans[at])?.let { cents > it } == true) } }
            val over = cells.dropLast(1)
            return MonthsRow(categoryId, cells, if (over.isEmpty()) 0L else over.sumOf { it.cents } / over.size, limit)
        }
        val total = row(limit = current.total?.limitAmountCents, limitOf = { it.total?.limitAmountCents }) { plans[it].plan.total.actualCents }
        return BudgetMonthsView(
            months = months.map { it.toString() },
            averageCents = total.averageCents,
            limitCents = current.total?.limitAmountCents,
            total = total,
            limits = current.compartments.sortedByDescending { it.limitAmountCents }.map { limit ->
                val id = requireNotNull(limit.categoryId)
                row(id, limit.limitAmountCents, { plan -> plan.compartments.firstOrNull { it.categoryId == id }?.limitAmountCents }) { spent.byCategory[id]?.get(it) ?: 0L }
            },
            // A month that had other limits left something else for the rest, so it tells nothing of this one.
            rest = row(limit = current.rest.part.plannedCents, limitOf = { plan -> plan.rest.part.plannedCents.takeIf { plan.limited() == current.limited() } }) { at ->
                val parents = parents()
                val limited = current.limited()
                plans[at].plan.total.actualCents - limited.filter { parents[it] !in limited }.sumOf { spent.byCategory[it]?.get(at) ?: 0L }
            },
            fixed = row(limit = current.plan.run { commitmentsCents + provisionCents }) { plans[it].plan.fixedPaidCents(open = it == plans.lastIndex) },
        )
    }

    /** The plan there is, or a first one that starts from what the last months came to. */
    fun open(): PlanFormView {
        val today = LocalDate.now()
        val shown = planOf(YearMonth.from(today), today)
        val total = shown.total
        val income = shown.expectedIncomeCents
        if (total != null) return viewOf(formOf(shown, income, total.limitAmountCents).copy(id = total.id))
        val spending = budgets.recentSpending(YearMonth.from(today), parents(), shown.inclusions)
        val all = categories.listActive().filter { it.supportsExpense }
        val limited = shown.compartments.mapNotNull { it.categoryId }.toSet()
        // One with a limit of its own, or inside it, has no room for another.
        val free = all.filter { top -> top.parentId == null && top.id !in limited && all.none { it.parentId == top.id && it.id in limited } }
        val usual = free.associateWith { spending.byCategory[it.id] ?: 0L }
        val suggested = usual.filterValues { it >= SUGGESTION_MIN_CENTS }.entries.sortedByDescending { it.value }.take(SUGGESTIONS)
        val limits = suggested.map { (category, cents) -> PlanLimit(category.id, picked = true, formatEuroInput(roundUpToTen(cents))) }
        // The limits count recurring payments too, so they are inside the total and at least fit in it.
        val limit = maxOf(roundUpToTen(spending.ordinaryCents + shown.plan.commitmentsCents + shown.plan.provisionCents), suggested.sumOf { roundUpToTen(it.value) })
        return viewOf(formOf(shown, income, limit).copy(limits = limits))
    }

    private fun formOf(shown: BudgetMonthPlan, income: Long, limit: Long) = PlanForm(
        income = if (income > 0L) formatEuroInput(income) else "",
        limit = if (limit > 0L) formatEuroInput(limit) else "",
        trips = shown.inclusions.includeTripExpenses,
        extraordinary = shown.inclusions.includeExtraordinaryExpenses,
    ).run { copy(target = targetFor(limit)) }

    /** `2.200` is typed for two thousand two hundred, which on its own could be taken for decimals. */
    private fun cents(text: String) = parseEuroCents(if (GROUPED.matches(text.trim())) text.replace(".", "") else text, allowNegative = false)

    private fun PlanForm.targetFor(limit: Long?): String = cents(income)?.let { came -> limit?.let { came - it } }?.takeIf { it >= 0L }?.let(::formatEuroInput).orEmpty()

    fun edit(input: PlanEditInput): PlanFormView {
        val (before, after) = input
        return viewOf(
            if (after.limit != before.limit) after.copy(target = after.targetFor(cents(after.limit)))
            else if (after.income == before.income && after.target == before.target) after
            else cents(after.income)?.let { income -> cents(after.target)?.let { income - it } }?.takeIf { it > 0L }?.let { after.copy(limit = formatEuroInput(it)) } ?: after,
        )
    }

    // ponytail: the recurring payments of trips follow the plan as it is saved, not the switch being changed.
    private fun viewOf(form: PlanForm): PlanFormView {
        val today = LocalDate.now()
        val fixed = planOf(YearMonth.from(today), today).plan.run { commitmentsCents + provisionCents }
        val daily = cents(form.limit)?.minus(fixed)
        return PlanFormView(
            form = form,
            fixedCents = fixed,
            dailyCents = daily,
            weekCents = daily?.takeIf { it > 0L }?.let { it * 7L / today.lengthOfMonth() },
            savingCents = form.savingCents(),
            limitsCents = form.limits.filter { it.picked }.sumOf { cents(it.amount) ?: 0L },
        )
    }

    /** Only when the three figures agree: half of them typed is no goal. */
    private fun PlanForm.savingCents(): Long? {
        val saving = cents(target) ?: return null
        return saving.takeIf { cents(income)?.minus(it) == cents(limit) }
    }

    fun save(form: PlanForm): Outcome {
        val limit = cents(form.limit)?.takeIf { it > 0L } ?: return Outcome(problem = "LIMIT_POSITIVE", field = "AMOUNT")
        // A plan that was not made here keeps no goal it was not given.
        val target = form.savingCents()
        if (target == null && form.target.isNotBlank()) return Outcome(problem = "PLAN_TARGET", field = "TARGET")
        val picked = form.limits.filter { it.picked }.map { it.categoryId to (cents(it.amount)?.takeIf { cents -> cents > 0L } ?: return Outcome(problem = "LIMIT_POSITIVE", field = "LIMITS")) }
        val counted = PlanInclusions(form.trips, form.extraordinary)
        fun draft(scope: BudgetScope, categoryId: String?, cents: Long) = BudgetDraft(
            id = UUID.randomUUID().toString(), categoryId = categoryId, limitAmountCents = cents, alertThresholdPercent = null, scope = scope,
            includeTripExpenses = counted.includeTripExpenses, includeExtraordinaryExpenses = counted.includeExtraordinaryExpenses,
        )
        val was = form.id?.let { requireNotNull(budgets.getActive(it)) { "No such plan." } }
        budgets.createPlan(
            total = draft(BudgetScope.OVERALL_MONTH, null, limit).copy(savingTargetCents = target, alertThresholdPercent = was?.alertThresholdPercent),
            partides = picked.map { (id, cents) -> draft(BudgetScope.CATEGORY, id, cents) },
            createdAt = now(),
        )
        return Outcome()
    }
}

private val GROUPED = Regex("""\d{1,3}(\.\d{3})+""")
private const val HISTORY_MONTHS = 6L
private const val SUGGESTION_MIN_CENTS = 2_000L
private const val SUGGESTIONS = 6

/** A plan reads in round figures. */
private fun roundUpToTen(cents: Long): Long = (cents + 999L) / 1_000L * 1_000L
