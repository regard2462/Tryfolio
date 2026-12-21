package app.tryfolio.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.ExportZeit
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.OffenlegungTexte

// Small line at the end of a section with model values or sample allocation: creator, fact and model assumption,
// price date and calculation, conflicts of interest. kursMs: time of the price in ms (0 if not given), zone: time zone of the display.
@Composable
internal fun DisclosureRow(kursMs: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault(), jetzt: Long = 0L) {
    val de = I18n.lang == Lang.DE
    // jetzt: time of the calculation in ms; 0 = LokaleJetzt, otherwise the current time
    val lokal = LokaleJetzt.current
    val text = remember(kursMs, de, zone, jetzt, lokal) {
        val kurs = if (kursMs > 0L) OffenlegungTexte.text(de, "kursstand", ExportZeit.clockText(kursMs, zone, de)) else ""
        OffenlegungTexte.wholeNumber(de, kurs, ExportZeit.clockText(jetzt.takeIf { it > 0L } ?: lokal.takeIf { it > 0L } ?: System.currentTimeMillis(), zone, de)) + " " + OffenlegungTexte.text(de, "methode")
    }
    Text(
        text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 8.dp),
    )
}
