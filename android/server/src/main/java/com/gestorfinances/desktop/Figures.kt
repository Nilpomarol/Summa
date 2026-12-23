package com.gestorfinances.desktop

import com.gestorfinances.app.data.repository.AccountSummary
import com.gestorfinances.app.data.repository.AnalysisBucket
import com.gestorfinances.app.data.repository.AnalysisRepository
import java.time.YearMonth

/** In basis points; nothing of what came to nothing. */
internal fun Long.partOf(whole: Long): Long = if (whole > 0L) coerceAtLeast(0L) * 10_000L / whole else 0L

/** What there was in [account] at the end of each month, and what there is. */
internal fun AnalysisRepository.balancesOf(account: AccountSummary): List<BalancePoint> {
    val month = YearMonth.now()
    val changes = accountFlowOverTime(EVER, month.atDay(1).toString(), AnalysisBucket.MONTH, account.id).associate { it.bucket to it.deltaCents }
    val past = lastMonths(month).map { end ->
        BalancePoint(end.toString(), account.startingBalanceCents + changes.filterKeys { it <= end.toString() }.values.sum())
    }
    return past + BalancePoint(month.toString(), account.currentBalanceCents)
}
