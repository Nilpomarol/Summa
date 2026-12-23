package com.gestorfinances.app.ui.budgets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gestorfinances.app.domain.rules.*
import com.gestorfinances.app.ui.common.formatCompactDateRelative
import com.gestorfinances.app.ui.common.formatEuroCents
import com.gestorfinances.app.ui.common.AppIconButton
import com.gestorfinances.app.ui.theme.FinanceTheme
import com.gestorfinances.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import com.gestorfinances.app.data.repository.BudgetMonthPlan
import com.gestorfinances.app.data.repository.BudgetRepository
import com.gestorfinances.app.data.repository.TemplateRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun weekText(week: PlanWeek) =
    stringResource(Res.string.plan_week, formatEuroCents(week.spentCents), formatEuroCents(week.budgetCents))

@Composable
fun monthText(plan: MonthPlan) = stringResource(
    Res.string.plan_month,
    formatEuroCents(plan.ordinaryCents),
    formatEuroCents((plan.ordinaryBudgetCents ?: 0L).coerceAtLeast(0L)),
)

// What a dismissed home warning is remembered by. An account's lasts until that account recovers;
// the others belong to their month. An unknown amount and a shortfall are different warnings.
fun Projection.warningKey(): String = "account:$id:" + if (breach == null) "unknown" else "risk"
fun SpendingIssue.warningKey(month: YearMonth): String = "issue:$name:$month"
fun watchWarningKey(budgetId: String, month: YearMonth): String = "watch:$budgetId:$month"
fun reviewKey(month: YearMonth): String = "review:$month"

fun Outlook.shownRisks(dismissed: Set<String>): List<Projection> =
    accounts.filter { it.needsAttention && it.warningKey() !in dismissed }

/** Running out needs no line of its own: the amount spent already says it. */
fun Outlook.shownIssue(month: YearMonth, dismissed: Set<String>): SpendingIssue? =
    issue?.takeIf { it != SpendingIssue.EXHAUSTED && it.warningKey(month) !in dismissed }

/** Last month's closing, unless nothing happened in it. */
fun Outlook.shownReview(month: YearMonth, dismissed: Set<String>): BudgetMonthPlan? =
    review?.takeIf { reviewKey(month) !in dismissed }
        ?.takeIf { it.plan.allActualCents != 0L || it.plan.actualIncomeCents != 0L || it.total?.savingTargetCents != null }

/** The spending the plan leaves out, when it has a limit and leaves any out. */
@Composable
fun exclusionsNote(plan: BudgetMonthPlan): String? {
    if (plan.plan.total.plannedCents == null) return null
    val inclusions = plan.inclusions
    return when {
        !inclusions.includeTripExpenses && !inclusions.includeExtraordinaryExpenses -> stringResource(Res.string.plan_exclusions_both)
        !inclusions.includeTripExpenses -> stringResource(Res.string.plan_exclusions_trip)
        !inclusions.includeExtraordinaryExpenses -> stringResource(Res.string.trip_detail_exclude_one_time_short)
        else -> null
    }
}

/** The × that takes a warning off the home page. */
@Composable
fun DismissButton(onClick: () -> Unit) {
    AppIconButton(onClick = onClick) {
        Icon(Icons.Outlined.Close, stringResource(Res.string.plan_dismiss), Modifier.size(18.dp), FinanceTheme.colors.mutedText)
    }
}

@Composable
fun OutlookCard(
    outlook: Outlook,
    month: YearMonth,
    dismissed: Set<String>,
    budgets: () -> Unit,
    account: (String) -> Unit,
    onDismiss: (String) -> Unit,
) {
    val plan = outlook.month.plan
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ElevatedCard(onClick = budgets, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val week = plan.weekOn(LocalDate.now())
                if (week == null) Text(stringResource(Res.string.plan_no_total)) else {
                    Text(weekText(week), style = MaterialTheme.typography.headlineSmall)
                    Text(monthText(plan), style = MaterialTheme.typography.titleMedium)
                }
                exclusionsNote(outlook.month)?.let { Text(it) }
                val issue = outlook.shownIssue(month, dismissed)
                if (issue != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(if (issue == SpendingIssue.FIT) Res.string.plan_fit else Res.string.plan_slow), Modifier.weight(1f))
                    DismissButton { onDismiss(issue.warningKey(month)) }
                }
            }
        }
        outlook.shownRisks(dismissed).forEach { risk ->
            var expanded by remember(risk.id) { mutableStateOf(false) }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Text(if (risk.breach == null) risk.name + " · " + stringResource(Res.string.plan_missing)
                        else stringResource(Res.string.plan_risk, risk.name, formatCompactDateRelative(risk.breach.toString()), formatEuroCents(risk.shortfall)),
                        Modifier.weight(1f).clickable { account(risk.id) }, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium)
                        DismissButton { onDismiss(risk.warningKey()) }
                    }
                    if (risk.uncertainOrder) Text(stringResource(Res.string.plan_order))
                    if (risk.shared) Text(stringResource(Res.string.plan_shared))
                    TextButton(onClick = { expanded = !expanded }) { Text(stringResource(Res.string.plan_details)) }
                    if (expanded) {
                        Text(stringResource(Res.string.plan_minimum, formatEuroCents(risk.minimum), formatCompactDateRelative(risk.minimumDate.toString())))
                        risk.payments.forEach { p ->
                            Text(listOfNotNull(formatCompactDateRelative(p.date.toString()), p.label, p.cents?.let { formatEuroCents(it) }
                                ?: stringResource(Res.string.plan_missing), if (p.estimated) stringResource(Res.string.plan_estimate) else null).joinToString(" · "))
                        }
                    }
                }
            }
        }
        outlook.shownReview(month, dismissed)?.let { previous ->
            Card(onClick = budgets, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.plan_review), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        DismissButton { onDismiss(reviewKey(month)) }
                    }
                    val p = previous.plan
                    Text(stringResource(Res.string.plan_received) + " · " + formatEuroCents(p.actualIncomeCents))
                    Text(stringResource(Res.string.plan_actual) + " · " + formatEuroCents(p.allActualCents))
                    Text(stringResource(Res.string.plan_saved) + " · " + formatEuroCents(p.realisedSavingCents))
                    previous.total?.savingTargetCents?.let { Text(stringResource(Res.string.plan_saving_target) + " · " + formatEuroCents(it)) }
                    previous.compartments.filter { p.compartments[it.id]?.status == PlanStatus.OVER }.take(2).forEach {
                        Text(stringResource(Res.string.plan_watch, it.displayName.orEmpty(),
                            formatEuroCents(p.compartments.getValue(it.id).actualCents - it.limitAmountCents)))
                    }
                }
            }
        }
    }
}

@Composable
fun ExpenseConfirmation(events: Flow<String>, budgets: BudgetRepository, templates: TemplateRepository, host: SnackbarHostState) {
    LaunchedEffect(events) {
        events.collect { id ->
            val (week, excluded) = withContext(Dispatchers.IO) {
                runCatching { budgets.savedExpense(id, LocalDate.now(), templates) }.getOrNull()
            } ?: return@collect
            val message = listOfNotNull(
                excluded?.let { getString(Res.string.plan_save_hit, formatEuroCents(it)) },
                week?.let { getString(Res.string.plan_week, formatEuroCents(it.spentCents), formatEuroCents(it.budgetCents)) },
            ).joinToString(" · ")
            if (message.isNotEmpty()) host.showSnackbar(message)
        }
    }
}
