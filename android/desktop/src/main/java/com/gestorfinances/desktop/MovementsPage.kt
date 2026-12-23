package com.gestorfinances.desktop

import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandVertically
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FilterList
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gestorfinances.app.data.repository.MovementSummary
import com.gestorfinances.app.data.repository.MovementType
import com.gestorfinances.app.ui.common.AppTextButton
import com.gestorfinances.app.ui.common.BannerKind
import com.gestorfinances.app.ui.common.DestructiveButton
import com.gestorfinances.app.ui.common.FinanceCard
import com.gestorfinances.app.ui.common.FinanceFilterChip
import com.gestorfinances.app.ui.common.InlineBanner
import com.gestorfinances.app.ui.common.SecondaryButton
import com.gestorfinances.app.ui.common.SegmentedControl
import com.gestorfinances.app.ui.common.label
import com.gestorfinances.app.ui.common.parseIsoDateOrNull
import com.gestorfinances.app.ui.movements.AppTextField
import com.gestorfinances.app.ui.movements.FormDatePicker
import com.gestorfinances.app.ui.movements.FormSelect
import com.gestorfinances.app.ui.movements.MovementFilters
import com.gestorfinances.app.ui.movements.MovementOneTimeMode
import com.gestorfinances.app.ui.movements.MovementsUiState
import com.gestorfinances.app.ui.movements.MovementsViewModel
import com.gestorfinances.app.ui.movements.SelectOption
import com.gestorfinances.app.ui.movements.buildCategorySelectOptions
import com.gestorfinances.app.ui.movements.formLabel
import com.gestorfinances.app.ui.movements.hasForm
import com.gestorfinances.app.ui.movements.primaryMovementFilterTypes
import com.gestorfinances.app.ui.theme.FinanceTheme
import com.gestorfinances.desktop.resources.Res
import com.gestorfinances.desktop.resources.column_amount
import com.gestorfinances.desktop.resources.column_date
import com.gestorfinances.desktop.resources.column_name
import com.gestorfinances.desktop.resources.column_type
import com.gestorfinances.desktop.resources.movements_amount_max
import com.gestorfinances.desktop.resources.movements_amount_min
import com.gestorfinances.desktop.resources.movements_bulk_category
import com.gestorfinances.desktop.resources.movements_bulk_category_mixed
import com.gestorfinances.desktop.resources.movements_bulk_deselect
import com.gestorfinances.desktop.resources.movements_filter_one_time
import com.gestorfinances.desktop.resources.movements_filter_shared
import com.gestorfinances.desktop.resources.movements_selected
import com.gestorfinances.ui.resources.common_archive
import com.gestorfinances.ui.resources.common_clear_filters
import com.gestorfinances.ui.resources.common_no_category
import com.gestorfinances.ui.resources.common_retry
import com.gestorfinances.ui.resources.failure_load_movements
import com.gestorfinances.ui.resources.movement_empty_title
import com.gestorfinances.ui.resources.movement_field_category
import com.gestorfinances.ui.resources.movement_field_tag
import com.gestorfinances.ui.resources.movement_field_trip
import com.gestorfinances.ui.resources.movement_filter_account
import com.gestorfinances.ui.resources.movement_filter_all_accounts
import com.gestorfinances.ui.resources.movement_filter_all_categories
import com.gestorfinances.ui.resources.movement_filter_all_tags
import com.gestorfinances.ui.resources.movement_filter_all_trips
import com.gestorfinances.ui.resources.movement_filter_all_types
import com.gestorfinances.ui.resources.movement_filter_date_from
import com.gestorfinances.ui.resources.movement_filter_date_to
import com.gestorfinances.ui.resources.movement_filter_empty_body
import com.gestorfinances.ui.resources.movement_filter_empty_title
import com.gestorfinances.ui.resources.movement_filter_title
import com.gestorfinances.ui.resources.movement_list_title
import com.gestorfinances.ui.resources.movement_search_hint
import com.gestorfinances.ui.resources.recurring_list_title
import java.time.YearMonth
import org.jetbrains.compose.resources.stringResource
import com.gestorfinances.ui.resources.Res as SharedRes

private enum class SortBy { DATE, NAME, AMOUNT }

/** A choice in a filter that means "movements with no category", beside the categories themselves. */
private const val NO_CATEGORY = "__none__"

/** Two clicks on a row closer than this are one double click. */
private const val DOUBLE_CLICK_MILLIS = 400L

/**
 * The ledger as a table: search, a type switch and a panel of filters over it, columns that sort
 * and months as headings. Rows are picked as in any Windows list, by the pointer or the keys; the
 * one picked shows its detail at the side when the window has room ([detailBeside]) and as a
 * dialog when it has not, see [MovementDialogs]. Several can be acted on together.
 */
@Composable
internal fun MovementsPage(viewModel: MovementsViewModel, actions: MovementActions, detailBeside: Boolean) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(viewModel) { viewModel.onScreenShown() }
    val filters = state.filters
    var filtersOpen by remember { mutableStateOf(false) }
    var sortBy by remember { mutableStateOf(SortBy.DATE) }
    var ascending by remember { mutableStateOf(false) }
    val visible = remember(state.movements, filters) { state.visibleMovements }
    val sorted = remember(visible, sortBy, ascending) {
        when (sortBy) {
            // The ledger arrives newest first.
            SortBy.DATE -> if (ascending) visible.asReversed() else visible
            SortBy.NAME -> visible.sortedBy { (it.name ?: it.payee).orEmpty().lowercase() }.let { if (ascending) it else it.asReversed() }
            SortBy.AMOUNT -> visible.sortedBy { it.amountCents }.let { if (ascending) it else it.asReversed() }
        }
    }
    val order = remember(sorted) { sorted.map { it.id } }
    var selection by remember { mutableStateOf(RowSelection()) }
    val selected = remember(sorted, selection) { sorted.filter { it.id in selection.ids } }
    // Where the selection goes when what is picked is deleted.
    var afterDelete by remember { mutableStateOf<String?>(null) }

    fun showDetail(id: String?) {
        val movement = id?.let { sorted.firstOrNull { movement -> movement.id == it } }
        if (movement != null) viewModel.onDetailClicked(movement) else viewModel.onDetailDismissed()
    }

    fun pick(next: RowSelection) {
        afterDelete = null
        selection = next
        if (detailBeside) showDetail(next.single)
    }

    fun delete() {
        if (selected.isEmpty()) return
        afterDelete = selection.neighbour(order)
        actions.delete(selected)
    }

    // The page starts at its table, for the keys to work at once, unless it was opened to search.
    val shortcuts = LocalAppShortcuts.current
    var takeFocus by remember { mutableStateOf(!shortcuts.searching) }
    var wasBeside by remember { mutableStateOf(detailBeside) }
    // The rows changed under the selection: filtered out, deleted, or written again.
    LaunchedEffect(sorted, detailBeside) {
        if (state.isLoading) return@LaunchedEffect
        val kept = selection.within(order)
        val next = afterDelete
        if (kept.ids.isEmpty() && selection.ids.isNotEmpty() && next != null && next in order) {
            pick(RowSelection(setOf(next), next))
        } else {
            selection = kept
            // The panel follows the window's width; a detail open as a dialog is left as it is.
            if (detailBeside) showDetail(kept.single) else if (wasBeside) viewModel.onDetailDismissed()
        }
        wasBeside = detailBeside
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Toolbar(
            state = state,
            count = visible.size,
            filtersOpen = filtersOpen,
            onToggleFilters = { filtersOpen = !filtersOpen },
            onFilters = {
                takeFocus = false
                viewModel.onFiltersChanged(it)
            },
            onClear = viewModel::onClearFiltersClicked,
        )
        AnimatedVisibility(
            visible = filtersOpen,
            enter = expandVertically(tween(FILTER_PANEL_MILLIS)) + fadeIn(tween(FILTER_PANEL_MILLIS)),
            exit = shrinkVertically(tween(FILTER_PANEL_MILLIS)) + fadeOut(tween(FILTER_PANEL_MILLIS)),
        ) {
            FilterPanel(state, viewModel::onFiltersChanged)
        }
        // With no room at the side, what can be done to several goes over the table.
        if (!detailBeside && selected.size > 1) {
            FinanceCard(Modifier.fillMaxWidth()) {
                SelectionActions(selected, actions, onDelete = ::delete, onDeselect = { pick(RowSelection()) }, Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
        }
        when {
            state.errorMessage != null -> InlineBanner(
                kind = BannerKind.Error,
                text = stringResource(SharedRes.string.failure_load_movements),
                actionLabel = stringResource(SharedRes.string.common_retry),
                onAction = viewModel::onScreenShown,
            )
            // Read again after a change, the table stays where it was meanwhile.
            state.isLoading && state.movements.isEmpty() -> Unit
            visible.isEmpty() -> Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val narrowed = state.movements.isNotEmpty()
                Text(
                    stringResource(if (narrowed) SharedRes.string.movement_filter_empty_title else SharedRes.string.movement_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                if (narrowed) Text(stringResource(SharedRes.string.movement_filter_empty_body), color = FinanceTheme.colors.mutedText)
            }
            else -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MovementTable(
                    movements = sorted,
                    order = order,
                    sortBy = sortBy,
                    ascending = ascending,
                    onSort = { column ->
                        if (sortBy == column) ascending = !ascending else {
                            sortBy = column
                            ascending = column == SortBy.NAME
                        }
                    },
                    selection = selection,
                    onSelect = ::pick,
                    onOpen = { if (!detailBeside) viewModel.onDetailClicked(it) },
                    onDelete = ::delete,
                    actions = actions,
                    takeFocus = takeFocus,
                    onFocusTaken = { takeFocus = false },
                    modifier = Modifier.weight(1f),
                )
                if (detailBeside && selected.isNotEmpty()) {
                    if (selected.size > 1) {
                        SidePanel(stringResource(Res.string.movements_selected, selected.size), onClose = { pick(RowSelection()) }) {
                            SelectionActions(selected, actions, onDelete = ::delete, onDeselect = null, Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp))
                        }
                    } else if (state.detailMovement != null) {
                        SidePanel(title = null, onClose = { pick(RowSelection()) }) {
                            MovementDetail(state, viewModel, onEdit = { actions.edit(it) }, onDelete = ::delete)
                        }
                    }
                }
            }
        }
    }
}

/** The page's name and everything that narrows the table, on one line when it fits. */
@Composable
private fun Toolbar(
    state: MovementsUiState,
    count: Int,
    filtersOpen: Boolean,
    onToggleFilters: () -> Unit,
    onFilters: (MovementFilters) -> Unit,
    onClear: () -> Unit,
) {
    val filters = state.filters
    val types = @Composable {
        val allTypes = stringResource(SharedRes.string.movement_filter_all_types)
        SegmentedControl(
            options = listOf<MovementType?>(null) + primaryMovementFilterTypes,
            selected = filters.type,
            label = { it?.formLabel() ?: allTypes },
            onSelect = { onFilters(filters.copy(type = it)) },
            compact = true,
        )
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 980.dp
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(SharedRes.string.movement_list_title), style = MaterialTheme.typography.headlineSmall, maxLines = 1)
                if (!state.isLoading || state.movements.isNotEmpty()) {
                    Text(
                        count.toString(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = FinanceTheme.colors.mutedText,
                        modifier = Modifier.padding(start = 4.dp, end = 12.dp, top = 6.dp),
                    )
                }
                if (wide) types()
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    PageSearchField(
                        query = filters.query,
                        onQueryChange = { onFilters(filters.copy(query = it)) },
                        placeholder = stringResource(SharedRes.string.movement_search_hint),
                        modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth(),
                    )
                }
                if (filters.activeFilterCount > 0) {
                    AppTextButton(onClick = onClear) { Text(stringResource(SharedRes.string.common_clear_filters)) }
                }
                FinanceFilterChip(
                    selected = filtersOpen || filters.activeFilterCount > 0,
                    label = stringResource(SharedRes.string.movement_filter_title) +
                        if (filters.activeFilterCount > 0) " · ${filters.activeFilterCount}" else "",
                    onClick = onToggleFilters,
                    trailingIcon = Icons.Outlined.FilterList,
                )
            }
            if (!wide) types()
        }
    }
}

private const val FILTER_PANEL_MILLIS = 140

/** Every way the ledger can be narrowed, all at once: they add up. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterPanel(state: MovementsUiState, onChange: (MovementFilters) -> Unit) {
    val filters = state.filters
    val field = Modifier.width(190.dp)
    FinanceCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val allTypes = stringResource(SharedRes.string.movement_filter_all_types)
                val types = MovementType.entries.map { SelectOption(id = it.name, label = it.label()) }
                FormSelect(
                    label = stringResource(Res.string.column_type),
                    options = listOf(SelectOption(id = null, label = allTypes)) + types,
                    selectedId = filters.type?.name,
                    onSelect = { id -> onChange(filters.copy(type = id?.let(MovementType::valueOf))) },
                    modifier = field,
                    placeholder = allTypes,
                )
                val allAccounts = stringResource(SharedRes.string.movement_filter_all_accounts)
                FormSelect(
                    label = stringResource(SharedRes.string.movement_filter_account),
                    options = listOf(SelectOption(id = null, label = allAccounts)) + state.accounts.map { SelectOption(id = it.id, label = it.name) },
                    selectedId = filters.accountId,
                    onSelect = { onChange(filters.copy(accountId = it)) },
                    modifier = field,
                    placeholder = allAccounts,
                )
                val allCategories = stringResource(SharedRes.string.movement_filter_all_categories)
                val noCategory = stringResource(SharedRes.string.common_no_category)
                val categories = remember(state.categories, allCategories, noCategory) {
                    // The picker's own list, whose first entry stands for "none": here it is "all", and "none" is a choice of its own.
                    buildCategorySelectOptions(state.categories, allCategories).let {
                        it.take(1) + SelectOption(id = NO_CATEGORY, label = noCategory) + it.drop(1)
                    }
                }
                FormSelect(
                    label = stringResource(SharedRes.string.movement_field_category),
                    options = categories,
                    selectedId = if (filters.uncategorizedOnly) NO_CATEGORY else filters.categoryId,
                    onSelect = { id ->
                        onChange(filters.copy(categoryId = id.takeIf { it != NO_CATEGORY }, categoryIds = null, uncategorizedOnly = id == NO_CATEGORY))
                    },
                    modifier = field,
                    placeholder = allCategories,
                )
                val allTrips = stringResource(SharedRes.string.movement_filter_all_trips)
                FormSelect(
                    label = stringResource(SharedRes.string.movement_field_trip),
                    options = listOf(SelectOption(id = null, label = allTrips)) + state.trips.map { SelectOption(id = it.id, label = it.name) },
                    selectedId = filters.tripId,
                    onSelect = { onChange(filters.copy(tripId = it)) },
                    modifier = field,
                    placeholder = allTrips,
                )
                val allTags = stringResource(SharedRes.string.movement_filter_all_tags)
                FormSelect(
                    label = stringResource(SharedRes.string.movement_field_tag),
                    options = listOf(SelectOption(id = null, label = allTags)) + state.tags.map { SelectOption(id = it.id, label = it.name) },
                    selectedId = filters.tagId,
                    onSelect = { onChange(filters.copy(tagId = it)) },
                    modifier = field,
                    placeholder = allTags,
                )
                FormDatePicker(
                    label = stringResource(SharedRes.string.movement_filter_date_from),
                    date = filters.dateFrom,
                    onDateChange = { onChange(filters.copy(dateFrom = it)) },
                    modifier = field,
                    onClear = { onChange(filters.copy(dateFrom = "")) },
                )
                FormDatePicker(
                    label = stringResource(SharedRes.string.movement_filter_date_to),
                    date = filters.dateTo,
                    onDateChange = { onChange(filters.copy(dateTo = it)) },
                    modifier = field,
                    onClear = { onChange(filters.copy(dateTo = "")) },
                )
                AppTextField(
                    value = filters.amountMin,
                    onValueChange = { onChange(filters.copy(amountMin = it)) },
                    label = { Text(stringResource(Res.string.movements_amount_min)) },
                    prefix = { Text("€") },
                    singleLine = true,
                    modifier = field,
                )
                AppTextField(
                    value = filters.amountMax,
                    onValueChange = { onChange(filters.copy(amountMax = it)) },
                    label = { Text(stringResource(Res.string.movements_amount_max)) },
                    prefix = { Text("€") },
                    singleLine = true,
                    modifier = field,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FinanceFilterChip(
                    selected = filters.sharedOnly,
                    label = stringResource(Res.string.movements_filter_shared),
                    onClick = { onChange(filters.copy(sharedOnly = !filters.sharedOnly)) },
                )
                FinanceFilterChip(
                    selected = filters.recurringOnly,
                    label = stringResource(SharedRes.string.recurring_list_title),
                    onClick = { onChange(filters.copy(recurringOnly = !filters.recurringOnly)) },
                )
                val oneTimeOnly = filters.oneTimeMode == MovementOneTimeMode.ONLY
                FinanceFilterChip(
                    selected = oneTimeOnly,
                    label = stringResource(Res.string.movements_filter_one_time),
                    onClick = { onChange(filters.copy(oneTimeMode = if (oneTimeOnly) MovementOneTimeMode.INCLUDE else MovementOneTimeMode.ONLY)) },
                )
            }
            filters.errorRes?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/** What can be done to several picked rows together. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectionActions(
    selected: List<MovementSummary>,
    actions: MovementActions,
    onDelete: () -> Unit,
    /** Null where closing the panel already does it. */
    onDeselect: (() -> Unit)?,
    modifier: Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val canCategorize = categoryTypeOf(selected) != null
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (onDeselect != null) {
                Text(stringResource(Res.string.movements_selected, selected.size), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, modifier = Modifier.align(Alignment.CenterVertically).padding(end = 8.dp))
            }
            SecondaryButton(text = stringResource(Res.string.movements_bulk_category), onClick = { actions.recategorize(selected) }, enabled = canCategorize)
            DestructiveButton(text = stringResource(SharedRes.string.common_archive), onClick = onDelete)
            onDeselect?.let { AppTextButton(onClick = it) { Text(stringResource(Res.string.movements_bulk_deselect)) } }
        }
        if (!canCategorize) {
            Text(
                stringResource(Res.string.movements_bulk_category_mixed),
                style = MaterialTheme.typography.bodySmall,
                color = FinanceTheme.colors.mutedText,
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun MovementTable(
    movements: List<MovementSummary>,
    order: List<String>,
    sortBy: SortBy,
    ascending: Boolean,
    onSort: (SortBy) -> Unit,
    selection: RowSelection,
    onSelect: (RowSelection) -> Unit,
    /** A row picked by a plain click, where that is also what shows its detail. */
    onOpen: (MovementSummary) -> Unit,
    onDelete: () -> Unit,
    actions: MovementActions,
    takeFocus: Boolean,
    onFocusTaken: () -> Unit,
    modifier: Modifier,
) {
    val colors = FinanceTheme.colors
    // With the months as headings, each movement knows whether it opens one.
    val rows = remember(movements, sortBy) {
        var month: YearMonth? = null
        movements.map { movement ->
            val own = parseIsoDateOrNull(movement.date)?.let(YearMonth::from)
            val heading = own.takeIf { sortBy == SortBy.DATE && it != month }
            month = own
            heading to movement
        }
    }
    val picked = { movements.filter { it.id in selection.ids } }
    val list = rememberLazyListState()
    LaunchedEffect(selection.cursor) { selection.cursor?.let { list.reveal(order.indexOf(it)) } }
    // The table is one stop for the keyboard, not one for each row.
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (takeFocus) focus.requestFocus()
        onFocusTaken()
    }
    val modifiers = LocalWindowInfo.current
    var lastClick by remember { mutableStateOf<Pair<String, Long>?>(null) }
    BoxWithConstraints(modifier) {
        val columns = LedgerColumns(category = maxWidth >= 480.dp, account = maxWidth >= 740.dp, context = maxWidth >= 960.dp)
        // Read by each row: the list keeps rows it has laid out, and the first time the panel takes
        // its width from the table they would stay on the columns they were made with.
        val rowColumns by rememberUpdatedState(columns)
        FinanceCard(
            Modifier
                .focusRequester(focus)
                .selectsWithKeys(order, selection, onSelect)
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || event.isAltPressed) return@onKeyEvent false
                    val single = picked().singleOrNull()
                    when {
                        event.key == Key.Delete && selection.ids.isNotEmpty() -> onDelete()
                        (event.key == Key.Enter || event.key == Key.NumPadEnter) && single != null -> actions.edit(single)
                        event.key == Key.D && event.isCtrlPressed && single?.type?.hasForm == true -> actions.duplicate(single)
                        else -> return@onKeyEvent false
                    }
                    true
                }
                .focusable(),
        ) {
            MovementTableHeader(
                columns = columns,
                name = { SortHeading(stringResource(Res.string.column_name), SortBy.NAME, sortBy, ascending, onSort) },
                date = { SortHeading(stringResource(Res.string.column_date), SortBy.DATE, sortBy, ascending, onSort) },
                amount = { SortHeading(stringResource(Res.string.column_amount), SortBy.AMOUNT, sortBy, ascending, onSort) },
            )
            HorizontalDivider(color = colors.cardBorder)
            ScrollList(list) {
                items(rows, key = { (_, movement) -> movement.id }) { (heading, movement) ->
                    if (heading != null) MonthHeading(heading) else HorizontalDivider(color = colors.cardBorder)
                    MovementRow(
                        movement = movement,
                        columns = rowColumns,
                        modifier = Modifier.focusProperties { canFocus = false },
                        selected = movement.id in selection.ids,
                        onMenu = {
                            focus.requestFocus()
                            selection.forMenu(movement.id).let { if (it != selection) onSelect(it) }
                        },
                        menu = { actions.menu(picked(), inTable = true) },
                        onOpen = {
                            focus.requestFocus()
                            val ctrl = modifiers.keyboardModifiers.isCtrlPressed
                            val shift = modifiers.keyboardModifiers.isShiftPressed
                            onSelect(selection.click(order, movement.id, ctrl, shift))
                            if (!ctrl && !shift) {
                                val now = System.currentTimeMillis()
                                val twice = lastClick?.let { (id, at) -> id == movement.id && now - at < DOUBLE_CLICK_MILLIS } == true
                                lastClick = if (twice) null else movement.id to now
                                if (twice) actions.edit(movement) else onOpen(movement)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SortHeading(label: String, column: SortBy, sortBy: SortBy, ascending: Boolean, onSort: (SortBy) -> Unit) {
    val active = sortBy == column
    Row(
        Modifier.clip(RoundedCornerShape(4.dp)).clickable { onSort(column) }.padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) MaterialTheme.colorScheme.onSurface else FinanceTheme.colors.mutedText,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
        )
        if (active) {
            Icon(
                if (ascending) Icons.Outlined.ArrowUpward else Icons.Outlined.ArrowDownward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(12.dp),
            )
        }
    }
}
