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

// Title on the left, rating (pill) on the right. The pill stays single-line and in full font size. If the title does not fit beside it
// without breaking mid-word, the pill stands right-aligned below the title (Zusatz) instead of beside it.
// titelEinzeilig: the title should be on one line, otherwise it suffices that its longest word fits beside (wrap between words).
// mitte: title block and pill are vertically centered, otherwise at the top.
@Composable
internal fun TitleWithPill(
    modifier: Modifier,
    titelEinzeilig: Boolean,
    mitte: Boolean,
    hatZusatz: Boolean,
    titel: @Composable () -> Unit,
    zusatz: @Composable () -> Unit,
    pille: @Composable () -> Unit,
    // Text and font of the title: the longest word then counts between spaces, not at hyphens (the wrapping does not always
    // break there, but the title's intrinsic width is computed that way)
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
        val wort = if (titelText != null && titelStil != null && !titelEinzeilig) titelText.split(' ').maxOf { TextBreiten.breadthOf(messer, it, titelStil, dichte) } else 0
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

// Savings plan button of the bar below the security page: the icon only shows if the label beside it fits on one line in full
// font size. So the button stays as tall as „Kaufen“ (buy) (label never two lines, never smaller).
@Composable
internal fun SavingsPlanButton(enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    val stil = MaterialTheme.typography.labelLarge
    val label = S.savingsPlan
    BoxWithConstraints(modifier) {
        // Margin 2 x 20 dp, icon 19 dp and spacing 10 dp as in FloatingPill
        val platz = constraints.maxWidth - with(dichte) { (40.dp + 29.dp).roundToPx() }
        val passt = TextBreiten.breadthOf(messer, label, stil, dichte) <= platz
        FloatingPill(
            label = label, icon = if (passt) Icons.Filled.Autorenew else null, filled = true, enabled = enabled,
            modifier = Modifier.fillMaxWidth(), onClick = onClick,
        )
    }
}

// Button row with two buttons of equal width (sell, savings plan, buy). If the longest word of a label no longer fits in half
// the width at a large system font, the buttons stand one below the other, each across the full width. At normal font
// size it stays the row with equally wide buttons. woerter: label and extra width of the button (plus sign: 29 dp).
@Composable
internal fun ActionRow(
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
                val wort = text.split(' ').maxOf { TextBreiten.breadthOf(messer, it, stil, dichte) }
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
