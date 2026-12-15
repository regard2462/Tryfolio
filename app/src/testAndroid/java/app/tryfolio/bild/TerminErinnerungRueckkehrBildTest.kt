package app.tryfolio.bild

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import app.tryfolio.engine.Alarmarten
import app.tryfolio.engine.Terminerinnerung
import app.tryfolio.market.MarketApi
import app.tryfolio.ui.EventsSheet
import app.tryfolio.ui.TryfolioTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/*
 * Glocke im Ereignisse-Blatt: Das Blatt der Erinnerung liegt ueber dem Ereignisse-Blatt. Wird es geschlossen (Wischen oder
 * Entfernen), steht das Ereignisse-Blatt wieder da und nicht die Wertpapierseite. Ohne Netz, erfundener Termin der Zahlen.
 */
@OptIn(ExperimentalMaterial3Api::class)
class TerminErinnerungRueckkehrBildTest : BildTestBasis() {

    private lateinit var app: TestApp
    private val symbol = "NVO"

    @Before fun anlegen() { app = AppSzenen.erzeugen() }
    @After fun weg() { app.schliessen() }

    private fun zeigen() {
        val profil = MarketApi.Profile(earningsDate = System.currentTimeMillis() + 10 * 86_400_000L)
        compose.setContent { TryfolioTheme(dark = false) { EventsSheet(app.state, symbol, "Novo Nordisk", profil, null) {} } }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    private fun vorlauf(): Int? = Terminerinnerung.vorlauf(app.state.account.value.alerts, symbol, Alarmarten.QUARTAL)

    private fun glockeAntippen() {
        compose.onNodeWithContentDescription("Glocke zum Termin", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    @Test fun glockeRichtetErinnerungEinUndSchliessenFuehrtZumEreignisseBlattZurueck() {
        zeigen()
        compose.onNodeWithText("Ereignisse").assertIsDisplayed()
        assertNull(vorlauf())
        glockeAntippen()
        // Erster Tipp: Standardvorlauf ein Tag, das Blatt der Erinnerung steht da
        assertEquals(Terminerinnerung.STANDARD, vorlauf())
        compose.onNodeWithText("Erinnerung entfernen").assertIsDisplayed()
        // Vorlauf wechseln
        compose.onNodeWithText("3 Tage vorher").performClick()
        compose.waitForIdle()
        assertEquals(3, vorlauf())
        compose.onNodeWithText("1 Woche vorher").performClick()
        compose.waitForIdle()
        assertEquals(7, vorlauf())
        // Schliessen per Wischen: das Ereignisse-Blatt ist wieder da, die Erinnerung bleibt gesetzt
        compose.onNodeWithText("Erinnerung").performTouchInput { swipeDown(startY = top + 10f, endY = top + 1500f, durationMillis = 300) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNodeWithText("Ereignisse").assertIsDisplayed()
        assertEquals(7, vorlauf())
    }

    @Test fun entfernenSchliesstNurDasErinnerungsBlatt() {
        zeigen()
        glockeAntippen()
        compose.onNodeWithText("Erinnerung entfernen").performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertNull(vorlauf())
        compose.onNodeWithText("Ereignisse").assertIsDisplayed()
    }
}
