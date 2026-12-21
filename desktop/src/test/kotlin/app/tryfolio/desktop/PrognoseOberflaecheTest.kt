package app.tryfolio.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

// Prediction Markets without a window: real lists from Polymarket and Kalshi, an event with history, a
// practice bet and „Meine Wetten“ (my bets). Images and sequence (prognose.txt) under build/testbilder as with the tour.
@OptIn(ExperimentalTestApi::class)
class PrognoseOberflaecheTest : RundgangBasis("prognose.txt") {
    @Test
    fun prognose() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = starteMitDepot("prognose")
        prognoseSchritte(c)
        notiere("fertig")
        c.beenden()
    }
}
