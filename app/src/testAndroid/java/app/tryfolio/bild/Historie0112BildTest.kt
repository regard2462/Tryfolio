package app.tryfolio.bild

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import app.tryfolio.Gesamtreihen
import app.tryfolio.LangeGesamtreihe
import app.tryfolio.data.Candle
import app.tryfolio.langeGesamtreiheAbrufen
import app.tryfolio.engine.Kaufkraft
import app.tryfolio.engine.PortfolioBacktest
import app.tryfolio.ui.EigeneHistorie
import app.tryfolio.ui.KennzahlVergleichScreen
import app.tryfolio.ui.PortfolioTool
import app.tryfolio.ui.PortfolioToolInhalt
import app.tryfolio.ui.eigeneHistorieLader
import org.junit.After
import org.junit.Test
import kotlin.math.pow
import kotlin.math.sin

/*
 * Tryfolio 0.86: draw from one's own history in the wealth-building view and real (inflation-adjusted) view in the metric comparison,
 * with made-up data instead of fetches (loading paths replaced). Without network, fixed times.
 */
class Historie0112BildTest : BildTestBasis() {

    @After
    fun wegeZuruecksetzen() {
        eigeneHistorieLader = { s, p -> app.tryfolio.ui.eigeneHistorieLaden(s, p) }
        Gesamtreihen.reihe = { s, sym -> s.langeGesamtreiheAbrufen(sym) }
        Gesamtreihen.preiseUsa = { it.verbraucherpreiseUsa() }
        Gesamtreihen.preiseEuro = { it.verbraucherpreiseEuro() }
    }

    // Waits until the loading paths are done (no loading text, no placeholder "..."): without network the fetches of the made-up values end after
    // varying time, an image in the middle of loading would differ depending on load. After 20 seconds the state counts as it is.
    private fun warteBisGeladen() {
        val laden = listOf(app.tryfolio.i18n.S.kvLaden, app.tryfolio.i18n.S.histLaedt, "…")
        runCatching {
            compose.waitUntil(timeoutMillis = 20_000) {
                laden.all { compose.onAllNodesWithText(it, substring = true).fetchSemanticsNodes().isEmpty() }
            }
        }
    }

    private fun seite(szene: String, hoeheDp: Int, nachher: (Variante) -> Unit = {}, inhalt: @Composable (TestApp) -> Unit) {
        val app = AppSzenen.erzeugen()
        try {
            val befunde = ArrayList<String>()
            aufnehmen(
                szene, Varianten.seiten, befunde = befunde, bildFuer = { it in Varianten.seitenMitBild },
                toleranz = 0.003f, stabil = true, stabilMs = 4_000, nachher = { nachher(it); warteBisGeladen() },
            ) { Box(Modifier.height(hoeheDp.dp)) { inhalt(app) } }
            barrierefreiAbschliessen("Seite_$szene", emptyList(), befunde, false)
        } finally {
            app.schliessen()
        }
    }

    // Made-up monthly returns: 60 months with fluctuation around 0.8 %
    private fun renditen() = DoubleArray(60) { 0.008 + 0.045 * sin(it * 1.7) }

    private val tag = PortfolioBacktest.TAG
    private fun ms(j: Int, m: Int, d: Int) = PortfolioBacktest.tagVon(j, m, d) * tag

    @Test
    fun vermoegensaufbauMitEigenerHistorie() {
        eigeneHistorieLader = { _, _ -> EigeneHistorie.Da(renditen(), ms(2021, 1, 31), ms(2025, 12, 31)) }
        seite("seite_werkzeug_sparen_historie", 2400) { PortfolioToolInhalt(it.state, PortfolioTool.WEALTH, {}) }
    }

    @Test
    fun vermoegensaufbauHistorieGewaehlt() {
        eigeneHistorieLader = { _, _ -> EigeneHistorie.Da(renditen(), ms(2021, 1, 31), ms(2025, 12, 31)) }
        seite("seite_werkzeug_sparen_gezogen", 2400, nachher = {
            // The choice only appears once the history is loaded; the tap counts when the history row is there
            val wahl = app.tryfolio.i18n.Historie0112Texte.t("mc.historie")
            val zeile = app.tryfolio.i18n.Historie0112Texte.t("mc.rendite")
            compose.waitUntil(timeoutMillis = 20_000) { compose.onAllNodesWithText(wahl).fetchSemanticsNodes().isNotEmpty() }
            repeat(5) {
                if (compose.onAllNodesWithText(zeile).fetchSemanticsNodes().isEmpty()) {
                    compose.onNodeWithText(wahl).performClick()
                    compose.waitForIdle()
                }
            }
        }) { PortfolioToolInhalt(it.state, PortfolioTool.WEALTH, {}) }
    }

    @Test
    fun vermoegensaufbauMitZuKurzerHistorie() {
        eigeneHistorieLader = { _, _ -> EigeneHistorie.Kurz(17) }
        seite("seite_werkzeug_sparen_kurz", 2400) { PortfolioToolInhalt(it.state, PortfolioTool.WEALTH, {}) }
    }

    // Weekly points from 2012 with a fixed rate per year and one drop
    private fun reihe(proz: Double, einbruch: Boolean): List<Candle> {
        val f = (1.0 + proz / 100.0).pow(7.0 / 365.25)
        var w = 100.0
        val start = ms(2012, 1, 2)
        return (0 until 700).map { i ->
            val v = if (einbruch && i in 300 until 340) w * 0.6 else w
            Candle(start + i * 7 * tag, v, v, v, v).also { w *= f }
        }
    }

    private fun preise(proz: Double): List<Kaufkraft.Monat> {
        val f = (1.0 + proz / 100.0).pow(1.0 / 12.0)
        var w = 100.0
        return (0 until 14 * 12).map { i -> Kaufkraft.Monat("%04d-%02d".format(2011 + i / 12, i % 12 + 1), w).also { w *= f } }
    }

    @Test
    fun kennzahlenVergleichNominalMitRueckgangUndRendite() {
        Gesamtreihen.reihe = { _, s ->
            when (s) {
                "AAA" -> LangeGesamtreihe(reihe(9.0, true), "USD")
                "BBB" -> LangeGesamtreihe(reihe(6.0, false), "EUR")
                else -> LangeGesamtreihe(reihe(4.0, false).take(300), "GBp")
            }
        }
        Gesamtreihen.preiseUsa = { preise(3.0) }
        Gesamtreihen.preiseEuro = { preise(2.0) }
        seite("seite_kennzahlvergleich", 1900) { KennzahlVergleichScreen(it.state, "AAA,BBB,CCC", {}, {}) }
    }

    @Test
    fun kennzahlenVergleichReal() {
        Gesamtreihen.reihe = { _, s ->
            when (s) {
                "AAA" -> LangeGesamtreihe(reihe(9.0, true), "USD")
                "BBB" -> LangeGesamtreihe(reihe(6.0, false), "EUR")
                else -> LangeGesamtreihe(reihe(4.0, false).take(300), "GBp")
            }
        }
        Gesamtreihen.preiseUsa = { preise(3.0) }
        Gesamtreihen.preiseEuro = { preise(2.0) }
        seite("seite_kennzahlvergleich_real", 1900, nachher = {
            compose.onNodeWithText(app.tryfolio.i18n.Historie0112Texte.t("kv.real")).performClick()
            compose.waitForIdle()
        }) { KennzahlVergleichScreen(it.state, "AAA,BBB,CCC", {}, {}) }
    }
}
