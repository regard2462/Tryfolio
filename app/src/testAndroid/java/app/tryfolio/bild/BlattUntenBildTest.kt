package app.tryfolio.bild

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.ui.BlattBildRahmen
import app.tryfolio.ui.LazyColumn
import app.tryfolio.ui.LocalNavigationsleisteVorgabe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/*
 * Karte (Blatt) mit langer Liste und simulierter Navigationsleiste von 48 dp (Dauerregel: Karten reichen bis an den unteren
 * Bildschirmrand, ohne Streifen, die letzte Zeile steht ganz ueber der Leiste). Das echte Blatt ist ein eigenes Fenster
 * und laesst sich hier nicht zeichnen. BlattBildRahmen ist seine Form (Rahmen, Griff, Innenabstaende) und wird vom echten
 * Blatt und vom Bild unter einer aus ihm geoeffneten Seite benutzt.
 * Bild 1 ganz oben, Bild 2 ganz unten gerollt.
 */
class BlattUntenBildTest : BildTestBasis() {

    private val navigation: Dp = 48.dp
    private val hoehe: Dp = 640.dp
    private val zeilen = 30
    private val zweiVarianten = listOf(Variante(Lang.DE, false, 1.0f), Variante(Lang.DE, true, 1.0f))

    @Composable
    private fun Karte() {
        CompositionLocalProvider(LocalNavigationsleisteVorgabe provides navigation) {
            Box(Modifier.fillMaxWidth().height(hoehe).testTag("bildschirm")) {
                BlattBildRahmen {
                    val liste = rememberLazyListState()
                    LazyColumn(Modifier.fillMaxWidth().testTag("liste"), state = liste) {
                        item(key = "titel", contentType = "titel") {
                            Text("Warnzeichen im Rückblick", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(horizontal = 20.dp))
                        }
                        for (i in 0 until zeilen) item(key = "z$i", contentType = "zeile") {
                            Text("Zeile $i", modifier = Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 20.dp).testTag("zeile$i"))
                        }
                        item(key = "ende", contentType = "ende") { Spacer(Modifier.height(1.dp).testTag("ende")) }
                    }
                }
            }
        }
    }

    @Test
    fun karteOben() {
        aufnehmen("blatt_unten_oben", varianten = zweiVarianten, inhalt = { Karte() })
    }

    @Test
    fun karteGanzUntenGerollt() {
        aufnehmen(
            "blatt_unten_ende", varianten = zweiVarianten,
            nachher = { compose.onNodeWithTag("liste", useUnmergedTree = true).performScrollToIndex(zeilen + 1); compose.waitForIdle() },
            inhalt = { Karte() },
        )
    }

    // Letzte Zeile steht ganz ueber der Leiste, die Liste reicht bis an den unteren Rand und der Hintergrund des Blatts bis ganz unten
    @Test
    fun letzteZeileUeberDerLeisteUndHintergrundBisUnten() {
        pruefen(
            varianten = zweiVarianten,
            inhalt = { Karte() },
            pruefung = { v ->
                compose.onNodeWithTag("liste", useUnmergedTree = true).performScrollToIndex(zeilen + 1)
                compose.waitForIdle()
                val dichte = compose.density.density
                val schirm = compose.onNodeWithTag("bildschirm", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val liste = compose.onNodeWithTag("liste", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val letzte = compose.onNodeWithTag("zeile${zeilen - 1}", useUnmergedTree = true).also { it.assertIsDisplayed() }.fetchSemanticsNode().boundsInRoot
                val leiste = navigation.value * dichte
                assertTrue("Rollbereich reicht bis an den unteren Rand (${v.dateiTeil}): ${liste.bottom} gegen ${schirm.bottom}", liste.bottom >= schirm.bottom - 1f)
                assertTrue("Letzte Zeile steht ueber der Leiste (${v.dateiTeil}): ${letzte.bottom} gegen ${schirm.bottom - leiste}", letzte.bottom <= schirm.bottom - leiste + 0.5f)
                // Hintergrund bis ganz unten: Pixel in der letzten Bildzeile hat die Farbe des Blatts (nicht die abgedunkelte Seite dahinter)
                val (px, breite, h) = knotenPixel()
                val unten = px[(h - 1) * breite + breite / 2]
                val mitte = px[(h - (leiste.toInt() / 2)) * breite + 4]
                assertEquals("Blatt bis ganz unten gleichfarbig (${v.dateiTeil})", mitte, unten)
            },
        )
    }
}
