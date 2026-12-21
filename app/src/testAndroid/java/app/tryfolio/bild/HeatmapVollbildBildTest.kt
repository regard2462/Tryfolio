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
 * Heatmap in the tab of the markets page: next to the image export there is the "Vollbild" (full screen) icon. A tap opens the heatmap on
 * the whole screen, the back arrow leads back to the same tab. Without network, the tiles themselves are not the subject.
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
        // In full screen there is the title bar with back arrow, the tab's button lies below it
        assertTrue(compose.onAllNodesWithContentDescription("Zurück").fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithContentDescription("Zurück").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Vollbild").assertIsDisplayed()
    }
}
