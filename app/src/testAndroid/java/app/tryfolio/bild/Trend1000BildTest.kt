package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.FreeHistoryChart
import org.junit.Test
import kotlin.math.sin

/*
 * Mini history "Aus 1.000 € wären …" (1,000 € would have become ...) in the trends (FreeHistoryChart, threshold 1,000): the threshold number never
 * sits on the line, nor does the last value. Made-up histories in which the line lies where the number otherwise sat: flat at the start,
 * outliers up and down at the start, end at the top edge, oscillating around the threshold, few points (bars).
 * Font scale 1.0 and 2.0, light and dark, German and English.
 */
class Trend1000BildTest : BildTestBasis() {
    private fun seriesOf(n: Int, f: (Int) -> Double): List<Pair<Long, Double>> =
        List(n) { (1_700_000_000_000L + it * 86_400_000L) to f(it) }

    private val faelle: List<Pair<String, List<Pair<Long, Double>>>> = listOf(
        "Flach am Start" to seriesOf(60) { if (it < 12) 1000.0 else 1000.0 + (it - 12) * 91.0 / 47 },
        "Ausreisser nach oben am Start" to seriesOf(60) { when (it) { 0 -> 1000.0; 1 -> 1080.0; 2 -> 1000.0; else -> 1000.0 + it * 1.5 } },
        "Ausreisser nach unten am Start" to seriesOf(60) { when (it) { 0 -> 1000.0; 1 -> 930.0; 2 -> 1000.0; else -> 1000.0 + it * 1.5 } },
        "Ende am oberen Rand" to seriesOf(60) { 1000.0 + it * it * 91.0 / 3481 },
        "Pendelt um die Schwelle" to seriesOf(60) { 1000.0 + 25 * sin(it / 2.3) + it * 1.5 },
        "Fallend" to seriesOf(60) { 1000.0 - it * 2.0 },
        "Wenige Punkte" to seriesOf(7) { 1000.0 + (it % 3) * 20 + it * 5 },
    )

    @Composable
    private fun Karte() {
        val start = app.tryfolio.engine.Verlaufsdarstellung.startAmount(Fmt.anzeigeJeEuro)
        val faktor = start / 1000.0
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            for ((name, punkte) in faelle) {
                Text(name, style = MaterialTheme.typography.labelMedium)
                Text(
                    app.tryfolio.i18n.DiagrammTexte.t("bd.titel", Fmt.rounded(start, 0)) + " " + Fmt.rounded(punkte.last().second * faktor, 0),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FreeHistoryChart(punkte, 1000.0, wertText = { Fmt.rounded(it * faktor, 0) }, ohneLuecken = true, schwelleGrund = MaterialTheme.colorScheme.background)
            }
        }
    }

    @org.junit.After
    fun resetDisplayCurrency() {
        Fmt.basis = "EUR"; Fmt.basisJeEuro = 0.0; Fmt.usdJeEuro = 0.0
    }

    @Test
    fun trend1000() {
        capture("Trend1000", Varianten.barrierefrei) { Karte() }
    }

    // Display currency US dollar and yen: round starting amount (1,000 $ or 100,000 yen respectively)
    @Test
    fun trend1000Dollar() {
        Fmt.basis = "USD"; Fmt.usdJeEuro = 1.0875; Fmt.basisJeEuro = 1.0875
        capture("Trend1000Dollar", listOf(Varianten.barrierefrei[0], Varianten.barrierefrei[2])) { Karte() }
    }

    @Test
    fun trend1000Yen() {
        Fmt.basis = "JPY"; Fmt.basisJeEuro = 165.0
        capture("Trend1000Yen", listOf(Varianten.barrierefrei[0], Varianten.barrierefrei[2])) { Karte() }
    }
}
