package com.gestorfinances.app.ui.budgets

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gestorfinances.app.data.db.PlanDetails
import com.gestorfinances.app.data.repository.BudgetMonthPlan
import com.gestorfinances.app.data.repository.BudgetPeriod
import com.gestorfinances.app.data.repository.BudgetScope
import com.gestorfinances.app.data.repository.BudgetSummary
import com.gestorfinances.app.data.repository.TemplateStatus
import com.gestorfinances.app.domain.rules.Bill
import com.gestorfinances.app.domain.rules.MonthPlan
import com.gestorfinances.app.domain.rules.PlanPart
import com.gestorfinances.app.domain.rules.PlanStatus
import com.gestorfinances.app.domain.rules.PlanWeek
import com.gestorfinances.app.ui.common.BannerKind
import com.gestorfinances.app.ui.common.EntityActionPill
import com.gestorfinances.app.ui.common.EntityListRow
import com.gestorfinances.app.ui.common.EntityMenuAction
import com.gestorfinances.app.ui.common.HERO_MUTED_ALPHA
import com.gestorfinances.app.ui.common.HeroCaption
import com.gestorfinances.app.ui.common.HeroMonthPicker
import com.gestorfinances.app.ui.common.IdentityIconTile
import com.gestorfinances.app.ui.common.InlineBanner
import com.gestorfinances.app.ui.common.InlineFailureBanner
import com.gestorfinances.app.ui.common.LinkPill
import com.gestorfinances.app.ui.common.ListHero
import com.gestorfinances.app.ui.common.ListPage
import com.gestorfinances.app.ui.common.MoneyText
import com.gestorfinances.app.ui.common.SectionHeader
import com.gestorfinances.app.ui.common.SegmentedControl
import com.gestorfinances.app.ui.common.categoryIcon
import com.gestorfinances.app.ui.common.formatCompactDateRelative
import com.gestorfinances.app.ui.common.formatEuroCents
import com.gestorfinances.app.ui.common.formatMonth
import com.gestorfinances.app.ui.common.heroTint
import com.gestorfinances.app.ui.recurring.DATE_BADGE_INSET
import com.gestorfinances.app.ui.recurring.RecurringDateBadge
import com.gestorfinances.app.ui.theme.FinanceTheme
import com.gestorfinances.app.ui.theme.categoryColor
import com.gestorfinances.app.ui.theme.heroIdentityColor
import com.gestorfinances.app.ui.theme.themedIdentityColor
import com.gestorfinances.ui.resources.*
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

/** What the budget page shows under its panel, one at a time. */
private enum class BudgetTab(val label: StringResource) {
    CATEGORIES(Res.string.budget_tab_categories),
    WEEKS(Res.string.budget_tab_weeks),
    DUE(Res.string.budget_fixed_pending),
}

/**
 * The phone's budget page: the month as one bar parted by what took it, with what is left and what
 * is saved, and under it its categories against their limits, its weeks, or what is left to pay.
 */
@Composable
fun BudgetsContent(
    state: BudgetsUiState,
    modifier: Modifier,
    onBack: () -> Unit,
    onAddPart: () -> Unit,
    onEditPlan: () -> Unit,
    onCreatePlan: () -> Unit,
    onAddYearly: () -> Unit,
    onMonthSelected: (YearMonth) -> Unit,
    onEdit: (BudgetSummary) -> Unit,
    onOpenSaving: () -> Unit,
    onOpenRecurring: () -> Unit,
    onOpenCategory: (categoryId: String) -> Unit,
    onOpenMovement: (movementId: String) -> Unit,
    onRestToggled: () -> Unit,
    onRetry: () -> Unit,
) {
    val plan = state.plan
    var tab by rememberSaveable { mutableStateOf(BudgetTab.CATEGORIES) }
    // This week until another is opened, or none when it is folded.
    var pickedWeek by rememberSaveable(state.selectedMonth.toString()) { mutableStateOf<String?>(null) }
    ListPage(
        title = stringResource(Res.string.budget_list_title),
        onBack = onBack,
        // Without a monthly limit the panel itself offers to set one.
        addLabel = stringResource(Res.string.common_edit).takeIf { plan?.total != null },
        onAdd = onEditPlan,
        addIcon = null,
        modifier = modifier,
        menu = listOf(
            EntityMenuAction(stringResource(Res.string.budget_saving), onOpenSaving),
            EntityMenuAction(stringResource(Res.string.budget_add_yearly), onAddYearly),
        ),
    ) {
        if (state.errorMessage != null) {
            item { InlineFailureBanner(messageRes = Res.string.failure_load_budgets, onRetry = onRetry) }
        }
        if (plan == null) return@ListPage
        val monthIsOpen = !state.selectedMonth.isBefore(YearMonth.from(state.today))

        item {
            MonthHero(
                state, plan, monthIsOpen, onMonthSelected, onEditPlan, onCreatePlan,
                onOpenCategory, onOpenSaving, onOpenDue = { tab = BudgetTab.DUE },
            )
        }

        overlapNames(plan, state.categories)?.let { (child, parent) ->
            item { InlineBanner(kind = BannerKind.Alert, text = stringResource(Res.string.budget_plan_overlap, parent, child)) }
        }

        item(key = "tabs") {
            SegmentedControl(options = BudgetTab.entries, selected = tab, label = { stringResource(it.label) }, onSelect = { tab = it })
        }
        when (tab) {
            BudgetTab.CATEGORIES -> categories(state, plan, onAddPart, onEdit, onOpenCategory, onRestToggled)
            BudgetTab.WEEKS -> item(key = "weeks") {
                Column {
                    val weeks = plan.plan.weeks
                    weeks.forEachIndexed { index, week ->
                        val open = pickedWeek?.let { it == week.first.toString() } ?: (state.today in week.first..week.last)
                        WeekRow(
                            week = week,
                            state = state,
                            spending = plan.plan.ordinary.filter { it.net != 0L && LocalDate.parse(it.date) in week.first..week.last }.sortedByDescending { it.date },
                            open = open,
                            onToggle = { pickedWeek = if (open) "" else week.first.toString() },
                            onOpenMovement = onOpenMovement,
                            isLast = index == weeks.lastIndex,
                        )
                    }
                }
            }
            BudgetTab.DUE -> payments(state.selectedMonth, plan.plan, monthIsOpen, onOpenRecurring)
        }
    }
}

/** The month's limits, those gone over first and then the ones that take the most, what has none, and the yearly ones. */
private fun LazyListScope.categories(
    state: BudgetsUiState,
    plan: BudgetMonthPlan,
    onAddPart: () -> Unit,
    onEdit: (BudgetSummary) -> Unit,
    onOpenCategory: (String) -> Unit,
    onRestToggled: () -> Unit,
) {
    item(key = "limits") {
        // One item, so the rows sit flush and read as one list between their dividers.
        Column {
            if (plan.compartments.isEmpty()) PlanNote(stringResource(Res.string.budget_limits_empty))
            plan.compartments
                .map { it to plan.plan.compartments.getValue(it.id) }
                .sortedWith(compareBy({ (_, part) -> part.status != PlanStatus.OVER }, { (_, part) -> -part.actualCents }))
                .forEach { (budget, part) ->
                    TookRow(
                        leading = { IdentityIconTile(icon = categoryIcon(budget.categoryIcon), color = categoryColor(budget.categoryColor)) },
                        name = budget.displayName ?: stringResource(Res.string.common_no_category),
                        part = part,
                        color = themedIdentityColor(categoryColor(budget.categoryColor)),
                        onClick = { budget.categoryId?.let(onOpenCategory) },
                    )
                    HorizontalDivider(Modifier.padding(start = 52.dp), color = FinanceTheme.colors.cardBorder)
                }
            val (part, inside) = plan.rest
            if (part.actualCents != 0L || part.dueCents != 0L || part.plannedCents != null) {
                Rest(part, inside, state, onRestToggled, onOpenCategory)
            }
        }
    }
    item(key = "add-limit") {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            EntityActionPill(text = stringResource(Res.string.budget_list_add), onClick = onAddPart, icon = Icons.Outlined.Add)
        }
    }
    val yearly = state.evaluations.filter { it.budget.scope == BudgetScope.CATEGORY && it.budget.period == BudgetPeriod.YEARLY }
    if (yearly.isNotEmpty()) {
        item { SectionHeader(title = stringResource(Res.string.budget_yearly_categories)) }
        item(key = "yearly-rows") {
            Column {
                yearly.forEachIndexed { index, evaluation ->
                    LimitRow(
                        evaluation = evaluation,
                        leading = {
                            IdentityIconTile(
                                icon = categoryIcon(evaluation.budget.categoryIcon),
                                color = categoryColor(evaluation.budget.categoryColor),
                            )
                        },
                        subtitle = stringResource(
                            Res.string.budget_year_to_date,
                            state.selectedMonth.year,
                            formatMonth(state.selectedMonth).lowercase(),
                        ),
                        isLast = index == yearly.lastIndex,
                        onClick = { onEdit(evaluation.budget) },
                    )
                }
            }
        }
    }
}

/** The categories without a limit in the month, together against what the others leave, and each one inside. */
@Composable
private fun Rest(part: PlanPart, inside: List<Pair<String?, PlanPart>>, state: BudgetsUiState, onToggle: () -> Unit, onOpenCategory: (String) -> Unit) {
    val block = MaterialTheme.colorScheme.surfaceVariant
    Column(
        Modifier
            .padding(top = 4.dp)
            // A little wider than the rows, so its marks stay in line with theirs.
            .drawBehind {
                val out = 8.dp.toPx()
                drawRoundRect(block, Offset(-out, 0f), Size(size.width + out * 2, size.height), CornerRadius(14.dp.toPx()))
            },
    ) {
        TookRow(
            leading = { IdentityIconTile(icon = Icons.Outlined.MoreHoriz, color = categoryColor(null)) },
            name = stringResource(Res.string.budget_rest),
            part = part,
            color = themedIdentityColor(categoryColor(null)),
            open = state.restOpen.takeIf { inside.isNotEmpty() },
            onClick = onToggle,
        )
        Fold(state.restOpen) {
            inside.forEach { (id, own) ->
                val category = state.categories.firstOrNull { it.id == id }
                TookRow(
                    leading = {
                        Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) {
                            IdentityIconTile(icon = categoryIcon(category?.icon), color = categoryColor(category?.color), size = 30.dp)
                        }
                    },
                    name = category?.name ?: stringResource(Res.string.common_no_category),
                    part = own,
                    // Its part of the limit they share.
                    limitCents = part.plannedCents,
                    color = themedIdentityColor(categoryColor(category?.color)),
                    onClick = category?.let { { onOpenCategory(it.id) } },
                )
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun Fold(open: Boolean, content: @Composable ColumnScope.() -> Unit) {
    AnimatedVisibility(
        visible = open,
        enter = expandVertically(tween(FOLD_MILLIS), expandFrom = Alignment.Top) + fadeIn(tween(FOLD_MILLIS)),
        exit = shrinkVertically(tween(FOLD_MILLIS), shrinkTowards = Alignment.Top) + fadeOut(tween(FOLD_MILLIS)),
    ) { Column(content = content) }
}

private const val FOLD_MILLIS = 120

/**
 * What was spent, of its limit when it has one, over a bar that is paler where it is still to be
 * paid. [open] adds the arrow of a row that unfolds.
 */
@Composable
private fun TookRow(
    leading: (@Composable () -> Unit)?,
    name: String,
    part: PlanPart,
    color: Color,
    onClick: (() -> Unit)?,
    limitCents: Long? = part.plannedCents,
    open: Boolean? = null,
    strong: Boolean = false,
) {
    val colors = FinanceTheme.colors
    val over = part.status == PlanStatus.OVER
    val unfolded = open?.let { stringResource(if (it) Res.string.common_expanded else Res.string.common_collapsed) }
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) { if (unfolded != null) stateDescription = unfolded }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        name,
                        Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (strong) FontWeight.SemiBold else null,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (open != null) {
                        val turn by animateFloatAsState(if (open) 180f else 0f, tween(FOLD_MILLIS), label = "fold")
                        Icon(Icons.Outlined.ExpandMore, contentDescription = null, Modifier.size(20.dp).graphicsLayer { rotationZ = turn }, tint = colors.mutedText)
                    }
                }
                // With large text the two amounts would leave no room for the name.
                if (LocalDensity.current.fontScale > 1.15f) SpentOfPlanned(part.actualCents, part.plannedCents)
                else Row {
                    MoneyText(
                        cents = part.actualCents,
                        modifier = Modifier.alignByBaseline(),
                        color = if (over) colors.debt else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    part.plannedCents?.let {
                        Text(
                            " " + stringResource(Res.string.budget_forecast_of_limit, formatEuroCents(it)),
                            Modifier.alignByBaseline(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.mutedText,
                        )
                    }
                }
            }
            if (limitCents != null) PlanRowBar(
                fraction = if (over) 1f else progressOf(part.actualCents, limitCents),
                color = if (over) colors.debt else color,
                dueFraction = progressOf(part.actualCents + part.dueCents, limitCents),
            )
        }
    }
}

/** One week against its allowance, unfolding to what it went on. */
@Composable
private fun WeekRow(
    week: PlanWeek,
    state: BudgetsUiState,
    spending: List<PlanDetails>,
    open: Boolean,
    onToggle: () -> Unit,
    onOpenMovement: (String) -> Unit,
    isLast: Boolean,
) {
    val current = state.today in week.first..week.last
    Column(Modifier.alpha(if (week.first > state.today) 0.6f else 1f)) {
        TookRow(
            leading = null,
            name = when {
                current -> stringResource(Res.string.budget_this_week)
                week.first == week.last -> stringResource(Res.string.budget_week_days_one, "${week.first.dayOfMonth}")
                else -> stringResource(Res.string.budget_week_days, "${week.first.dayOfMonth}–${week.last.dayOfMonth}")
            },
            part = PlanPart(week.allowanceCents?.let { week.budgetCents }, week.spentCents),
            color = FinanceTheme.colors.income,
            open = open,
            strong = current,
            onClick = onToggle,
        )
        Fold(open) {
            if (spending.isEmpty()) PlanNote(stringResource(Res.string.budget_week_empty))
            spending.forEachIndexed { index, one ->
                val category = state.categories.firstOrNull { it.id == one.category_id }
                EntityListRow(
                    leading = { IdentityIconTile(icon = categoryIcon(category?.icon), color = categoryColor(category?.color), size = 30.dp) },
                    dividerInset = 42.dp,
                    title = one.name ?: one.payee ?: category?.name ?: stringResource(Res.string.common_no_category),
                    subtitle = formatCompactDateRelative(one.date, state.today),
                    isLast = index == spending.lastIndex,
                    onClick = { onOpenMovement(one.id) },
                    trailing = { MoneyText(cents = one.net, style = MaterialTheme.typography.titleSmall) },
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        if (!isLast) HorizontalDivider(color = FinanceTheme.colors.cardBorder)
    }
}

@Composable
private fun savingGoal(plan: BudgetMonthPlan): String =
    plan.total?.savingTargetCents?.let { stringResource(Res.string.budget_saving_goal, formatEuroCents(it)) }
        ?: stringResource(Res.string.budget_saving_no_goal)

/** The month on the forest hero: what it has spent of its limit, and [MonthBar] with all it went on. */
@Composable
private fun MonthHero(
    state: BudgetsUiState,
    plan: BudgetMonthPlan,
    monthIsOpen: Boolean,
    onMonthSelected: (YearMonth) -> Unit,
    onEditPlan: () -> Unit,
    onCreatePlan: () -> Unit,
    onOpenCategory: (String) -> Unit,
    onOpenSaving: () -> Unit,
    onOpenDue: () -> Unit,
) {
    val p = plan.plan
    val colors = FinanceTheme.colors
    val planned = p.total.plannedCents
    ListHero(
        eyebrow = stringResource(Res.string.budget_spend_eyebrow),
        cents = if (planned == null) p.allActualCents else p.total.actualCents,
        figureColor = if (p.total.status == PlanStatus.OVER) colors.heroDebt else colors.heroOnSurface,
        watermark = Icons.Outlined.AccountBalanceWallet,
        eyebrowTrailing = {
            HeroMonthPicker(
                month = state.selectedMonth,
                months = state.activityMonths.ifEmpty { listOf(state.selectedMonth) },
                onMonthSelected = onMonthSelected,
            )
        },
    ) {
        if (planned == null) {
            val hasLimits = plan.compartments.isNotEmpty()
            HeroCaption(stringResource(if (hasLimits) Res.string.budget_plan_no_total else Res.string.budget_plan_empty))
            Spacer(Modifier.height(12.dp))
            HeroPill(
                text = stringResource(if (hasLimits) Res.string.budget_plan_define_total else Res.string.budget_plan_create),
                onClick = if (hasLimits) onEditPlan else onCreatePlan,
            )
        } else {
            HeroCaption(stringResource(Res.string.budget_forecast_of_limit, formatEuroCents(planned)))
            if (monthIsOpen && (p.ordinaryBudgetCents ?: 1L) <= 0L) HeroCaption(stringResource(Res.string.budget_fixed_fill))
            Spacer(Modifier.height(14.dp))
            val whole = planned + (plan.savingGoalCents(monthIsOpen) ?: 0L).coerceAtLeast(0L)
            var picked by remember(state.selectedMonth) { mutableStateOf<String?>(null) }
            MonthBar(barParts(state, plan, monthIsOpen, whole, onOpenCategory, onOpenSaving, onOpenDue), whole, picked) { picked = it }
        }
    }
}

/** A stretch of the month's bar and what is told of it when it is picked. */
private class BarPart(
    val key: String,
    val name: String,
    val cents: Long,
    val color: Color,
    val icon: ImageVector? = null,
    val note: String? = null,
    val onOpen: (() -> Unit)? = null,
)

/** Where all that comes in goes: each category, what is to be paid or spent, and at the end what is kept. */
@Composable
private fun barParts(
    state: BudgetsUiState,
    plan: BudgetMonthPlan,
    monthIsOpen: Boolean,
    whole: Long,
    onOpenCategory: (String) -> Unit,
    onOpenSaving: () -> Unit,
    onOpenDue: () -> Unit,
): List<BarPart> {
    val p = plan.plan
    val onHero = FinanceTheme.colors.heroOnSurface
    val faint = heroTint(onHero, 0.45f)
    val categories = state.categories.associateBy { it.id }
    val limited = plan.compartments.map { it.categoryId }.toSet()
    val none = stringResource(Res.string.common_no_category)
    val tripsToCome = if (monthIsOpen) state.tripCents else 0L
    // A limit inside another's is already counted there.
    val limits = plan.compartments.filter { categories[it.categoryId]?.parentId !in limited }.map { budget ->
        val part = p.compartments.getValue(budget.id)
        val limit = budget.limitAmountCents
        BarPart(
            key = "limit ${budget.id}",
            name = budget.displayName ?: none,
            cents = part.actualCents,
            color = heroIdentityColor(categoryColor(budget.categoryColor)),
            icon = categoryIcon(budget.categoryIcon),
            note = if (part.actualCents > limit) stringResource(Res.string.budget_part_over, formatEuroCents(part.actualCents - limit))
            else stringResource(Res.string.budget_limit_of, formatEuroCents(limit)),
            onOpen = budget.categoryId?.let { { onOpenCategory(it) } },
        )
    }.sortedByDescending { it.cents }
    // Those too small to tell apart go together.
    val (others, small) = plan.rest.categories.partition { (_, part) -> part.actualCents >= whole / 50 }
    val rest = others.map { (id, part) ->
        val category = categories[id]
        BarPart(
            key = "rest $id",
            name = category?.name ?: none,
            cents = part.actualCents,
            color = heroIdentityColor(categoryColor(category?.color)),
            icon = categoryIcon(category?.icon),
            note = stringResource(Res.string.budget_in_rest),
            onOpen = category?.let { { onOpenCategory(it.id) } },
        )
    }
    val due = p.bills.filter { !it.paid && !it.periodic }
    val week = p.weekOn(state.today)
    return limits + rest + listOf(
        BarPart(
            "small", stringResource(Res.string.budget_rest), small.sumOf { (_, part) -> part.actualCents }, heroIdentityColor(categoryColor(null)),
            note = small.filter { (_, part) -> part.actualCents > 0L }.joinToString { (id) -> categories[id]?.name ?: none },
        ),
        BarPart("outside", stringResource(Res.string.budget_outside), p.excludedCents, faint),
        BarPart(
            "due", stringResource(Res.string.budget_fixed_pending), p.total.dueCents, faint,
            note = due.map { it.template.run { name ?: payee ?: categoryName ?: none } }.distinct().joinToString(),
            onOpen = onOpenDue,
        ),
        BarPart("trips", stringResource(Res.string.budget_trips_to_come), tripsToCome, faint),
        // What the weeks to come share, so the two always agree.
        BarPart(
            LEFT, stringResource(Res.string.budget_to_spend), if (monthIsOpen) (p.monthLeftCents ?: 0L).coerceAtLeast(0L) else 0L, heroTint(onHero, 0.14f),
            note = week?.let { stringResource(Res.string.budget_this_week_left, formatEuroCents((it.budgetCents - it.spentCents).coerceAtLeast(0L))) },
        ),
        BarPart(
            "saving", stringResource(Res.string.budget_saving), plan.savingCents(monthIsOpen, tripsToCome), heroIdentityColor(FinanceTheme.colors.settlement),
            icon = Icons.Outlined.Savings,
            note = if (monthIsOpen) stringResource(Res.string.budget_if_all_spent) else savingGoal(plan),
            onOpen = onOpenSaving,
        ),
    )
}

private const val LEFT = "left"

/**
 * All of [whole], each part as long as what it took. A tap picks a part, or lets it go, and a finger
 * drawn along the bar goes from one to the next, however thin; the picked one is told underneath,
 * where it opens what stands behind it.
 */
@Composable
private fun MonthBar(parts: List<BarPart>, whole: Long, picked: String?, onPick: (String?) -> Unit) {
    val colors = FinanceTheme.colors
    val all = maxOf(1L, whole, parts.sumOf { if (it.key == LEFT) 0L else it.cents.coerceAtLeast(0L) })
    // One too thin to be told from an edge stays out.
    val seen = parts.filter { it.key != LEFT && it.cents >= maxOf(1L, all / 100) }
    val gap = all - seen.sumOf { it.cents }
    val (before, end) = seen.partition { it.key != "saving" }
    val left = parts.first { it.key == LEFT }
    // How long each one is; what is left takes the room the others leave.
    val shown = before.map { it to it.cents } + listOf(left to gap).filter { gap >= maxOf(1L, all / 100) } + end.map { it to it.cents }
    val stops = shown.map { (part, length) -> (part.key.takeIf { part.cents > 0L }) to length }
    val current by rememberUpdatedState(picked)
    val pick by rememberUpdatedState(onPick)
    fun at(x: Float, width: Int): String? {
        var from = 0L
        return stops.firstOrNull { (_, length) -> from += length; x / width * all < from }?.first
    }
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .pointerInput(stops) { detectTapGestures { tap -> at(tap.x, size.width).let { pick(it.takeIf { it != current }) } } }
            .pointerInput(stops) { detectHorizontalDragGestures { change, _ -> at(change.position.x, size.width)?.let { pick(it) } } },
        horizontalArrangement = Arrangement.spacedBy(1.5.dp),
    ) {
        shown.forEach { (part, length) ->
            val color by animateColorAsState(
                if (picked == null || picked == part.key) part.color else lerp(part.color, colors.heroSurface, 0.65f), tween(FOLD_MILLIS), label = "part",
            )
            val told = stringResource(Res.string.budget_saving_bar, part.name, formatEuroCents(part.cents))
            Box(
                Modifier
                    .weight(length.toFloat())
                    .fillMaxHeight()
                    .background(color)
                    .then(
                        if (part.cents <= 0L) Modifier else Modifier.semantics {
                            contentDescription = told
                            selected = picked == part.key
                            onClick { onPick(part.key.takeIf { it != picked }); true }
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (part.icon != null && length >= all * 0.08) Icon(part.icon, contentDescription = null, Modifier.size(18.dp), tint = colors.heroSurface)
            }
        }
    }
    val part = shown.firstOrNull { (part) -> part.key == picked }?.first
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .then(part?.onOpen?.let { Modifier.clickable(onClick = it) } ?: Modifier)
            // As tall empty as told, so picking does not move the page.
            .heightIn(min = 56.dp)
            .padding(top = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (part == null) HeroCaption(stringResource(Res.string.budget_bar_hint))
        else {
            Column(Modifier.weight(1f)) {
                Text(part.name, color = colors.heroOnSurface, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                part.note?.let { Text(it, color = colors.heroOnSurface.copy(alpha = HERO_MUTED_ALPHA), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Column(horizontalAlignment = Alignment.End) {
                MoneyText(cents = part.cents, color = colors.heroOnSurface, style = MaterialTheme.typography.titleSmall)
                HeroCaption(stringResource(Res.string.budget_bar_part, (part.cents * 100 / all).toInt()))
            }
            if (part.onOpen != null) Icon(Icons.Outlined.ChevronRight, contentDescription = null, Modifier.size(18.dp).align(Alignment.CenterVertically), tint = colors.heroOnSurface)
        }
    }
}

/** The bar that is [shown] at full strength. The debt colour fades less: much thinner it turns grey on the panel. */
@Composable
private fun heroBarColor(bad: Boolean, shown: Boolean): Color =
    if (bad) heroTint(FinanceTheme.colors.heroDebt, if (shown) 1f else 0.75f)
    else heroTint(FinanceTheme.colors.heroIncome, if (shown) 1f else 0.55f)

@Composable
private fun HeroBarLabel(text: String, strong: Boolean) {
    val onHero = FinanceTheme.colors.heroOnSurface
    Text(
        text,
        Modifier.clearAndSetSemantics {},
        color = if (strong) onHero else onHero.copy(alpha = HERO_MUTED_ALPHA),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (strong) FontWeight.Bold else null,
        maxLines = 1,
        softWrap = false,
    )
}

private val HERO_BAR_HEIGHT = 76.dp

/** What the month on the budget page has saved, and what it comes from. */
@Composable
fun BudgetSavingPage(
    viewModel: BudgetsViewModel,
    onBack: () -> Unit,
    onOpenGoals: () -> Unit,
    dataVersion: Long,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(viewModel, dataVersion) { viewModel.onScreenShown() }
    BudgetSavingContent(state, onBack, onOpenGoals, modifier)
}

@Composable
fun BudgetSavingContent(state: BudgetsUiState, onBack: () -> Unit, onOpenGoals: () -> Unit, modifier: Modifier = Modifier) {
    ListPage(
        title = stringResource(Res.string.budget_saving),
        onBack = onBack,
        addLabel = null,
        onAdd = {},
        actions = { LinkPill(text = stringResource(Res.string.budget_saving_goals), onClick = onOpenGoals) },
        modifier = modifier,
    ) {
        val plan = state.plan ?: return@ListPage
        saving(state, plan, monthIsOpen = !state.selectedMonth.isBefore(YearMonth.from(state.today)))
    }
}

/** The recurring payments: what the month still has to pay, what it sets aside for later ones, and those made. */
private fun LazyListScope.payments(month: YearMonth, p: MonthPlan, monthIsOpen: Boolean, onOpenRecurring: () -> Unit) {
    // A bill of last month stays in the plan while its refund is pending; it is not one of this month's.
    val paid = p.bills.filter { it.paid && YearMonth.from(it.date) == month }.sortedBy { it.date }
    val (later, due) = p.bills.filter { !it.paid }.sortedBy { it.date }.partition { it.periodic }
    // Payments whose recurring item was deleted have no name here, only an amount.
    val other = p.paidCommitmentCents + p.periodicActualCents - paid.sumOf { it.ownerCents ?: 0L }
    item(key = "due") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(
                title = formatMonth(month),
                trailing = { LinkPill(text = stringResource(Res.string.nav_recurring), onClick = onOpenRecurring) },
            )
            if (due.isEmpty()) Explanation(if (p.bills.isEmpty() && other == 0L && monthIsOpen) Res.string.budget_fixed_empty else Res.string.budget_due_none)
            BillRows(due, FinanceTheme.colors.alert)
        }
    }
    if (later.isNotEmpty()) item(key = "later") { Section(Res.string.budget_fixed_later) { BillRows(later, null) } }
    if (paid.isNotEmpty() || other != 0L) item(key = "paid") {
        Section(Res.string.budget_fixed_done) {
            BillRows(paid, FinanceTheme.colors.income)
            if (other != 0L) PlanFigure(Res.string.budget_fixed_other, other)
        }
    }
}

/**
 * The saving: what the month has kept so far beside the months before it, the income and spending
 * it comes from, and how the limit is set so that it reaches the target.
 */
private fun LazyListScope.saving(state: BudgetsUiState, plan: BudgetMonthPlan, monthIsOpen: Boolean) {
    val p = plan.plan
    val months = (5L downTo 0L).map(state.selectedMonth::minusMonths).dropWhile { it !in state.savings }
    item {
        ListHero(
            eyebrow = stringResource(if (monthIsOpen) Res.string.budget_saving_open else Res.string.budget_saving_closed),
            cents = p.realisedSavingCents,
            figureColor = if (p.realisedSavingCents < 0L) FinanceTheme.colors.heroDebt else FinanceTheme.colors.heroOnSurface,
            watermark = Icons.Outlined.Savings,
            beside = if (months.size < 2) null else { { SavingBars(months.map { it to (state.savings[it] ?: 0L) }) } },
        ) {
            HeroCaption(savingGoal(plan))
            if (months.size > 1) {
                Spacer(Modifier.height(12.dp))
                HeroCaption(stringResource(Res.string.budget_saving_before))
                MoneyText(
                    cents = state.savings[state.selectedMonth.minusMonths(1)] ?: 0L,
                    color = FinanceTheme.colors.heroOnSurface,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
    item {
        Section(Res.string.budget_saving_month) {
            val colors = FinanceTheme.colors
            val top = maxOf(p.actualIncomeCents, p.allActualCents)
            AmountBar(Res.string.plan_received, p.actualIncomeCents, top, colors.income)
            AmountBar(Res.string.plan_actual, p.allActualCents, top, colors.expense)
            AmountBar(Res.string.budget_saving, p.realisedSavingCents, top, if (p.realisedSavingCents < 0L) colors.debt else colors.settlement)
            if (monthIsOpen) Explanation(Res.string.budget_saving_month_why)
        }
    }
    if (monthIsOpen) item {
        val target = plan.total?.savingTargetCents
        Section(Res.string.budget_saving_plan) {
            if (target != null) SplitBar(
                listOf(
                    SplitPart(Res.string.plan_total, plan.total?.limitAmountCents ?: 0L, MaterialTheme.colorScheme.primary),
                    SplitPart(Res.string.plan_saving_target, target, FinanceTheme.colors.settlement),
                ),
            )
            Explanation(if (target != null) Res.string.budget_saving_plan_why else Res.string.budget_saving_plan_none)
        }
    }
    if (p.excludedCents != 0L || state.tripCents > 0L) item {
        Section(Res.string.budget_saving_outside) {
            if (p.excludedCents != 0L) PlanFigure(Res.string.budget_saving_outside_spent, p.excludedCents)
            if (state.tripCents > 0L) PlanFigure(Res.string.plan_trips, state.tripCents)
            Explanation(Res.string.budget_saving_outside_why)
        }
    }
}

@Composable
private fun Section(title: StringResource, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(title = stringResource(title))
        content()
    }
}

@Composable
private fun Explanation(text: StringResource) {
    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = FinanceTheme.colors.mutedText)
}

private class SplitPart(val label: StringResource, val cents: Long, val color: Color)

/** An amount as one bar shared out between [parts], each named under it. */
@Composable
private fun SplitBar(parts: List<SplitPart>) {
    val shown = parts.filter { it.cents > 0L }
    if (shown.isEmpty()) return
    Row(Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(5.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        shown.forEach { Box(Modifier.weight(it.cents.toFloat()).fillMaxHeight().background(it.color)) }
    }
    shown.forEach {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(10.dp).background(it.color, RoundedCornerShape(3.dp)))
            Text(stringResource(it.label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            MoneyText(cents = it.cents, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** A named amount over its bar, drawn against [top] so the ones under each other compare. */
@Composable
private fun AmountBar(label: StringResource, cents: Long, top: Long, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            Text(stringResource(label), Modifier.weight(1f).alignByBaseline(), style = MaterialTheme.typography.bodyLarge)
            MoneyText(cents = cents, modifier = Modifier.alignByBaseline(), style = MaterialTheme.typography.titleMedium)
        }
        Box(
            Modifier
                .fillMaxWidth(progressOf(abs(cents), top))
                .height(12.dp)
                .background(color, RoundedCornerShape(4.dp)),
        )
    }
}

/** What each month saved, up from the line or, when it spent more than it earned, down from it. */
@Composable
private fun SavingBars(months: List<Pair<YearMonth, Long>>) {
    val colors = FinanceTheme.colors
    val most = months.maxOf { it.second }.coerceAtLeast(0L)
    val least = -months.minOf { it.second }.coerceAtMost(0L)
    val range = (most + least).coerceAtLeast(1L).toFloat()
    val names = stringArrayResource(Res.array.analysis_month_short)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        months.forEachIndexed { index, (month, cents) ->
            val isShown = index == months.lastIndex
            val description = stringResource(Res.string.budget_saving_bar, formatMonth(month), formatEuroCents(cents))
            val bar = Modifier
                .fillMaxWidth()
                .height((HERO_BAR_HEIGHT * (abs(cents) / range)).coerceAtLeast(2.dp))
                .background(heroBarColor(cents < 0L, isShown), RoundedCornerShape(4.dp))
            Column(
                Modifier.weight(1f).clearAndSetSemantics { contentDescription = description },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.height(HERO_BAR_HEIGHT * (most / range)), contentAlignment = Alignment.BottomCenter) { if (cents >= 0L) Box(bar) }
                Box(Modifier.height(HERO_BAR_HEIGHT * (least / range)), contentAlignment = Alignment.TopCenter) { if (cents < 0L) Box(bar) }
                Spacer(Modifier.height(4.dp))
                HeroBarLabel(names.getOrElse(month.monthValue - 1) { "" }.take(1), isShown)
            }
        }
    }
}

@Composable
private fun BillRows(bills: List<Bill>, tone: Color?) {
    Column { bills.forEachIndexed { index, bill -> BillRow(bill, tone, isLast = index == bills.lastIndex) } }
}

/** One payment, its date marked as on the recurring page, with what it costs the owner. */
@Composable
private fun BillRow(bill: Bill, tone: Color?, isLast: Boolean) {
    val t = bill.template
    val owner = bill.ownerCents
    val fromAccount = t.expectedAmountCents?.takeIf { !bill.paid && it != owner && t.splitConfig?.payer == "user" }
    EntityListRow(
        leading = { RecurringDateBadge(date = bill.date.toString(), status = TemplateStatus.ACTIVE, tone = tone) },
        dividerInset = DATE_BADGE_INSET,
        title = t.name ?: t.payee ?: t.categoryName ?: stringResource(Res.string.common_no_category),
        subtitle = bill.provisionCents?.let { stringResource(Res.string.budget_fixed_share, formatEuroCents(it)) }
            ?: if (bill.periodic) stringResource(Res.string.budget_fixed_spread) else t.categoryName,
        below = {
            if (bill.refundCents > 0L) PlanNote(stringResource(Res.string.plan_pending, formatEuroCents(bill.refundCents)))
            fromAccount?.let { PlanNote(stringResource(Res.string.plan_cash, formatEuroCents(it))) }
        },
        isLast = isLast,
        onClick = null,
        trailing = {
            if (owner == null) PlanNote(stringResource(Res.string.plan_missing))
            else MoneyText(cents = owner, style = MaterialTheme.typography.titleMedium)
        },
    )
}

/** Home's budget: what this week has spent, as a bar of its allowance, and the month under it. It opens the budget page. */
@Composable
fun WeekSummary(plan: MonthPlan, today: LocalDate, onClick: () -> Unit) {
    val week = plan.weekOn(today) ?: return
    val colors = FinanceTheme.colors
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row {
            MoneyText(
                cents = week.spentCents,
                color = if (week.over) colors.debt else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.weight(1f).alignByBaseline(),
            )
            Text(
                text = stringResource(Res.string.budget_spent_of, formatEuroCents(week.budgetCents)),
                color = colors.mutedText,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.alignByBaseline(),
            )
        }
        PlanRowBar(
            fraction = if (week.over) 1f else progressOf(week.spentCents, week.budgetCents),
            color = if (week.over) colors.debt else MaterialTheme.colorScheme.primary,
        )
        val monthOver = plan.ordinaryCents > (plan.ordinaryBudgetCents ?: 0L)
        Text(monthText(plan), color = if (monthOver) colors.debt else colors.mutedText, style = MaterialTheme.typography.bodyMedium)
    }
}
