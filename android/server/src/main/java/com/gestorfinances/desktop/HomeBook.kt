package com.gestorfinances.desktop

import com.gestorfinances.app.data.db.GestorDatabase
import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.AnalysisBucket
import com.gestorfinances.app.data.repository.AnalysisRepository
import com.gestorfinances.app.data.repository.BudgetRepository
import com.gestorfinances.app.data.repository.CategoryRepository
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.domain.rules.Outlook
import com.gestorfinances.app.domain.rules.PlanStatus
import com.gestorfinances.app.domain.rules.Projection
import com.gestorfinances.app.domain.rules.SpendingIssue
import com.gestorfinances.app.domain.rules.outlook
import com.gestorfinances.app.domain.rules.projections
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.serialization.Serializable

// What crosses to the interface, which mirrors these in desktop/src/data/api.ts.

/** The account to lead with; the default one while none was picked, or that one is gone. */
@Serializable
data class HomeInput(val accountId: String? = null)

/** What only Inici tells; the rest of it is asked where its own page asks. */
@Serializable
data class HomeView(val account: AccountAhead?, val warnings: List<Warning>)

/** Where an account comes from and where what is already known takes it. */
@Serializable
data class AccountAhead(
    val id: String,
    /** What is in it today, without what is recorded for later. */
    val balanceCents: Long,
    /** What each of the last days ended with, today at the end. */
    val past: List<Long>,
    /** How many days [ahead] looks. */
    val days: Int,
    val ahead: List<AheadItem>,
    /** The next money to come in; the most of it when there is some more than once. */
    val income: AheadItem?,
    /** The least there will be before [income], or in all those days without one; null when nothing takes it lower. */
    val lowest: Lowest?,
)

@Serializable
data class Lowest(val cents: Long, val date: String)

/** Something expected, of the recurring [templateId], or already recorded for that day, the movement [movementId]. */
@Serializable
data class AheadItem(
    val date: String,
    val name: String?,
    /** Null while nobody knows how much. */
    val cents: Long?,
    val approximate: Boolean,
    /** What it leaves in the account. */
    val leftCents: Long,
    val templateId: String?,
    val movementId: String?,
)

/** Something to look at, told until it passes or it is put away by its [key]. */
@Serializable
data class Warning(
    val key: String,
    /** SHORT, UNKNOWN, LIMIT, FIT, PACE, REVIEW or BACKUP. */
    val kind: String,
    /** The account or the category it is about. */
    val id: String? = null,
    /** What is missing, what was spent over the limit, or what last month kept. */
    val cents: Long = 0,
    val date: String? = null,
    /** An income that same day may come in time. */
    val uncertain: Boolean = false,
)

class HomeBook(database: GestorDatabase) {
    private val accounts = AccountRepository(database.accountsQueries, database.sharedAccountsQueries)
    private val analysis = AnalysisRepository(database.analysisQueries, database.analysisInsightsQueries)
    private val budgets = BudgetRepository(database.budgetsQueries)
    private val categories = CategoryRepository(database.categoriesQueries)
    private val templates = TemplateRepository(database.templatesQueries)

    fun view(input: HomeInput, settings: SettingsBook, today: LocalDate = LocalDate.now()): HomeView {
        val all = accounts.listActive()
        val led = all.firstOrNull { it.id == input.accountId } ?: all.firstOrNull { it.isDefault } ?: all.firstOrNull()
        val outlook = budgets.outlook(today, templates, categories, settings.pace)
        settings.pace = outlook.observation
        return HomeView(
            account = led?.let { account -> ahead(budgets.projections(today, templates.listActive(), DAYS).single { it.id == account.id }, today) },
            warnings = warnings(outlook, YearMonth.from(today)) + listOfNotNull(settings.view().takeIf { it.backupDue || it.backupFailed }?.let { Warning("backup", "BACKUP", date = it.lastBackupAt) }),
        )
    }

    private fun ahead(projection: Projection, today: LocalDate): AccountAhead {
        val moved = analysis.accountFlowOverTime(today.minusDays(DAYS).toString(), today.plusDays(1).toString(), AnalysisBucket.DAY, projection.id)
            .associate { it.bucket to it.deltaCents }
        // Back from today, each day ended with what the next one had less what it moved.
        val past = (0 until DAYS).runningFold(projection.opening) { balance, back -> balance - (moved[today.minusDays(back).toString()] ?: 0L) }.reversed()
        var left = projection.opening
        val items = projection.payments.map { item ->
            left += item.cents ?: 0L
            AheadItem(item.date.toString(), item.label, item.cents, item.estimated, left, item.templateId, item.movementId)
        }
        val income = items.filter { (it.cents ?: 0L) > 0L }.maxByOrNull { it.cents!! }
        val lowest = (if (income == null) items else items.takeWhile { it !== income }).minByOrNull { it.leftCents }?.takeIf { it.leftCents < projection.opening }
        return AccountAhead(projection.id, projection.opening, past, DAYS.toInt(), items, income, lowest?.let { Lowest(it.leftCents, it.date) })
    }

    /** The phone's own (ui/budgets/OutlookCard.kt). A limit spent whole needs none: the figures already say it. */
    private fun warnings(outlook: Outlook, month: YearMonth): List<Warning> {
        val plan = outlook.month
        return buildList {
            outlook.accounts.filter { it.needsAttention }.forEach {
                add(
                    if (it.breach == null) Warning("account:${it.id}:unknown", "UNKNOWN", it.id)
                    else Warning("account:${it.id}:risk", "SHORT", it.id, it.shortfall, it.breach.toString(), it.uncertainOrder),
                )
            }
            outlook.issue?.takeIf { it != SpendingIssue.EXHAUSTED }?.let { add(Warning("issue:${it.name}:$month", it.name)) }
            plan.compartments.map { it to plan.plan.compartments.getValue(it.id) }.filter { (_, part) -> part.status == PlanStatus.OVER }
                .map { (limit, part) -> Warning("limit:${limit.categoryId}:$month", "LIMIT", limit.categoryId, part.actualCents - limit.limitAmountCents) }
                .sortedByDescending { it.cents }.take(MOST_LIMITS).let(::addAll)
            outlook.review?.takeIf { it.plan.allActualCents != 0L || it.plan.actualIncomeCents != 0L }
                ?.let { add(Warning("review:$month", "REVIEW", cents = it.plan.realisedSavingCents, date = month.minusMonths(1).atDay(1).toString())) }
        }
    }

    private companion object {
        const val DAYS = 30L
        const val MOST_LIMITS = 3
    }
}
