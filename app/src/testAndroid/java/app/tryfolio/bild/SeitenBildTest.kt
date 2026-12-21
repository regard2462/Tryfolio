package app.tryfolio.bild

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.ui.StockFinderScreen
import app.tryfolio.ui.PortfolioHistoryScreen
import app.tryfolio.ui.AppearanceScreen
import app.tryfolio.ui.HomeScreen
import app.tryfolio.ui.InstrumentScreen
import app.tryfolio.ui.MarketsScreen
import app.tryfolio.ui.PortfolioTool
import app.tryfolio.ui.PortfolioToolContent
import app.tryfolio.ui.PortfolioToolsList
import app.tryfolio.ui.ProfileScreen
import app.tryfolio.ui.TaxScreen
import app.tryfolio.ui.TradeCalendarView
import app.tryfolio.ui.rememberCalendarData
import org.junit.Test
import java.time.YearMonth

/*
 * Whole pages of the app with a real AppState (AppSzenen): made-up account with three positions, without network and without prices.
 * The pages thus show their states without prices and without loaded data. Per page:
 *  - Reference image in German light and dark at font scale 1.0 (app/src/test/screenshots/seite_*)
 *  - Accessibility and rendering in German light and dark, English light, font scale 1.3 and 2.0 (BarrierefreiPruefer)
 * The security page loads derivatives and history asynchronously (placeholder or content, depending on timing): without reference image and without comparing
 * the findings (they are under app/build/a11y). Pages that depend on today's date (calendar, tax, portfolio history) get no reference image, only the check;
 * their images are under app/build/a11y/<Szene>/. The height of the scene is chosen so that the whole page is visible.
 * The screenshots of the pages with sheet frames (dialog windows) and navigation bar are taken by the emulator run.
 */
class SeitenBildTest : BildTestBasis() {

    private fun pageFor(szene: String, hoeheDp: Int, referenz: Boolean = true, mitUrteilen: Boolean = false, vergleichen: Boolean = true, inhalt: @Composable (TestApp) -> Unit) {
        val app = AppSzenen.createExport()
        try {
            val befunde = ArrayList<String>()
            capture(
                szene, Varianten.seiten, befunde = befunde, bild = referenz, bildFuer = { it in Varianten.seitenMitBild },
                toleranz = 0.003f, stabil = true, stabilMs = 4_000, mitUrteilen = mitUrteilen,
            ) { Box(Modifier.height(hoeheDp.dp)) { inhalt(app) } }
            finishAccessibilityRun("Seite_$szene", if (vergleichen) listOf(szene) else emptyList(), befunde, vergleichen)
        } finally {
            app.closeIt()
        }
    }

    @Test
    fun homePageScene() = pageFor("seite_start", 2400) { HomeScreen(it.state, {}, {}, {}, {}) }

    @Test
    fun cashPageScene() = pageFor("seite_cash", 1400) { HomeScreen(it.state, {}, {}, {}, {}, startSeite = 1) }

    @Test
    fun securityPageScene() = pageFor("seite_wertpapier", 3200, referenz = false, vergleichen = false) { InstrumentScreen(it.state, "AAPL", {}, {}) }

    @Test
    fun marketsDefault() = pageFor("seite_maerkte", 1500) { MarketsScreen(it.state, {}, {}, {}) }

    @Test
    fun marketSentimentScene() = pageFor("seite_maerkte_stimmung", 1500) { MarketsScreen(it.state, {}, {}, {}, startReiter = "STIMMUNG") }

    @Test
    fun fiscalToCalendarMonth() = pageFor("seite_kalender", 1300, referenz = false) { app ->
        val konto by app.state.account.collectAsState()
        val daten = rememberCalendarData(app.state, konto)
        TradeCalendarView(daten, YearMonth.of(2025, 12), {}, false, app.state, {})
    }

    @Test
    fun stockFinderCard() = pageFor("seite_aktienfinder", 2200, mitUrteilen = true) { StockFinderScreen(it.state, {}, {}, {}) }

    @Test
    fun profileWithSettings() = pageFor("seite_profil", 2200) { ProfileScreen(it.state, {}) }

    @Test
    fun appearanceScene() = pageFor("seite_erscheinungsbild", 1600) { AppearanceScreen(it.state, {}) }

    @Test
    fun taxOverviewScene() = pageFor("seite_steuer", 1800, referenz = false) { TaxScreen(it.state, {}) }

    @Test
    fun portfolioHistoryDefault() = pageFor("seite_depotverlauf", 2200, referenz = false) { PortfolioHistoryScreen(it.state, {}, {}) }

    @Test
    fun toolListScene() = pageFor("seite_werkzeugliste", 1700) { PortfolioToolsList(it.state, onDepotVerlauf = {}, onSeite = {}, onOpen = {}) }

    @Test
    fun portfolioCheckToolScene() = pageFor("seite_werkzeug_check", 2200) { PortfolioToolContent(it.state, PortfolioTool.CHECK, {}) }

    @Test
    fun wealthBuildingToolScene() = pageFor("seite_werkzeug_sparen", 2200) { PortfolioToolContent(it.state, PortfolioTool.WEALTH, {}) }
}
