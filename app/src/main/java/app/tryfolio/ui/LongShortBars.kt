package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tryfolio.i18n.S
import kotlin.math.roundToInt

// Long/Short-Verteilung: zwei Balken, deren Laenge dem Anteil entspricht. Ein Tipp auf einen Balken fuehrt zu den Long- bzw. Short-Produkten. Ohne Anteil
// (longPct = null) sind beide Balken halb lang und tragen einen Strich statt der Zahl (5.94).
@Composable
fun LongShortBars(
    longPct: Double?, onLong: () -> Unit, onShort: () -> Unit,
    // Die Aufrufer uebergeben Long und Short (Calls = Long, Puts = Short)
    wortLong: String = S.long, wortShort: String = S.short,
) {
    val long = longPct?.coerceIn(0.0, 100.0)?.roundToInt()
    val short = long?.let { 100 - it }
    val green = LocalSignal.current.up
    val rot = LocalSignal.current.down
    val shape = RoundedCornerShape(10.dp)
    val style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        AnteilsPille(wortLong, long, long?.div(100f) ?: 0.5f, green, aufFarbe(green), shape, style, onLong)
        Spacer(Modifier.height(10.dp))
        AnteilsPille(wortShort, short, short?.div(100f) ?: 0.5f, rot.copy(alpha = 0.3f), MaterialTheme.colorScheme.onSurface, shape, style, onShort)
    }
}

// Eine Pille: Bezeichnung und Zahl stehen mit festem Abstand direkt nebeneinander, einzeilig. Die Breite entspricht dem
// Anteil, mindestens aber Text plus Innenabstand (Lesbarkeit geht vor Massstab).
@Composable
private fun AnteilsPille(
    wort: String, prozent: Int?, anteil: Float, grund: Color, textFarbe: Color,
    shape: RoundedCornerShape, style: androidx.compose.ui.text.TextStyle, onClick: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Row(
            Modifier.widthIn(min = maxWidth * anteil).height(40.dp).clip(shape).background(grund).clickable(onClick = onClick).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(wort, style = style, color = textFarbe, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(8.dp))
            Text(prozent?.let { Fmt.pct(it.toDouble(), 0) } ?: "–", style = style, color = textFarbe, maxLines = 1, softWrap = false)
        }
    }
}

// Herkunft der Zahlen, wenn sie nicht von US-Boersen stammen: eine graue Zeile unter den Balken.
@Composable
fun QuelleZeile(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp),
    )
}

// Platzhalter in der Hoehe der Balken (zwei Balken je 40 dp, Abstand 10 dp), ohne Zahlen,
// solange die Optionsdaten laden. Ein Tipp fuehrt wie die Karte zu den Long-Produkten.
@Composable
fun LongShortPlatzhalter(onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    val grau = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Box(Modifier.fillMaxWidth(0.6f).height(40.dp).clip(shape).background(grau).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).beschreibung(app.tryfolio.i18n.S.derivatives))
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth(0.4f).height(40.dp).clip(shape).background(grau).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).beschreibung(app.tryfolio.i18n.S.derivatives))
    }
}
