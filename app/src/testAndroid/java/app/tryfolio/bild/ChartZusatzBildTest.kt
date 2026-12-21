package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Candle
import app.tryfolio.engine.ElliottWellen
import app.tryfolio.engine.Gewinnlinie
import app.tryfolio.engine.Historie078.Punkt
import app.tryfolio.engine.ZeichenPunkt
import app.tryfolio.i18n.ChartZusatzTexte
import app.tryfolio.ui.ElliottNote
import app.tryfolio.ui.ElliottRuleText
import app.tryfolio.ui.EarningsLineRow
import app.tryfolio.ui.PriceArea
import app.tryfolio.ui.LineNames
import app.tryfolio.ui.LocalSignal
import org.junit.Test

/*
 * Wave count and earnings line in the extended chart (0.86). The chart (PriceArea) stands alone, without network and AppState:
 * 80 daily candles that trace an impulse, fixed and made up. Scenes: count with four points (guide lines for
 * wave 4), count violating the wave 4 rule including text and note, chart with earnings line including legend,
 * the earnings line row in the indicators in three states. Without today's date.
 */
class ChartZusatzBildTest : BildTestBasis() {

    private val tag0 = 20_300L
    private fun timeOf(i: Int) = (tag0 + i) * 86_400_000L

    // Turning points: index and price
    private val impuls = listOf(2 to 100.0, 14 to 120.0, 24 to 108.0, 46 to 150.0, 58 to 135.0, 72 to 160.0)

    private fun candlesFor(wende: List<Pair<Int, Double>>): List<Candle> {
        fun priceQuoteOf(i: Int): Double {
            wende.firstOrNull { it.first == i }?.let { return it.second }
            if (i <= wende.first().first) return wende.first().second
            if (i >= wende.last().first) return wende.last().second
            val k = wende.indexOfLast { it.first <= i }
            val (i0, p0) = wende[k]
            val (i1, p1) = wende[k + 1]
            return p0 + (p1 - p0) * (i - i0) / (i1 - i0) + 0.9 * Math.sin(i * 1.3)
        }
        return (0 until 80).map { i ->
            val c = priceQuoteOf(i)
            val o = priceQuoteOf(i - 1)
            // At the turning points high and low lie exactly on the turning price
            val wp = wende.firstOrNull { it.first == i }
            val hoch = maxOf(o, c) + 1.0
            val tief = minOf(o, c) - 1.0
            val up = wp != null && (wende.indexOf(wp) % 2 == 1)
            Candle(timeOf(i), o, if (wp != null && up) wp.second else hoch, if (wp != null && !up) wp.second else tief, c)
        }
    }

    private fun tallyOf(k: List<Candle>, wende: List<Pair<Int, Double>>, n: Int) =
        ElliottWellen.buildFrom(wende.take(n).map { (i, p) -> ZeichenPunkt(k[i].t, p) })

    @Composable
    private fun Flaeche(k: List<Candle>, z: app.tryfolio.engine.Zeichnung?, gewinn: List<Double?>? = null) {
        PriceArea(
            kerzen = k, anzeige = k, art = "kerzen", ueberlagerung = emptyList(), prozent = null, eigeneFarbe = LocalSignal.current.line,
            zeichnungen = listOfNotNull(z), entwurf = null, eigeneLinien = emptyList(), eigeneMarken = emptyList(), musterRahmen = null,
            scrub = null, onScrub = {}, onTipp = { _, _ -> }, onLang = {}, gewaehlt = null, onAuswahl = {}, zeichnen = false,
            modifier = Modifier.fillMaxWidth().height(340.dp).padding(start = 8.dp), gewinnLinie = gewinn,
        )
    }

    @Test
    fun fourPointCountShowsWave4Lines() {
        val k = candlesFor(impuls)
        capture("elliott_fortschritt", Varianten.seiten) {
            Column { Flaeche(k, tallyOf(k, impuls, 4)); ElliottRuleText(tallyOf(k, impuls, 4)); ElliottNote() }
        }
    }

    @Test
    fun countWithViolationShowsRuleText() {
        // Wave 4 goes down to 118 and thus into the range of wave 1 (up to 120)
        val wende = listOf(2 to 100.0, 14 to 120.0, 24 to 108.0, 46 to 150.0, 58 to 118.0, 72 to 160.0)
        val k = candlesFor(wende)
        capture("elliott_verstoss", Varianten.seiten) {
            val z = tallyOf(k, wende, 6)
            Column { Flaeche(k, z); ElliottRuleText(z); ElliottNote() }
        }
    }

    @Test
    fun chartWithEarningsLineAndLegend() {
        val k = candlesFor(impuls)
        // Earnings per share from 7.00 to 10.50, times 15 gives a line next to the price
        val eps = (0..4).map { Punkt(tag0 + it * 20L, 7.0 + 0.875 * it) }
        val linie = Gewinnlinie.lineFor(Gewinnlinie.Daten(eps, 18.3, null), Gewinnlinie.Modus.FEST, k.map { it.t })!!
        capture("gewinnlinie_chart", Varianten.seiten) {
            Column {
                Flaeche(k, null, linie.werte)
                LineNames(listOf(ChartZusatzTexte.t("gl.legende", "15") to Color(0xFFD97706)))
            }
        }
    }

    @Test
    fun earningsLineRowInIndicators() {
        val eps = (0..4).map { Punkt(tag0 + it * 90L, 7.0 + it) }
        capture("gewinnlinie_zeile", Varianten.seiten) {
            Column {
                EarningsLineRow(Gewinnlinie.Modus.MEDIAN, Gewinnlinie.Daten(eps, 18.3, null)) {}
                EarningsLineRow(null, Gewinnlinie.Daten(eps, null, null)) {}
                EarningsLineRow(Gewinnlinie.Modus.FEST, Gewinnlinie.Daten(eps, null, null)) {}
                EarningsLineRow(Gewinnlinie.Modus.FEST, Gewinnlinie.emptyOne(Gewinnlinie.Grund.VERLUST)) {}
                EarningsLineRow(null, Gewinnlinie.emptyOne(Gewinnlinie.Grund.WAEHRUNG)) {}
                EarningsLineRow(null, null) {}
            }
        }
    }
}
