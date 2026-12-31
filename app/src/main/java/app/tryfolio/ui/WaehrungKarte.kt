package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.LangeReihen
import app.tryfolio.engine.WaehrungReihen
import app.tryfolio.engine.WaehrungReihen.Waehrung
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.WaehrungTexte
import java.time.YearMonth

private fun wText(key: String, vararg w: String): String = WaehrungTexte.text(I18n.lang == Lang.DE, key, w.toList())

private fun currencyMonthText(m: Int): String = Fmt.monthShortYear(YearMonth.of(WaehrungReihen.yearFor(m), WaehrungReihen.monthOfYear(m)))

// Rates with two decimal places, from 50 units on (yen) with one
private fun currencyRateText(v: Double): String = Fmt.num(v, if (v >= 50.0) 1 else 2)

// Exchange rates section of the market history: value of one US dollar in euro, pound, yen, franc or Canadian
// dollar from 1971 (Federal Reserve, H.10). Header row with the key statement for the selected currency, expanded line,
// high, low and change. Without the series in the file nothing appears.
@Composable
internal fun CurrencySection(datei: LangeReihen.Datei?) {
    val liste = remember(datei) { datei?.let { WaehrungReihen.availableCurrencies(it) }.orEmpty() }
    if (datei == null || liste.isEmpty()) return
    var offen by rememberSaveable { mutableStateOf(false) }
    var gewaehlt by rememberSaveable { mutableStateOf(liste.first().name) }
    val w = liste.firstOrNull { it.name == gewaehlt } ?: liste.first()
    val reihe = remember(datei, w) { WaehrungReihen.dollarInCurrency(datei, w) }
    val spanne = remember(reihe) { reihe?.let { WaehrungReihen.spreadOf(it) } }
    if (reihe == null || spanne == null) return
    val signal = LocalSignal.current
    val farbe = if (spanne.aenderung >= 0) signal.up else signal.down
    val seit = WaehrungReihen.yearFor(spanne.erster.monat).toString()

    ExpandHeader(
        wText("titel"),
        wText("kurz", wText(w.name), currencyRateText(spanne.letzter.wert), seit, Fmt.signedPct(spanne.aenderung, 0)),
        offen, maxZeilen = 2,
    ) { offen = !offen }
    if (!offen) return

    ToolChoice(null, liste.map { wText(it.name) to it.name }, w.name) { gewaehlt = it }
    CurrencyLine(reihe, spanne, farbe)
    val einheit = w.kuerzel
    KeyValueRow(wText("aktuell"), currencyRateText(spanne.letzter.wert) + " " + einheit, hint = currencyMonthText(spanne.letzter.monat))
    KeyValueRow(wText("hoch"), currencyRateText(spanne.hoch.wert) + " " + einheit, hint = currencyMonthText(spanne.hoch.monat))
    KeyValueRow(wText("tief"), currencyRateText(spanne.tief.wert) + " " + einheit, hint = currencyMonthText(spanne.tief.monat))
    KeyValueRow(wText("seit", seit), Fmt.signedPct(spanne.aenderung, 1), farbe)
    // The sentence on the direction is visible for every currency (for the euro it slid behind the second sentence)
    NoteInfo(wText("info") + if (w == Waehrung.EUR) " " + wText("info.eur") else "", kurz = app.tryfolio.i18n.Runde8cTexte.t("waehr.steigt"))
}

// Line of the monthly values across the width, high and low as gray dots, the last value in the color of the line;
// below it first and last year.
@Composable
private fun CurrencyLine(r: LangeReihen.Monatsreihe, s: WaehrungReihen.Spanne, farbe: androidx.compose.ui.graphics.Color) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp).height(140.dp)) {
        val n = r.werte.size
        if (n < 2) return@Canvas
        val rand = 4.dp.toPx()
        val breite = size.width - 2 * rand
        val hoehe = size.height - 2 * rand
        val lo = s.tief.wert
        val spanne = (s.hoch.wert - lo).takeIf { it > 0.0 } ?: return@Canvas
        fun pointOf(monat: Int, wert: Double) =
            Offset(rand + breite * (monat - r.ab) / (n - 1), rand + hoehe * (1.0 - (wert - lo) / spanne).toFloat())
        val pfad = Path()
        var offenerZug = false
        r.werte.forEachIndexed { i, v ->
            if (v == null) { offenerZug = false; return@forEachIndexed }
            val p = pointOf(r.ab + i, v)
            if (!offenerZug) { pfad.moveTo(p.x, p.y); offenerZug = true } else pfad.lineTo(p.x, p.y)
        }
        drawLine(grau.copy(alpha = 0.6f), Offset(rand, size.height - rand / 2), Offset(size.width - rand, size.height - rand / 2), strokeWidth = 1.dp.toPx())
        drawPath(pfad, farbe, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(grau, 3.dp.toPx(), pointOf(s.hoch.monat, s.hoch.wert))
        drawCircle(grau, 3.dp.toPx(), pointOf(s.tief.monat, s.tief.wert))
        drawCircle(farbe, 3.dp.toPx(), pointOf(s.letzter.monat, s.letzter.wert))
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        val stil = MaterialTheme.typography.labelSmall
        Text(WaehrungReihen.yearFor(s.erster.monat).toString(), style = stil, color = grau, maxLines = 1, softWrap = false)
        Spacer(Modifier.weight(1f))
        Text(WaehrungReihen.yearFor(s.letzter.monat).toString(), style = stil, color = grau, maxLines = 1, softWrap = false)
    }
}
