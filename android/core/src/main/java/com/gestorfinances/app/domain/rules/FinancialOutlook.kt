package com.gestorfinances.app.domain.rules

import com.gestorfinances.app.data.repository.*
import java.time.LocalDate
import java.time.YearMonth

/** Something that will move an account: a date of the recurring [templateId], or the already recorded [movementId]. */
data class CashItem(
    val date: LocalDate, val label: String?, val cents: Long?, val estimated: Boolean,
    val templateId: String? = null, val movementId: String? = null,
)

data class Projection(
    val id: String, val name: String, val shared: Boolean, val opening: Long, val threshold: Long,
    val breach: LocalDate?, val minimum: Long, val minimumDate: LocalDate,
    val payments: List<CashItem>, val uncertainOrder: Boolean,
) {
    val shortfall get() = (threshold - minimum).coerceAtLeast(0)

    /** It falls short, or a payment of unknown amount means nobody can tell. */
    val needsAttention get() = breach != null || payments.any { it.cents == null }
}

enum class SpendingIssue { FIT, PACE, EXHAUSTED }

data class PaceObservation(val first: LocalDate, val last: LocalDate)

data class Outlook(
    val month: BudgetMonthPlan,
    val accounts: List<Projection>,
    val issue: SpendingIssue?,
    val observation: PaceObservation?,
    val review: BudgetMonthPlan?,
)

fun spendingIssue(today: LocalDate, budget: Long?, left: Long?, previous: PaceObservation?): Pair<SpendingIssue?, PaceObservation?> {
    if (budget == null || left == null) return null to null
    if (budget <= 0) return SpendingIssue.FIT to null
    if (left <= 0) return SpendingIssue.EXHAUSTED to null
    val days = today.lengthOfMonth()
    if (today.dayOfMonth < 8 || left.toBigInteger() * (2 * days).toBigInteger() >=
        budget.toBigInteger() * (days - today.dayOfMonth + 1).toBigInteger()) return null to null
    val first = previous?.takeIf { it.last in today.minusDays(1)..today && YearMonth.from(it.first) == YearMonth.from(today) }?.first ?: today
    return SpendingIssue.PACE.takeIf { first < today } to PaceObservation(first, today)
}

fun BudgetRepository.outlook(
    today: LocalDate, templates: TemplateRepository, categories: CategoryRepository, previous: PaceObservation?,
): Outlook = queries.transactionWithResult {
    val items = templates.listActive()
    val parents = categories.listActive().associate { it.id to it.parentId }
    val month = YearMonth.from(today)
    val current = monthPlan(month, today, items, parents)
    val plan = current.plan
    val (issue, observation) = spendingIssue(today, plan.ordinaryBudgetCents, plan.monthLeftCents, previous)
    val review = if (today.dayOfMonth <= 7) monthPlan(month.minusMonths(1), today, items, parents) else null
    Outlook(current, projections(today, items), issue, observation, review)
}

/** Where what is recorded and what is expected takes each account in the next [days]; warnings look only as far as the default. */
fun BudgetRepository.projections(today: LocalDate, templates: List<TemplateSummary>, days: Long = 14): List<Projection> {
    val end = today.plusDays(days)
    val flows = mutableMapOf<String, MutableList<CashItem>>()
    fun add(id: String?, item: CashItem) {
        if (id != null) flows.getOrPut(id) { mutableListOf() }.add(item)
    }
    queries.cashEntries(today.toString(), end.toString()).executeAsList().forEach {
        add(it.account_id, CashItem(LocalDate.parse(it.date), it.name, it.delta_cents, false, movementId = it.movement_id))
    }
    for (t in templates.filter { it.status == TemplateStatus.ACTIVE }) {
        if (t.type == MovementType.EXPENSE && t.splitConfig?.payer?.let { it != "user" } == true) continue
        val amount = if (t.type == MovementType.INCOME) t.amountCents else t.expectedAmountCents
        val incoming = t.type == MovementType.INCOME || t.settlementDirection == SettlementDirection.PERSON_TO_USER
        for (date in t.datesThrough(end)) {
            val item = CashItem(maxOf(today, date), t.name ?: t.payee ?: t.categoryName,
                if (incoming) amount else amount?.unaryMinus(), t.amountIsVariable, templateId = t.id)
            add(t.accountId, item)
            if (t.type == MovementType.TRANSFER) add(t.destAccountId, item.copy(cents = amount))
        }
    }
    return queries.cashOpening(today.toString()).executeAsList().map { account ->
        val payments = flows[account.id].orEmpty().sortedWith(compareBy({ it.date }, { it.cents ?: 0L }))
        val threshold = account.low_balance_threshold_cents ?: 0L
        var balance = account.opening
        var minimum = balance
        var minimumDate = today
        var breach = today.takeIf { balance < threshold }
        for (item in payments) {
            balance += item.cents ?: continue
            if (balance < threshold && breach == null) breach = item.date
            if (balance < minimum) {
                minimum = balance
                minimumDate = item.date
            }
        }
        Projection(account.id, account.name, account.ownership_kind == "shared", account.opening, threshold, breach, minimum,
            minimumDate, payments, payments.any { it.date == breach && (it.cents ?: 0) > 0 })
    }
}
