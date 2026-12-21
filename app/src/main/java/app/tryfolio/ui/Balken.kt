package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope

// Filled bars throughout the app have rounded ends (half the smallest dimension as corner radius). Two ways, one look:
// Modifier.balken for bars made from a Box, balkenRect for bars in a Canvas. Whoever draws a new bar
// uses one of these two functions instead of a square-cornered rectangle.
val BalkenForm: Shape = RoundedCornerShape(percent = 50)

fun Modifier.balken(farbe: Color): Modifier = background(farbe, BalkenForm)

fun DrawScope.balkenRect(farbe: Color, topLeft: Offset, size: Size, alpha: Float = 1f) {
    val r = minOf(size.width, size.height) / 2f
    drawRoundRect(farbe, topLeft, size, CornerRadius(r, r), alpha = alpha)
}
