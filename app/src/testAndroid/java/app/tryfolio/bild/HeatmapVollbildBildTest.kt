package app.tryfolio.bild

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performClick
import app.tryfolio.ui.HeatmapReiter
import app.tryfolio.ui.TryfolioTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/*
 * Heatmap im Reiter der Seite Maerkte: Neben dem Bild-Export steht das Zeichen "Vollbild". Ein Tipp oeffnet die Heatmap auf dem
 * ganzen Bildschirm, der Pfeil zurueck fuehrt auf denselben Reiter. Ohne Netz, die Kacheln selbst sind nicht Gegenstand.
 */
class HeatmapVollbildBildTest : BildTestBasis() {

    private lateinit var app: TestApp

    @Before fun anlegen() { app = AppSzenen.erzeugen() }
    @After fun weg() { app.schliessen() }

    private fun zeigen() {
        compose.setContent { TryfolioTheme(dark = false) { HeatmapReiter(app.state, onOpen = {}) } }
        compose.waitForIdle()
    }

    @Test fun vollbildKnopfOeffnetUndZurueckFuehrtZumReiter() {
        zeigen()
        compose.onNodeWithContentDescription("Vollbild").assertIsDisplayed()
        compose.onNodeWithContentDescription("Vollbild").performClick()
        compose.waitForIdle()
        // Im Vollbild steht die Titelzeile mit Pfeil zurueck, der Knopf des Reiters liegt darunter
        assertTrue(compose.onAllNodesWithContentDescription("Zurück").fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithContentDescription("Zurück").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Vollbild").assertIsDisplayed()
    }
}
