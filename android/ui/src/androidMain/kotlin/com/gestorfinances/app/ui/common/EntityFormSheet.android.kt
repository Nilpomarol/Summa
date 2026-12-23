package com.gestorfinances.app.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import com.gestorfinances.ui.resources.Res
import com.gestorfinances.ui.resources.common_archive
import com.gestorfinances.ui.resources.common_cancel
import com.gestorfinances.ui.resources.common_saving
import com.gestorfinances.app.ui.theme.FinanceTheme

@Composable
actual fun <T : Any> EntityFormSheet(
    form: T?,
    key: (T) -> Any,
    changed: (initial: T, current: T) -> Boolean,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
    title: @Composable (T) -> String,
    saveLabel: @Composable (T) -> String,
    saving: (T) -> Boolean,
    onDelete: ((T) -> Unit)?,
    content: @Composable ColumnScope.(T) -> Unit,
) {
    var retained by remember { mutableStateOf<T?>(null) }
    LaunchedEffect(form) { if (form != null) retained = form }
    val current = form ?: retained ?: return
    val guard = rememberFormDismissGuard(
        formKey = key(current),
        currentValue = current,
        hasMeaningfulChanges = changed,
        onDiscard = onDiscard,
    )
    AppModalBottomSheet(
        onDismissRequest = {
            // A swipe or a tap outside that got past confirmDismiss leaves the form open.
            if (form != null) onDiscard()
            retained = null
        },
        maxHeightFraction = 0.92f,
        dismissRequested = form == null,
        confirmDismiss = { form == null || guard.confirmDismiss() },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(text = title(current), style = MaterialTheme.typography.titleLarge)
                content(current)
            }
            HorizontalDivider(color = FinanceTheme.colors.cardBorder)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .navigationBarsPadding(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (onDelete != null) {
                    DestructiveButton(
                        text = stringResource(Res.string.common_archive),
                        onClick = { if (form != null) onDelete(current) },
                        enabled = form != null && !saving(current),
                        modifier = Modifier.weight(1f),
                    )
                }
                SecondaryButton(
                    text = stringResource(Res.string.common_cancel),
                    onClick = { if (form != null) guard.requestDismiss() },
                    modifier = Modifier.weight(1f),
                )
                PrimaryButton(
                    text = if (saving(current)) stringResource(Res.string.common_saving) else saveLabel(current),
                    onClick = onSave,
                    enabled = form != null && !saving(current),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
