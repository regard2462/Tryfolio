package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.DatumKuerzel
import app.tryfolio.i18n.I18n
import app.tryfolio.ui.umbruch.Text

// Date field of an event row: day at the top, three-letter month below. The width follows the widest month abbreviation
// of the language at the set font size, not its own text: all rows have the same field, the titles next to it
// line up, and no month is cut off or shrunk. The height grows with the font.
internal object DatumsFeldMass {
    val MIN_BREITE = 46.dp
    val MIN_HOEHE = 46.dp
    val RAND_QUER = 10.dp
    val RAND_HOCH = 4.dp
    val ECKE = 18.dp
}

@Composable
internal fun DatumsFeld(ts: Long, modifier: Modifier = Modifier) {
    val deutsch = I18n.lang == Lang.DE
    val zeit = remember(ts) { java.time.Instant.ofEpochMilli(ts).atZone(java.time.ZoneId.systemDefault()) }
    val tagText = remember(ts) { Fmt.dayOfMonth(ts) }
    val monatText = DatumKuerzel.monat(zeit.monthValue, deutsch)
    val tagStil = MaterialTheme.typography.titleSmall
    val monatStil = MaterialTheme.typography.labelSmall
    val breite = datumsFeldBreite(deutsch, tagStil, monatStil)
    Column(
        modifier.width(breite).defaultMinSize(minHeight = DatumsFeldMass.MIN_HOEHE)
            .clip(RoundedCornerShape(DatumsFeldMass.ECKE)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = DatumsFeldMass.RAND_QUER, vertical = DatumsFeldMass.RAND_HOCH),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(tagText, style = tagStil, softWrap = false)
        Text(monatText, style = monatStil, color = MaterialTheme.colorScheme.onSurfaceVariant, softWrap = false)
    }
}

// Width of the field: widest line of all twelve months and the two-digit number, plus margin, at least the base width.
@Composable
internal fun datumsFeldBreite(deutsch: Boolean, tagStil: TextStyle, monatStil: TextStyle): Dp {
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    val px = remember(deutsch, tagStil, monatStil, dichte) {
        val monate = DatumKuerzel.alle(deutsch).maxOf { messer.measure(it, monatStil, softWrap = false).size.width }
        // Widest digit sequence: with equal-width digits 00 to 99 have the same width, 88 stands for them
        val tag = messer.measure("88", tagStil, softWrap = false).size.width
        maxOf(monate, tag)
    }
    val inhalt = with(dichte) { px.toDp() }
    return maxOf(DatumsFeldMass.MIN_BREITE, inhalt + DatumsFeldMass.RAND_QUER * 2)
}
