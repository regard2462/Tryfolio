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
import app.tryfolio.ui.ElliottHinweis
import app.tryfolio.ui.ElliottRegelText
import app.tryfolio.ui.GewinnlinieZeile
import app.tryfolio.ui.KursFlaeche
import app.tryfolio.ui.LinienNamen
import app.tryfolio.ui.LocalSignal
import org.junit.Test

/*
 * Wellenzaehlung und Gewinnlinie im erweiterten Chart (0.86). Der Chart (KursFlaeche) steht allein, ohne Netz und AppState:
 * 80 Tageskerzen, die einen Impuls nachzeichnen, fest und erfunden. Szenen: Zaehlung mit vier Punkten (Hilfslinien fuer
 * Welle 4), Zaehlung mit Verstoss gegen die Regel von Welle 4 samt Text und Hinweis, Chart mit Gewinnlinie samt Legende,
 * die Zeile der Gewinnlinie in den Indikatoren in drei Zustaenden. Ohne Datum von heute.
 */
class ChartZusatzBildTest : BildTestBasis() {

    private val tag0 = 20_300L
    private fun zeit(i: Int) = (tag0 + i) * 86_400_000L

    // Wendepunkte: Index und Kurs
    private val impuls = listOf(2 to 100.0, 14 to 120.0, 24 to 108.0, 46 to 150.0, 58 to 135.0, 72 to 160.0)

    private fun kerzen(wende: List<Pair<Int, Double>>): List<Candle> {
        fun kurs(i: Int): Double {
            wende.firstOrNull { it.first == i }?.let { return it.second }
            if (i <= wende.first().first) return wende.first().second
            if (i >= wende.last().first) return wende.last().second
            val k = wende.indexOfLast { it.first <= i }
            val (i0, p0) = wende[k]
            val (i1, p1) = wende[k + 1]
            return p0 + (p1 - p0) * (i - i0) / (i1 - i0) + 0.9 * Math.sin(i * 1.3)
        }
        return (0 until 80).map { i ->
            val c = kurs(i)
            val o = kurs(i - 1)
            // An den Wendepunkten liegen Hoch und Tief genau auf dem Wendekurs
            val wp = wende.firstOrNull { it.first == i }
            val hoch = maxOf(o, c) + 1.0
            val tief = minOf(o, c) - 1.0
            val up = wp != null && (wende.indexOf(wp) % 2 == 1)
            Candle(zeit(i), o, if (wp != null && up) wp.second else hoch, if (wp != null && !up) wp.second else tief, c)
        }
    }

    private fun zaehlung(k: List<Candle>, wende: List<Pair<Int, Double>>, n: Int) =
        ElliottWellen.bauen(wende.take(n).map { (i, p) -> ZeichenPunkt(k[i].t, p) })

    @Composable
    private fun Flaeche(k: List<Candle>, z: app.tryfolio.engine.Zeichnung?, gewinn: List<Double?>? = null) {
        KursFlaeche(
            kerzen = k, anzeige = k, art = "kerzen", ueberlagerung = emptyList(), prozent = null, eigeneFarbe = LocalSignal.current.line,
            zeichnungen = listOfNotNull(z), entwurf = null, eigeneLinien = emptyList(), eigeneMarken = emptyList(), musterRahmen = null,
            scrub = null, onScrub = {}, onTipp = { _, _ -> }, onLang = {}, gewaehlt = null, onAuswahl = {}, zeichnen = false,
            modifier = Modifier.fillMaxWidth().height(340.dp).padding(start = 8.dp), gewinnLinie = gewinn,
        )
    }

    @Test
    fun zaehlungMitVierPunktenZeigtDieLinienFuerWelle4() {
        val k = kerzen(impuls)
        aufnehmen("elliott_fortschritt", Varianten.seiten) {
            Column { Flaeche(k, zaehlung(k, impuls, 4)); ElliottRegelText(zaehlung(k, impuls, 4)); ElliottHinweis() }
        }
    }

    @Test
    fun zaehlungMitVerstossZeigtDenRegeltext() {
        // Welle 4 fuehrt bis 118 und damit in den Bereich von Welle 1 (bis 120)
        val wende = listOf(2 to 100.0, 14 to 120.0, 24 to 108.0, 46 to 150.0, 58 to 118.0, 72 to 160.0)
        val k = kerzen(wende)
        aufnehmen("elliott_verstoss", Varianten.seiten) {
            val z = zaehlung(k, wende, 6)
            Column { Flaeche(k, z); ElliottRegelText(z); ElliottHinweis() }
        }
    }

    @Test
    fun chartMitGewinnlinieUndLegende() {
        val k = kerzen(impuls)
        // Gewinn je Aktie von 7,00 auf 10,50, mal 15 ergibt eine Linie neben dem Kurs
        val eps = (0..4).map { Punkt(tag0 + it * 20L, 7.0 + 0.875 * it) }
        val linie = Gewinnlinie.linie(Gewinnlinie.Daten(eps, 18.3, null), Gewinnlinie.Modus.FEST, k.map { it.t })!!
        aufnehmen("gewinnlinie_chart", Varianten.seiten) {
            Column {
                Flaeche(k, null, linie.werte)
                LinienNamen(listOf(ChartZusatzTexte.t("gl.legende", "15") to Color(0xFFD97706)))
            }
        }
    }

    @Test
    fun zeileDerGewinnlinieInDenIndikatoren() {
        val eps = (0..4).map { Punkt(tag0 + it * 90L, 7.0 + it) }
        aufnehmen("gewinnlinie_zeile", Varianten.seiten) {
            Column {
                GewinnlinieZeile(Gewinnlinie.Modus.MEDIAN, Gewinnlinie.Daten(eps, 18.3, null)) {}
                GewinnlinieZeile(null, Gewinnlinie.Daten(eps, null, null)) {}
                GewinnlinieZeile(Gewinnlinie.Modus.FEST, Gewinnlinie.Daten(eps, null, null)) {}
                GewinnlinieZeile(Gewinnlinie.Modus.FEST, Gewinnlinie.leer(Gewinnlinie.Grund.VERLUST)) {}
                GewinnlinieZeile(null, Gewinnlinie.leer(Gewinnlinie.Grund.WAEHRUNG)) {}
                GewinnlinieZeile(null, null) {}
            }
        }
    }
}
