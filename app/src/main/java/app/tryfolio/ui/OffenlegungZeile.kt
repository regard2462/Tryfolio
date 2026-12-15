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

// Kleine Zeile am Ende eines Abschnitts mit Modellwerten oder Beispielaufteilung: Ersteller, Fakt und Modellannahme,
// Kursstand und Berechnung, Interessenkonflikte. kursMs: Zeitpunkt des Kursstands in ms (0 ohne Angabe), zone: Zeitzone der Anzeige.
@Composable
internal fun OffenlegungZeile(kursMs: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault(), jetzt: Long = 0L) {
    val de = I18n.lang == Lang.DE
    // jetzt: Zeitpunkt der Berechnung in ms; 0 = LokaleJetzt, sonst die aktuelle Zeit
    val lokal = LokaleJetzt.current
    val text = remember(kursMs, de, zone, jetzt, lokal) {
        val kurs = if (kursMs > 0L) OffenlegungTexte.text(de, "kursstand", ExportZeit.uhr(kursMs, zone, de)) else ""
        OffenlegungTexte.ganz(de, kurs, ExportZeit.uhr(jetzt.takeIf { it > 0L } ?: lokal.takeIf { it > 0L } ?: System.currentTimeMillis(), zone, de)) + " " + OffenlegungTexte.text(de, "methode")
    }
    Text(
        text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 8.dp),
    )
}
