package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import app.tryfolio.data.Lang
import app.tryfolio.engine.Branchentrends
import app.tryfolio.engine.Themenkoerbe
import app.tryfolio.engine.TrendListe
import app.tryfolio.i18n.S
import app.tryfolio.ui.TrendZeile
import app.tryfolio.ui.eindeutigeInitialen
import org.junit.Test

/*
 * List "Branchen und Themen" (trends tab): all rows with their icon in a circle, light and dark, German. The rows are
 * fixed (TrendZeile without AppState). The metrics are made up; Biotechnologie has none (proof for "k. A.", i.e. n/a), the
 * last row is a theme without an icon and shows the letter circle. Part 1 and part 2 split the rows so that the images
 * stay readable.
 */
class TrendSymboleBildTest : BildTestBasis() {

    private val hellUndDunkel = listOf(Variante(Lang.DE, false, 1.0f), Variante(Lang.DE, true, 1.0f))

    private val zahlen: Map<String, Map<String, Double>> =
        (Branchentrends.BRANCHEN.map { it.symbol } + TrendListe.THEMEN_ETFS).filter { it != "XBI" }
            .mapIndexed { i, s -> s to mapOf("forwardPE" to 12.0 + i, "yield" to (if (i % 3 == 0) 0.0 else 0.4 + i * 0.1)) }.toMap()

    private fun name(e: TrendListe.Eintrag): String =
        TrendListe.name(e, true) ?: Themenkoerbe.KOERBE.indexOfFirst { it.schluessel == e.korb }.takeIf { it >= 0 }?.let { S.korbName(it) } ?: e.id

    private fun zeile(e: TrendListe.Eintrag, i: Int): TrendListe.Zeile {
        val fonds = e.fonds
        val korb = e.korb?.let { k ->
            val ko = Themenkoerbe.KOERBE.first { it.schluessel == k }
            Themenkoerbe.auswerten(ko, ko.symbole.take(6).associateWith { 1.0 })
        }
        val kurs = if (fonds != null) (i - 14) * 0.37 else null
        return TrendListe.Zeile(e, Branchentrends.BRANCHEN.firstOrNull { it.symbol == e.branche }, fonds, kurs, korb, emptyList())
    }

    private val unbekannt = TrendListe.Eintrag("neues-thema", durchbrueche = listOf("neues-thema"), de = "Neues Thema", en = "New topic")

    @Composable
    private fun Liste(von: Int, bis: Int, mitUnbekannt: Boolean) {
        val alle = TrendListe.EINTRAEGE + unbekannt
        val kuerzel = eindeutigeInitialen(alle.map { name(it) })
        Column {
            alle.forEachIndexed { i, e ->
                if (i in von until bis || (mitUnbekannt && e === unbekannt)) {
                    TrendZeile(zeile(e, i), name(e), zahlen, kuerzel[name(e)]) {}
                }
            }
        }
    }

    @Test
    fun symboleTeil1() {
        aufnehmen("trend_symbole_1", hellUndDunkel) { Liste(0, 16, false) }
    }

    @Test
    fun symboleTeil2() {
        aufnehmen("trend_symbole_2", hellUndDunkel) { Liste(16, 100, true) }
    }

    // Black and white appearance (setting "Logos farbig", colour logos, off): white circle with black icon in dark mode
    @Test
    fun symboleSchwarzWeiss1() {
        aufnehmen("trend_symbole_sw_1", hellUndDunkel, vorher = { app.tryfolio.ui.LogoAnzeige.farbig = false }, nachher = {}) { Liste(0, 16, false) }
    }

    @Test
    fun symboleSchwarzWeiss2() {
        aufnehmen("trend_symbole_sw_2", hellUndDunkel, vorher = { app.tryfolio.ui.LogoAnzeige.farbig = false }, nachher = {}) { Liste(16, 100, true) }
    }

    @org.junit.After
    fun farbigZurueck() {
        app.tryfolio.ui.LogoAnzeige.farbig = true
    }
}
