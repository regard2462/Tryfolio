package app.tryfolio.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Icons of the tool list: per tool a small graphic from the tool itself, stored as basic shapes on a grid of
// 30 x 30. Main shapes in the text color, axes and minor parts muted; without a field and without signal colors.

internal const val SYMBOL_RASTER = 30f
// Stroke width and dash pattern in grid units
internal const val SYMBOL_STRICH = 2f
private const val STRICH_AN = 2.5f
private const val STRICH_AUS = 3f

internal enum class SymbolTon { HAUPT, NEBEN }

internal sealed class SymbolForm {
    abstract val ton: SymbolTon

    // Polyline through the points (x, y alternating), round ends
    data class Linie(val punkte: List<Float>, override val ton: SymbolTon, val gestrichelt: Boolean = false) : SymbolForm()
    // Cubic curve from the first to the last point, the two control points in between
    data class Kurve(val punkte: List<Float>, override val ton: SymbolTon) : SymbolForm()
    data class Rechteck(val x: Float, val y: Float, val breite: Float, val hoehe: Float, val radius: Float, override val ton: SymbolTon) : SymbolForm()
    data class Kreis(val x: Float, val y: Float, val radius: Float, override val ton: SymbolTon) : SymbolForm()
    // Filled polygon (triangle, area below a line)
    data class Flaeche(val punkte: List<Float>, override val ton: SymbolTon, val deckkraft: Float = 1f) : SymbolForm()

    // Outermost extent as left, top, right, bottom; strokes including half the stroke width
    fun frameOf(): List<Float> = when (this) {
        is Linie -> pointBounds(punkte, SYMBOL_STRICH / 2f)
        is Kurve -> pointBounds(punkte, SYMBOL_STRICH / 2f)
        is Flaeche -> pointBounds(punkte, 0f)
        is Rechteck -> listOf(x, y, x + breite, y + hoehe)
        is Kreis -> listOf(x - radius, y - radius, x + radius, y + radius)
    }
}

private fun pointBounds(p: List<Float>, rand: Float): List<Float> {
    val xs = p.filterIndexed { i, _ -> i % 2 == 0 }
    val ys = p.filterIndexed { i, _ -> i % 2 == 1 }
    return listOf(xs.min() - rand, ys.min() - rand, xs.max() + rand, ys.max() + rand)
}

private val H = SymbolTon.HAUPT
private val N = SymbolTon.NEBEN

private fun lineFor(vararg p: Float) = SymbolForm.Linie(p.toList(), H)
private fun secondaryStroke(vararg p: Float) = SymbolForm.Linie(p.toList(), N)
private fun dashedStroke(ton: SymbolTon, vararg p: Float) = SymbolForm.Linie(p.toList(), ton, gestrichelt = true)
private fun curveFor(vararg p: Float) = SymbolForm.Kurve(p.toList(), H)
private fun drawDisc(x: Float, y: Float, r: Float, ton: SymbolTon = H) = SymbolForm.Kreis(x, y, r, ton)
private fun drawBox(x: Float, y: Float, b: Float, h: Float, r: Float, ton: SymbolTon = H) = SymbolForm.Rechteck(x, y, b, h, r, ton)
private fun areaOf(vararg p: Float) = SymbolForm.Flaeche(p.toList(), H)

// Baseline of the chart icons
private val ACHSE = secondaryStroke(2f, 26f, 28f, 26f)

internal val WERKZEUG_SYMBOLE: Map<String, List<SymbolForm>> = mapOf(
    // Price with end point above the axis
    WZ_VERLAUF to listOf(
        ACHSE,
        lineFor(2f, 22f, 8f, 17f, 13f, 19f, 19f, 10f, 24f, 12f, 28f, 5f),
        drawDisc(28f, 5f, 2.4f),
    ),
    // Three rules with a traffic light dot
    "CHECK" to listOf(
        drawDisc(6f, 8f, 3f), lineFor(13f, 8f, 28f, 8f),
        drawDisc(6f, 15f, 3f), lineFor(13f, 15f, 24f, 15f),
        drawDisc(6f, 22f, 3f), lineFor(13f, 22f, 27f, 22f),
    ),
    // Tiles by weight
    "DIVERSIFICATION" to listOf(
        drawBox(2f, 3f, 14f, 24f, 2f),
        drawBox(18f, 3f, 10f, 12f, 2f, N),
        drawBox(18f, 17f, 5f, 10f, 1.5f),
        drawBox(25f, 17f, 3f, 10f, 1.2f, N),
    ),
    // Two columns at the target line, arrow down and up
    "REBALANCE" to listOf(
        drawBox(4f, 6f, 7f, 20f, 1.5f, N),
        drawBox(19f, 16f, 7f, 10f, 1.5f, N),
        dashedStroke(H, 1f, 13f, 29f, 13f),
        lineFor(7.5f, 2f, 7.5f, 9f), lineFor(5f, 6.5f, 7.5f, 9f, 10f, 6.5f),
        lineFor(22.5f, 21f, 22.5f, 14f), lineFor(20f, 16.5f, 22.5f, 14f, 25f, 16.5f),
    ),
    // Crash with low point and recovery
    "CRASH" to listOf(
        ACHSE,
        lineFor(2f, 6f, 9f, 8f),
        lineFor(9f, 8f, 15f, 23f),
        lineFor(15f, 23f, 20f, 17f, 24f, 18f, 28f, 11f),
        drawDisc(15f, 23f, 2.4f),
    ),
    // History up to today, then two possible paths
    "SCENARIO" to listOf(
        lineFor(2f, 17f, 12f, 17f),
        dashedStroke(H, 12f, 17f, 28f, 6f),
        dashedStroke(H, 12f, 17f, 28f, 26f),
        drawDisc(12f, 17f, 2.6f),
    ),
    // Monthly columns with two large distributions
    "DIVIDENDS" to listOf(
        ACHSE,
        drawBox(3f, 19f, 3f, 5f, 1f, N),
        drawBox(8f, 10f, 3f, 14f, 1f),
        drawBox(13f, 20f, 3f, 4f, 1f, N),
        drawBox(18f, 13f, 3f, 11f, 1f),
        drawBox(23f, 18f, 3f, 6f, 1f, N),
    ),
    // Portfolio against comparison line
    "PERFORMANCE" to listOf(
        ACHSE,
        dashedStroke(N, 2f, 21f, 10f, 18f, 18f, 15f, 28f, 12f),
        lineFor(2f, 22f, 9f, 15f, 15f, 17f, 21f, 8f, 28f, 4f),
    ),
    // Deposits as an area, wealth as a curve above
    "WEALTH" to listOf(
        SymbolForm.Flaeche(listOf(2f, 26f, 2f, 22f, 28f, 16f, 28f, 26f), N, deckkraft = 0.55f),
        lineFor(2f, 22f, 28f, 16f),
        curveFor(2f, 22f, 12f, 21f, 22f, 16f, 28f, 3f),
    ),
    // Curve with the purchase points of the instalment
    "SPARPLAN" to listOf(
        ACHSE,
        curveFor(3f, 21f, 11f, 20f, 20f, 15f, 27f, 6f),
        drawDisc(3f, 21f, 2.2f), drawDisc(11f, 19f, 2.2f), drawDisc(19f, 14f, 2.2f), drawDisc(27f, 6f, 2.2f),
    ),
    // Rise up to the target line, then the fan of the withdrawal: middle course and the two edges
    "WITHDRAWAL" to listOf(
        ACHSE,
        secondaryStroke(2f, 8f, 13f, 8f),
        secondaryStroke(13f, 8f, 27f, 4f), secondaryStroke(13f, 8f, 27f, 23f),
        lineFor(2f, 24f, 7f, 19f, 13f, 8f, 20f, 11f, 27f, 14f),
    ),
    // Columns at the line of the market, one above it
    "MARKT" to listOf(
        ACHSE,
        lineFor(2f, 9f, 28f, 9f),
        drawBox(3f, 15f, 3.5f, 9f, 1f, N),
        drawBox(8.5f, 12f, 3.5f, 12f, 1f, N),
        drawBox(14f, 17f, 3.5f, 7f, 1f, N),
        drawBox(19.5f, 3f, 3.5f, 21f, 1f),
        drawBox(25f, 14f, 3.5f, 10f, 1f, N),
    ),
    // Return per leverage: hump of the curve with peak point, plus the vertical line of the chosen leverage
    "HEBEL" to listOf(
        ACHSE,
        secondaryStroke(20f, 4f, 20f, 26f),
        curveFor(3f, 24f, 9f, 3f, 17f, 2f, 27f, 19f),
        drawDisc(13.5f, 7.3f, 2.4f),
    ),
    // Efficient frontier over volatility and return, the portfolio as a point below it
    "GRENZE" to listOf(
        secondaryStroke(3f, 2f, 3f, 27f, 28f, 27f),
        curveFor(8f, 18f, 8f, 9f, 16f, 5f, 28f, 4f),
        drawDisc(19f, 16f, 2.6f),
        drawDisc(13f, 22f, 1.8f, N), drawDisc(24f, 21f, 1.8f, N),
    ),
    // Three mixes from the same starting point, the best with an end point
    "BACKTEST" to listOf(
        ACHSE,
        secondaryStroke(3f, 21f, 10f, 20f, 17f, 21f, 27f, 17f),
        secondaryStroke(3f, 21f, 10f, 18f, 17f, 15f, 27f, 12f),
        lineFor(3f, 21f, 10f, 16f, 16f, 13f, 21f, 9f, 27f, 4f),
        drawDisc(3f, 21f, 2.2f, N),
        drawDisc(27f, 4f, 2.4f),
    ),
    // Long history with a deep crash above a time axis with markers
    "LANGSICHT" to listOf(
        ACHSE,
        secondaryStroke(2f, 26f, 2f, 29f), secondaryStroke(15f, 26f, 15f, 29f), secondaryStroke(28f, 26f, 28f, 29f),
        lineFor(2f, 22f, 7f, 18f, 10f, 13f, 14f, 21f, 19f, 14f, 23f, 9f, 28f, 3f),
    ),
    // Three prices, the strongest highlighted, the month markers below
    "ROTATION" to listOf(
        ACHSE,
        secondaryStroke(8f, 24f, 8f, 28f), secondaryStroke(15f, 24f, 15f, 28f), secondaryStroke(22f, 24f, 22f, 28f),
        secondaryStroke(2f, 14f, 9f, 17f, 16f, 13f, 22f, 18f, 28f, 20f),
        secondaryStroke(2f, 21f, 9f, 20f, 16f, 22f, 22f, 15f, 28f, 13f),
        lineFor(2f, 19f, 8f, 12f, 15f, 9f, 22f, 6f, 28f, 3f),
        drawDisc(28f, 3f, 2.4f),
    ),
    // Bars of the factor loadings on the zero line, each with a range
    "FAKTOREN" to listOf(
        secondaryStroke(12f, 3f, 12f, 27f),
        drawBox(12f, 5f, 12f, 4f, 1f),
        drawBox(5f, 13f, 7f, 4f, 1f),
        drawBox(12f, 21f, 7f, 4f, 1f),
        secondaryStroke(21f, 7f, 28f, 7f), secondaryStroke(2f, 15f, 8f, 15f), secondaryStroke(16f, 23f, 23f, 23f),
    ),
    // Three statements as bars, next to them check marks or crosses
    "WEISHEITEN" to listOf(
        drawBox(2f, 4f, 15f, 4f, 1f), drawBox(2f, 13f, 11f, 4f, 1f), drawBox(2f, 22f, 13f, 4f, 1f),
        secondaryStroke(21f, 6f, 23f, 8f, 27f, 3f),
        secondaryStroke(21f, 12f, 27f, 18f), secondaryStroke(27f, 12f, 21f, 18f),
        secondaryStroke(21f, 24f, 23f, 26f, 27f, 21f),
    ),
    // Dot grid with three hits
    "FINDER" to listOf(
        drawDisc(4f, 5f, 2f, N), drawDisc(11f, 5f, 2f, N), drawDisc(18f, 5f, 2f, N), drawDisc(25f, 5f, 2f, N),
        drawDisc(4f, 12f, 2f, N), drawDisc(18f, 12f, 2f, N), drawDisc(25f, 12f, 2f, N),
        drawDisc(4f, 19f, 2f, N), drawDisc(11f, 19f, 2f, N), drawDisc(25f, 19f, 2f, N),
        drawDisc(11f, 26f, 2f, N), drawDisc(18f, 26f, 2f, N), drawDisc(25f, 26f, 2f, N),
        drawDisc(11f, 12f, 2.8f), drawDisc(18f, 19f, 2.8f), drawDisc(4f, 26f, 2.8f),
    ),
    // Upgrade and downgrade with two text lines each
    "STUFEN" to listOf(
        areaOf(8f, 4f, 14f, 13f, 2f, 13f),
        lineFor(18f, 6f, 28f, 6f), lineFor(18f, 11f, 25f, 11f),
        areaOf(8f, 26f, 14f, 17f, 2f, 17f),
        lineFor(18f, 19f, 28f, 19f), lineFor(18f, 24f, 24f, 24f),
    ),
    // Rank bars, the shortest muted
    "HAEUSER" to listOf(
        drawBox(2f, 4f, 26f, 5f, 2f),
        drawBox(2f, 12.5f, 19f, 5f, 2f),
        drawBox(2f, 21f, 11f, 5f, 2f, N),
    ),
    // Payoff of a sold option: loss up to the kink, capped above
    "STILLHALTER" to listOf(
        dashedStroke(N, 2f, 17f, 28f, 17f),
        lineFor(3f, 27f, 14f, 11f),
        lineFor(14f, 11f, 28f, 11f),
    ),
    // Volume columns with one outlier
    "AUFFAELLIG" to listOf(
        ACHSE,
        drawBox(3f, 19f, 3.5f, 5f, 1f, N),
        drawBox(8.5f, 17f, 3.5f, 7f, 1f, N),
        drawBox(14f, 4f, 3.5f, 20f, 1f),
        drawBox(19.5f, 18f, 3.5f, 6f, 1f, N),
        drawBox(25f, 20f, 3.5f, 4f, 1f, N),
    ),
    // Payoff of a bought option with a kink at the strike
    "OPTIONS" to listOf(
        dashedStroke(N, 2f, 17f, 28f, 17f),
        lineFor(2f, 22f, 13f, 22f),
        lineFor(13f, 22f, 27f, 4f),
        drawDisc(13f, 22f, 2.4f),
    ),
)

internal fun toolShapes(schluessel: String): List<SymbolForm> = WERKZEUG_SYMBOLE[schluessel].orEmpty()

// Draws the icon of a tool; the grid is stretched to the size.
@Composable
internal fun ToolIcon(schluessel: String, modifier: Modifier = Modifier, groesse: Dp = 30.dp) {
    val formen = toolShapes(schluessel)
    val haupt = MaterialTheme.colorScheme.onSurface
    val nebenFarbe = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    androidx.compose.foundation.layout.Spacer(
        modifier.size(groesse).drawWithCache {
            val m = size.minDimension / SYMBOL_RASTER
            val strich = Stroke(SYMBOL_STRICH * m, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val gestrichelt = Stroke(
                SYMBOL_STRICH * m, cap = StrokeCap.Round, join = StrokeJoin.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(STRICH_AN * m, STRICH_AUS * m)),
            )
            fun drawPathStep(p: List<Float>, zu: Boolean) = Path().apply {
                moveTo(p[0] * m, p[1] * m)
                var i = 2
                while (i + 1 < p.size) { lineTo(p[i] * m, p[i + 1] * m); i += 2 }
                if (zu) close()
            }
            // Build paths once per size, not per frame
            val pfade = formen.map { f ->
                when (f) {
                    is SymbolForm.Linie -> drawPathStep(f.punkte, false)
                    is SymbolForm.Flaeche -> drawPathStep(f.punkte, true)
                    is SymbolForm.Kurve -> Path().apply {
                        val p = f.punkte
                        moveTo(p[0] * m, p[1] * m)
                        cubicTo(p[2] * m, p[3] * m, p[4] * m, p[5] * m, p[6] * m, p[7] * m)
                    }
                    else -> null
                }
            }
            onDrawBehind {
                formen.forEachIndexed { i, f ->
                    val farbe = if (f.ton == SymbolTon.HAUPT) haupt else nebenFarbe
                    when (f) {
                        is SymbolForm.Linie -> drawPath(pfade[i]!!, farbe, style = if (f.gestrichelt) gestrichelt else strich)
                        is SymbolForm.Kurve -> drawPath(pfade[i]!!, farbe, style = strich)
                        is SymbolForm.Flaeche -> drawPath(pfade[i]!!, farbe, alpha = f.deckkraft)
                        is SymbolForm.Rechteck -> drawRoundRect(
                            farbe, Offset(f.x * m, f.y * m), Size(f.breite * m, f.hoehe * m), CornerRadius(f.radius * m, f.radius * m),
                        )
                        is SymbolForm.Kreis -> drawCircle(farbe, f.radius * m, Offset(f.x * m, f.y * m))
                    }
                }
            }
        },
    )
}
