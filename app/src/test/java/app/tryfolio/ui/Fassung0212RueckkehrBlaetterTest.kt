package app.tryfolio.ui

import app.tryfolio.DauerregelnHilfe
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Rueckkehr (Regel: nach dem Schliessen steht wieder da, wo man herkam). Blaetter, aus denen ein weiteres Blatt oder eine
// Seite geoeffnet wird, schliessen sich dabei nicht ohne Wiederkehr. Das Verhalten pruefen die Bildtests (WiederkehrBlattBildTest);
// hier steht, dass die frueheren Muster nicht zurueckkehren.
class Fassung0212RueckkehrBlaetterTest {

    private fun text(rel: String): String = DauerregelnHilfe.quellen().resolve(rel).readText().replace("\r\n", "\n")

    @Test fun werkzeugBlattBleibtUnterDerKaufmaske() {
        val s = text("ui/InstrumentScreen.kt")
        assertFalse(s.contains("tool = null; sheet = Side.BUY"))
        assertTrue(s.contains("sheet = Side.BUY })"))
    }

    @Test fun sammelBlattBleibtUnterDemArtikel() {
        val s = text("ui/NewsScreen.kt")
        assertFalse(s.contains("sammlung = null; offen = it"))
        assertTrue(s.contains("onWahl = { offen = it }"))
    }

    @Test fun quellenBlattBleibtUnterDemFeedEditor() {
        val s = text("ui/NewsScreen.kt")
        assertFalse(s.contains("quellenBlatt = false; feedEditor"))
    }

    @Test fun laenderBlattDerStandorteWartetUnterDerSeite() {
        val s = text("ui/StandorteKarte.kt")
        assertFalse(s.contains("land = null; onDismiss(); onOpen(s)"))
        assertTrue(s.contains("WiederkehrBlatt(\"standorte-globus\")"))
    }

    @Test fun kantenBlattDerVerflechtungenWartetUnterDerSeite() {
        for (d in listOf("ui/VerflechtungenKarte.kt", "ui/VerflechtungenScreen.kt")) {
            val s = text(d)
            assertFalse(d, s.contains("gewaehlt = null; oeffne(n)"))
            assertFalse(d, s.contains("gewaehlt = null; n.symbol"))
            assertTrue(d, s.contains("WiederkehrBlatt(\"netz-kante\")"))
        }
    }

    @Test fun quartalsBlattNutztSchonDieWiederkehr() {
        val s = text("ui/QuartalsUeberblick.kt")
        assertTrue(s.contains("w.verlassen(); onOpen(s)"))
    }

    @Test fun laenderBlattDerStandorteBehaeltRollstandUndLaedtDieIndizes() {
        val s = text("ui/StandorteKarte.kt")
        assertTrue(s.contains("saver = LazyListState.Saver"))
        // Ohne diesen Abruf zeigt die Zeile des Leitindex nur einen Strich
        assertTrue(s.contains("state.globusIndizes()"))
    }
}
