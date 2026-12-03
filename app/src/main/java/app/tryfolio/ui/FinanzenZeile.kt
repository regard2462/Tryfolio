package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.i18n.S
import app.tryfolio.i18n.r2

// Zeile „Finanzen“ der Wertpapierseite: Ampel und Titel, darunter Umsatz und Gewinn des letzten Geschaeftsjahrs in je
// einer Zeile. Bezeichnung links, rechts der Betrag und in fester Spalte die Veraenderung zum Vorjahr als farbiges
// Dreieck mit Prozent (oder, bei einem Vorzeichenwechsel, in Worten). Ein Tipp oeffnet die Finanzen.
@Composable
internal fun FinanzenZeile(
    ampel: Bewertungsblick.Ampel?,
    umsatz: String, umsatzPct: Double?,
    gewinn: String?, gewinnPct: Double?, gewinnWechsel: String?, gewinnWechselRichtung: Double?,
    unter: String?,
    titel: String = S.bkWachstum,
    // Beide Jahre im Verlust: „Verlust 23 % kleiner“ statt einer Prozentzahl, die wie Gewinnwachstum aussieht
    gewinnVerlust: String? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        AmpelPunkt(ampelZeichen(ampel), ampelFarbe(ampel), Modifier.padding(end = 12.dp, top = 2.dp))
        Column(Modifier.weight(1f)) {
            ZeilenTitel(titel)
            // [0.84] Beide Zeilen mit derselben Spaltenbreite fuer die Veraenderung, damit Betraege und Prozente untereinander stehen.
            // Bei Verlust in beiden Jahren steht in der Spalte nur die Prozentzahl, der Satz („Verlust 124 % größer“) darunter (Wunsch 29.11.)
            val umsatzText = umsatzPct?.let { Fmt.signedPct(it, 0) }
            val gewinnText = when {
                gewinn == null -> null
                gewinnWechsel != null && gewinnWechselRichtung != null -> r2(if (gewinnWechselRichtung > 0) "wechsel.aus" else "wechsel.in")
                else -> gewinnPct?.let { Fmt.signedPct(it, 0) }
            }
            val gewinnRichtung = if (gewinnWechsel != null && gewinnWechselRichtung != null) gewinnWechselRichtung else gewinnPct
            val messer = androidx.compose.ui.text.rememberTextMeasurer()
            val stil = MaterialTheme.typography.bodyMedium
            val dichte = androidx.compose.ui.platform.LocalDensity.current
            val spalte = with(dichte) {
                listOfNotNull(umsatzText, gewinnText).maxOfOrNull { messer.measure(it, stil, maxLines = 1, softWrap = false).size.width }?.toDp()
            }?.let { it + 22.dp } ?: 0.dp
            FinanzenWert(S.revenue, umsatz, umsatzText, umsatzPct, spalte)
            if (gewinn != null) FinanzenWert(S.bkGewinn, gewinn, gewinnText, gewinnRichtung, spalte)
            val satz = listOfNotNull(gewinnVerlust?.takeIf { v -> unter?.contains(v) != true }, unter?.takeIf { it.isNotBlank() }).joinToString(" · ")
            if (satz.isNotBlank()) PunktText(satz, modifier = Modifier.padding(top = 2.dp), maxZeilen = 3)
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.padding(top = 2.dp)) { ChevronRight() }
    }
}

// Eine Zeile: Bezeichnung links, Betrag, dann die Veraenderung in einer Spalte von gleicher Mindestbreite. Ein Vorzeichenwechsel
// steht kurz („Aus Verlust“) mit Dreieck in derselben Spalte.
@Composable
private fun FinanzenWert(name: String, betrag: String, text: String?, richtung: Double?, spalte: androidx.compose.ui.unit.Dp) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        // Die Bezeichnung wird zuerst gemessen und bricht nie um (lange Veraenderungstexte duerfen sie nicht zusammendruecken)
        Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        Spacer(Modifier.weight(1f))
        // Zahl und Einheit in getrennten Spalten: die Zahlen stehen mit gleichen Ziffernbreiten rechtsbuendig
        // untereinander (Komma unter Komma), die Einheit (Mrd. €, Mio. €) links in fester Breite
        val trenn = betrag.indexOfFirst { it.isWhitespace() || it == '\u00A0' || it == '\u202F' }
        val zahl = if (trenn > 0) betrag.substring(0, trenn) else betrag
        val einheit = if (trenn > 0) betrag.substring(trenn + 1) else ""
        Text(
            zahl, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false,
            textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.padding(start = 12.dp).widthIn(min = 76.dp),
        )
        Text(einheit, style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 4.dp).widthIn(min = 52.dp))
        Box(Modifier.padding(start = 8.dp).width(spalte), contentAlignment = Alignment.CenterEnd) {
            if (text != null && richtung != null) ChangeValue(richtung, text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
