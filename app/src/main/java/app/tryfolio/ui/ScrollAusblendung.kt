package app.tryfolio.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Fades the bottom edge of a scrolling page into the background color while there is still content below. The
// edge thus shows that the page continues, instead of cutting a row off halfway (round 8b, 942). Set before verticalScroll,
// and pass the same ScrollState.
@Composable
fun Modifier.untenAusblenden(zustand: ScrollState, hoehe: Dp = 40.dp): Modifier {
    val grund = MaterialTheme.colorScheme.background
    return this.drawWithContent {
        drawContent()
        if (zustand.canScrollForward) {
            val h = hoehe.toPx().coerceAtMost(size.height)
            drawRect(
                brush = Brush.verticalGradient(listOf(Color.Transparent, grund), startY = size.height - h, endY = size.height),
                topLeft = Offset(0f, size.height - h),
                size = Size(size.width, h),
            )
        }
    }
}

// Like untenAusblenden, on the right edge of a horizontally scrolling area: shows that the graphic can be pushed to the right
// (round 8b, 975).
@Composable
fun Modifier.rechtsAusblenden(zustand: ScrollState, breite: Dp = 36.dp): Modifier {
    val grund = MaterialTheme.colorScheme.background
    return this.drawWithContent {
        drawContent()
        if (zustand.canScrollForward) {
            val b = breite.toPx().coerceAtMost(size.width)
            drawRect(
                brush = Brush.horizontalGradient(listOf(Color.Transparent, grund), startX = size.width - b, endX = size.width),
                topLeft = Offset(size.width - b, 0f),
                size = Size(b, size.height),
            )
        }
    }
}

// Horizontally scrolling columns with their own strip on the right edge: it holds a drawn arrow to the right while
// further columns follow, at the end one to the left. Without further columns (rand = 0) the strip stays empty and without an arrow.
// The values are never covered (round 13, 2522). The strip lies next to the scrolling row (Row with fixed width).
@Composable
fun Modifier.wischPfeil(zustand: ScrollState, rand: Dp): Modifier {
    val farbe = MaterialTheme.colorScheme.onSurfaceVariant
    return this.drawWithContent {
        drawContent()
        if (rand.value > 0f && (zustand.canScrollForward || zustand.canScrollBackward)) {
            val r = rand.toPx()
            val x0 = size.width - r
            val mitte = Offset(x0 + r / 2f, 22.dp.toPx())
            val h = 5.dp.toPx()
            val b = 3.dp.toPx()
            val d = if (zustand.canScrollForward) 1f else -1f
            val st = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
            val pfad = androidx.compose.ui.graphics.Path().apply {
                moveTo(mitte.x - d * b, mitte.y - h)
                lineTo(mitte.x + d * b, mitte.y)
                lineTo(mitte.x - d * b, mitte.y + h)
            }
            drawPath(pfad, farbe, style = st)
        }
    }
}
