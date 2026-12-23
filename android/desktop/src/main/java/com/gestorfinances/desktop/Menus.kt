package com.gestorfinances.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ContextMenuRepresentation
import androidx.compose.foundation.ContextMenuState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.rememberPopupPositionProviderAtPosition
import com.gestorfinances.app.ui.common.AppDropdownMenuItem
import com.gestorfinances.app.ui.common.menuShape
import com.gestorfinances.app.ui.theme.FinanceTheme

/** An entry of a right-click menu that can name its [keys]; a [destructive] one is set apart at the end. */
internal class MenuAction(
    label: String,
    val keys: String? = null,
    val destructive: Boolean = false,
    onClick: () -> Unit,
) : ContextMenuItem(label, onClick)

/** Every right-click menu in the window, the text fields' own included, drawn as the app's dropdowns are. */
internal object AppContextMenu : ContextMenuRepresentation {
    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    override fun Representation(state: ContextMenuState, items: () -> List<ContextMenuItem>) {
        val status = state.status as? ContextMenuState.Status.Open ?: return
        val entries = remember(status) { items() }
        if (entries.isEmpty()) return
        val close = { state.status = ContextMenuState.Status.Closed }
        val focus = remember { FocusRequester() }
        Popup(
            popupPositionProvider = rememberPopupPositionProviderAtPosition(status.rect.center),
            onDismissRequest = close,
            properties = PopupProperties(focusable = true),
        ) {
            val focusManager = LocalFocusManager.current
            Surface(
                shape = menuShape(),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, FinanceTheme.colors.cardBorder),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .focusRequester(focus)
                    .onKeyEvent { event ->
                        val direction = when (event.key) {
                            Key.DirectionDown -> FocusDirection.Next
                            Key.DirectionUp -> FocusDirection.Previous
                            else -> null
                        }
                        if (direction != null && event.type == KeyEventType.KeyDown) focusManager.moveFocus(direction)
                        direction != null
                    },
            ) {
                Column(Modifier.width(IntrinsicSize.Max).widthIn(min = 180.dp).padding(vertical = 4.dp)) {
                    entries.forEachIndexed { index, item ->
                        val action = item as? MenuAction
                        val destructive = action?.destructive == true
                        if (destructive && index > 0) HorizontalDivider(Modifier.padding(vertical = 4.dp), color = FinanceTheme.colors.cardBorder)
                        AppDropdownMenuItem(
                            text = { Text(item.label, color = if (destructive) MaterialTheme.colorScheme.error else Color.Unspecified, maxLines = 1, softWrap = false) },
                            trailingIcon = action?.keys?.let { keys ->
                                { Text(keys, style = MaterialTheme.typography.bodySmall, color = FinanceTheme.colors.mutedText, maxLines = 1, softWrap = false) }
                            },
                            onClick = {
                                close()
                                item.onClick()
                            },
                        )
                    }
                }
            }
        }
    }
}
