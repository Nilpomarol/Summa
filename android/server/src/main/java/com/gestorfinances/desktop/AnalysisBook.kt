package com.gestorfinances.desktop

import com.gestorfinances.app.data.db.GestorDatabase
import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.ActualKind
import com.gestorfinances.app.data.repository.ActualRow
import com.gestorfinances.app.data.repository.AnalysisRepository
import com.gestorfinances.app.data.repository.CategoryRepository
import com.gestorfinances.app.data.repository.MovementRepository
import com.gestorfinances.app.data.repository.TripRepository
import com.gestorfinances.app.data.repository.TripType
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlinx.serialization.Serializable

// What crosses to the interface, which mirrors these in desktop/src/data/api.ts.

/** A month (`YYYY-MM`) or a year (`YYYY`), against another one or, for a month, [AVERAGE]; all of it, or what went through one account. */
@Serializable
data class AnalysisInput(val period: String, val compare: String? = null, val accountId: String? = null)

@Serializable
data class AnalysisView(
    /** The first month there is anything in. */
    val firstMonth: String,
    /** The period is not over, so what it is compared with is counted up to the same day. */
    val running: Boolean,
    val spentCents: Long,
    val incomeCents: Long,
    /** Of all that was spent, when it is looked at by one account. */
    val shareBasisPoints: Long,
    /** Null when there is nothing then to compare with. */
    val before: AnalysisBefore?,
    /** The months drawn: the year's, or twelve with the one looked at. */
    val months: List<AnalysisMonth>,
    /** What was spent in a month of the twelve before, or of those since there is anything; of a year's own months, when it is one. */
    val averageCents: Long,
    val kinds: List<AnalysisKind>,
    val flows: List<AnalysisFlow>,
    /** By category, those inside another in it, and by trip, the biggest first. */
    val rows: List<AnalysisRow>,
    val income: List<AnalysisRow>,
    val pace: AnalysisPace,
    /** The biggest expenses that are not recurring payments, and what part of it all they are together. */
    val biggest: List<MovementCents>,
    val biggestBasisPoints: Long,
    val recurring: List<RecurringCents>,
    /** What goes in ordinary spending on each day of the week, from Monday, over the months drawn. */
    val weekdays: List<Long>,
    /** At the end of the period, and since it started. */
    val worthCents: Long,
    val worthChangeCents: Long,
    val accounts: List<AccountCents>,
    /** Added up month by month from January, up to the period's last one, and in the whole of the year before if there is anything. */
    val yearSaved: List<Long>,
    val yearSavedBefore: List<Long>?,
)

/** The average of [months] of them when it is of more than one. */
@Serializable
data class AnalysisBefore(val months: Int, val spentCents: Long, val incomeCents: Long)

@Serializable
data class AnalysisMonth(
    val month: String,
    val spentCents: Long,
    val incomeCents: Long,
    val savedCents: Long,
    /** Of what came in; null when nothing did. */
    val savedBasisPoints: Long?,
    /** At its end. */
    val worthCents: Long,
    /** Spent in the same month of the year compared with. */
    val beforeCents: Long?,
)

/** [months] are what it came to in each of the ones drawn. */
@Serializable
data class AnalysisKind(val kind: ActualKind, val cents: Long, val beforeCents: Long?, val averageCents: Long, val months: List<Long>)

/** What of a kind went on a row, by its [key]; less than nothing when more came back than went out. */
@Serializable
data class AnalysisFlow(val kind: ActualKind, val key: String, val cents: Long)

/** A category or a trip, or what has neither. */
@Serializable
data class AnalysisRow(
    val key: String,
    val categoryId: String?,
    val tripId: String?,
    /** What stands for its icon when it has none. */
    val tripType: TripType?,
    val name: String?,
    val icon: String?,
    val color: String?,
    val cents: Long,
    val shareBasisPoints: Long,
    val beforeCents: Long?,
    val averageCents: Long,
    val months: List<Long>,
    val concepts: List<ConceptRow>,
    /** The categories inside it, and what was recorded in itself if there is any of theirs; empty when nothing parts it. */
    val inside: List<AnalysisRow> = emptyList(),
)

/** What was spent up to each day of a month, or each month of a year, as far as it has gone; [before] goes to the end. */
@Serializable
data class AnalysisPace(val steps: Int, val now: List<Long>, val before: List<Long>?)

@Serializable
data class MovementCents(val id: String, val cents: Long)

/** What was paid of a recurring item, by the last of its payments. */
@Serializable
data class RecurringCents(val templateId: String, val movementId: String, val cents: Long)

@Serializable
data class AccountCents(val id: String, val cents: Long)

/** What a figure of the page is made of: a row's, by its [key], or everything. */
@Serializable
data class AnalysisMovementsInput(val period: String, val accountId: String? = null, val key: String? = null, val income: Boolean = false)

/** What the interface asks about a period, all of it added up from the canonical rows. */
class AnalysisBook(database: GestorDatabase) {
    private val analysis = AnalysisRepository(database.analysisQueries, database.analysisInsightsQueries)
    private val categories = CategoryRepository(database.categoriesQueries)
    private val trips = TripRepository(database.tripsQueries)
    private val accounts = AccountRepository(database.accountsQueries, database.sharedAccountsQueries)
    private val movements = MovementRepository(database.movementsQueries, database.splitsQueries)

    fun view(input: AnalysisInput): AnalysisView {
        val today = LocalDate.now()
        val now = YearMonth.from(today)
        val activity = analysis.activityMonths().toSet()
        val everywhere = analysis.actualRows()
        val first = analysis.recordedSince(everywhere) ?: now
        val all = if (input.accountId == null) everywhere else analysis.actualRows(input.accountId)
        val byMonth = all.groupBy { it.month }
        fun rowsOf(months: List<YearMonth>) = months.flatMap { byMonth[it].orEmpty() }

        val yearly = input.period.length == YEAR
        val shown = monthsOf(input.period, now, activity)
        val running = now in shown
        val period = rowsOf(shown)
        val drawn = if (yearly) shown else drawnAround(shown.single(), first, now)
        val measured = when {
            yearly -> shown.filter { it < now }.ifEmpty { shown }
            else -> lastMonths(shown.single())
        }.filter { it >= first }

        // Each whole; and up to today's day, when the period is not over.
        val against = comparedWith(input, shown, activity, first)
        val cut = against?.map { months ->
            val last = if (!running) null else if (yearly) months.first().withMonth(now.monthValue) else months.last()
            rowsOf(months).filter { last == null || it.month < last || (it.month == last && it.day <= today.dayOfMonth) }
        }
        fun List<List<ActualRow>>.average(of: (ActualRow) -> Long) = sumOf { it.sumOf(of) } / size
        fun averageOf(rows: Map<YearMonth, List<ActualRow>>, of: (ActualRow) -> Long) =
            if (measured.isEmpty()) 0L else measured.sumOf { month -> rows[month].orEmpty().sumOf(of) } / measured.size

        val spent = period.sumOf { it.expenseCents }
        val income = period.sumOf { it.incomeCents }
        val known = categories.listActive().associateBy { it.id }
        val travels = trips.listActive().associateBy { it.id }
        val recorded = movements.listActive().associateBy { it.id }
        val parents = known.mapValues { it.value.parentId }

        // One without a key is left out.
        fun rows(cents: (ActualRow) -> Long, keyOf: (ActualRow) -> String?): List<AnalysisRow> {
            fun List<ActualRow>.byKey() = filter { cents(it) != 0L && keyOf(it) != null }.groupBy { keyOf(it)!! }
            val counted = all.byKey()
            val shownNow = period.byKey()
            val then = cut?.map { it.byKey() }
            val whole = period.sumOf(cents)
            return counted.map { (key, own) ->
                val ownMonths = own.groupBy { it.month }
                val here = shownNow[key].orEmpty()
                val trip = key.idAfter(TRIP)?.let(travels::get)
                val category = (key.idAfter(CATEGORY) ?: key.idAfter(INSIDE))?.let(known::get)
                AnalysisRow(
                    key = key, categoryId = category?.id, tripId = trip?.id, tripType = trip?.type,
                    name = trip?.name ?: category?.name,
                    icon = trip?.icon ?: category?.icon,
                    color = trip?.color ?: category?.color,
                    cents = here.sumOf(cents),
                    shareBasisPoints = here.sumOf(cents).partOf(whole),
                    beforeCents = then?.map { it[key].orEmpty() }?.average(cents),
                    averageCents = averageOf(ownMonths, cents),
                    months = drawn.map { month -> ownMonths[month].orEmpty().sumOf(cents) },
                    concepts = here.groupBy { it.movementId }.mapNotNull { (id, parts) -> recorded[id]?.let { it to parts.sumOf(cents) } }.concepts(),
                )
            }
                .filter { row -> row.cents != 0L || row.averageCents != 0L || (row.beforeCents ?: 0L) != 0L || row.months.any { it != 0L } }
                .sortedByDescending { it.cents }
        }

        val within = rows({ it.expenseCents }) { it.insideKey(parents) }.groupBy { row -> row.categoryId?.let { parents[it] ?: it } }
        val spending = rows({ it.expenseCents }) { it.spendingKey(parents) }
            .map { row -> row.copy(inside = within[row.categoryId].orEmpty().takeIf { own -> row.categoryId != null && own.any { it.categoryId != row.categoryId } }.orEmpty()) }

        val before = shown.first().minusMonths(1)
        val values = analysis.valueAtMonthEnds(minOf(before, drawn.first()), maxOf(shown.last(), drawn.last()))
        fun worthAt(month: YearMonth, accountId: String? = input.accountId): Long {
            val value = values.getValue(month)
            return if (accountId == null) value.values.sum() else value[accountId] ?: 0L
        }
        val worth = worthAt(shown.last())
        val biggest = period.filter { it.kind != ActualKind.RECURRING }.groupBy { it.movementId }
            .map { (id, parts) -> MovementCents(id, parts.sumOf { it.expenseCents }) }
            .filter { it.cents > 0L }.sortedByDescending { it.cents }.take(BIGGEST)

        return AnalysisView(
            firstMonth = first.toString(),
            running = running,
            spentCents = spent,
            incomeCents = income,
            shareBasisPoints = if (input.accountId == null) 10_000L else spent.partOf(everywhere.filter { it.month in shown }.sumOf { it.expenseCents }),
            before = cut?.let { parts -> AnalysisBefore(parts.size, parts.average { it.expenseCents }, parts.average { it.incomeCents }) },
            months = drawn.map { month ->
                val rows = byMonth[month].orEmpty()
                val out = rows.sumOf { it.expenseCents }
                val came = rows.sumOf { it.incomeCents }
                AnalysisMonth(
                    month = month.toString(), spentCents = out, incomeCents = came, savedCents = came - out,
                    savedBasisPoints = if (came > 0L) (came - out) * 10_000L / came else null,
                    worthCents = worthAt(month),
                    beforeCents = against?.takeIf { yearly }?.let { (year) -> byMonth[year.first().withMonth(month.monthValue)].orEmpty().sumOf { it.expenseCents } },
                )
            },
            averageCents = averageOf(byMonth) { it.expenseCents },
            kinds = ActualKind.entries.map { kind ->
                fun cents(row: ActualRow) = if (row.kind == kind) row.expenseCents else 0L
                AnalysisKind(kind, period.sumOf(::cents), cut?.average(::cents), averageOf(byMonth, ::cents), drawn.map { byMonth[it].orEmpty().sumOf(::cents) })
            },
            flows = period.groupBy { it.kind to it.spendingKey(parents) }.map { (of, parts) -> AnalysisFlow(of.first, of.second, parts.sumOf { it.expenseCents }) }.filter { it.cents != 0L }.sortedByDescending { it.cents },
            rows = spending,
            income = rows({ it.incomeCents }) { it.categoryKey(parents) },
            pace = if (yearly) {
                AnalysisPace(12, upTo(period, shown.size) { it.month.monthValue }, against?.let { (year) -> upTo(rowsOf(year), 12) { it.month.monthValue } })
            } else {
                val days = shown.single().lengthOfMonth()
                val gone = if (running) maxOf(today.dayOfMonth, period.maxOfOrNull { it.day } ?: 0) else days
                AnalysisPace(
                    days, upTo(period, gone) { it.day },
                    // The last day has all of a longer month too.
                    against?.map { months -> upTo(rowsOf(months), days) { minOf(it.day, days) } }?.let { parts -> List(days) { day -> parts.sumOf { it[day] } / parts.size } },
                )
            },
            biggest = biggest,
            biggestBasisPoints = biggest.sumOf { it.cents }.partOf(spent),
            recurring = period.filter { it.kind == ActualKind.RECURRING && it.expenseCents != 0L }.groupBy { it.templateId!! }
                .map { (id, parts) -> RecurringCents(id, parts.maxBy { it.date }.movementId, parts.sumOf { it.expenseCents }) }
                .sortedByDescending { it.cents },
            weekdays = weekdays(drawn.filter { it >= first }.let(::rowsOf), maxOf(first, drawn.first()).atDay(1), minOf(today, drawn.last().atEndOfMonth())),
            worthCents = worth,
            worthChangeCents = worth - worthAt(before),
            accounts = accounts.listActive().map { AccountCents(it.id, worthAt(shown.last(), it.id)) }.filter { it.cents != 0L },
            yearSaved = saved(rowsOf(yearUpTo(shown.last())), shown.last().monthValue),
            yearSavedBefore = (shown.last().year - 1).takeIf { it.isWhole(first, activity) }?.let { saved(rowsOf(yearOf(it)), 12) },
        )
    }

    fun movements(input: AnalysisMovementsInput): List<MovementCents> {
        val parents = categories.listActive().associate { it.id to it.parentId }
        val shown = monthsOf(input.period, YearMonth.now(), analysis.activityMonths().toSet()).toSet()
        return analysis.actualRows(input.accountId)
            .filter { it.month in shown && (input.key == null || input.key == if (input.income) it.categoryKey(parents) else if (input.key.startsWith(INSIDE)) it.insideKey(parents) else it.spendingKey(parents)) }
            .groupBy { it.movementId }.entries.sortedByDescending { (_, parts) -> parts.maxOf { it.date } }
            .map { (id, parts) -> MovementCents(id, parts.sumOf { if (input.income) it.incomeCents else it.expenseCents }) }
            .filter { it.cents != 0L }
    }
}

const val AVERAGE = "average"
private const val YEAR = 4
private const val BIGGEST = 6
private const val TRIP = "trip:"
private const val CATEGORY = "category:"
private const val INSIDE = "inside:"
private const val NEITHER = "none"

internal val ActualRow.month: YearMonth get() = YearMonth.of(date.substring(0, 4).toInt(), date.substring(5, 7).toInt())
private val ActualRow.day: Int get() = date.substring(8, 10).toInt()

private fun String.idAfter(kind: String) = takeIf { it.startsWith(kind) }?.removePrefix(kind)

/** What is spent on a trip is the trip's, whatever its category. */
private fun ActualRow.spendingKey(parents: Map<String, String?>) = tripId?.let { TRIP + it } ?: categoryKey(parents)

/** By its very category, though it is inside another. */
private fun ActualRow.insideKey(parents: Map<String, String?>) = categoryId?.takeIf { tripId == null && it in parents }?.let { INSIDE + it }

private fun ActualRow.categoryKey(parents: Map<String, String?>) =
    categoryId?.let { id -> CATEGORY + (parents[id]?.takeIf { it in parents } ?: id) } ?: NEITHER

private fun yearOf(year: Int) = (1..12).map { YearMonth.of(year, it) }
/** There is something in it, and it all began no later than it did: one known only in part says nothing of another. */
private fun Int.isWhole(first: YearMonth, activity: Set<YearMonth>) = first <= YearMonth.of(this, 1) && activity.any { it.year == this }
private fun yearUpTo(month: YearMonth) = yearOf(month.year).filter { it <= month }

/** A month, or those of a year that have come, or that something is already recorded in. */
private fun monthsOf(period: String, now: YearMonth, activity: Set<YearMonth>): List<YearMonth> {
    if (period.length != YEAR) return listOf(YearMonth.parse(period))
    val months = yearOf(period.toInt())
    val last = maxOf(now, activity.filter { it.year == period.toInt() }.maxOrNull() ?: now)
    return months.filter { it <= last }.ifEmpty { months.take(1) }
}

/** The last twelve months when [shown] is one of them; before that, twelve that have it, and none from before there was anything if it can be. */
private fun drawnAround(shown: YearMonth, first: YearMonth, now: YearMonth): List<YearMonth> {
    val last = if (shown > now.minusMonths(12)) maxOf(shown, now) else maxOf(shown, minOf(now, first.plusMonths(11)))
    return (11L downTo 0L).map(last::minusMonths)
}

/** The months, or the one year, that [input] is compared with; each a list of its months. */
private fun comparedWith(input: AnalysisInput, shown: List<YearMonth>, activity: Set<YearMonth>, first: YearMonth): List<List<YearMonth>>? {
    val compare = input.compare?.takeIf { it != input.period } ?: return null
    return when {
        input.period.length == YEAR -> compare.toIntOrNull()?.takeIf { it.isWhole(first, activity) }?.let { listOf(yearOf(it)) }
        compare == AVERAGE -> lastMonths(shown.single()).filter { it >= first }.map(::listOf).ifEmpty { null }
        else -> YearMonth.parse(compare).takeIf { it in activity }?.let { listOf(listOf(it)) }
    }
}

/** What was spent up to each of the first [steps]. */
private fun upTo(rows: List<ActualRow>, steps: Int, step: (ActualRow) -> Int): List<Long> {
    val each = rows.groupBy(step).mapValues { (_, own) -> own.sumOf { it.expenseCents } }
    return (1..steps).runningFold(0L) { sum, at -> sum + (each[at] ?: 0L) }.drop(1)
}

private fun saved(rows: List<ActualRow>, months: Int): List<Long> {
    val each = rows.groupBy { it.month.monthValue }.mapValues { (_, own) -> own.sumOf { it.incomeCents - it.expenseCents } }
    return (1..months).runningFold(0L) { sum, at -> sum + (each[at] ?: 0L) }.drop(1)
}

private fun weekdays(rows: List<ActualRow>, from: LocalDate, to: LocalDate): List<Long> {
    val each = rows.filter { it.kind == ActualKind.VARIABLE && it.date <= to.toString() }.groupBy { LocalDate.parse(it.date).dayOfWeek.value }
    val days = (0..maxOf(0L, ChronoUnit.DAYS.between(from, to))).groupingBy { from.plusDays(it).dayOfWeek.value }.eachCount()
    return (1..7).map { day -> each[day].orEmpty().sumOf { it.expenseCents } / (days[day] ?: 1) }
}
