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

// Gefuellte Balken der ganzen App haben runde Enden (halbe Kleinstmasse als Eckenradius). Zwei Wege, ein Aussehen:
// Modifier.balken fuer Balken aus einer Box, balkenRect fuer Balken in einem Canvas. Wer einen neuen Balken zeichnet,
// nimmt eine dieser beiden Funktionen statt eines eckigen Rechtecks.
val BalkenForm: Shape = RoundedCornerShape(percent = 50)

fun Modifier.balken(farbe: Color): Modifier = background(farbe, BalkenForm)

fun DrawScope.balkenRect(farbe: Color, topLeft: Offset, size: Size, alpha: Float = 1f) {
    val r = minOf(size.width, size.height) / 2f
    drawRoundRect(farbe, topLeft, size, CornerRadius(r, r), alpha = alpha)
}
