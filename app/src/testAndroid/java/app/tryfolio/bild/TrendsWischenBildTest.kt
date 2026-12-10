package app.tryfolio.bild

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import app.tryfolio.ui.LocalWischRichtung
import app.tryfolio.ui.TryfolioTheme
import app.tryfolio.ui.WischRichtung
import app.tryfolio.ui.innenPagerBegrenzen
import app.tryfolio.ui.richtungErkennen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/*
 * Maerkte, Reiter Trends: aeussere Reiter (Pager), darin eine senkrechte Liste mit der inneren Ansicht der Reddit-Seiten
 * (Pager). Gleicher Aufbau und gleiche Bausteine wie in der App (WischRichtung, innenPagerBegrenzen).
 *  - Die innere Ansicht rastet nach jedem Wischen ganz ein.
 *  - Am Rand geht eine laufende Geste nie an die aeusseren Reiter weiter, erst eine neue Geste.
 *  - Zittern oder eine schraege, eher senkrechte Bewegung verschiebt weder die innere noch die aeussere Seite.
 *  - Jede innere Seite hat ihre eigene Hoehe.
 */
class TrendsWischenBildTest : BildTestBasis() {

    private lateinit var aussen: PagerState
    private lateinit var innen: PagerState

    private fun zeigen(innenStart: Int = 0) {
        compose.setContent {
            TryfolioTheme(dark = true) {
                aussen = rememberPagerState { 3 }
                innen = rememberPagerState(initialPage = innenStart) { 2 }
                val richtung = remember { WischRichtung() }
                CompositionLocalProvider(LocalWischRichtung provides richtung) {
                    HorizontalPager(
                        state = aussen, userScrollEnabled = !richtung.senkrecht,
                        modifier = Modifier.fillMaxSize().testTag("aussen").richtungErkennen(richtung),
                    ) { seite ->
                        if (seite == 0) {
                            LazyColumn(Modifier.fillMaxSize()) {
                                item(key = "innen") {
                                    HorizontalPager(
                                        state = innen, verticalAlignment = Alignment.Top, userScrollEnabled = !richtung.senkrecht,
                                        modifier = Modifier.fillMaxWidth().innenPagerBegrenzen().testTag("innen"),
                                    ) { q ->
                                        // Seite 0: drei niedrige Zeilen, Seite 1: sechs hohe
                                        Column(Modifier.fillMaxWidth()) {
                                            repeat(if (q == 0) 3 else 6) { Box(Modifier.fillMaxWidth().height(if (q == 0) 40.dp else 60.dp)) }
                                        }
                                    }
                                }
                                items(60, key = { "z$it" }, contentType = { "zeile" }) { Box(Modifier.fillMaxWidth().height(48.dp)) }
                            }
                        } else Box(Modifier.fillMaxSize())
                    }
                }
            }
        }
        warten()
    }

    private fun warten() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
    }

    private fun dp(wert: Float): Float = wert * compose.density.density

    // Ruhige Geste: der Finger bewegt sich in zehn Schritten, steht still und hebt dann ab (Tempo null beim Loslassen)
    private fun TouchInjectionScope.ziehen(von: Offset, dx: Float, dy: Float) {
        down(von)
        repeat(10) { moveBy(Offset(dx / 10f, dy / 10f), delayMillis = 16) }
        advanceEventTime(400)
        up()
    }

    private fun waagerecht(dx: Float) = compose.onNodeWithTag("innen", useUnmergedTree = true).performTouchInput {
        ziehen(Offset(width * 0.5f, height * 0.5f), dx = dx, dy = 0f)
    }

    private fun innenHoeheDp(): Float = compose.onNodeWithTag("innen", useUnmergedTree = true).getUnclippedBoundsInRoot().let { it.bottom.value - it.top.value }

    @Test
    fun innereAnsichtRastetGanzEin() {
        zeigen()
        val breite = compose.onNodeWithTag("innen", useUnmergedTree = true).getUnclippedBoundsInRoot().let { it.right.value - it.left.value }
        // Kurzer Zug: zurueck auf Seite 0, ganz eingerastet
        waagerecht(-dp(breite * 0.15f))
        warten()
        assertEquals(0, innen.currentPage)
        assertEquals(0f, innen.currentPageOffsetFraction, 0.001f)
        assertFalse(innen.isScrollInProgress)
        assertEquals(0, aussen.currentPage)
        // Langer Zug: weiter auf Seite 1, ganz eingerastet
        waagerecht(-dp(breite * 0.6f))
        warten()
        assertEquals(1, innen.currentPage)
        assertEquals(0f, innen.currentPageOffsetFraction, 0.001f)
        assertEquals(1, innen.settledPage)
        assertEquals(0, aussen.currentPage)
        assertEquals(0f, aussen.currentPageOffsetFraction, 0.001f)
    }

    @Test
    fun jedeSeiteHatIhreEigeneHoehe() {
        zeigen()
        assertEquals(120f, innenHoeheDp(), 1f)
        val breite = compose.onNodeWithTag("innen", useUnmergedTree = true).getUnclippedBoundsInRoot().let { it.right.value - it.left.value }
        waagerecht(-dp(breite * 0.6f))
        warten()
        assertEquals(1, innen.currentPage)
        assertEquals(360f, innenHoeheDp(), 1f)
        waagerecht(dp(breite * 0.6f))
        warten()
        assertEquals(0, innen.currentPage)
        assertEquals(120f, innenHoeheDp(), 1f)
    }

    @Test
    fun amRandGehtEineLaufendeGesteNichtAnDieAeusserenReiterWeiter() {
        zeigen()
        val breite = compose.onNodeWithTag("innen", useUnmergedTree = true).getUnclippedBoundsInRoot().let { it.right.value - it.left.value }
        // Eine Geste, die weit ueber die letzte innere Seite hinausgeht
        waagerecht(-dp(breite * 1.6f))
        warten()
        assertEquals(1, innen.currentPage)
        assertEquals(0f, innen.currentPageOffsetFraction, 0.001f)
        assertEquals("aeussere Reiter bleiben", 0, aussen.currentPage)
        assertEquals(0f, aussen.currentPageOffsetFraction, 0.001f)
        // Eine neue Geste am Rand blaettert die aeusseren Reiter
        waagerecht(-dp(breite * 0.6f))
        warten()
        assertEquals(1, aussen.currentPage)
        assertEquals(0f, aussen.currentPageOffsetFraction, 0.001f)
        assertEquals(1, innen.currentPage)
    }

    @Test
    fun amErstenRandBlaettertEineNeueGesteDieAeusserenReiter() {
        zeigen(innenStart = 0)
        // Nach rechts am ersten inneren Rand: es gibt links keinen aeusseren Reiter, nichts bewegt sich
        val breite = compose.onNodeWithTag("innen", useUnmergedTree = true).getUnclippedBoundsInRoot().let { it.right.value - it.left.value }
        waagerecht(dp(breite * 0.6f))
        warten()
        assertEquals(0, innen.currentPage)
        assertEquals(0, aussen.currentPage)
        assertEquals(0f, aussen.currentPageOffsetFraction, 0.001f)
    }

    @Test
    fun zitternBeimSenkrechtenScrollenVerschiebtNichts() {
        zeigen()
        // Eher senkrecht (etwa 73 Grad), dazu seitliches Zittern: 60 Pixel nach links, 200 nach oben
        compose.onNodeWithTag("innen", useUnmergedTree = true).performTouchInput {
            ziehen(Offset(width * 0.5f, height * 0.5f), dx = -60f, dy = -200f)
        }
        warten()
        assertEquals(0, innen.currentPage)
        assertEquals(0f, innen.currentPageOffsetFraction, 0.001f)
        assertEquals(0, aussen.currentPage)
        assertEquals(0f, aussen.currentPageOffsetFraction, 0.001f)
        // Hin und her zittern bei senkrechtem Zug
        compose.onNodeWithTag("innen", useUnmergedTree = true).performTouchInput {
            down(Offset(width * 0.5f, height * 0.5f))
            repeat(12) { i -> moveBy(Offset(if (i % 2 == 0) -30f else 30f, -20f), delayMillis = 16) }
            advanceEventTime(300)
            up()
        }
        warten()
        assertEquals(0, innen.currentPage)
        assertEquals(0f, innen.currentPageOffsetFraction, 0.001f)
        assertEquals(0, aussen.currentPage)
        assertEquals(0f, aussen.currentPageOffsetFraction, 0.001f)
        // Danach geht Waagerechtes wieder
        val breite = compose.onNodeWithTag("innen", useUnmergedTree = true).getUnclippedBoundsInRoot().let { it.right.value - it.left.value }
        waagerecht(-dp(breite * 0.6f))
        warten()
        assertTrue(innen.currentPage == 1)
    }
}
