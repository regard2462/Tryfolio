package app.tryfolio.ui

import app.tryfolio.DauerregelnHilfe
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Return (rule: after closing you are back where you came from). Sheets from which a further sheet or a
// page is opened do not close without coming back. The behaviour is checked by the image tests (WiederkehrBlattBildTest);
// here it is stated that the earlier patterns do not return.
class Fassung0212RueckkehrBlaetterTest {

    private fun text(rel: String): String = DauerregelnHilfe.sourcesOf().resolve(rel).readText().replace("\r\n", "\n")

    @Test fun toolSheetStaysUnderBuyDialog() {
        val s = text("ui/InstrumentScreen.kt")
        assertFalse(s.contains("tool = null; sheet = Side.BUY"))
        assertTrue(s.contains("sheet = Side.BUY })"))
    }

    @Test fun collectionSheetStaysUnderArticle() {
        val s = text("ui/NewsScreen.kt")
        assertFalse(s.contains("sammlung = null; offen = it"))
        assertTrue(s.contains("onWahl = { offen = it }"))
    }

    @Test fun sourcesSheetStaysUnderFeedEditor() {
        val s = text("ui/NewsScreen.kt")
        assertFalse(s.contains("quellenBlatt = false; feedEditor"))
    }

    @Test fun locationCountriesSheetWaitsUnderPage() {
        val s = text("ui/StandorteKarte.kt")
        assertFalse(s.contains("land = null; onDismiss(); onOpen(s)"))
        assertTrue(s.contains("ReturnableSheet(\"standorte-globus\")"))
    }

    @Test fun interconnectionEdgesSheetWaitsUnderPage() {
        for (d in listOf("ui/VerflechtungenKarte.kt", "ui/VerflechtungenScreen.kt")) {
            val s = text(d)
            assertFalse(d, s.contains("gewaehlt = null; oeffne(n)"))
            assertFalse(d, s.contains("gewaehlt = null; n.symbol"))
            assertTrue(d, s.contains("ReturnableSheet(\"netz-kante\")"))
        }
    }

    @Test fun quarterSheetAlreadyUsesTheReturn() {
        val s = text("ui/QuartalsUeberblick.kt")
        assertTrue(s.contains("w.leave(); onOpen(s)"))
    }

    @Test fun locationCountriesSheetKeepsScrollAndLoadsIndices() {
        val s = text("ui/StandorteKarte.kt")
        assertTrue(s.contains("saver = LazyListState.Saver"))
        // Without this fetch the row of the leading index only shows a dash
        assertTrue(s.contains("state.globeIndices()"))
    }
}
