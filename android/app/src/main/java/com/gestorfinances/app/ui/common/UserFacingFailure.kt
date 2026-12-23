package com.gestorfinances.app.ui.common

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource

@Composable
fun InlineFailureBanner(
    @StringRes messageRes: Int,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    InlineBanner(
        kind = BannerKind.Error,
        text = stringResource(messageRes),
        actionLabel = if (onRetry != null) stringResource(com.gestorfinances.app.R.string.common_retry) else null,
        onAction = onRetry,
        modifier = modifier,
    )
}
