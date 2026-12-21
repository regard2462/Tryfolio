package app.tryfolio.bild

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.engine.Historie078
import app.tryfolio.engine.Historie078.Art
import app.tryfolio.engine.Historie078.Basis
import app.tryfolio.market.MarketApi
import app.tryfolio.ui.ValuationRangeCard
import app.tryfolio.ui.Herkunft
import app.tryfolio.ui.SpannenQuelle
import app.tryfolio.ui.spannenLader
import org.junit.After
import org.junit.Test
import java.time.LocalDate
import kotlin.math.sin

/*
 * Tryfolio 0.86: valuation against its own history with P/B, rank, period selection and a row without a current value. Made-up
 * numbers instead of fetches (the loading path is replaced). Without network, fixed times.
 */
class BewertungSpanneBildTest : BildTestBasis() {

    @After
    fun resetValuationPath() {
        app.tryfolio.ui.spannenLader = { s, sym, q, p, k, j -> app.tryfolio.ui.loadRanges(s, sym, q, p, k, j) }
    }

    private fun dayOf(s: String) = LocalDate.parse(s).toEpochDay()

    // Weekly prices from 2014 to the end of 2024 with a slow wave around 100
    private val kurse: List<Candle> by lazy {
        val start = dayOf("2014-01-06")
        (0 until 570).map { i ->
            val v = 100.0 + 25.0 * sin(i / 40.0) + i * 0.08
            Candle((start + i * 7L) * 86_400_000L, v, v, v, v)
        }
    }

    // Quarters 2013 to 2024, earnings, revenue and equity grow slowly; with a loss in the last three quarters if verlust
    private fun valuationBases(verlust: Boolean): List<Basis> {
        val tage = (2013..2024).flatMap { j -> listOf("03-31", "06-30", "09-30", "12-31").map { dayOf("$j-$it") } }
        return tage.mapIndexed { i, t ->
            val eps = if (verlust && i >= tage.size - 3) -0.5 else 4.0 + i * 0.05
            Basis(
                t, eps, 90_000.0 + i * 800.0, 20_000.0 + i * 100.0, 25_000.0 + i * 150.0, 1000.0, 9_000.0, 6_000.0, t + 30, 60_000.0 + i * 700.0,
            )
        }
    }

    private fun quelle(art: Art, basen: List<Basis>, herkunft: Herkunft, waehrung: String? = null): SpannenQuelle? {
        val letzteKurs = kurse.last().close
        val letzte = basen.lastOrNull { Historie078.valuationMultiple(art, it, letzteKurs) != null } ?: return null
        val heute = Historie078.valuationMultiple(art, letzte, letzteKurs)
        val v = Historie078.historyOf(art, basen, kurse, 1.0, letzteKurs, heute) ?: return null
        val s = v.spanne ?: return null
        return SpannenQuelle(art, s, basen, kurse, 1.0, letzteKurs, heute ?: s.heute, null, false, herkunft, waehrung)
    }

    private val profil = MarketApi.Profile(financialCurrency = "EUR", industry = "Software - Application", trailingPe = 21.0, priceToBook = 3.0)

    private val quote = Quote(
        symbol = "BSP", name = "Beispiel AG", price = 150.0, nativePrice = 150.0, currency = "EUR", nativeCurrency = "EUR", peRatio = 21.0,
    )

    private fun pageFor(szene: String, nachher: (Variante) -> Unit = {}, inhalt: @Composable (TestApp) -> Unit) {
        val app = AppSzenen.createExport()
        try {
            val befunde = ArrayList<String>()
            capture(
                szene, Varianten.seiten, befunde = befunde, bildFuer = { it in Varianten.seitenMitBild },
                toleranz = 0.003f, stabil = true, stabilMs = 4_000, nachher = nachher,
            ) { Box(Modifier.height(1500.dp)) { androidx.compose.foundation.layout.Column { inhalt(app) } } }
            finishAccessibilityRun("Seite_$szene", emptyList(), befunde, false)
        } finally {
            app.closeIt()
        }
    }

    private fun loadFrom(verlust: Boolean) {
        val gut = valuationBases(false)
        val b = valuationBases(verlust)
        spannenLader = { _, _, _, _, _, _ ->
            listOfNotNull(
                quelle(Art.KGV, b, Herkunft.YAHOO),
                quelle(Art.KUV, gut, Herkunft.JAHRE, "EUR"),
                quelle(Art.EV_EBITDA, gut, Herkunft.YAHOO),
                quelle(Art.KBV, gut, Herkunft.YAHOO),
            )
        }
    }

    @Test
    fun cardWithPriceToBookAndRank() {
        loadFrom(false)
        pageFor("seite_bewertung_spanne") { ValuationRangeCard(it.state, "BSP", quote, profil, jahre = emptyList()) }
    }

    @Test
    fun cardWithHistoryAndPeriodPicker() {
        loadFrom(false)
        pageFor("seite_bewertung_spanne_verlauf", nachher = {
            compose.onAllNodesWithText(app.tryfolio.i18n.Quelle086Texte.t("v.verlauf", "2014"))[0].performClick()
            compose.waitForIdle()
        }) { ValuationRangeCard(it.state, "BSP", quote, profil, jahre = emptyList()) }
    }

    @Test
    fun cardWithSmoothedHistory() {
        loadFrom(false)
        pageFor("seite_bewertung_spanne_geglaettet", nachher = {
            compose.onAllNodesWithText(app.tryfolio.i18n.Quelle086Texte.t("v.verlauf", "2014"))[0].performClick()
            compose.waitForIdle()
            compose.onAllNodesWithText(app.tryfolio.i18n.Quelle086Texte.t("v.rollend"))[0].performClick()
            compose.waitForIdle()
        }) { ValuationRangeCard(it.state, "BSP", quote, profil, jahre = emptyList()) }
    }

    @Test
    fun cardWithoutTodayValueOnLoss() {
        loadFrom(true)
        pageFor("seite_bewertung_spanne_verlust") { ValuationRangeCard(it.state, "BSP", quote, profil, jahre = emptyList()) }
    }
}
