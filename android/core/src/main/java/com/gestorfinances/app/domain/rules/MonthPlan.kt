package com.gestorfinances.app.domain.rules

import com.gestorfinances.app.data.db.PlanDetails
import com.gestorfinances.app.data.repository.*
import java.time.LocalDate
import java.time.YearMonth

data class PlanPart(val plannedCents: Long?, val actualCents: Long, val dueCents: Long = 0) {
    val remainingCents get() = plannedCents?.minus(actualCents)
    val status get() = plannedCents?.let { if (actualCents > it) PlanStatus.OVER else PlanStatus.ON_TRACK }
}

enum class PlanStatus { ON_TRACK, OVER }

data class Bill(
    val template: TemplateSummary,
    val date: LocalDate,
    val ownerCents: Long?,
    val refundCents: Long,
    val provisionCents: Long?,
    val paid: Boolean,
    /** Paid less often than monthly, so the plan spreads it over the months between. */
    val periodic: Boolean = false,
)

data class MonthPlan(
    val total: PlanPart,
    /** All a category's limit counts, its recurring payments too: those made, and what is still due. */
    val compartments: Map<String, PlanPart>,
    val paidCommitmentCents: Long,
    val periodicActualCents: Long,
    val ordinaryCents: Long,
    val excludedCents: Long,
    val commitmentsCents: Long,
    val provisionCents: Long,
    val weekLeftCents: Long?,
    val bills: List<Bill>,
    val regularIncomeCents: Long,
    val actualIncomeCents: Long,
    val weeks: List<PlanWeek> = emptyList(),
    /** What [ordinaryCents] and the weeks are made of. */
    val ordinary: List<PlanDetails> = emptyList(),
    /** The whole of [total] by category, its recurring payments too; under null, what has none. */
    val categories: Map<String?, PlanPart> = emptyMap(),
) {
    val allActualCents get() = total.actualCents + excludedCents
    val realisedSavingCents get() = actualIncomeCents - allActualCents
    val ordinaryBudgetCents get() = total.plannedCents?.minus(commitmentsCents)?.minus(provisionCents)
    val monthLeftCents get() = ordinaryBudgetCents?.minus(ordinaryCents)

    /** The week [today] falls in, when the plan gives it an allowance. */
    fun weekOn(today: LocalDate): PlanWeek? = weeks.firstOrNull { today in it.first..it.last && it.allowanceCents != null }
}

/**
 * One week of a month, cut at the month's ends. [allowanceCents] is what it had, or will have, for
 * ordinary spending; null when the month has no limit or is closed.
 */
data class PlanWeek(val first: LocalDate, val last: LocalDate, val allowanceCents: Long?, val spentCents: Long) {
    val over get() = allowanceCents != null && spentCents > allowanceCents

    /** The allowance as shown: weeks after an overspent month have none, not a negative one. */
    val budgetCents get() = (allowanceCents ?: 0L).coerceAtLeast(0L)
}

/**
 * The month's weeks. Each opens with what the weeks before it left of [budget], shared evenly over
 * the days still to come. A week still running or ahead counts as using its whole allowance, so the
 * ones after it show what they get if the plan is kept.
 */
fun planWeeks(month: YearMonth, today: LocalDate, budget: Long?, spending: List<Pair<LocalDate, Long>>): List<PlanWeek> {
    var opening = budget
    return generateSequence(month.atDay(1)) { it.plusDays(8L - it.dayOfWeek.value) }
        .takeWhile { it <= month.atEndOfMonth() }
        .map { first ->
            val last = minOf(month.atEndOfMonth(), first.plusDays(7L - first.dayOfWeek.value))
            val days = month.lengthOfMonth() - first.dayOfMonth + 1
            val length = last.dayOfMonth - first.dayOfMonth + 1
            // Truncate toward zero without overflowing the opening balance. The final week gets it all.
            val allowance = opening?.let { it / days * length + it % days * length / days }
            val spent = spending.sumOf { (day, amount) -> if (day in first..last) amount else 0L }
            opening = opening?.minus(if (last < today) spent else maxOf(spent, allowance ?: 0L))
            PlanWeek(first, last, allowance, spent)
        }.toList()
}

fun weekLeft(today: LocalDate, budget: Long, spending: List<Pair<LocalDate, Long>>): Long =
    planWeeks(YearMonth.from(today), today, budget, spending).first { today <= it.last }
        .let { requireNotNull(it.allowanceCents) - it.spentCents }

internal fun TemplateSummary.datesThrough(end: LocalDate): List<LocalDate> =
    RecurringAdvancer.advance(toRecurrenceRule(), LocalDate.parse(nextDueDate), end).dueDates

// A regular income estimate covers a whole calendar month even after some paydays
// have advanced the cursor. Ledger income and outstanding cash use their own dates.
internal fun TemplateSummary.regularIncomeIn(month: YearMonth): Long {
    val amount = amountCents ?: return 0L
    val cursor = LocalDate.parse(nextDueDate)
    val days = when (frequency) {
        RecurrenceFrequency.WEEKLY -> 7L
        RecurrenceFrequency.FORTNIGHTLY -> 14L
        RecurrenceFrequency.CUSTOM -> when (customUnit) {
            CustomRecurrenceUnit.DAYS -> intervalCount
            CustomRecurrenceUnit.WEEKS -> intervalCount?.times(7)
            else -> null
        }
        else -> null
    }
    val count = if (days != null) {
        val start = month.atDay(1)
        val offset = Math.floorMod(cursor.toEpochDay() - start.toEpochDay(), days)
        if (offset >= month.lengthOfMonth()) 0 else
            RecurringAdvancer.advance(toRecurrenceRule(), start.plusDays(offset), month.atEndOfMonth()).dueDates.size
    } else {
        val interval = when (frequency) {
            RecurrenceFrequency.YEARLY -> 12L
            RecurrenceFrequency.CUSTOM -> (intervalCount ?: 1L) * if (customUnit == CustomRecurrenceUnit.YEARS) 12 else 1
            else -> 1L
        }
        if (month.until(YearMonth.from(cursor), java.time.temporal.ChronoUnit.MONTHS) % interval == 0L) 1 else 0
    }
    return userOccurrenceAmountCents(amount) * count
}

// Four weeks and up to 30 days are commitments. Longer day-based schedules use
// the number of dates in the selected calendar year, including dates before the cursor.
internal fun TemplateSummary.provision(month: YearMonth, net: Long): Long? {
    val count = intervalCount ?: 1L
    val months = when (frequency) {
        RecurrenceFrequency.YEARLY -> 12L
        RecurrenceFrequency.CUSTOM -> when (customUnit) {
            CustomRecurrenceUnit.MONTHS -> count
            CustomRecurrenceUnit.YEARS -> count * 12
            else -> {
                val days = if (customUnit == CustomRecurrenceUnit.WEEKS) count * 7 else count
                if (days <= 30) return null
                val start = LocalDate.of(month.year, 1, 1)
                val first = start.plusDays(Math.floorMod(LocalDate.parse(nextDueDate).toEpochDay() - start.toEpochDay(), days))
                val dates = RecurringAdvancer.advance(toRecurrenceRule(), first, start.plusYears(1).minusDays(1)).dueDates
                return allocate(net * dates.size, 12, month.monthValue - 1L)
            }
        }
        else -> return null
    }
    if (months <= 1) return null
    return allocate(net, months, month.year * 12L + month.monthValue - 1)
}

private fun allocate(cents: Long, months: Long, index: Long) =
    cents / months + if (Math.floorMod(index, months) < cents % months) 1 else 0

internal fun buildMonthPlan(
    month: YearMonth, today: LocalDate, limit: Long?, inclusions: PlanInclusions,
    watches: List<BudgetSummary>, parents: Map<String, String?>, rows: List<PlanDetails>,
    templates: List<TemplateSummary>, actualIncome: Long,
): MonthPlan {
    val closed = month < YearMonth.from(today)
    val byId = templates.associateBy { it.id }
    val ordinary = mutableListOf<PlanDetails>()
    val counted = mutableListOf<PlanDetails>()
    val dueByCategory = mutableMapOf<String?, Long>()
    val bills = mutableListOf<Bill>()
    var excluded = 0L
    var paid = 0L
    var periodic = 0L
    var pending = 0L
    var due = 0L
    var regular = 0L
    for (row in rows) {
        val date = LocalDate.parse(row.date)
        val current = YearMonth.from(date) == month
        val template = byId[row.template_id]
        val excludedRow = (!inclusions.includeTripExpenses && row.trip_id != null) ||
            (!inclusions.includeExtraordinaryExpenses && row.is_one_time != 0L)
        if (current && !excludedRow) counted += row
        if (row.template_id == null || excludedRow) {
            if (current) {
                if (excludedRow) excluded += row.net else ordinary += row
            }
            continue
        }
        // Category details can request actuals without loading schedules.
        if (template == null) {
            if (current) paid += row.net
            continue
        }
        val credit = if (!closed && row.entries == 1L && today < date.plusDays(30))
            minOf(template.expectedRefundCents ?: 0L, row.net) else 0L
        val spread = template.provision(month, 0) != null
        if (current || credit > 0) bills += Bill(template, date, row.net, credit, null, true, spread)
        if (!current) continue
        if (spread) periodic += row.net else {
            paid += row.net
            pending += credit
        }
    }
    if (!closed) for (template in templates.filter { it.status == TemplateStatus.ACTIVE }) {
        if (template.type == MovementType.INCOME) {
            regular += template.regularIncomeIn(month)
            continue
        }
        if (template.type != MovementType.EXPENSE || (!inclusions.includeTripExpenses && template.tripId != null)) continue
        val owner = template.expectedAmountCents?.let(template::userOccurrenceAmountCents)
        val credit = minOf(owner ?: 0L, template.expectedRefundCents ?: 0L)
        val net = (owner ?: 0L) - credit
        val provision = template.provision(month, net)
        if (provision != null) {
            bills += Bill(template, LocalDate.parse(template.nextDueDate), owner, credit, provision, false, true)
        } else for (date in template.datesThrough(month.atEndOfMonth())) {
            if (month != YearMonth.from(today) && date < month.atDay(1)) continue
            bills += Bill(template, date, owner, credit, null, false)
            due += net
            dueByCategory.merge(template.categoryId, net, Long::plus)
        }
    }
    val provision = bills.sumOf { it.provisionCents ?: 0L }
    val commitments = paid + due - pending
    val spent = ordinary.sumOf { it.net }
    // A closed month no longer knows what was set aside for its periodic bills, so its weeks have no allowance.
    val weeks = planWeeks(month, today, limit?.takeIf { !closed }?.let { it - commitments - provision },
        ordinary.map { LocalDate.parse(it.date) to it.net })
    val week = weeks.takeIf { month == YearMonth.from(today) }?.first { today <= it.last }
        ?.let { it.allowanceCents?.minus(it.spentCents) }
    val parts = watches.associate { watch ->
        fun inside(id: String?) = id == watch.categoryId || parents[id] == watch.categoryId
        watch.id to PlanPart(watch.limitAmountCents, counted.sumOf { if (inside(it.category_id)) it.net else 0L },
            dueByCategory.entries.sumOf { (id, cents) -> if (inside(id)) cents else 0L })
    }
    val categories = (counted.map { it.category_id } + dueByCategory.keys).distinct().associateWith { id ->
        PlanPart(null, counted.sumOf { if (it.category_id == id) it.net else 0L }, dueByCategory[id] ?: 0L)
    }
    return MonthPlan(PlanPart(limit, paid + periodic + spent, due), parts, paid, periodic, spent,
        excluded, commitments, provision, week, bills, regular, actualIncome, weeks, ordinary, categories)
}

/**
 * The part of what a trip's budget has left ([remainingCents]) that falls in [month]: spread evenly
 * over the trip's days still to come, today included, by how many of those are in the month. A
 * trip without an end date lasts its one day; one already over has nothing left to come.
 */
fun tripBudgetLeftIn(month: YearMonth, today: LocalDate, remainingCents: Long, start: LocalDate, end: LocalDate?): Long {
    val last = end?.takeIf { !it.isBefore(start) } ?: start
    val first = maxOf(start, today)
    if (remainingCents <= 0L || last.isBefore(first)) return 0L
    val inMonthFrom = maxOf(first, month.atDay(1))
    val inMonthTo = minOf(last, month.atEndOfMonth())
    if (inMonthTo.isBefore(inMonthFrom)) return 0L
    val daysToCome = last.toEpochDay() - first.toEpochDay() + 1
    val daysInMonth = inMonthTo.toEpochDay() - inMonthFrom.toEpochDay() + 1
    return remainingCents * daysInMonth / daysToCome
}
