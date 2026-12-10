package app.tryfolio.bild

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/*
 * Prueft den Pruefer der Tippziele selbst: Ein echtes zu kleines Ziel (30 dp) wird gemeldet, ein Element, das nur am Rand einer
 * scrollbaren Leiste angeschnitten ist (voll 80 x 48 dp, sichtbar 20 dp), nicht.
 */
class ZielPrueferBildTest : BildTestBasis() {

    @Test
    fun kleinesZielWirdGemeldetAngeschnittenesNicht() {
        pruefen(
            varianten = listOf(Variante(Lang.DE, false, 1.0f)),
            inhalt = {
                Column {
                    Box(Modifier.size(60.dp).graphicsLayer { scaleX = 0.5f; scaleY = 0.5f; transformOrigin = TransformOrigin(0f, 0f) }.background(Color.Gray).semantics { contentDescription = "klein" }.clickable {})
                    Row(Modifier.width(100.dp).horizontalScroll(rememberScrollState())) {
                        Box(Modifier.size(80.dp, 48.dp).background(Color.LightGray).semantics { contentDescription = "links" }.clickable {})
                        Box(Modifier.size(80.dp, 48.dp).background(Color.DarkGray).semantics { contentDescription = "rechts" }.clickable {})
                    }
                }
            },
            pruefung = {
                val e = pruefEingabe()
                val befunde = BarrierefreiPruefer.zielGroessen(e, "ziel", "de")
                assertEquals(befunde.toString(), 1, befunde.size)
                assertTrue(befunde.toString(), befunde[0].contains("klein") && befunde[0].contains("30 x 30"))
            },
        )
    }
}
