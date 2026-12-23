package com.gestorfinances.app.domain.rules

import java.time.LocalDate

/** How a savings goal knows how much it has saved. */
enum class GoalFundingMode(val dbValue: String) {
    /** Progress follows the canonical value of one account reserved for this goal alone. */
    DEDICATED_ACCOUNT("dedicated_account"),

    /** Progress is the signed sum of dated planning allocations, so goals can share an account. */
    ALLOCATIONS("allocations"),
    ;

    companion object {
        fun fromDb(value: String): GoalFundingMode =
            entries.firstOrNull { it.dbValue == value } ?: error("Unknown goal funding mode: $value")
    }
}

/**
 * Progress and required monthly pace for one savings goal, locked by
 * `shared/golden/goal_progress.json`.
 *
 * Reading a goal never moves the ledger: an allocation reserves meaning only, so nothing here
 * touches account flow, actual income or expense, debt, or net worth. [savedCents] must equal
 * `v_goal_progress.saved_cents` for the same goal; this rule adds only the pace, which is
 * awkward to express in SQL.
 */
data class GoalProgress(
    val savedCents: Long,
    val remainingCents: Long,
    val reached: Boolean,
    val monthsRemaining: Int?,
    val monthlyPaceCents: Long?,
    val overdue: Boolean,
) {
    companion object {
        /** Saved and remaining amounts both come from v_goal_progress. */
        fun of(
            savedCents: Long,
            remainingCents: Long,
            targetDate: LocalDate?,
            today: LocalDate,
        ): GoalProgress {
            val reached = remainingCents == 0L
            // Count this month and the target month inclusively, unless the date has passed.
            val months = targetDate?.let { if (it.isBefore(today)) 0 else monthsBetween(today, it) + 1 }
            val pace = when (months) {
                null -> null
                0 -> remainingCents
                else -> ceilingDivide(remainingCents, months)
            }
            return GoalProgress(
                savedCents = savedCents,
                remainingCents = remainingCents,
                reached = reached,
                monthsRemaining = months,
                monthlyPaceCents = pace,
                overdue = months == 0 && !reached,
            )
        }

        private fun monthsBetween(from: LocalDate, to: LocalDate): Int =
            (to.year * 12 + to.monthValue) - (from.year * 12 + from.monthValue)

        private fun ceilingDivide(value: Long, divisor: Int): Long =
            (value + divisor - 1) / divisor
    }
}
