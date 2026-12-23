package com.gestorfinances.desktop

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AssignmentReturn
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gestorfinances.app.data.repository.MovementSummary
import com.gestorfinances.app.data.repository.MovementType
import com.gestorfinances.app.ui.common.IdentityIconTile
import com.gestorfinances.app.ui.common.MoneyText
import com.gestorfinances.app.ui.common.chipVisual
import com.gestorfinances.app.ui.common.formatCompactDateRelative
import com.gestorfinances.app.ui.common.formatEuroCents
import com.gestorfinances.app.ui.common.formatMonthYear
import com.gestorfinances.app.ui.common.label
import com.gestorfinances.app.ui.common.signedAmountCents
import com.gestorfinances.app.ui.theme.FinanceTheme
import com.gestorfinances.app.ui.theme.categoryColor
import com.gestorfinances.app.ui.theme.movementAmountColor
import com.gestorfinances.app.ui.theme.themedIdentityColor
import com.gestorfinances.ui.resources.Res as SharedRes
import com.gestorfinances.ui.resources.common_no_category
import com.gestorfinances.ui.resources.dashboard_budget_of
import com.gestorfinances.ui.resources.movement_one_time_badge
import com.gestorfinances.ui.resources.movement_recurring_badge
import com.gestorfinances.ui.resources.movement_refunded_badge
import com.gestorfinances.ui.resources.movement_shared_badge
import java.time.YearMonth
import kotlin.math.abs
import org.jetbrains.compose.resources.stringResource

/** Which columns the window has room for; the rest are dropped rather than squeezed. */
internal data class LedgerColumns(
    val category: Boolean,
    val account: Boolean,
    val context: Boolean,
    /** A further column after the amount, for an account's statement: the balance each movement left. */
    val balance: Boolean = false,
)

/**
 * A movement as a row of the ledger table, here and wherever else a ledger is shown. Seen from one
 * account ([seenFrom]), a transfer names the account at its other end where the trip and tag go.
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun MovementRow(
    movement: MovementSummary,
    columns: LedgerColumns,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    /** Picked in a table that has a selection; see [RowSelection]. */
    selected: Boolean = false,
    /** Told before the row's menu opens, so a table can pick the row first. */
    onMenu: () -> Unit = {},
    /** What the right button offers: what can be done to this movement, unless the table says otherwise. */
    menu: () -> List<MenuAction> = LocalMovementActions.current.let { actions -> { actions?.menu(listOf(movement)).orEmpty() } },
    seenFrom: String? = null,
    /** On a trip's own page its name on every row says nothing: only the tag is shown. */
    withinTrip: Boolean = false,
    /** Likewise on a tag's own page: only the trip is shown. */
    withinTag: Boolean = false,
    /** And on a recurring item's own page, where every payment is recurring, the mark for it. */
    withinRecurring: Boolean = false,
    amount: @Composable () -> Unit = { Amount(movement) },
    balance: @Composable () -> Unit = {},
) {
    val colors = FinanceTheme.colors
    val muted = colors.mutedText
    val typeLabel = movement.type.label()
    val (icon, tone) = movement.chipVisual()
    // Expenses and income are told by their category and their amount; anything else says what it is.
    val plain = movement.type == MovementType.EXPENSE || movement.type == MovementType.INCOME
    val typeColor = when (movement.type) {
        MovementType.TRANSFER -> colors.transfer
        MovementType.SETTLEMENT -> colors.settlement
        MovementType.REFUND -> colors.refund
        else -> colors.shared
    }
    ContextMenuArea(items = menu) { TableRow(
        columns = columns,
        height = 36.dp,
        modifier = modifier
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
            .semantics { this.selected = selected }
            .onPointerEvent(PointerEventType.Press) { if (it.buttons.isSecondaryPressed) onMenu() }
            .clickable(onClick = onOpen),
        leading = { IdentityIconTile(icon = icon, color = tone, size = 24.dp) },
        name = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    movement.name ?: movement.payee ?: typeLabel,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).padding(end = 2.dp),
                )
                MovementMarkers(movement, recurring = !withinRecurring)
            }
        },
        // A transfer has no trip or tag: its two accounts take that room too.
        wideAccount = movement.destinationAccountName != null,
        category = {
            if (plain) {
                Text(
                    movement.categoryName ?: stringResource(SharedRes.string.common_no_category),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (movement.categoryName == null) colors.subtleText else muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                // Where a category would be, what kind of movement this is, in that kind's colour.
                Text(typeLabel, style = MaterialTheme.typography.bodyMedium, color = typeColor, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        },
        account = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AccountName(movement.accountName ?: movement.paidByPersonName, movement.accountColor.takeIf { movement.accountName != null }, Modifier.weight(1f, fill = false))
                movement.destinationAccountName?.let {
                    Text("→", style = MaterialTheme.typography.bodyMedium, color = muted)
                    AccountName(it, movement.destinationAccountColor, Modifier.weight(1f, fill = false))
                }
            }
        },
        context = {
            val other = if (seenFrom != null && movement.destinationAccountId != null) {
                if (movement.accountId == seenFrom) "→" to (movement.destinationAccountName to movement.destinationAccountColor)
                else "←" to (movement.accountName to movement.accountColor)
            } else {
                null
            }
            if (other != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(other.first, style = MaterialTheme.typography.bodyMedium, color = muted)
                    AccountName(other.second.first, other.second.second)
                }
            } else Text(
                listOfNotNull(movement.tripName.takeIf { !withinTrip }, movement.tagName.takeIf { !withinTag }).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        date = { Text(formatCompactDateRelative(movement.date), style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1) },
        amount = amount,
        balance = balance,
    ) }
}

/**
 * As on the phone: what a shared movement, or one somebody else paid, came to for the owner leads,
 * with the whole amount beneath it when the two differ.
 */
@Composable
private fun Amount(movement: MovementSummary) {
    val colors = FinanceTheme.colors
    val style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
    val sharedExpense = movement.isShared && movement.type == MovementType.EXPENSE
    val sharedIncome = movement.isShared && movement.type == MovementType.INCOME
    if (!sharedExpense && !sharedIncome && !movement.paidByPerson) {
        Column(horizontalAlignment = Alignment.End) {
            MoneyText(
                cents = movement.signedAmountCents(),
                color = colors.movementAmountColor(movement),
                style = style,
                signed = movement.type == MovementType.INCOME,
            )
            // What it cost before part of it came back.
            if (movement.refundedCents > 0L) {
                Text(
                    formatEuroCents(-movement.amountCents),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.mutedText,
                    textDecoration = TextDecoration.LineThrough,
                )
            }
        }
        return
    }
    val share = when {
        movement.paidByPerson -> -movement.netUserShareCents.coerceAtLeast(0L)
        sharedIncome -> movement.userShareCents
        else -> -movement.netUserShareCents
    }
    Column(horizontalAlignment = Alignment.End) {
        MoneyText(
            cents = share,
            color = when {
                movement.paidByPerson -> colors.debt
                sharedIncome -> colors.income
                else -> colors.shared
            },
            style = style,
            signed = sharedIncome,
        )
        if (abs(share) != movement.netAmountCents) {
            Text(
                stringResource(SharedRes.string.dashboard_budget_of, formatEuroCents(movement.netAmountCents)),
                style = MaterialTheme.typography.labelSmall,
                color = colors.mutedText,
            )
        }
    }
}

/** A month as a section's title, not a row. */
@Composable
internal fun MonthHeading(month: YearMonth) = SectionHeading(formatMonthYear(month))

/** A table section's title, not a row: small capitals in the brand's colour, with a [figure] at its end if it has one. */
@Composable
internal fun SectionHeading(text: String, figure: String? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 24.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text.uppercase(),
            Modifier.weight(1f),
            style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.2.sp),
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
        )
        if (figure != null) Text(figure, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), thickness = 2.dp)
}

/** What sets a movement apart, beside its name: shared, recurring, extraordinary. */
@Composable
internal fun MovementMarkers(movement: MovementSummary, recurring: Boolean = true) {
    val colors = FinanceTheme.colors
    if (movement.isShared) Marker(Icons.Outlined.Group, stringResource(SharedRes.string.movement_shared_badge), colors.shared)
    if (movement.isRecurring && recurring) Marker(Icons.Outlined.Autorenew, stringResource(SharedRes.string.movement_recurring_badge), MaterialTheme.colorScheme.primary)
    if (movement.isOneTime) Marker(Icons.Outlined.NewReleases, stringResource(SharedRes.string.movement_one_time_badge), colors.alert)
    if (movement.refundedCents > 0L) {
        Marker(Icons.AutoMirrored.Outlined.AssignmentReturn, stringResource(SharedRes.string.movement_refunded_badge, formatEuroCents(movement.refundedCents)), colors.refund)
    }
}

/** An account by name behind a dot of its own colour. */
@Composable
private fun AccountName(name: String?, colorHex: String?, modifier: Modifier = Modifier) {
    if (name == null) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (colorHex != null) Box(Modifier.size(8.dp).background(themedIdentityColor(categoryColor(colorHex)), CircleShape))
        Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** What sets a movement apart (shared, recurring, extraordinary) as a small tinted mark that names itself under the pointer. */
@Composable
internal fun Marker(icon: ImageVector, label: String, color: Color) {
    Hinted(label) {
        Box(Modifier.size(22.dp).background(color.copy(alpha = 0.16f), RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(14.dp))
        }
    }
}

private const val ACCOUNT_WEIGHT = 1.3f
private const val CONTEXT_WEIGHT = 1.2f

@Composable
internal fun TableRow(
    columns: LedgerColumns,
    /** At least; a row with a second line under its amount grows to hold it. */
    height: Dp,
    leading: @Composable () -> Unit,
    name: @Composable () -> Unit,
    category: @Composable () -> Unit,
    account: @Composable () -> Unit,
    context: @Composable () -> Unit,
    date: @Composable () -> Unit,
    amount: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    wideAccount: Boolean = false,
    balance: @Composable () -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = height).padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(24.dp)) { leading() }
        Box(Modifier.weight(2f)) { name() }
        if (columns.category) Box(Modifier.weight(1.1f)) { category() }
        if (columns.account && columns.context && wideAccount) {
            // The two columns as one; the empty spacer stands for the gap they had between them,
            // so the columns after stay in line with the other rows'.
            Box(Modifier.weight(ACCOUNT_WEIGHT + CONTEXT_WEIGHT)) { account() }
            Spacer(Modifier.width(0.dp))
        } else {
            if (columns.account) Box(Modifier.weight(ACCOUNT_WEIGHT)) { account() }
            if (columns.context) Box(Modifier.weight(CONTEXT_WEIGHT)) { context() }
        }
        Box(Modifier.width(88.dp)) { date() }
        Box(Modifier.width(128.dp), contentAlignment = Alignment.CenterEnd) { amount() }
        if (columns.balance) Box(Modifier.width(104.dp), contentAlignment = Alignment.CenterEnd) { balance() }
        // The figures keep clear of the scrollbar.
        Spacer(Modifier.width(0.dp))
    }
}
