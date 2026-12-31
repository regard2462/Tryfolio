package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Direction triangle with soft corners for rising and falling values.
// The outline is a path whose three corners are rounded with cubic Bezier segments, the tip more strongly than
// the base corners. The coordinates are in units of a 6 x 6 drawing field; visible is x 0.3 to 5.7 and
// y 1.8 to 6.0, i.e. a ratio of 9 : 7.
@Composable
fun DirectionTriangle(
    change: Double,
    modifier: Modifier = Modifier,
    width: Dp = 9.dp,
    color: Color? = null,
) {
    if (change == 0.0 || !change.isFinite()) return
    val signal = LocalSignal.current
    val tint = color ?: signal.forChange(change)
    val up = change > 0
    Canvas(modifier.size(width = width, height = width * TRIANGLE_ASPECT)) {
        drawPath(trianglePath(size.width, size.height, up), tint)
    }
}

// The same triangle on the canvas: top left corner and width in pixels, height follows from the aspect ratio.
fun DrawScope.drawDirectionTriangle(links: Float, oben: Float, breite: Float, hoch: Boolean, farbe: Color) {
    val hoehe = breite * TRIANGLE_ASPECT
    translate(links, oben) { drawPath(trianglePath(breite, hoehe, hoch), farbe) }
}

// Height in relation to width: 4.2 / 5.4.
private const val TRIANGLE_ASPECT = 0.7778f

private fun trianglePath(w: Float, h: Float, up: Boolean): Path {
    val sx = w / 5.4f
    val sy = h / 4.2f
    fun px(x: Float) = (x - 0.3f) * sx
    fun py(y: Float) = (y - 1.8f) * sy
    return Path().apply {
        if (up) {
            moveTo(px(0.552972f), py(5.99999f))
            cubicTo(px(0.357777f), py(5.99999f), px(0.236376f), py(5.80702f), px(0.335157f), py(5.65378f))
            lineTo(px(2.72778f), py(1.94192f))
            cubicTo(px(2.84976f), py(1.75268f), px(3.15033f), py(1.75268f), px(3.27232f), py(1.94192f))
            lineTo(px(5.66494f), py(5.65378f))
            cubicTo(px(5.76372f), py(5.80702f), px(5.64232f), py(5.99999f), px(5.44713f), py(5.99999f))
            lineTo(px(0.552972f), py(5.99999f))
        } else {
            moveTo(px(0.552972f), py(1.79999f))
            cubicTo(px(0.357777f), py(1.79999f), px(0.236376f), py(1.99295f), px(0.335157f), py(2.1462f))
            lineTo(px(2.72778f), py(5.85806f))
            cubicTo(px(2.84976f), py(6.0473f), px(3.15033f), py(6.0473f), px(3.27232f), py(5.85806f))
            lineTo(px(5.66494f), py(2.1462f))
            cubicTo(px(5.76372f), py(1.99295f), px(5.64232f), py(1.79999f), px(5.44713f), py(1.79999f))
            lineTo(px(0.552972f), py(1.79999f))
        }
        close()
    }
}

// Number preceded by a direction triangle, this is how all changes appear. At zero the number is shown without
// a triangle, so that the line does not jump. It also counts as zero if the rounded text has digits and all are zero
// (0,00 %); texts without digits (hidden amounts, dash) keep their direction. nullAusText = false switches the
// check off when the direction is fixed (purchase or sale).
@Composable
fun ChangeValue(
    change: Double,
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleSmall,
    colored: Boolean = true,
    triangleWidth: Dp = 9.dp,
    nullAusText: Boolean = true,
) {
    val signal = LocalSignal.current
    val nurNullen = nullAusText && text.any { it.isDigit() } && text.none { it in '1'..'9' }
    val richtung = if (nurNullen) 0.0 else change
    val tint = if (colored) signal.forChange(richtung) else MaterialTheme.colorScheme.onSurface
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (richtung != 0.0 && richtung.isFinite()) {
            DirectionTriangle(richtung, width = triangleWidth, color = tint)
            Spacer(Modifier.width(triangleWidth * 0.6f))
        }
        Text(text, style = style, color = tint, maxLines = 1)
    }
}

// Chevron pointing down for selection lines ("Seit Kauf ⌄", Since purchase). Drawn instead of set as a character,
// so that stroke width and size match the font.
@Composable
fun ChevronDown(
    modifier: Modifier = Modifier,
    width: Dp = 11.dp,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    stroke: Dp = 1.6.dp,
) {
    Canvas(modifier.size(width = width, height = width * 0.62f)) {
        val w = size.width
        val h = size.height
        val inset = stroke.toPx() / 2f
        val path = Path().apply {
            moveTo(inset, inset)
            lineTo(w / 2f, h - inset)
            lineTo(w - inset, inset)
        }
        drawPath(path, color, style = Stroke(width = stroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

// Height of the arrows by use: at the end of a line (also expand arrow) and after a section heading.
object PfeilGroesse {
    val ZEILE = 13.dp
    val KOPF = 14.dp
}

// Chevron pointing right for section headings that refer to more.
@Composable
fun ChevronRight(
    modifier: Modifier = Modifier,
    height: Dp = PfeilGroesse.ZEILE,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    stroke: Dp = 1.9.dp,
) {
    Canvas(modifier.size(width = height * 0.62f, height = height)) {
        val w = size.width
        val h = size.height
        val inset = stroke.toPx() / 2f
        val path = Path().apply {
            moveTo(inset, inset)
            lineTo(w - inset, h / 2f)
            lineTo(inset, h - inset)
        }
        drawPath(path, color, style = Stroke(width = stroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

// Check mark for the selected line in a selection sheet.
@Composable
fun CheckMark(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    color: Color = MaterialTheme.colorScheme.onSurface,
    stroke: Dp = 2.dp,
) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.10f, h * 0.54f)
            lineTo(w * 0.38f, h * 0.82f)
            lineTo(w * 0.92f, h * 0.20f)
        }
        drawPath(path, color, style = Stroke(width = stroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

// Minus sign for the leverage selector.
@Composable
fun MinusGlyph(modifier: Modifier = Modifier, width: Dp = 18.dp, color: Color, stroke: Dp = 2.4.dp) {
    Canvas(modifier.size(width = width, height = stroke)) {
        drawLine(
            color,
            start = androidx.compose.ui.geometry.Offset(0f, size.height / 2f),
            end = androidx.compose.ui.geometry.Offset(size.width, size.height / 2f),
            strokeWidth = stroke.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

// Plus sign for buy and add buttons.
@Composable
fun PlusGlyph(modifier: Modifier = Modifier, size: Dp = 18.dp, color: Color, stroke: Dp = 2.4.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = stroke.toPx()
        drawLine(
            color,
            start = androidx.compose.ui.geometry.Offset(sw / 2f, h / 2f),
            end = androidx.compose.ui.geometry.Offset(w - sw / 2f, h / 2f),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
        drawLine(
            color,
            start = androidx.compose.ui.geometry.Offset(w / 2f, sw / 2f),
            end = androidx.compose.ui.geometry.Offset(w / 2f, h - sw / 2f),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
    }
}
