package com.gestorfinances.desktop

import com.gestorfinances.app.data.db.GestorDatabase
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
import com.gestorfinances.app.data.repository.withoutRefundRows
import com.gestorfinances.app.ui.tags.TagFormState
import com.gestorfinances.app.ui.tags.TagSave
import com.gestorfinances.app.ui.tags.check
import com.gestorfinances.app.ui.tags.save
import com.gestorfinances.app.ui.tags.toFormState
import com.gestorfinances.app.ui.tags.tripForNew
import com.gestorfinances.app.ui.trips.averageCents
import java.time.LocalDate
import kotlinx.serialization.Serializable

// What crosses to the interface, which mirrors these in desktop/src/data/api.ts.

/** A trip as tags are compared over it: [days] tells how long it is once it has both its dates, and [cents] all it has cost. */
@Serializable
data class SheetTrip(val id: String, val name: String, val type: TripType, val icon: String?, val color: String?, val startDate: String?, val days: Long?, val finished: Boolean, val cents: Long)

/** What a tag came to on one trip. [trip] is missing when it is gone, and what is told of its days and its cost with it. */
@Serializable
data class TagTrip(val trip: SheetTrip?, val cents: Long, val perDayCents: Long?, val shareBasisPoints: Long?)

/** What was spent with a tag, ever. It can be used everywhere, on one [tripType] or only on [tripId]. */
@Serializable
data class TagRow(
    val id: String,
    val name: String,
    /** Its category's when it has none of its own, as its colour. */
    val icon: String?,
    val color: String?,
    val tripId: String?,
    val tripName: String?,
    val tripType: TripType?,
    val categoryName: String?,
    val totalCents: Long,
    val movements: Int,
    val lastDate: String?,
    /** The trips it was used on, the last one first. */
    val trips: List<TagTrip>,
    /** Over those that are still there: what it came to on each and on each of their days, and its part of what they cost. */
    val perTripCents: Long,
    val perDayCents: Long,
    val shareBasisPoints: Long,
    /** There is a trip to put a new movement in. */
    val takesMovements: Boolean,
)

@Serializable
data class SheetCell(val cents: Long, val perDayCents: Long)

/** One line of a sheet: what a tag, or a category, came to on each of its trips, none where it was not used, and on all of them. */
@Serializable
data class SheetRow(val id: String?, val cells: List<SheetCell?>, val totalCents: Long, val perTripCents: Long, val perDayCents: Long)

/** The trips of one type, the first one first, against the tags that can be used on them, those most was spent with first; then what had no tag; and the same by category, what has none at the end. */
@Serializable
data class TagSheet(val type: TripType, val trips: List<SheetTrip>, val rows: List<SheetRow>, val untagged: SheetRow, val categories: List<SheetRow>)

/** The tags, the ones most was spent with first, and what they came to on each type of trip there is something of. */
@Serializable
data class TagsView(val tags: List<TagRow>, val sheets: List<TagSheet>)

/** What the interface asks about tags, answered by the rules of `:core`. [undoing] is the ledger's. */
class TagBook(database: GestorDatabase, private val undoing: ArrayDeque<() -> Unit>) {
    private val tags = TagRepository(database.tagsQueries)
    private val trips = TripRepository(database.tripsQueries)
    private val movements = MovementRepository(database.movementsQueries, database.splitsQueries)
    private val tripAnalysis = TripAnalysisRepository(database.tripAnalysisQueries)

    fun view(): TagsView {
        val today = LocalDate.now()
        val all = tags.listActive()
        val totals = tripAnalysis.tagTotals()
        val used = movements.listActive().withoutRefundRows().filter { it.tagId != null }.groupBy { it.tagId }
        val known = trips.listActive().sortedBy { it.startDate ?: it.endDate ?: LAST_DAY }
        // One without its dates lasts as long as what was spent on it, as on its own page.
        val days = known.associate { trip ->
            val spent = if (trip.startDate != null && trip.endDate != null) emptyList() else tripAnalysis.actualByDay(trip.id).map { it.date }
            trip.id to trip.dayCount(spent.minOrNull(), spent.maxOrNull())
        }
        val sheetTrips = known.associate { it.id to it.toSheetTrip() }
        val byTrip = all.associate { tag -> tag.id to tripAnalysis.tagActualByTrip(tag.id).groupBy { it.tripId }.mapValues { (_, there) -> there.sumOf { it.actualCents } } }
        val rows = all.map { tag ->
            val spent = byTrip.getValue(tag.id)
            val own = used[tag.id].orEmpty()
            val there = known.filter { it.id in spent }.asReversed()
            val cents = there.sumOf { spent.getValue(it.id) }
            TagRow(
                id = tag.id, name = tag.name, icon = tag.effectiveIcon(), color = tag.effectiveColor(),
                tripId = tag.tripId, tripName = tag.tripName, tripType = tag.tripType, categoryName = tag.categoryName,
                totalCents = totals[tag.id] ?: 0L,
                movements = own.size,
                lastDate = own.maxOfOrNull { it.date },
                trips = there.map { spent.getValue(it.id).let { cents -> TagTrip(sheetTrips[it.id], cents, averageCents(cents, days.getValue(it.id)), cents.partOf(it.totalActualCents)) } } +
                    listOfNotNull(spent[null]?.let { TagTrip(null, it, null, null) }),
                perTripCents = averageCents(cents, there.size.toLong()),
                perDayCents = averageCents(cents, there.sumOf { days.getValue(it.id) }),
                shareBasisPoints = cents.partOf(there.sumOf { it.totalActualCents }),
                takesMovements = trips.tripForNew(tag, today) != null,
            )
        }.sortedByDescending { it.totalCents }
        return TagsView(rows, TripType.entries.mapNotNull { type ->
            val columns = known.filter { it.type == type }
            fun row(id: String?, cents: List<Long>): SheetRow {
                val at = cents.indices.filter { cents[it] != 0L }
                return SheetRow(
                    id, cents.mapIndexed { index, one -> if (one == 0L) null else SheetCell(one, averageCents(one, days.getValue(columns[index].id))) },
                    totalCents = cents.sum(),
                    perTripCents = averageCents(cents.sum(), at.size.toLong()),
                    perDayCents = averageCents(cents.sum(), at.sumOf { days.getValue(columns[it].id) }),
                )
            }
            fun spentWith(tag: TagRow) = columns.map { byTrip.getValue(tag.id)[it.id] ?: 0L }
            // One whose trip has changed type since is still told where it was used.
            val here = rows.filter { tag -> if (tag.tripId != null) columns.any { it.id == tag.tripId } else tag.tripType == null || tag.tripType == type || spentWith(tag).any { it != 0L } }
            if (columns.isEmpty() && here.none { it.tripType == type }) return@mapNotNull null
            val whole = columns.map { it.totalActualCents }
            val tagged = here.map(::spentWith)
            val byCategory = columns.map { trip -> tripAnalysis.actualByCategory(trip.id).groupBy { it.categoryId }.mapValues { (_, there) -> there.sumOf { it.actualCents } } }
            TagSheet(
                type, columns.map { sheetTrips.getValue(it.id) },
                here.zip(tagged) { tag, cents -> row(tag.id, cents) }.sortedByDescending { it.totalCents },
                untagged = row(null, whole.mapIndexed { index, cents -> cents - tagged.sumOf { it[index] } }),
                categories = byCategory.flatMap { it.keys }.distinct().map { id -> row(id, byCategory.map { it[id] ?: 0L }) }.sortedWith(compareBy<SheetRow> { it.id == null }.thenByDescending { it.totalCents }),
            )
        })
    }

    private fun TripSummary.toSheetTrip() =
        SheetTrip(id, name, type, icon, color, startDate ?: endDate, if (startDate != null && endDate != null) dayCount() else null, status == TripStatus.FINISHED, totalActualCents)

    /** The form of the tag, or of a new one. */
    fun open(id: String?): TagFormState = id?.let { stored(it).toFormState() } ?: TagFormState()

    fun save(form: TagFormState): Outcome = when (val save = form.check(trips.listActive())) {
        is TagSave.Invalid -> Outcome(problem = save.problem.name, field = save.field.name)
        is TagSave.Ready -> Outcome().also { tags.save(form, save.draft, now()) }
    }

    fun archive(id: String) {
        stored(id)
        val at = now()
        tags.archive(id, archivedAt = at)
        undoing.addLast { tags.restore(id, deletedAt = at, restoredAt = now()) }
    }

    private fun stored(id: String): TagSummary = requireNotNull(tags.getActive(id)) { "No such tag." }
}

private const val LAST_DAY = "9999"
