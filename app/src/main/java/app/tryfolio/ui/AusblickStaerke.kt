package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.AusblickStaerke
import app.tryfolio.engine.AusblickStaerke.Staerke
import app.tryfolio.engine.WarnRueckblick

// [Outlook 0.77] Strength of a signal as a small column of four bars: as many filled as the level says.
// Measured strength filled, set only as an outline.
@Composable
internal fun StrengthBar(s: Staerke, modifier: Modifier = Modifier) {
    val farbe = MaterialTheme.colorScheme.onSurface
    val leer = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
    Canvas(modifier.width(20.dp).height(12.dp)) {
        val n = AusblickStaerke.STUFEN
        val luecke = 2.dp.toPx()
        val breite = (size.width - luecke * (n - 1)) / n
        val strich = 1.2.dp.toPx()
        for (i in 0 until n) {
            val h = size.height * (i + 1) / n
            val ort = Offset(i * (breite + luecke), size.height - h)
            val ecke = CornerRadius(1.dp.toPx())
            when {
                i >= s.stufe -> drawRoundRect(leer, ort, Size(breite, h), ecke)
                s.gemessen -> drawRoundRect(farbe, ort, Size(breite, h), ecke)
                else -> drawRoundRect(
                    farbe, Offset(ort.x + strich / 2, ort.y + strich / 2), Size(breite - strich, h - strich), ecke, style = Stroke(strich),
                )
            }
        }
    }
}

private val signalCache = HashMap<String, Staerke>()
private val blasenCache = HashMap<String, Staerke>()

// Strength of an entry of the outlook from the bundled reviews (computed once per key).
internal fun outlookStrength(schluessel: String): Staerke =
    signalCache.getOrPut(schluessel) {
        AusblickStaerke.strengthForSignal(schluessel, RUECKBLICK, WarnRueckblick.datei, app.tryfolio.knownNyFedRecession())
    }

internal fun bubbleStrength(schluessel: String): Staerke =
    blasenCache.getOrPut(schluessel) { AusblickStaerke.strengthForBubble(schluessel, WarnRueckblick.datei) }
