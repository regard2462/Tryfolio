package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.VerlaufFrei
import org.junit.Test
import kotlin.math.sin

/*
 * Mini-Verlauf "Aus 1.000 € wären …" in den Trends (VerlaufFrei, Schwelle 1.000): Die Zahl der Schwelle steht nie auf der Linie,
 * auch der letzte Wert nicht. Erfundene Verlaeufe, bei denen die Linie dort liegt, wo die Zahl sonst sass: flach am Start,
 * Ausreisser nach oben und unten am Start, Ende am oberen Rand, Pendeln um die Schwelle, wenige Punkte (Balken).
 * Schrift 1,0 und 2,0, hell und dunkel, Deutsch und Englisch.
 */
class Trend1000BildTest : BildTestBasis() {
    private fun reihe(n: Int, f: (Int) -> Double): List<Pair<Long, Double>> =
        List(n) { (1_700_000_000_000L + it * 86_400_000L) to f(it) }

    private val faelle: List<Pair<String, List<Pair<Long, Double>>>> = listOf(
        "Flach am Start" to reihe(60) { if (it < 12) 1000.0 else 1000.0 + (it - 12) * 91.0 / 47 },
        "Ausreisser nach oben am Start" to reihe(60) { when (it) { 0 -> 1000.0; 1 -> 1080.0; 2 -> 1000.0; else -> 1000.0 + it * 1.5 } },
        "Ausreisser nach unten am Start" to reihe(60) { when (it) { 0 -> 1000.0; 1 -> 930.0; 2 -> 1000.0; else -> 1000.0 + it * 1.5 } },
        "Ende am oberen Rand" to reihe(60) { 1000.0 + it * it * 91.0 / 3481 },
        "Pendelt um die Schwelle" to reihe(60) { 1000.0 + 25 * sin(it / 2.3) + it * 1.5 },
        "Fallend" to reihe(60) { 1000.0 - it * 2.0 },
        "Wenige Punkte" to reihe(7) { 1000.0 + (it % 3) * 20 + it * 5 },
    )

    @Composable
    private fun Karte() {
        val start = app.tryfolio.engine.Verlaufsdarstellung.startBetrag(Fmt.anzeigeJeEuro)
        val faktor = start / 1000.0
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            for ((name, punkte) in faelle) {
                Text(name, style = MaterialTheme.typography.labelMedium)
                Text(
                    app.tryfolio.i18n.DiagrammTexte.t("bd.titel", Fmt.rund(start, 0)) + " " + Fmt.rund(punkte.last().second * faktor, 0),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                VerlaufFrei(punkte, 1000.0, wertText = { Fmt.rund(it * faktor, 0) }, ohneLuecken = true, schwelleGrund = MaterialTheme.colorScheme.background)
            }
        }
    }

    @org.junit.After
    fun waehrungZurueck() {
        Fmt.basis = "EUR"; Fmt.basisJeEuro = 0.0; Fmt.usdJeEuro = 0.0
    }

    @Test
    fun trend1000() {
        aufnehmen("Trend1000", Varianten.barrierefrei) { Karte() }
    }

    // Anzeigewaehrung US-Dollar und Yen: runder Startbetrag (1.000 $ beziehungsweise 100.000 Yen)
    @Test
    fun trend1000Dollar() {
        Fmt.basis = "USD"; Fmt.usdJeEuro = 1.0875; Fmt.basisJeEuro = 1.0875
        aufnehmen("Trend1000Dollar", listOf(Varianten.barrierefrei[0], Varianten.barrierefrei[2])) { Karte() }
    }

    @Test
    fun trend1000Yen() {
        Fmt.basis = "JPY"; Fmt.basisJeEuro = 165.0
        aufnehmen("Trend1000Yen", listOf(Varianten.barrierefrei[0], Varianten.barrierefrei[2])) { Karte() }
    }
}
