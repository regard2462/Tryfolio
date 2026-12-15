package app.tryfolio.bild

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.ui.AktienfinderScreen
import app.tryfolio.ui.DepotVerlaufScreen
import app.tryfolio.ui.ErscheinungsbildScreen
import app.tryfolio.ui.HomeScreen
import app.tryfolio.ui.InstrumentScreen
import app.tryfolio.ui.MaerkteScreen
import app.tryfolio.ui.PortfolioTool
import app.tryfolio.ui.PortfolioToolInhalt
import app.tryfolio.ui.PortfolioToolsList
import app.tryfolio.ui.ProfileScreen
import app.tryfolio.ui.TaxScreen
import app.tryfolio.ui.TradeCalendarView
import app.tryfolio.ui.rememberKalenderDaten
import org.junit.Test
import java.time.YearMonth

/*
 * Ganze Seiten der App mit einem echten AppState (AppSzenen): erfundenes Konto mit drei Positionen, ohne Netz und ohne Kurse.
 * Die Seiten zeigen damit ihre Zustaende ohne Kurse und ohne geladene Daten. Je Seite:
 *  - Referenzbild in Deutsch hell und dunkel bei Schrift 1,0 (app/src/test/screenshots/seite_*)
 *  - Barrierefreiheit und Darstellung in Deutsch hell und dunkel, Englisch hell, Schrift 1,3 und 2,0 (BarrierefreiPruefer)
 * Die Wertpapierseite laedt Derivate und Verlauf asynchron (Platzhalter oder Inhalt, je nach Takt): ohne Referenzbild und ohne Abgleich der
 * Befunde (sie stehen unter app/build/a11y). Seiten, die vom Datum von heute abhaengen (Kalender, Steuer, Depotverlauf), bekommen kein Referenzbild, nur die Pruefung;
 * ihre Bilder liegen unter app/build/a11y/<Szene>/. Die Hoehe der Szene ist so gewaehlt, dass die Seite ganz zu sehen ist.
 * Die Bildschirmfotos der Seiten mit Blattrahmen (Dialogfenster) und Navigationsleiste macht der Emulator-Durchlauf.
 */
class SeitenBildTest : BildTestBasis() {

    private fun seite(szene: String, hoeheDp: Int, referenz: Boolean = true, mitUrteilen: Boolean = false, vergleichen: Boolean = true, inhalt: @Composable (TestApp) -> Unit) {
        val app = AppSzenen.erzeugen()
        try {
            val befunde = ArrayList<String>()
            aufnehmen(
                szene, Varianten.seiten, befunde = befunde, bild = referenz, bildFuer = { it in Varianten.seitenMitBild },
                toleranz = 0.003f, stabil = true, stabilMs = 4_000, mitUrteilen = mitUrteilen,
            ) { Box(Modifier.height(hoeheDp.dp)) { inhalt(app) } }
            barrierefreiAbschliessen("Seite_$szene", if (vergleichen) listOf(szene) else emptyList(), befunde, vergleichen)
        } finally {
            app.schliessen()
        }
    }

    @Test
    fun startseite() = seite("seite_start", 2400) { HomeScreen(it.state, {}, {}, {}, {}) }

    @Test
    fun cashseite() = seite("seite_cash", 1400) { HomeScreen(it.state, {}, {}, {}, {}, startSeite = 1) }

    @Test
    fun wertpapierseite() = seite("seite_wertpapier", 3200, referenz = false, vergleichen = false) { InstrumentScreen(it.state, "AAPL", {}, {}) }

    @Test
    fun maerkte() = seite("seite_maerkte", 1500) { MaerkteScreen(it.state, {}, {}, {}) }

    @Test
    fun maerkteStimmung() = seite("seite_maerkte_stimmung", 1500) { MaerkteScreen(it.state, {}, {}, {}, startReiter = "STIMMUNG") }

    @Test
    fun kalender() = seite("seite_kalender", 1300, referenz = false) { app ->
        val konto by app.state.account.collectAsState()
        val daten = rememberKalenderDaten(app.state, konto)
        TradeCalendarView(daten, YearMonth.of(2025, 12), {}, false, app.state, {})
    }

    @Test
    fun aktienfinder() = seite("seite_aktienfinder", 2200, mitUrteilen = true) { AktienfinderScreen(it.state, {}, {}, {}) }

    @Test
    fun profilMitEinstellungen() = seite("seite_profil", 2200) { ProfileScreen(it.state, {}) }

    @Test
    fun erscheinungsbild() = seite("seite_erscheinungsbild", 1600) { ErscheinungsbildScreen(it.state, {}) }

    @Test
    fun steueruebersicht() = seite("seite_steuer", 1800, referenz = false) { TaxScreen(it.state, {}) }

    @Test
    fun depotverlauf() = seite("seite_depotverlauf", 2200, referenz = false) { DepotVerlaufScreen(it.state, {}, {}) }

    @Test
    fun werkzeugListe() = seite("seite_werkzeugliste", 1700) { PortfolioToolsList(it.state, onDepotVerlauf = {}, onSeite = {}, onOpen = {}) }

    @Test
    fun werkzeugDepotCheck() = seite("seite_werkzeug_check", 2200) { PortfolioToolInhalt(it.state, PortfolioTool.CHECK, {}) }

    @Test
    fun werkzeugVermoegensaufbau() = seite("seite_werkzeug_sparen", 2200) { PortfolioToolInhalt(it.state, PortfolioTool.WEALTH, {}) }
}
