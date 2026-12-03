package app.tryfolio.bild

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import app.tryfolio.ui.ModalBottomSheet
import app.tryfolio.ui.TryfolioTheme
import app.tryfolio.ui.rememberModalBottomSheetState
import app.tryfolio.ui.verticalScroll
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/*
 * Schliessen eines Blatts per Ziehen nach unten (Dauerregel 16: Blaetter schliessen gleichmaessig). Ein ruhiger Zug von
 * kurzem Weg und ein leichtes Wischen schliessen das Blatt beim ersten Mal, ein winziger Zug nicht. Gezogen wird am Griff
 * und am Inhalt, der oben steht. Steht der Inhalt nicht oben, rollt der Zug nur den Inhalt.
 */
@OptIn(ExperimentalMaterial3Api::class)
class BlattSchliessenBildTest : BildTestBasis() {

    private var geschlossen = false
    private var zustand: SheetState? = null

    private fun zeigen() {
        geschlossen = false
        compose.setContent {
            TryfolioTheme(dark = true) {
                var offen by remember { mutableStateOf(true) }
                if (offen) {
                    val s = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                    zustand = s
                    ModalBottomSheet(
                        onDismissRequest = { geschlossen = true; offen = false },
                        sheetState = s,
                        dragHandle = { Box(Modifier.testTag("griff")) { BottomSheetDefaults.DragHandle() } },
                    ) {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("inhalt")) {
                            for (i in 0 until 80) Text("Zeile $i", Modifier.fillMaxWidth().height(44.dp).testTag("zeile$i"))
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    private fun knoten(tag: String): SemanticsNodeInteraction = compose.onNodeWithTag(tag, useUnmergedTree = true)

    // Ruhiger Zug: Finger bewegt sich zehn Schritte nach unten, bleibt eine Weile stehen und hebt dann ab (Tempo null beim Loslassen)
    private fun TouchInjectionScope.ruhigNachUnten(weg: Float) {
        down(center)
        repeat(10) { moveBy(Offset(0f, weg / 10f), delayMillis = 16) }
        advanceEventTime(400)
        up()
    }

    private fun warteBisZu() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
    }

    private fun dp(wert: Float): Float = wert * compose.density.density

    @Test
    fun ruhigerZugAmGriffSchliesstBeimErstenMal() {
        zeigen()
        knoten("griff").performTouchInput { ruhigNachUnten(dp(70f)) }
        warteBisZu()
        assertTrue("Blatt schliesst nach ruhigem Zug von 70 dp", geschlossen)
    }

    @Test
    fun ruhigerZugAmInhaltSchliesstBeimErstenMal() {
        zeigen()
        knoten("zeile3").performTouchInput { ruhigNachUnten(dp(70f)) }
        warteBisZu()
        assertTrue("Blatt schliesst nach ruhigem Zug am Inhalt von 70 dp", geschlossen)
    }

    @Test
    fun leichtesWischenSchliesst() {
        zeigen()
        knoten("griff").performTouchInput { swipeDown(startY = centerY, endY = centerY + dp(40f), durationMillis = 120) }
        warteBisZu()
        assertTrue("Blatt schliesst nach Wischen", geschlossen)
    }

    @Test
    fun leichtesWischenAmInhaltSchliesst() {
        zeigen()
        knoten("zeile3").performTouchInput { swipeDown(startY = centerY, endY = centerY + dp(40f), durationMillis = 120) }
        warteBisZu()
        assertTrue("Blatt schliesst nach Wischen am Inhalt", geschlossen)
    }

    @Test
    fun winzigerZugSchliesstNicht() {
        zeigen()
        knoten("griff").performTouchInput { ruhigNachUnten(dp(10f)) }
        warteBisZu()
        assertFalse("Ein Zug von 10 dp schliesst nicht", geschlossen)
    }

    @Test
    fun zugBeiGerolltemInhaltRolltNurDenInhalt() {
        zeigen()
        // Inhalt nach oben schieben, dann ruhig nach unten ziehen: der Inhalt kommt zurueck, das Blatt bleibt
        knoten("inhalt").performTouchInput { swipeUp(startY = centerY + dp(100f), endY = centerY - dp(100f), durationMillis = 400) }
        compose.waitForIdle()
        knoten("zeile20").performTouchInput { ruhigNachUnten(dp(40f)) }
        warteBisZu()
        assertFalse("Blatt bleibt, solange der Inhalt nicht oben steht", geschlossen)
    }

    @Test
    fun schwellenSindKurz() {
        // Material verlangt 56 dp und 125 dp/s: zu viel fuer einen ruhigen Zug
        assertEquals(16f, app.tryfolio.ui.BlattWisch.WEG.value, 0.001f)
        assertEquals(80f, app.tryfolio.ui.BlattWisch.TEMPO.value, 0.001f)
    }
}
