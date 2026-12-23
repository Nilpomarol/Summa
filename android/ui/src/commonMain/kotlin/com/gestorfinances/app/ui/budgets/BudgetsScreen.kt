package com.gestorfinances.app.ui.budgets

import com.gestorfinances.app.ui.common.OpenDialogs
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.gestorfinances.app.ui.movements.AppTextField
import androidx.compose.material3.Text
import com.gestorfinances.app.ui.common.AppTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gestorfinances.ui.resources.*
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.style.TextAlign
import com.gestorfinances.app.ui.common.formatShortMonth
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.gestorfinances.app.data.repository.RecentSpending
import com.gestorfinances.app.ui.common.EntityFormSheet
import com.gestorfinances.app.ui.common.FormDisclosure
import com.gestorfinances.app.ui.common.formatEuroInput
import com.gestorfinances.app.ui.common.parseEuroCents
import com.gestorfinances.app.ui.movements.FormToggleRow
import com.gestorfinances.app.data.repository.BudgetEvaluation
import com.gestorfinances.app.data.repository.BudgetMonthPlan
import com.gestorfinances.app.data.repository.BudgetPeriod
import com.gestorfinances.app.data.repository.BudgetScope
import com.gestorfinances.app.data.repository.BudgetSummary
import com.gestorfinances.app.data.repository.CategoryRecord
import com.gestorfinances.app.ui.trips.icon
import com.gestorfinances.app.domain.rules.Bill
import com.gestorfinances.app.domain.rules.MonthPlan
import com.gestorfinances.app.ui.common.BannerKind
import com.gestorfinances.app.ui.common.DeleteUndoHandler
import com.gestorfinances.app.ui.common.DestructiveTextButton
import com.gestorfinances.app.ui.common.EntityListRow
import com.gestorfinances.app.ui.common.HERO_MUTED_ALPHA
import com.gestorfinances.app.ui.common.HeroCaption
import com.gestorfinances.app.ui.common.HeroMonthPicker
import com.gestorfinances.app.ui.common.IconChip
import com.gestorfinances.app.ui.common.IdentityIconTile
import com.gestorfinances.app.ui.common.InlineBanner
import com.gestorfinances.app.ui.common.InlineFailureBanner
import com.gestorfinances.app.ui.common.ListHero
import com.gestorfinances.app.ui.common.MoneyText
import com.gestorfinances.app.ui.common.SectionHeader
import com.gestorfinances.app.ui.common.categoryIcon
import com.gestorfinances.app.ui.common.color
import com.gestorfinances.app.ui.common.formatCompactDateRelative
import com.gestorfinances.app.ui.common.formatEuroCents
import com.gestorfinances.app.ui.common.inPickerHierarchyOrder
import com.gestorfinances.app.ui.common.progressFraction
import com.gestorfinances.app.ui.common.scrollToWhen
import com.gestorfinances.app.ui.movements.FormSelect
import com.gestorfinances.app.ui.movements.SelectOption
import com.gestorfinances.app.ui.theme.FinanceTheme
import com.gestorfinances.app.ui.theme.categoryColor
import com.gestorfinances.app.ui.theme.themedIdentityColor
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun BudgetsScreen(
    viewModel: BudgetsViewModel,
    onBack: () -> Unit,
    onOpenSaving: () -> Unit,
    onOpenRecurring: () -> Unit,
    onOpenCategory: (categoryId: String) -> Unit,
    onOpenMovement: (movementId: String) -> Unit,
    /** Changes after every committed financial write, so the page reloads while it stays visible. */
    dataVersion: Long = 0L,
    onDeleteCommitted: DeleteUndoHandler = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()

    LaunchedEffect(viewModel, dataVersion) {
        viewModel.onScreenShown()
    }

    BudgetsContent(
        state = state,
        modifier = modifier,
        onBack = onBack,
        onAddPart = { viewModel.onAddClicked() },
        onEditPlan = viewModel::onAddOverallClicked,
        onCreatePlan = viewModel::onCreatePlanClicked,
        onAddYearly = viewModel::onAddYearlyClicked,
        onMonthSelected = viewModel::onMonthSelected,
        onEdit = viewModel::onEditClicked,
        onOpenSaving = onOpenSaving,
        onOpenRecurring = onOpenRecurring,
        onOpenCategory = onOpenCategory,
        onOpenMovement = onOpenMovement,
        onRestToggled = viewModel::onRestToggled,
        onRetry = viewModel::onScreenShown,
    )

    BudgetFormSheet(state = state, viewModel = viewModel)
    PlanSetupSheet(state = state, viewModel = viewModel)
    BudgetArchiveDialog(state = state, viewModel = viewModel, onDeleteCommitted = onDeleteCommitted)
}

/**
 * The budget sheet over a category or trip page, opened by [BudgetsViewModel.editBudgetFor].
 * [onChanged] reloads the page once a budget is saved, deleted or restored.
 */
@Composable
fun BudgetSheetHost(
    viewModel: BudgetsViewModel,
    onChanged: () -> Unit,
    onDeleteCommitted: DeleteUndoHandler,
) {
    val state by viewModel.state.collectAsState()
    // Loaded with the page, so its budget action opens the sheet at once.
    LaunchedEffect(viewModel) { viewModel.onScreenShown() }
    LaunchedEffect(state.revision) {
        if (state.revision > 0) onChanged()
    }
    BudgetFormSheet(state = state, viewModel = viewModel)
    BudgetArchiveDialog(state = state, viewModel = viewModel, onDeleteCommitted = onDeleteCommitted)
}

@Composable
fun BudgetArchiveDialog(state: BudgetsUiState, viewModel: BudgetsViewModel, onDeleteCommitted: DeleteUndoHandler) {
    state.archiveCandidate ?: return
    OpenDialogs.Track()
    AlertDialog(
        onDismissRequest = viewModel::onArchiveDismissed,
        title = { Text(text = stringResource(Res.string.budget_archive_confirm_title)) },
        text = { Text(text = stringResource(Res.string.budget_archive_warning)) },
        confirmButton = {
            DestructiveTextButton(onClick = { viewModel.onArchiveConfirmed(onSuccess = onDeleteCommitted) }) {
                Text(text = stringResource(Res.string.common_archive))
            }
        },
        dismissButton = {
            AppTextButton(onClick = viewModel::onArchiveDismissed) {
                Text(text = stringResource(Res.string.common_cancel))
            }
        },
    )
}

/**
 * The month on the forest hero: what has been spent of the plan, the plan as one bar split into
 * its parts, under it what is left and what that leaves per day while the month is open, and one
 * sentence on where the month is heading or how it ended. Without a plan it shows the spending
 * and offers one.
 */
@Composable
fun PlanHero(
    plan: BudgetMonthPlan,
    month: YearMonth,
    activityMonths: List<YearMonth>,
    monthIsOpen: Boolean,
    onMonthSelected: (YearMonth) -> Unit,
    onEditPlan: () -> Unit,
    onCreatePlan: () -> Unit,
    onOpenRecurring: () -> Unit,
) {
    val colors = FinanceTheme.colors
    val total = plan.plan.total
    val planned = total.plannedCents
    val hasPlan = plan.total != null || plan.compartments.isNotEmpty()
    ListHero(
        // The page already says budgets and the picker names the month.
        eyebrow = stringResource(if (monthIsOpen) Res.string.budget_plan_eyebrow_this_month else Res.string.budget_spend_eyebrow),
        cents = if (planned == null) plan.plan.allActualCents else total.actualCents,
        watermark = Icons.Outlined.AccountBalanceWallet,
        eyebrowTrailing = {
            HeroMonthPicker(month = month, months = activityMonths.ifEmpty { listOf(month) }, onMonthSelected = onMonthSelected)
        },
    ) {
        HeroCaption(
            text = when {
                planned != null -> stringResource(Res.string.budget_forecast_of_limit, formatEuroCents(planned))
                hasPlan -> stringResource(Res.string.budget_plan_no_total)
                else -> stringResource(Res.string.budget_plan_empty)
            },
        )
        if (!hasPlan || planned == null) {
            Spacer(modifier = Modifier.height(12.dp))
            HeroPill(
                text = stringResource(if (hasPlan) Res.string.budget_plan_define_total else Res.string.budget_plan_create),
                onClick = if (hasPlan) onEditPlan else onCreatePlan,
            )
        }
        if (planned != null && monthIsOpen) {
            Spacer(Modifier.height(10.dp))
            plan.plan.weekOn(LocalDate.now())?.let { HeroCaption(weekText(it)) }
            HeroCaption(monthText(plan.plan))
            if ((plan.plan.ordinaryBudgetCents ?: 1L) <= 0) HeroCaption(stringResource(Res.string.plan_fit))
            HeroPill(stringResource(Res.string.plan_edit), onEditPlan)
            HeroLink(stringResource(Res.string.nav_recurring), onOpenRecurring)
        }
    }
}

@Composable
private fun HeroLink(text: String, onClick: () -> Unit) {
    val color = FinanceTheme.colors.heroOnSurface.copy(alpha = HERO_MUTED_ALPHA)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
    ) {
        Icon(imageVector = Icons.Outlined.Repeat, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Text(text = text, color = color, style = MaterialTheme.typography.bodyMedium)
        Icon(imageVector = Icons.Outlined.ChevronRight, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
    }
}

/** A light pill on the hero for the one thing to do there. */
@Composable
internal fun HeroPill(text: String, onClick: () -> Unit) {
    val colors = FinanceTheme.colors
    Text(
        text = text,
        color = colors.heroSurface,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier
            .background(colors.heroIncome, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

/**
 * How the month's limit becomes what is left for day-to-day spending, as one subtraction. A closed
 * month, or one without a limit, adds up what was spent instead. The payments behind it sit closed
 * underneath.
 */
@Composable
fun PlanBreakdown(plan: BudgetMonthPlan, monthIsOpen: Boolean) {
    val p = plan.plan
    val total = plan.total
    val left = p.monthLeftCents
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (monthIsOpen && total != null && left != null) {
            total.savingTargetCents?.let {
                PlanFigure(Res.string.plan_income, total.limitAmountCents + it)
                PlanFigure(Res.string.plan_saving_target, -it)
                HorizontalDivider(color = FinanceTheme.colors.cardBorder)
            }
            PlanFigure(Res.string.plan_total, total.limitAmountCents)
            PlanFigure(Res.string.plan_commit, -p.commitmentsCents)
            if (p.provisionCents != 0L) PlanFigure(Res.string.plan_periodic, -p.provisionCents)
            PlanFigure(Res.string.plan_spent, -p.ordinaryCents)
            PlanResult(Res.string.plan_daily_left, left)
        } else {
            PlanFigure(Res.string.plan_spent, p.ordinaryCents)
            if (p.paidCommitmentCents != 0L) PlanFigure(Res.string.plan_actual_bill, p.paidCommitmentCents)
            if (p.periodicActualCents != 0L) PlanFigure(Res.string.plan_paid_periodic, p.periodicActualCents)
            if (p.excludedCents != 0L) PlanFigure(Res.string.plan_excluded, p.excludedCents)
            PlanResult(Res.string.plan_actual, p.allActualCents)
        }
        if (p.bills.isNotEmpty()) {
            var open by rememberSaveable { mutableStateOf(false) }
            FormDisclosure(open = open, onToggle = { open = !open }, label = stringResource(Res.string.plan_details)) {
                PlanPayments(p)
            }
        }
    }
}

/** The recurring payments behind the plan: what is already paid, then each one still to come. */
@Composable
internal fun PlanPayments(p: MonthPlan) {
    if (p.paidCommitmentCents != 0L) PlanFigure(Res.string.plan_actual_bill, p.paidCommitmentCents)
    if (p.periodicActualCents != 0L) {
        PlanFigure(Res.string.plan_paid_periodic, p.periodicActualCents)
        PlanFigure(Res.string.plan_actual_gap, p.periodicActualCents - p.provisionCents)
    }
    if (p.provisionCents > 0) PlanNote(stringResource(Res.string.plan_provision_note))
    val bills = p.bills.sortedBy { it.date }
    bills.forEachIndexed { index, bill -> BillRow(bill, isLast = index == bills.lastIndex) }
}

/** One payment behind the plan: what it costs the owner, when, and only the extras it has. */
@Composable
private fun BillRow(bill: Bill, isLast: Boolean) {
    val t = bill.template
    val owner = bill.ownerCents
    val cash = t.expectedAmountCents?.takeIf { !bill.paid && it != owner && t.splitConfig?.payer == "user" }
    EntityListRow(
        leading = {},
        title = t.name ?: t.payee ?: t.categoryName ?: stringResource(Res.string.common_no_category),
        subtitle = stringResource(if (bill.paid) Res.string.plan_paid else Res.string.plan_due) +
            " · " + formatCompactDateRelative(bill.date.toString()),
        below = {
            if (bill.refundCents > 0 && owner != null) PlanNote(
                stringResource(Res.string.plan_pending, formatEuroCents(bill.refundCents)) + " · " +
                    stringResource(Res.string.plan_estimate_net, formatEuroCents(owner - bill.refundCents)),
            )
            bill.provisionCents?.let { PlanNote(stringResource(Res.string.plan_periodic) + " · " + formatEuroCents(it)) }
            cash?.let { PlanNote(stringResource(Res.string.plan_cash, formatEuroCents(it))) }
        },
        dividerInset = 0.dp,
        isLast = isLast,
        onClick = null,
        trailing = {
            if (owner == null) PlanNote(stringResource(Res.string.plan_missing))
            else MoneyText(cents = owner, style = MaterialTheme.typography.titleMedium)
        },
    )
}

/** What the month has really saved so far: the figure, what it comes from, and what weighs on it. */
@Composable
fun SavingSummary(
    plan: BudgetMonthPlan,
    tripCents: Long,
    monthIsOpen: Boolean,
) {
    val p = plan.plan
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PlanFigure(Res.string.plan_received, p.actualIncomeCents)
        PlanFigure(Res.string.plan_actual, -p.allActualCents)
        PlanResult(Res.string.plan_saved, p.realisedSavingCents)
        plan.total?.savingTargetCents?.let { PlanFigure(Res.string.plan_saving_target, it) }
        if (monthIsOpen && p.excludedCents != 0L) PlanFigure(Res.string.plan_excluded, p.excludedCents)
        if (monthIsOpen && tripCents > 0) PlanFigure(Res.string.plan_trips, tripCents)
    }
}

@Composable
internal fun PlanFigure(label: StringResource, cents: Long) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.bodyMedium,
            color = FinanceTheme.colors.mutedText,
            modifier = Modifier.weight(1f).alignByBaseline(),
        )
        MoneyText(cents = cents, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.alignByBaseline())
    }
}

/** What the figures above it come to. */
@Composable
internal fun PlanResult(label: StringResource, cents: Long) {
    HorizontalDivider(color = FinanceTheme.colors.cardBorder)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f).alignByBaseline(),
        )
        MoneyText(
            cents = cents,
            color = if (cents < 0L) FinanceTheme.colors.debt else MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.alignByBaseline(),
        )
    }
}

@Composable
internal fun PlanNote(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = FinanceTheme.colors.mutedText)
}

/** A yearly limit: what it has spent of its limit, with a bar in its status colour. */
@Composable
fun LimitRow(
    evaluation: BudgetEvaluation,
    leading: @Composable () -> Unit,
    subtitle: String,
    isLast: Boolean,
    onClick: () -> Unit,
) {
    EntityListRow(
        leading = leading,
        title = evaluation.budget.displayName ?: stringResource(Res.string.common_no_category),
        below = {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = FinanceTheme.colors.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        footer = { PlanRowBar(fraction = evaluation.progressFraction(), color = evaluation.status.color()) },
        isLast = isLast,
        onClick = onClick,
        trailing = { SpentOfPlanned(actualCents = evaluation.actualCents, plannedCents = evaluation.budget.limitAmountCents) },
    )
}

@Composable
internal fun SpentOfPlanned(actualCents: Long, plannedCents: Long?) {
    Column(horizontalAlignment = Alignment.End) {
        MoneyText(cents = actualCents, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
        if (plannedCents != null) {
            Text(
                text = stringResource(Res.string.budget_forecast_of_limit, formatEuroCents(plannedCents)),
                style = MaterialTheme.typography.bodySmall,
                color = FinanceTheme.colors.mutedText,
            )
        }
    }
}

/** [dueFraction], where what is still to be paid would take it, shows paler. */
@Composable
internal fun PlanRowBar(fraction: Float, color: Color, dueFraction: Float = 0f) {
    val track = FinanceTheme.colors.progressTrack
    Canvas(modifier = Modifier.fillMaxWidth().height(6.dp)) {
        val barTop = 0f
        val barHeight = size.height
        val radius = CornerRadius(barHeight / 2)
        drawRoundRect(track, topLeft = Offset(0f, barTop), size = Size(size.width, barHeight), cornerRadius = radius)
        if (dueFraction > fraction) {
            drawRoundRect(color.copy(alpha = 0.35f), topLeft = Offset(0f, barTop), size = Size(size.width * dueFraction, barHeight), cornerRadius = radius)
        }
        if (fraction > 0f) {
            drawRoundRect(color, topLeft = Offset(0f, barTop), size = Size(size.width * fraction, barHeight), cornerRadius = radius)
        }
    }
}

internal fun progressOf(actualCents: Long, plannedCents: Long?): Float =
    if (plannedCents == null || plannedCents <= 0L) 0f else (actualCents.toFloat() / plannedCents).coerceIn(0f, 1f)

/** The first partida whose parent category is a partida too, as (child, parent) names. */
fun overlapNames(plan: BudgetMonthPlan, categories: List<CategoryRecord>): Pair<String, String>? {
    if (plan.overlappingBudgetIds.isEmpty()) return null
    val byCategory = plan.compartments.associateBy { it.categoryId }
    val parentOf = categories.associate { it.id to it.parentId }
    val child = plan.compartments.firstOrNull { parentOf[it.categoryId]?.let(byCategory::containsKey) == true } ?: return null
    val parent = byCategory.getValue(parentOf[child.categoryId])
    return (child.displayName.orEmpty()) to (parent.displayName.orEmpty())
}

/**
 * A budget's create/edit sheet, shaped by what it is: the month's total (with what it counts), a
 * partida or yearly limit (a category and its amount, with what recent months suggest), or a trip.
 */
@Composable
fun BudgetFormSheet(state: BudgetsUiState, viewModel: BudgetsViewModel) {
    var detailsOpen by rememberSaveable(state.form?.id) { mutableStateOf(false) }
    EntityFormSheet(
        form = state.form,
        key = { it.id ?: "new-${it.scope}-${it.period}" },
        changed = { initial, current -> initial.withoutErrors() != current.withoutErrors() },
        onDiscard = viewModel::onFormDismissed,
        onSave = viewModel::onSaveClicked,
        title = { stringResource(it.titleRes()) },
        saveLabel = { stringResource(if (it.id == null) Res.string.budget_save_new else Res.string.budget_save_changes) },
        onDelete = state.form?.id?.let { { _: BudgetFormState -> viewModel.onDeleteEditingBudgetClicked() } },
    ) { form ->
        val edit = viewModel::onFormChanged
        if (form.errorMessage != null) { InlineFailureBanner(messageRes = Res.string.failure_save_budget) }
        if (form.errorField == null && form.errorRes != null) {
            InlineBanner(kind = BannerKind.Error, text = stringResource(form.errorRes))
        }
        when (form.scope) {
            BudgetScope.OVERALL_MONTH -> {
                TargetFields(form.income, form.target, state.plan) { income, target ->
                    edit(form.copy(income = income, target = target))
                }
                if (form.target.isBlank()) LimitField(form, stringResource(Res.string.budget_field_total), edit)
                state.history?.let { history ->
                    val proposed = planLimit(form.limit, form.income, form.target)
                    SpendingHistoryChart(months = history.months, values = history.total, plannedText = proposed?.takeIf { it > 0 }?.let(::formatEuroInput).orEmpty())
                }
                val summary = listOfNotNull(
                    stringResource(Res.string.budget_include_trip_expenses).takeIf { form.includeTripExpenses },
                ).joinToString(" · ")
                FormDisclosure(open = detailsOpen, onToggle = { detailsOpen = !detailsOpen }, summary = summary) {
                    FormToggleRow(
                        label = stringResource(Res.string.budget_include_trip_expenses),
                        checked = form.includeTripExpenses,
                        onCheckedChange = { edit(form.copy(includeTripExpenses = it)) },
                    )
                    FormToggleRow(
                        label = stringResource(Res.string.budget_include_extraordinary_expenses),
                        checked = form.includeExtraordinaryExpenses,
                        onCheckedChange = { edit(form.copy(includeExtraordinaryExpenses = it)) },
                    )
                }
            }
            BudgetScope.CATEGORY -> {
                val categoryError = form.errorField == BudgetFormField.CATEGORY
                FormSelect(
                    label = stringResource(Res.string.budget_field_category),
                    // A parent stays selectable, counting its subcategories; they sit indented beneath it.
                    options = state.categories.inPickerHierarchyOrder().map { (category, indented) ->
                        SelectOption(
                            id = category.id,
                            label = category.name,
                            leading = {
                                IconChip(
                                    icon = categoryIcon(category.icon),
                                    contentDescription = null,
                                    color = categoryColor(category.color),
                                    size = 24.dp,
                                )
                            },
                            indented = indented,
                        )
                    },
                    selectedId = form.categoryId,
                    onSelect = { edit(form.copy(categoryId = it)) },
                    modifier = Modifier.scrollToWhen(categoryError),
                    isError = categoryError,
                    supportingText = form.errorRes?.takeIf { categoryError }?.let { stringResource(it) },
                )
                LimitField(form = form, label = stringResource(Res.string.budget_field_limit), onChange = edit)
                SpendingSuggestion(form = form, recent = state.recentSpending, onUse = { edit(form.copy(limit = it)) })
                val history = state.history
                val categoryId = form.categoryId
                if (history != null && categoryId != null && form.period == BudgetPeriod.MONTHLY) {
                    SpendingHistoryChart(
                        months = history.months,
                        values = history.byCategory[categoryId] ?: List(history.months.size) { 0L },
                        plannedText = form.limit,
                    )
                }
            }
            BudgetScope.TRIP -> {
                val tripError = form.errorField == BudgetFormField.TRIP
                FormSelect(
                    label = stringResource(Res.string.budget_field_trip),
                    options = state.trips.map { trip ->
                        SelectOption(
                            id = trip.id,
                            label = trip.name,
                            leading = {
                                IconChip(
                                    icon = trip.type.icon(),
                                    contentDescription = null,
                                    color = categoryColor(trip.color),
                                    size = 24.dp,
                                )
                            },
                        )
                    },
                    selectedId = form.tripId,
                    onSelect = { edit(form.copy(tripId = it)) },
                    modifier = Modifier.scrollToWhen(tripError),
                    isError = tripError,
                    supportingText = form.errorRes?.takeIf { tripError }?.let { stringResource(it) },
                )
                LimitField(form = form, label = stringResource(Res.string.budget_field_limit), onChange = edit)
            }
        }
    }
}

@Composable
private fun LimitField(form: BudgetFormState, label: String, onChange: (BudgetFormState) -> Unit) {
    val limitError = form.errorField == BudgetFormField.LIMIT
    AppTextField(
        value = form.limit,
        onValueChange = { onChange(form.copy(limit = it)) },
        label = { Text(text = label) },
        prefix = { Text(text = "€") },
        singleLine = true,
        isError = limitError,
        supportingText = form.errorRes?.takeIf { limitError }?.let { { Text(text = stringResource(it)) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().scrollToWhen(limitError),
    )
}

@Composable
private fun TargetFields(income: String, target: String, plan: BudgetMonthPlan?, edit: (String, String) -> Unit) {
    AppTextField(value = income, onValueChange = { edit(it, target) },
        label = { Text(stringResource(Res.string.plan_income)) }, singleLine = true)
    AppTextField(value = target, onValueChange = { edit(income, it) },
        label = { Text(stringResource(Res.string.plan_target)) }, singleLine = true)
    if (target.isBlank()) Text(stringResource(Res.string.plan_manual)) else {
        val total = planLimit("", income, target)
        if (total == null || total <= 0) Text(stringResource(Res.string.plan_invalid), color = FinanceTheme.colors.debt)
        else PlanFigure(Res.string.plan_total, total)
        val regular = plan?.plan?.regularIncomeCents ?: 0L
        val proposed = planLimit("", formatEuroInput(regular), target)
        if (regular > 0 && proposed != null && proposed != total) {
            AppTextButton(onClick = { edit(formatEuroInput(regular), target) }) {
                Text(stringResource(Res.string.plan_proposed, formatEuroCents(regular), formatEuroCents(proposed)))
            }
        }
    }
}

/**
 * The months before this one against the amount being set: a bar per month (in the debt colour
 * where it went over), a dashed line at the amount, and how often it went over and the average.
 * The line moves as the amount is typed.
 */
@Composable
fun SpendingHistoryChart(months: List<YearMonth>, values: List<Long>, plannedText: String) {
    if (months.isEmpty() || values.all { it == 0L }) return
    val colors = FinanceTheme.colors
    val planned = parseEuroCents(plannedText, allowNegative = false)?.takeIf { it > 0L }
    val barColor = MaterialTheme.colorScheme.primary
    val lineColor = colors.mutedText
    val debt = colors.debt
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(Res.string.budget_history_title, months.size),
            style = MaterialTheme.typography.labelMedium,
            color = colors.mutedText,
        )
        Canvas(modifier = Modifier.fillMaxWidth().height(70.dp)) {
            val top = maxOf(values.max(), planned ?: 0L).coerceAtLeast(1L).toFloat()
            // Headroom, so a line at the very top stays clear of the title above it.
            val chartHeight = size.height - 6.dp.toPx()
            val slot = size.width / values.size
            val barWidth = slot * 0.5f
            values.forEachIndexed { index, cents ->
                val height = chartHeight * cents / top
                drawRoundRect(
                    color = if (planned != null && cents > planned) debt else barColor,
                    topLeft = Offset(index * slot + (slot - barWidth) / 2f, size.height - height),
                    size = Size(barWidth, height),
                    cornerRadius = CornerRadius(3.dp.toPx()),
                )
            }
            planned?.let {
                val y = size.height - chartHeight * it / top
                drawLine(
                    color = lineColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            months.forEach { month ->
                Text(
                    text = formatShortMonth(month),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.mutedText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        val average = formatEuroCents(values.sum() / values.size)
        Text(
            text = planned?.let { limit ->
                stringResource(Res.string.budget_history_over, values.count { it > limit }, values.size, average)
            } ?: stringResource(Res.string.budget_history_average, average),
            style = MaterialTheme.typography.bodySmall,
            color = colors.mutedText,
        )
    }
}

/** What the chosen category spent recently, per month (or at that pace over a year), one tap from being the amount. */
@Composable
private fun SpendingSuggestion(form: BudgetFormState, recent: RecentSpending?, onUse: (String) -> Unit) {
    val monthly = form.categoryId?.let { recent?.byCategory?.get(it) }?.takeIf { it > 0L } ?: return
    val yearly = form.period == BudgetPeriod.YEARLY
    val suggested = roundUpToTen(if (yearly) monthly * 12 else monthly)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(
                if (yearly) Res.string.budget_suggestion_yearly else Res.string.budget_suggestion_monthly,
                formatEuroCents(suggested),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = FinanceTheme.colors.mutedText,
            modifier = Modifier.weight(1f),
        )
        AppTextButton(onClick = { onUse(formatEuroInput(suggested)) }) {
            Text(text = stringResource(Res.string.budget_suggestion_use))
        }
    }
}

/**
 * A proposed plan to adjust before creating it: the categories that spend most as partides (each
 * can be left out or changed), what that leaves for the rest, and the total.
 */
@Composable
fun PlanSetupSheet(state: BudgetsUiState, viewModel: BudgetsViewModel) {
    EntityFormSheet(
        form = state.planSetup,
        key = { "plan-setup" },
        changed = { initial, current ->
            initial.rows != current.rows || initial.total != current.total ||
                initial.income != current.income || initial.target != current.target
        },
        onDiscard = viewModel::onPlanSetupDismissed,
        onSave = viewModel::onPlanSetupSaved,
        title = { stringResource(Res.string.budget_plan_create) },
        saveLabel = { stringResource(Res.string.budget_plan_create) },
        saving = { it.isSaving },
    ) { setup ->
        val edit = viewModel::onPlanSetupChanged
        if (setup.errorMessage != null) { InlineFailureBanner(messageRes = Res.string.failure_save_budget) }
        setup.errorRes?.let { InlineBanner(kind = BannerKind.Error, text = stringResource(it)) }
        Text(
            text = stringResource(Res.string.budget_setup_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = FinanceTheme.colors.mutedText,
        )
        setup.rows.forEachIndexed { index, row ->
            val category = state.categories.firstOrNull { it.id == row.categoryId } ?: return@forEachIndexed
            val update = { changed: PlanSetupRow -> edit(setup.copy(rows = setup.rows.toMutableList().also { it[index] = changed })) }
            SetupLine(
                leading = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = row.selected, onCheckedChange = { update(row.copy(selected = it)) })
                        IdentityIconTile(icon = categoryIcon(category.icon), color = categoryColor(category.color), size = 36.dp)
                    }
                },
                title = category.name,
            ) {
                AppTextField(
                    value = row.amount,
                    onValueChange = { update(row.copy(amount = it)) },
                    enabled = row.selected,
                    prefix = { Text(text = "€") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.width(124.dp),
                )
            }
        }
        TargetFields(setup.income, setup.target, state.plan) { income, target ->
            edit(setup.copy(income = income, target = target))
        }
        if (setup.target.isBlank()) AppTextField(
            value = setup.total,
            onValueChange = { edit(setup.copy(total = it)) },
            label = { Text(text = stringResource(Res.string.budget_field_total)) },
            prefix = { Text(text = "€") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SetupLine(leading: @Composable () -> Unit, title: String, trailing: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        leading()
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

private fun BudgetFormState.titleRes(): StringResource = when {
    scope == BudgetScope.OVERALL_MONTH -> Res.string.budget_total_title
    scope == BudgetScope.TRIP -> Res.string.budget_trip_title
    period == BudgetPeriod.YEARLY -> if (id == null) Res.string.budget_add_yearly else Res.string.budget_edit_yearly_title
    else -> if (id == null) Res.string.budget_list_add else Res.string.budget_edit_part_title
}

private fun BudgetFormState.withoutErrors(): BudgetFormState = copy(errorRes = null, errorField = null, errorMessage = null)
