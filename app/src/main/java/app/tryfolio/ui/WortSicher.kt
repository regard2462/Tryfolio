package app.tryfolio.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.tryfolio.i18n.S

// Titel links, Einstufung (Pille) rechts. Die Pille bleibt einzeilig und in voller Schrift. Passt der Titel nicht daneben,
// ohne mitten im Wort zu brechen, steht die Pille rechtsbuendig unter dem Titel (Zusatz) statt daneben.
// titelEinzeilig: Der Titel soll in einer Zeile stehen, sonst genuegt, dass sein laengstes Wort daneben passt (Umbruch zwischen Woertern).
// mitte: Titelblock und Pille stehen senkrecht mittig, sonst oben.
@Composable
internal fun TitelMitPille(
    modifier: Modifier,
    titelEinzeilig: Boolean,
    mitte: Boolean,
    hatZusatz: Boolean,
    titel: @Composable () -> Unit,
    zusatz: @Composable () -> Unit,
    pille: @Composable () -> Unit,
    // Text und Schrift des Titels: Das laengste Wort zaehlt dann zwischen Leerzeichen, nicht an Bindestrichen (der Umbruch trennt
    // dort nicht immer, die Eigenbreite des Titels rechnet aber so)
    titelText: String? = null,
    titelStil: androidx.compose.ui.text.TextStyle? = null,
) {
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    Layout(
        content = {
            titel()
            if (hatZusatz) zusatz()
            pille()
        },
        modifier = modifier,
    ) { teile, c ->
        val abstand = 12.dp.roundToPx()
        val luft = 4.dp.roundToPx()
        val t = teile[0]
        val z = if (hatZusatz) teile[1] else null
        val p = teile.last()
        val breite = c.maxWidth
        val pb = p.measure(Constraints(maxWidth = breite))
        val wort = if (titelText != null && titelStil != null && !titelEinzeilig) titelText.split(' ').maxOf { TextBreiten.breite(messer, it, titelStil, dichte) } else 0
        val noetig = if (titelEinzeilig) t.maxIntrinsicWidth(Constraints.Infinity) else maxOf(t.minIntrinsicWidth(Constraints.Infinity), wort)
        if (noetig + abstand + pb.width <= breite) {
            val platz = (breite - pb.width - abstand).coerceAtLeast(0)
            val tp = t.measure(Constraints(maxWidth = platz))
            val zp = z?.measure(Constraints(maxWidth = platz))
            val block = tp.height + (zp?.height ?: 0)
            val h = maxOf(block, pb.height, c.minHeight)
            layout(breite, h) {
                val y0 = if (mitte) (h - block) / 2 else 0
                tp.place(0, y0)
                zp?.place(0, y0 + tp.height)
                pb.place(breite - pb.width, if (mitte) (h - pb.height) / 2 else 0)
            }
        } else {
            val tp = t.measure(Constraints(maxWidth = breite))
            val zp = z?.measure(Constraints(maxWidth = breite))
            val oben = tp.height + (zp?.height ?: 0) + luft
            val h = maxOf(oben + pb.height, c.minHeight)
            layout(breite, h) {
                tp.place(0, 0)
                zp?.place(0, tp.height)
                pb.place(breite - pb.width, oben)
            }
        }
    }
}

// Sparplan-Knopf der Leiste unter der Wertpapierseite: Das Symbol steht nur, wenn die Beschriftung daneben in voller Schrift
// in eine Zeile passt. So bleibt der Knopf gleich hoch wie „Kaufen“ (Beschriftung nie zweizeilig, nie kleiner).
@Composable
internal fun SparplanKnopf(enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    val stil = MaterialTheme.typography.labelLarge
    val label = S.savingsPlan
    BoxWithConstraints(modifier) {
        // Rand 2 x 20 dp, Symbol 19 dp und Abstand 10 dp wie in FloatingPill
        val platz = constraints.maxWidth - with(dichte) { (40.dp + 29.dp).roundToPx() }
        val passt = TextBreiten.breite(messer, label, stil, dichte) <= platz
        FloatingPill(
            label = label, icon = if (passt) Icons.Filled.Autorenew else null, filled = true, enabled = enabled,
            modifier = Modifier.fillMaxWidth(), onClick = onClick,
        )
    }
}

// Knopfzeile mit zwei Knoepfen gleicher Breite (Verkaufen, Sparplan, Kaufen). Passt das laengste Wort einer Beschriftung bei grosser
// Systemschrift nicht mehr in die halbe Breite, stehen die Knoepfe untereinander, jeder ueber die ganze Breite. Bei normaler Schrift
// bleibt es die Zeile mit gleich breiten Knoepfen. woerter: Beschriftung und Zusatzbreite des Knopfes (Plus-Zeichen: 29 dp).
@Composable
internal fun AktionsZeile(
    woerter: List<Pair<String, androidx.compose.ui.unit.Dp>>,
    modifier: Modifier = Modifier,
    inhalt: @Composable (Modifier) -> Unit,
) {
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    val stil = MaterialTheme.typography.labelLarge
    BoxWithConstraints(modifier) {
        val alsReihe = woerter.size < 2 || run {
            val spalte = (constraints.maxWidth - with(dichte) { 12.dp.roundToPx() }) / 2
            woerter.all { (text, extra) ->
                val wort = text.split(' ').maxOf { TextBreiten.breite(messer, it, stil, dichte) }
                wort + with(dichte) { (40.dp + extra).roundToPx() } <= spalte
            }
        }
        if (alsReihe) {
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                inhalt(Modifier.weight(1f))
            }
        } else {
            androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth(), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                inhalt(Modifier.fillMaxWidth())
            }
        }
    }
}
