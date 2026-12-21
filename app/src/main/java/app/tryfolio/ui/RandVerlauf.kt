package app.tryfolio.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Soft edge at the right end of a bar that scrolls further: shows that more follows instead of cutting an entry off
// hard. At the end of the bar the edge disappears (the last entry is then shown in full).
internal fun Modifier.randVerlauf(zustand: ScrollState, breite: Dp = 28.dp): Modifier =
    this.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        if (zustand.canScrollForward) {
            val w = breite.toPx()
            drawRect(
                Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - w, endX = size.width),
                blendMode = BlendMode.DstIn,
            )
        }
    }
