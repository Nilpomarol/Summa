package com.gestorfinances.desktop

import com.gestorfinances.app.data.db.GestorDatabase
import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.BudgetDraft
import com.gestorfinances.app.data.repository.BudgetEvaluation
import com.gestorfinances.app.data.repository.BudgetRepository
import com.gestorfinances.app.data.repository.BudgetScope
import com.gestorfinances.app.data.repository.BudgetSummary
import com.gestorfinances.app.data.repository.MovementRepository
import com.gestorfinances.app.data.repository.TagRepository
import com.gestorfinances.app.data.repository.TagSummary
import com.gestorfinances.app.data.repository.TripAnalysisRepository
import com.gestorfinances.app.data.repository.TripRepository
import com.gestorfinances.app.data.repository.TripStatus
import com.gestorfinances.app.data.repository.TripSummary
import com.gestorfinances.app.data.repository.TripType
import com.gestorfinances.app.data.repository.dayCount
import com.gestorfinances.app.data.repository.effectiveColor
import com.gestorfinances.app.data.repository.effectiveIcon
import com.gestorfinances.app.ui.common.formatEuroInput
import com.gestorfinances.app.ui.common.parseEuroCents
import com.gestorfinances.app.ui.trips.TripDailyBars
import com.gestorfinances.app.ui.trips.TripFormState
import com.gestorfinances.app.ui.trips.TripSave
import com.gestorfinances.app.ui.trips.averageCents
import com.gestorfinances.app.ui.trips.check
import com.gestorfinances.app.ui.trips.save
import com.gestorfinances.app.ui.trips.toFormState
import com.gestorfinances.app.ui.trips.tripDailyBars
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.abs
import kotlinx.serialization.Serializable

// What crosses to the interface, which mirrors these in desktop/src/data/api.ts.

/** [leftPerDayCents] is what is left of it for each of the [daysLeft], today among them, while there are both. */
@Serializable
data class TripBudget(val spentCents: Long, val limitCents: Long, val daysLeft: Long?, val leftPerDayCents: Long?)

@Serializable
data class TripRow(
    val id: String,
    val name: String,
    val type: TripType,
    val status: TripStatus,
    val icon: String?,
    val color: String?,
    val startDate: String?,
    val endDate: String?,
    /** How many it lasts, when its dates say so. */
    val days: Long?,
    /** How many are left for it to start, or which of its days today is; neither once it is over. */
    val startsIn: Long?,
    val day: Long?,
    val notes: String?,
    val totalCents: Long,
    val perDayCents: Long?,
    val budget: TripBudget?,
    /** The tags that can be used on it alone. */
    val ownTags: List<String>,
)

@Serializable
data class TripsView(val trips: List<TripRow>)

/** A trip, or it without what is marked as extraordinary. */
@Serializable
data class TripInput(val id: String, val withoutOneTime: Boolean = false)

enum class TripMoment { BEFORE, DAY, AFTER }

/** One day of the trip, the [ordinal]th when it has a start; or all there was before it, or after. */
@Serializable
data class TripSlot(val moment: TripMoment, val from: String, val to: String, val ordinal: Long?, val cents: Long)

/** What one category or tag came to, or none of them without [id]; and, on a trip's own page, in each of its slots and for each day, counted as the whole trip's is. */
@Serializable
data class TripPart(val id: String?, val name: String?, val icon: String?, val color: String?, val cents: Long, val slotCents: List<Long>, val perDayCents: Long = 0)

@Serializable
data class TripDetail(
    val totalCents: Long,
    val perDayCents: Long,
    /** What each day has come to so far, while it is under way. */
    val soFarPerDayCents: Long?,
    val beforeCents: Long,
    val afterCents: Long,
    /** What its budget leaves for each of its days or, without one, what each has come to so far. */
    val lineCents: Long,
    val lineIsBudget: Boolean,
    /** Something in it is marked as extraordinary. */
    val hasOneTime: Boolean,
    val slots: List<TripSlot>,
    val categories: List<TripPart>,
    val tags: List<TripPart>,
)

/** The form of a trip and its budget as it is typed, empty for none. */
@Serializable
data class TripFormView(val form: TripFormState, val budget: String)

@Serializable
data class TripBudgetInput(val id: String, val amount: String)

/** What the interface asks about trips, answered by the rules of `:core`. [undoing] is the ledger's. */
class TripBook(database: GestorDatabase, private val undoing: ArrayDeque<() -> Unit>) {
    private val trips = TripRepository(database.tripsQueries)
    private val accounts = AccountRepository(database.accountsQueries, database.sharedAccountsQueries)
    private val tags = TagRepository(database.tagsQueries)
    private val movements = MovementRepository(database.movementsQueries, database.splitsQueries)
    private val budgets = BudgetRepository(database.budgetsQueries)
    private val tripAnalysis = TripAnalysisRepository(database.tripAnalysisQueries)

    fun view(): TripsView {
        val today = LocalDate.now()
        val all = trips.listActive()
        val limits = limits()
        val known = tags.listActive()
        return TripsView(
            all.map { it.toRow(today, limits[it.id], known) }.sortedWith(compareBy<TripRow> { STATUS_ORDER.indexOf(it.status) }.thenBy { if (it.status == TripStatus.PLANNED) it.startDate ?: LAST else "" }.thenByDescending { it.startDate ?: it.endDate.orEmpty() }),
        )
    }

    private fun TripSummary.toRow(today: LocalDate, limit: BudgetEvaluation?, known: List<TagSummary>): TripRow {
        val start = startDate?.let(LocalDate::parse)
        val end = endDate?.let(LocalDate::parse)
        val days = if (start != null) dayCount().takeIf { end != null } else null
        return TripRow(
            id = id, name = name, type = type, status = status, icon = icon, color = color, startDate = startDate, endDate = endDate,
            days = days,
            startsIn = start?.let { ChronoUnit.DAYS.between(today, it) }?.takeIf { it > 0 },
            day = dayOn(today),
            notes = notes,
            totalCents = totalActualCents,
            perDayCents = days?.let { averageCents(totalActualCents, it) },
            budget = limit?.let {
                val left = it.budget.limitAmountCents - it.actualCents
                val daysLeft = if (status != TripStatus.FINISHED && start != null && end != null && today <= end) ChronoUnit.DAYS.between(maxOf(start, today), end) + 1 else null
                TripBudget(it.actualCents, it.budget.limitAmountCents, daysLeft, daysLeft?.takeIf { left > 0L }?.let { days -> left / days })
            },
            ownTags = known.filter { it.tripId == id }.map { it.name },
        )
    }

    /** Which of its days it is, once it has started and until it is over. */
    private fun TripSummary.dayOn(today: LocalDate): Long? {
        val start = startDate?.let(LocalDate::parse) ?: return null
        val end = endDate?.let(LocalDate::parse)
        val running = if (end == null) status != TripStatus.FINISHED else today <= end
        return if (running && start <= today) ChronoUnit.DAYS.between(start, today) + 1 else null
    }

    /** Each trip's own budget; the dates do not matter to these, which last as long as their trip. */
    private fun limits(): Map<String?, BudgetEvaluation> = LocalDate.now().toString().let { day ->
        budgets.evaluateAll(day, day).filter { it.budget.scope == BudgetScope.TRIP }.associateBy { it.budget.tripId }
    }

    fun detail(input: TripInput): TripDetail {
        val trip = stored(input.id)
        val without = input.withoutOneTime
        val daily = tripAnalysis.actualByDay(trip.id, without)
        val bars = tripDailyBars(trip, daily)
        val total = tripAnalysis.summary(trip.id, without).actualCents
        val slots = slotsOf(bars)
        val perDay = limits()[trip.id]?.let { it.budget.limitAmountCents / bars.days.size.coerceAtLeast(1) }
        val today = LocalDate.now()
        val soFar = bars.averagePerElapsedDay(today)
        val running = trip.dayOn(today) != null
        val days = trip.dayCount(daily.minOfOrNull { it.date }, daily.maxOfOrNull { it.date })
        val elapsed = slots.count { it.moment == TripMoment.DAY && it.from <= today.toString() }.toLong()
        /** While it is under way, what was booked before it is in none of its days. */
        fun List<TripPart>.byDay() = map { part ->
            val during = part.slotCents.filterIndexed { at, _ -> slots[at].moment == TripMoment.DAY }.sum()
            part.copy(perDayCents = if (running) averageCents(during, elapsed) else averageCents(part.cents, days))
        }
        return TripDetail(
            totalCents = total,
            perDayCents = averageCents(total, days),
            soFarPerDayCents = soFar.takeIf { running },
            beforeCents = bars.beforeCents, afterCents = bars.afterCents,
            lineCents = perDay ?: soFar,
            lineIsBudget = perDay != null,
            hasOneTime = movements.listActiveForTrip(trip.id).any { it.isOneTime },
            slots = slots,
            categories = categoriesOf(trip.id, without, slots).byDay(),
            tags = tagsOf(trip.id, without, slots, tags.listActive()).byDay(),
        )
    }

    private fun slotsOf(bars: TripDailyBars): List<TripSlot> = buildList {
        if (bars.before.isNotEmpty()) add(TripSlot(TripMoment.BEFORE, bars.before.first().date, bars.before.last().date, null, bars.beforeCents))
        bars.days.forEach { add(TripSlot(TripMoment.DAY, it.date, it.date, it.ordinal, it.cents)) }
        if (bars.after.isNotEmpty()) add(TripSlot(TripMoment.AFTER, bars.after.first().date, bars.after.last().date, null, bars.afterCents))
    }

    private fun categoriesOf(id: String, without: Boolean, slots: List<TripSlot>): List<TripPart> {
        val days = if (slots.isEmpty()) emptyMap() else tripAnalysis.actualByDayByCategory(id, without).groupBy({ it.categoryId }) { it.date to it.actualCents }
        return tripAnalysis.actualByCategory(id, without)
            .map { TripPart(it.categoryId, it.categoryName, it.categoryIcon, it.categoryColor, it.actualCents, slots.sums(days[it.categoryId])) }.restLast()
    }

    private fun tagsOf(id: String, without: Boolean, slots: List<TripSlot>, known: List<TagSummary>): List<TripPart> {
        val days = if (slots.isEmpty()) emptyMap() else tripAnalysis.actualByDayByTag(id, without).groupBy({ it.tagId }) { it.date to it.actualCents }
        return tripAnalysis.actualByTag(id, without).map {
            val tag = known.firstOrNull { one -> one.id == it.tagId }
            TripPart(it.tagId, tag?.name ?: it.tagName, tag?.effectiveIcon(), tag?.effectiveColor() ?: it.tagColor, it.actualCents, slots.sums(days[it.tagId]))
        }.restLast()
    }

    /** What some [days] came to in each of these. */
    private fun List<TripSlot>.sums(days: List<Pair<String, Long>>?): List<Long> =
        map { slot -> days.orEmpty().sumOf { (date, cents) -> if (date in slot.from..slot.to) cents else 0L } }

    /** The biggest first, and what has none at the end. */
    private fun List<TripPart>.restLast() = sortedWith(compareBy<TripPart> { it.id == null }.thenByDescending { abs(it.cents) })

    /** The form of the trip, or of a new one. */
    fun open(id: String?): TripFormView =
        TripFormView(id?.let { stored(it).toFormState() } ?: TripFormState(), id?.let(::budgetOf)?.let { formatEuroInput(it.limitAmountCents) }.orEmpty())

    /** Nothing is written unless both the trip and its budget can be. */
    fun save(input: TripFormView): Outcome = when (val save = input.form.check(accounts.listActive())) {
        is TripSave.Invalid -> Outcome(problem = save.problem.name, field = save.field.name)
        is TripSave.Ready -> if (input.budget.isNotBlank() && centsOf(input.budget) == null) noBudget("BUDGET") else {
            trips.save(input.form, save.draft, now())
            setBudget(TripBudgetInput(save.draft.id, input.budget))
        }
    }

    /** Sets a trip's budget, changes it or, with no amount, takes it away. */
    fun setBudget(input: TripBudgetInput): Outcome {
        val was = budgetOf(stored(input.id).id)
        if (input.amount.isBlank()) {
            if (was != null) {
                val at = now()
                budgets.archive(was.id, at)
                undoing.addLast { budgets.restore(was.id, deletedAt = at, restoredAt = now()) }
            }
            return Outcome()
        }
        val cents = centsOf(input.amount) ?: return noBudget("AMOUNT")
        if (cents == was?.limitAmountCents) return Outcome()
        val draft = BudgetDraft(was?.id ?: UUID.randomUUID().toString(), categoryId = null, limitAmountCents = cents, alertThresholdPercent = was?.alertThresholdPercent, tripId = input.id)
        if (was == null) budgets.create(draft, now()) else budgets.update(draft, now())
        return Outcome()
    }

    private fun budgetOf(id: String): BudgetSummary? = budgets.listActive().firstOrNull { it.scope == BudgetScope.TRIP && it.tripId == id }
    private fun centsOf(amount: String): Long? = parseEuroCents(amount, allowNegative = false)?.takeIf { it > 0L }
    private fun noBudget(field: String) = Outcome(problem = "LIMIT_POSITIVE", field = field)

    fun archive(id: String) {
        stored(id)
        val at = now()
        trips.archive(id, archivedAt = at)
        undoing.addLast { trips.restore(id, deletedAt = at, restoredAt = now()) }
    }

    private fun stored(id: String): TripSummary = requireNotNull(trips.getActive(id)) { "No such trip." }
}

private val STATUS_ORDER = listOf(TripStatus.ACTIVE, TripStatus.PLANNED, TripStatus.FINISHED)
private const val LAST = "9999"
