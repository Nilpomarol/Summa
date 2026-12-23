package com.gestorfinances.desktop

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type

/**
 * The rows picked in a table, by the rules every Windows list follows: a click picks one, Ctrl adds
 * or drops one, Shift reaches from the [anchor] to the row. The [cursor] is where the arrows move from.
 */
internal data class RowSelection(
    val ids: Set<String> = emptySet(),
    val cursor: String? = null,
    private val anchor: String? = cursor,
) {
    /** The one row picked, when it is just one. */
    val single: String? get() = ids.singleOrNull()

    fun click(order: List<String>, id: String, ctrl: Boolean = false, shift: Boolean = false): RowSelection = when {
        shift -> reach(order, id)
        ctrl -> RowSelection(if (id in ids) ids - id else ids + id, id)
        else -> RowSelection(setOf(id), id)
    }

    /** A menu asked for on a picked row is about all of them; on any other row, about that one. */
    fun forMenu(id: String): RowSelection = if (id in ids) this else RowSelection(setOf(id), id)

    fun move(order: List<String>, step: Int, shift: Boolean = false): RowSelection {
        if (order.isEmpty()) return this
        val from = order.indexOf(cursor)
        val id = if (from < 0) order.first() else order[(from.toLong() + step).coerceIn(0L, order.lastIndex.toLong()).toInt()]
        return if (shift) reach(order, id) else RowSelection(setOf(id), id)
    }

    /** What is left of it when the table shows only [order]. */
    fun within(order: List<String>): RowSelection {
        val shown = order.toHashSet()
        if (shown.containsAll(ids)) return this
        return RowSelection(ids.filterTo(LinkedHashSet()) { it in shown }, cursor.takeIf { it in shown })
    }

    /** The row to go to when the picked ones are deleted: the next one that stays, or the one before. */
    fun neighbour(order: List<String>): String? {
        val last = order.indexOfLast { it in ids }
        return order.drop(last + 1).firstOrNull() ?: order.lastOrNull { it !in ids }
    }

    private fun reach(order: List<String>, id: String): RowSelection {
        val from = order.indexOf(anchor).takeIf { it >= 0 } ?: order.indexOf(id)
        val to = order.indexOf(id)
        return RowSelection(order.subList(minOf(from, to), maxOf(from, to) + 1).toSet(), id, anchor = order[from])
    }
}

/** The arrows, Home, End, the page keys, Ctrl+A and Escape on a table that has the focus. */
internal fun Modifier.selectsWithKeys(order: List<String>, selection: RowSelection, onSelect: (RowSelection) -> Unit): Modifier =
    onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown || event.isAltPressed) return@onKeyEvent false
        val step = when (event.key) {
            Key.DirectionDown -> 1
            Key.DirectionUp -> -1
            Key.PageDown -> PAGE_STEP
            Key.PageUp -> -PAGE_STEP
            Key.MoveEnd -> order.size
            Key.MoveHome -> -order.size
            else -> null
        }
        when {
            step != null -> onSelect(selection.move(order, step, event.isShiftPressed))
            event.key == Key.A && event.isCtrlPressed && order.isNotEmpty() ->
                onSelect(RowSelection(order.toSet(), selection.cursor ?: order.first()))
            event.key == Key.Escape && selection.ids.isNotEmpty() -> onSelect(RowSelection())
            else -> return@onKeyEvent false
        }
        true
    }

private const val PAGE_STEP = 12

/** Scrolls only as far as it takes for the row at [index] to be wholly in sight. */
internal suspend fun LazyListState.reveal(index: Int) {
    val shown = layoutInfo.visibleItemsInfo
    if (shown.isEmpty()) return
    val item = shown.firstOrNull { it.index == index }
    val end = layoutInfo.viewportEndOffset
    when {
        item == null && index < shown.first().index -> scrollToItem(index)
        item == null -> scrollToItem(index, scrollOffset = shown.last().size - end)
        item.offset < 0 -> scrollBy(item.offset.toFloat())
        item.offset + item.size > end -> scrollBy((item.offset + item.size - end).toFloat())
    }
}
