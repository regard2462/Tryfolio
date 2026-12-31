package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import app.tryfolio.data.Lang
import app.tryfolio.engine.Branchenphase
import app.tryfolio.engine.Makroregime
import app.tryfolio.ui.RegimeContent
import org.junit.Test
import java.time.YearMonth

/*
 * Tryfolio 0.86: macro regime row for the sector phase, collapsed, expanded with mapping and without enough months.
 * Made-up values, without network. Images in German and English, font scale 1.0 and 1.3.
 */
class Regime0112BildTest : BildTestBasis() {

    private val lage = Makroregime.Lage(Makroregime.Regime.UEBERHITZUNG, YearMonth.of(2026, 9), true, true, 3.4)
    private val lageAbschwung = Makroregime.Lage(Makroregime.Regime.STAGFLATION, YearMonth.of(2026, 9), false, true, 4.1)
    private val liste = Branchenphase.EUROPA
    private val zuordnung = Makroregime.Zuordnung(
        Makroregime.Regime.UEBERHITZUNG, 31, YearMonth.of(2016, 3),
        vorn = listOf(Makroregime.Wert("EXH1.DE", 1.2, 31), Makroregime.Wert("EXV6.DE", 0.7, 31), Makroregime.Wert("EXH9.DE", 0.4, 31)),
        hinten = listOf(Makroregime.Wert("EXH6.DE", -0.9, 31), Makroregime.Wert("EXV3.DE", -0.6, 31), Makroregime.Wert("EXV9.DE", -0.3, 31)),
    )

    @Test
    fun regimeRowScene() {
        val varianten = Varianten.alle.filter { it.lang == Lang.DE && !it.dunkel } + Varianten.alle.filter { it.lang == Lang.EN && !it.dunkel && it.fontScale == 1.0f }
        capture("Regime0112", varianten) { v ->
            val en = v.lang == Lang.EN
            Column {
                RegimeContent(liste, lageAbschwung, null, false, false, en) {}
                RegimeContent(liste, lage, zuordnung, true, true, en) {}
                RegimeContent(liste, lageAbschwung, null, true, true, en) {}
            }
        }
    }
}
