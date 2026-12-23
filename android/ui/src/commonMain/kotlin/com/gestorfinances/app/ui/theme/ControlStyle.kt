package com.gestorfinances.app.ui.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/** How the shared controls are sized and shaped: for a thumb, tall, soft and pill-ended. */
object ControlStyle {
    val buttonShape: Shape = RoundedCornerShape(16.dp)
    val buttonHeight = 52.dp

    /** Chips, the search field and small badges. */
    val pillShape: Shape = RoundedCornerShape(percent = 50)
    val chipPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp)
    val searchHeight = 48.dp
    val segmentTrackRadius = 12.dp
    val segmentRadius = 9.dp
    val segmentHeight = 38.dp
    val linkShape: Shape = RoundedCornerShape(10.dp)
    val linkHeight = 36.dp

    /** An identity tile's corner as a fraction of its size. */
    const val tileCorner = 0.35f
}
