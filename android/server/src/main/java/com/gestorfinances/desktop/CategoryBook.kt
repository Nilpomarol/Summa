package com.gestorfinances.desktop

import com.gestorfinances.app.data.db.GestorDatabase
import com.gestorfinances.app.data.repository.ActualRow
import com.gestorfinances.app.data.repository.AnalysisRepository
import com.gestorfinances.app.data.repository.BudgetDraft
import com.gestorfinances.app.data.repository.BudgetPeriod
import com.gestorfinances.app.data.repository.BudgetRepository
import com.gestorfinances.app.data.repository.BudgetScope
import com.gestorfinances.app.data.repository.BudgetSummary
import com.gestorfinances.app.data.repository.CategoryKind
import com.gestorfinances.app.data.repository.CategoryRecord
import com.gestorfinances.app.data.repository.CategoryRepository
import com.gestorfinances.app.data.repository.DefaultPlanInclusions
import com.gestorfinances.app.data.repository.DuplicateActiveBudgetException
import com.gestorfinances.app.data.repository.MovementRepository
import com.gestorfinances.app.data.repository.MovementSummary
import com.gestorfinances.app.data.repository.OverlappingCompartmentException
import com.gestorfinances.app.data.repository.PlanInclusions
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.data.repository.supportsExpense
import com.gestorfinances.app.data.repository.supportsIncome
import com.gestorfinances.app.ui.categories.CategoryArchiving
import com.gestorfinances.app.ui.categories.CategoryFormState
import com.gestorfinances.app.ui.categories.CategorySave
import com.gestorfinances.app.ui.categories.check
import com.gestorfinances.app.ui.categories.edited
import com.gestorfinances.app.ui.categories.newCategoryForm
import com.gestorfinances.app.ui.categories.possibleParents
import com.gestorfinances.app.ui.categories.save
import com.gestorfinances.app.ui.categories.toFormState
import com.gestorfinances.app.ui.common.formatEuroInput
import com.gestorfinances.app.ui.common.parseEuroCents
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlinx.serialization.Serializable

// What crosses to the interface, which mirrors these in desktop/src/data/api.ts.

/** The same categories looked at by what was spent in them and by what came in through them. */
@Serializable
data class CategoriesView(val expense: CategorySection, val income: CategorySection)

/** [total] counts everything, whatever its category or with none. */
@Serializable
data class CategorySection(val total: CategoryFigures, val rows: List<CategoryRow>)

/** The month to look at (`YYYY-MM`), or this one. */
@Serializable
data class CategoriesInput(val month: String? = null)

/** What was spent, or came in, by the month looked at. */
@Serializable
data class CategoryFigures(
    val monthCents: Long,
    /** In the whole of that month's year. */
    val yearCents: Long,
    /** A month of the twelve before, or of those since there is anything. */
    val averageCents: Long,
    /** Each of the last twelve months, oldest first, and this one; or up to the month looked at, when it is before them. */
    val history: List<BalancePoint>,
)

/** What went on in a category, or in none, over the year of [month]; or came in, when [income]. */
@Serializable
data class ConceptsInput(val id: String? = null, val income: Boolean, val month: String)

/** What movements called the same came to; [name] is null for those called nothing. */
@Serializable
data class ConceptRow(val name: String?, val movements: Int, val cents: Long)

/** One with others inside has theirs in its figures too. */
@Serializable
data class CategoryRow(
    /** Null for what has no category, or one that is gone. */
    val id: String?,
    val name: String?,
    val icon: String?,
    val color: String?,
    val parentId: String?,
    val figures: CategoryFigures,
    /** Its part of the year's total. */
    val shareBasisPoints: Long,
    val budget: CategoryBudget?,
)

/** How its limit goes this month, or this year when [yearly]. Only told by this month, whose limits these are. */
@Serializable
data class CategoryBudget(val spentCents: Long, val limitCents: Long, val yearly: Boolean)

/** The category to change, or none for a new one, for [kind] or inside [parentId] if it is said; [color] is for one that has none yet. */
@Serializable
data class CategoryOpenInput(val id: String? = null, val parentId: String? = null, val kind: CategoryKind = CategoryKind.EXPENSE, val color: String)

@Serializable
data class CategoryEditInput(val before: CategoryFormState, val after: CategoryFormState)

/** The form with the categories it can go inside, or null when it cannot go inside any. */
@Serializable
data class CategoryFormView(val form: CategoryFormState, val parentIds: List<String>?)

/** What going takes with it, told before it is confirmed. */
@Serializable
data class CategoryArchiveView(val recurring: Int, val budgets: Int, val inside: Int)

/** The most to spend in a category, each month or each year; [id] is null while it has none. */
@Serializable
data class LimitForm(val id: String? = null, val categoryId: String, val amount: String = "", val yearly: Boolean = false)

/** What the interface asks about categories, answered by the rules of `:core`. [undoing] is the ledger's. */
class CategoryBook(database: GestorDatabase, private val undoing: ArrayDeque<() -> Unit>) {
    private val categories = CategoryRepository(database.categoriesQueries)
    private val budgets = BudgetRepository(database.budgetsQueries)
    private val analysis = AnalysisRepository(database.analysisQueries, database.analysisInsightsQueries)
    private val movements = MovementRepository(database.movementsQueries, database.splitsQueries)
    private val archiving = CategoryArchiving(categories, movements, TemplateRepository(database.templatesQueries), budgets)

    /** What each category, or none, came to over some time, by itself. */
    private class Period(val expense: Map<String?, Long>, val income: Map<String?, Long>)

    private fun List<ActualRow>.period(): Period {
        val rows = groupBy { it.categoryId }
        return Period(rows.mapValues { (_, own) -> own.sumOf { it.expenseCents } }, rows.mapValues { (_, own) -> own.sumOf { it.incomeCents } })
    }

    fun view(input: CategoriesInput = CategoriesInput()): CategoriesView {
        val today = LocalDate.now()
        val now = YearMonth.from(today)
        val shown = input.month?.let(YearMonth::parse) ?: now
        val all = categories.listActive()
        val last = if (shown < now.minusMonths(12)) shown else now
        val before = lastMonths(shown)
        val drawn = lastMonths(last) + last
        val rows = analysis.actualRows()
        val byMonth = rows.groupBy { it.month }
        val months = (before + drawn + shown).distinct().associateWith { byMonth[it].orEmpty().period() }
        val year = rows.filter { it.month.year == shown.year }.period()
        val limits = if (shown == now) budgets.categoryEvaluations(today, all.associate { it.id to it.parentId }) else emptyMap()
        val first = analysis.recordedSince(rows) ?: shown
        val counted = before.filter { it >= first }

        fun section(of: (Period) -> Map<String?, Long>, supports: (CategoryRecord) -> Boolean, limited: Boolean): CategorySection {
            fun figures(sum: (Map<String?, Long>) -> Long): CategoryFigures {
                val yearCents = sum(of(year))
                fun inMonth(month: YearMonth) = sum(of(months.getValue(month)))
                return CategoryFigures(
                    monthCents = inMonth(shown),
                    yearCents = yearCents,
                    averageCents = if (counted.isEmpty()) 0L else counted.sumOf(::inMonth) / counted.size,
                    history = drawn.map { BalancePoint(it.toString(), inMonth(it)) },
                )
            }
            fun sumOf(ids: Set<String?>) = figures { period -> ids.sumOf { period[it] ?: 0L } }
            val total = figures { it.values.sum() }
            fun row(category: CategoryRecord?, figures: CategoryFigures) = CategoryRow(
                id = category?.id, name = category?.name, icon = category?.icon, color = category?.color, parentId = category?.parentId,
                figures = figures,
                shareBasisPoints = if (total.yearCents > 0L) figures.yearCents.coerceAtLeast(0L) * 10_000L / total.yearCents else 0L,
                budget = category?.takeIf { limited }?.let { limits[it.id] }
                    ?.let { CategoryBudget(it.actualCents, it.budget.limitAmountCents, it.budget.period != BudgetPeriod.MONTHLY) },
            )
            // One used otherwise now still shows what it had, so the rows add up to the total.
            fun CategoryFigures.any() = history.any { it.cents != 0L } || yearCents != 0L || monthCents != 0L || averageCents != 0L
            val rows = all.map { category -> row(category, sumOf(all.filter { it.parentId == category.id }.map { it.id }.toSet() + category.id)) to supports(category) }
                .filter { (row, supported) -> supported || row.figures.any() }.map { it.first }
            val none = row(null, sumOf(setOf(null)))
            return CategorySection(total, if (none.figures.any()) rows + none else rows)
        }
        return CategoriesView(
            expense = section({ it.expense }, { it.supportsExpense }, limited = true),
            income = section({ it.income }, { it.supportsIncome }, limited = false),
        )
    }

    /** What the most of it goes on, or comes from, by what its movements are called. */
    fun concepts(input: ConceptsInput): List<ConceptRow> {
        val all = categories.listActive()
        val known = all.map { it.id }.toSet()
        val own = all.filter { it.id == input.id || (input.id != null && it.parentId == input.id) }.map { it.id }.toSet()
        val year = input.month.take(4)
        val actual = analysis.actualByMovement().filter { it.date.startsWith("$year-") }
            .associate { it.movementId to if (input.income) it.incomeCents else it.expenseCents }
        return movements.listActive()
            .filter { if (input.id == null) it.categoryId !in known else it.categoryId in own }
            .mapNotNull { movement -> actual[movement.id]?.let { movement to it } }
            .concepts()
    }

    fun open(input: CategoryOpenInput): CategoryFormView = viewOf(
        input.id?.let { stored(it).toFormState().run { copy(colorHex = colorHex ?: input.color) } }
            ?: newCategoryForm(categories.listActive(), input.color, input.kind, input.parentId?.let(::stored)),
    )

    fun edit(input: CategoryEditInput): CategoryFormView = viewOf(input.before.edited(input.after))

    private fun viewOf(form: CategoryFormState) = CategoryFormView(form, form.possibleParents(categories.listActive())?.map { it.id })

    fun save(form: CategoryFormState): Outcome = when (val save = form.check(categories.listActive())) {
        is CategorySave.Invalid -> Outcome(problem = save.problem.name, field = save.field.name)
        is CategorySave.Ready -> Outcome().also { categories.save(form, save.draft, now()) }
    }

    fun archiveCandidate(id: String): CategoryArchiveView =
        archiving.candidate(stored(id)).let { CategoryArchiveView(it.activeTemplateCount, it.budgetCount, it.childCount) }

    fun archive(id: String) {
        val gone = archiving.archive(stored(id))
        undoing.addLast { archiving.undo(gone) }
    }

    /** The monthly one goes first, as in the list. */
    fun openLimit(categoryId: String): LimitForm = budgets.listActive()
        .filter { it.scope == BudgetScope.CATEGORY && it.categoryId == categoryId }
        .minByOrNull { it.period != BudgetPeriod.MONTHLY }
        ?.let { LimitForm(it.id, categoryId, formatEuroInput(it.limitAmountCents), it.period == BudgetPeriod.YEARLY) }
        ?: LimitForm(categoryId = stored(categoryId).id)

    fun saveLimit(form: LimitForm): Outcome {
        val cents = parseEuroCents(form.amount, allowNegative = false)?.takeIf { it > 0L } ?: return Outcome(problem = "LIMIT_POSITIVE", field = "AMOUNT")
        val was = form.id?.let { requireNotNull(budgets.getActive(it)) { "No such limit." } }
        val draft = draftOf(form, cents, was)
        return try {
            if (was == null) budgets.create(draft, now()) else budgets.update(draft, now())
            Outcome()
        } catch (_: DuplicateActiveBudgetException) {
            Outcome(problem = "LIMIT_DUPLICATE")
        } catch (_: OverlappingCompartmentException) {
            Outcome(problem = "LIMIT_OVERLAP")
        }
    }

    /** A monthly one counts what the monthly plan does and a yearly one everything, unless it was set otherwise. */
    private fun draftOf(form: LimitForm, cents: Long, was: BudgetSummary?): BudgetDraft {
        val counted = when {
            was != null && (was.period == BudgetPeriod.YEARLY) == form.yearly -> PlanInclusions(was.includeTripExpenses, was.includeExtraordinaryExpenses)
            form.yearly -> PlanInclusions(includeTripExpenses = true, includeExtraordinaryExpenses = true)
            else -> budgets.listActive().firstOrNull { it.scope == BudgetScope.OVERALL_MONTH }
                ?.let { PlanInclusions(it.includeTripExpenses, it.includeExtraordinaryExpenses) } ?: DefaultPlanInclusions
        }
        return BudgetDraft(
            id = was?.id ?: UUID.randomUUID().toString(),
            categoryId = stored(form.categoryId).id,
            limitAmountCents = cents,
            alertThresholdPercent = was?.alertThresholdPercent,
            period = if (form.yearly) BudgetPeriod.YEARLY else BudgetPeriod.MONTHLY,
            includeTripExpenses = counted.includeTripExpenses,
            includeExtraordinaryExpenses = counted.includeExtraordinaryExpenses,
        )
    }

    fun removeLimit(id: String) {
        val at = now()
        budgets.archive(id, at)
        undoing.addLast { budgets.restore(id, deletedAt = at, restoredAt = now()) }
    }

    private fun stored(id: String): CategoryRecord = requireNotNull(categories.getActive(id)) { "No such category." }
}

private const val TOP_CONCEPTS = 6

/** What the most of some movements went on, or came from, by what they are called; each with what it came to. */
internal fun List<Pair<MovementSummary, Long>>.concepts(): List<ConceptRow> = filter { it.second != 0L }
    .map { (movement, cents) -> Triple((movement.name ?: movement.payee)?.trim()?.ifEmpty { null }, movement.date, cents) }
    .groupBy { (name) -> name?.lowercase() }.values
    .map { same -> ConceptRow(same.maxBy { it.second }.first, same.size, same.sumOf { it.third }) }
    .sortedByDescending { it.cents }.take(TOP_CONCEPTS)
