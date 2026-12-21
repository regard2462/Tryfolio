package app.tryfolio.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// [0.83] background must not stay blocked by a slow single source after the gate opens;
// loaders run via SeitenMerker.starte with a time limit so that scrolling does not abort the fetch.
class Fassung083HintergrundLadenTest {

    private fun uiDatei(name: String): String {
        val f = listOf(
            File("src/main/java/app/tryfolio/ui/$name"),
            File("app/src/main/java/app/tryfolio/ui/$name"),
            File("../app/src/main/java/app/tryfolio/ui/$name"),
        ).first { it.exists() }
        return f.readText()
    }

    @Test
    fun hintergrundBlockiertNachTorNichtDurchPraefixFreigabe() {
        val text = uiDatei("InstrumentScreen.kt")
        assertTrue(text.contains("if (merker.torOffen(\"hintergrund\"))"))
        assertFalse(
            "Praefix-Freigabe hinter dem Tor sperrt alle Folgeabschnitte bei einer langsamen Quelle",
            text.contains("HintergrundReihenfolge.freigegeben("),
        )
    }

    @Test
    fun hintergrundLaderUeberdauernScrollenMitStarteUndTimeout() {
        for (name in listOf("WertTrends.kt", "HalterKarte.kt", "SecSeiten.kt")) {
            val text = uiDatei(name)
            assertTrue("$name muss merker.starte nutzen", text.contains("merker.starte("))
            assertTrue("$name braucht Zeitgrenze", text.contains("withTimeoutOrNull("))
        }
    }

    @Test
    fun keinRiesenAbstandUnterQuellenBeiOffenemHintergrund() {
        val text = uiDatei("InstrumentScreen.kt")
        assertFalse("Kein 60%-Viewport-Spacer unter dem QuellenAnhang", text.contains("hoehe * 0.6f"))
    }
}
