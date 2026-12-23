package com.gestorfinances.app.ui.trips

import com.gestorfinances.app.data.repository.TripDailyActual
import com.gestorfinances.app.data.repository.TripSummary
import com.gestorfinances.app.ui.common.parseIsoDateOrNull
import java.time.LocalDate
import java.time.temporal.ChronoUnit

fun averageCents(cents: Long, days: Long): Long =
    if (days > 0L) cents / days else 0L

/** One trip day's bar: its date, 1-based day number, and canonical actual spend. */
data class TripDayBar(val date: String, val ordinal: Long?, val cents: Long)

/**
 * A trip's canonical per-day spend split by the trip's own dates: what was paid before it started
 * (bookings), each day of it (zero-filled, so quiet days still show), and anything after it ended.
 */
data class TripDailyBars(
    val before: List<TripDailyActual>,
    val days: List<TripDayBar>,
    val after: List<TripDailyActual>,
) {
    val beforeCents: Long get() = before.sumOf { it.actualCents }
    val duringCents: Long get() = days.sumOf { it.cents }
    val afterCents: Long get() = after.sumOf { it.actualCents }

    /** Spend during the trip per day so far: every day once it is over, the days up to [today] while it runs. */
    fun averagePerElapsedDay(today: LocalDate): Long {
        val todayIso = today.toString()
        val elapsed = days.count { it.date <= todayIso }.coerceAtLeast(1)
        return duringCents / elapsed
    }
}

fun tripDailyBars(trip: TripSummary, daily: List<TripDailyActual>): TripDailyBars {
    val sorted = daily.sortedBy { it.date }
    val start = trip.startDate?.let(::parseIsoDateOrNull)
        ?: return TripDailyBars(emptyList(), sorted.map { TripDayBar(it.date, null, it.actualCents) }, emptyList())
    val end = trip.endDate?.let(::parseIsoDateOrNull)
    val startIso = start.toString()
    val endIso = end?.toString()
    // An open trip runs to its last spend, so the chart never stops short of the data.
    val lastDay = maxOf(end ?: start, sorted.lastOrNull()?.date?.takeIf { endIso == null }?.let(::parseIsoDateOrNull) ?: start)
    val totals = sorted.associate { it.date to it.actualCents }
    val days = generateSequence(start) { it.plusDays(1) }
        .takeWhile { !it.isAfter(lastDay) }
        .map { day -> TripDayBar(day.toString(), ChronoUnit.DAYS.between(start, day) + 1, totals[day.toString()] ?: 0L) }
        .toList()
    return TripDailyBars(
        before = sorted.filter { it.date < startIso },
        days = days,
        after = if (endIso == null) emptyList() else sorted.filter { it.date > endIso },
    )
}
