package com.gestorfinances.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gestorfinances.app.ui.common.AppIconButton
import com.gestorfinances.app.ui.common.FinanceCard
import com.gestorfinances.app.ui.common.SearchField
import com.gestorfinances.app.ui.theme.FinanceTheme
import com.gestorfinances.desktop.resources.Res
import com.gestorfinances.desktop.resources.column_account
import com.gestorfinances.desktop.resources.column_amount
import com.gestorfinances.desktop.resources.column_balance_after
import com.gestorfinances.desktop.resources.column_category
import com.gestorfinances.desktop.resources.column_date
import com.gestorfinances.desktop.resources.column_name
import com.gestorfinances.desktop.resources.movements_column_context
import org.jetbrains.compose.resources.stringResource

/** The tint behind the row that names a table's columns. */
@Composable
internal fun Modifier.tableHeaderBand(): Modifier = background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))

/** The name of a table's column. */
@Composable
internal fun ColumnLabel(text: String, modifier: Modifier = Modifier, textAlign: TextAlign? = null, maxLines: Int = Int.MAX_VALUE) {
    Text(text, modifier, style = MaterialTheme.typography.labelMedium, color = FinanceTheme.colors.mutedText, textAlign = textAlign, maxLines = maxLines)
}

/** The row that names a table's columns; its cells take the widths of the [ClickableTableRow] cells under it. */
@Composable
internal fun TableHeader(cells: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().tableHeaderBand().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        content = cells,
    )
}

/** A table's row that opens what it names, under the line that parts it from the row above. */
@Composable
internal fun ClickableTableRow(onClick: () -> Unit, cells: @Composable RowScope.() -> Unit) {
    HorizontalDivider(color = FinanceTheme.colors.cardBorder)
    Row(
        Modifier
            .fillMaxWidth()
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = cells,
    )
}

/** The column names over [MovementRow]s. The Movements page sorts by some of them, so those are slots. */
@Composable
internal fun MovementTableHeader(
    columns: LedgerColumns,
    name: @Composable () -> Unit = { ColumnLabel(stringResource(Res.string.column_name)) },
    context: @Composable () -> Unit = { ColumnLabel(stringResource(Res.string.movements_column_context)) },
    date: @Composable () -> Unit = { ColumnLabel(stringResource(Res.string.column_date)) },
    amount: @Composable () -> Unit = { ColumnLabel(stringResource(Res.string.column_amount)) },
) {
    TableRow(
        columns = columns,
        height = 34.dp,
        leading = {},
        name = name,
        category = { ColumnLabel(stringResource(Res.string.column_category)) },
        account = { ColumnLabel(stringResource(Res.string.column_account)) },
        context = context,
        date = date,
        amount = amount,
        balance = { ColumnLabel(stringResource(Res.string.column_balance_after)) },
        modifier = Modifier.tableHeaderBand(),
    )
}

/**
 * The top of a page opened from a list: the way back, what it is and what can be done with it.
 * Narrower than [stackBelow], the actions go on a line of their own.
 */
@Composable
internal fun DetailHeader(
    title: String,
    subtitle: String?,
    /** Where back leads, for who cannot see the arrow. */
    backLabel: String,
    onBack: () -> Unit,
    icon: @Composable () -> Unit,
    stackBelow: Dp = 0.dp,
    subtitleMaxLines: Int = 1,
    actions: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= stackBelow
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = backLabel) }
                icon()
                Column(Modifier.weight(1f).padding(start = 6.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle != null) {
                        Text(
                            subtitle,
                            color = FinanceTheme.colors.mutedText,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = subtitleMaxLines,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (wide) actions()
            }
            if (!wide) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
        }
    }
}

/** What is picked in a table, beside it: as tall as what it says, with its own way to close. */
@Composable
internal fun SidePanel(title: String?, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    FinanceCard(Modifier.width(340.dp)) {
        Box(Modifier.fillMaxWidth()) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.align(Alignment.CenterStart).padding(start = 20.dp, top = 8.dp))
            }
            CloseRow(onClose)
        }
        content()
    }
}

/** A page's search field, where Ctrl+F goes. */
@Composable
internal fun PageSearchField(query: String, onQueryChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val shortcuts = LocalAppShortcuts.current
    val focus = remember { FocusRequester() }
    DisposableEffect(shortcuts) {
        shortcuts.searchShown(focus)
        onDispose { shortcuts.searchHidden(focus) }
    }
    SearchField(query = query, onQueryChange = onQueryChange, placeholder = placeholder, modifier = modifier, focusRequester = focus)
}
