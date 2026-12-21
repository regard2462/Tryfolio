package app.tryfolio.ui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import app.tryfolio.DauerregelnHilfe

// [0.86 Rueckkehr] The last open card comes back when the app is opened from the recent apps overview.
class Fassung086RueckkehrTest {

    private val minute = 60_000L
    private val stand = RueckkehrMemo.Stand(1_000_000L, listOf("markets"), setOf("BlasenKarte:rueckblick#1"))

    @After
    fun cleanUp() = RueckkehrMemo.resetState()

    @Test
    fun stateReturnsFromRecentsWithinDeadline() {
        assertTrue(RueckkehrMemo.restoreState(stand, stand.zeit + 5 * minute, ausUebersicht = true, hatGespeichertenZustand = false))
        assertTrue(RueckkehrMemo.restoreState(stand, stand.zeit + 30 * minute, ausUebersicht = true, hatGespeichertenZustand = false))
    }

    @Test
    fun normalStartAfterDeadline() {
        assertFalse(RueckkehrMemo.restoreState(stand, stand.zeit + 30 * minute + 1, ausUebersicht = true, hatGespeichertenZustand = false))
        assertFalse(RueckkehrMemo.restoreState(stand, stand.zeit + 3 * 60 * minute, ausUebersicht = true, hatGespeichertenZustand = false))
    }

    @Test
    fun normalStartFromLauncherIcon() {
        assertFalse(RueckkehrMemo.restoreState(stand, stand.zeit + minute, ausUebersicht = false, hatGespeichertenZustand = false))
    }

    @Test
    fun restoredByAndroidNeedsNoMemo() {
        assertFalse(RueckkehrMemo.restoreState(stand, stand.zeit + minute, ausUebersicht = true, hatGespeichertenZustand = true))
    }

    @Test
    fun widgetStartHasItsOwnTarget() {
        assertFalse(RueckkehrMemo.restoreState(stand, stand.zeit + minute, ausUebersicht = true, hatGespeichertenZustand = false, ausWidget = true))
    }

    @Test
    fun nothingWithoutStateOrWhenEmpty() {
        assertFalse(RueckkehrMemo.restoreState(null, 5L, ausUebersicht = true, hatGespeichertenZustand = false))
        assertFalse(RueckkehrMemo.restoreState(RueckkehrMemo.Stand(5L, emptyList(), emptySet()), 6L, ausUebersicht = true, hatGespeichertenZustand = false))
        // Clock set back: no state from the future
        assertFalse(RueckkehrMemo.restoreState(stand, stand.zeit - 1, ausUebersicht = true, hatGespeichertenZustand = false))
    }

    @Test
    fun memoSurvivesEncodeAndDecode() {
        val z = RueckkehrMemo.decodeText(RueckkehrMemo.encodeText(stand))!!
        assertEquals(stand.zeit, z.zeit)
        assertEquals(stand.routen, z.routen)
        assertEquals(stand.karten, z.karten)
        assertNull(RueckkehrMemo.decodeText(null))
        assertNull(RueckkehrMemo.decodeText("kaputt"))
        assertTrue(RueckkehrMemo.decodeText("5\n\n")!!.emptyOne())
    }

    @Test
    fun cardAndPagesAreTakenOnce() {
        RueckkehrMemo.loadFrom(stand, stand.zeit + minute, ausUebersicht = true, hatGespeichertenZustand = false)
        assertEquals(listOf("markets"), RueckkehrMemo.takePendingRoutes())
        assertTrue(RueckkehrMemo.takePendingRoutes().isEmpty())
        assertTrue(RueckkehrMemo.takePendingCard("BlasenKarte:rueckblick#1"))
        assertFalse(RueckkehrMemo.takePendingCard("BlasenKarte:rueckblick#1"))
        assertFalse(RueckkehrMemo.takePendingCard("Anderes:x#1"))
    }

    @Test
    fun normalStartLoadsNothing() {
        RueckkehrMemo.loadFrom(stand, stand.zeit + minute, ausUebersicht = false, hatGespeichertenZustand = false)
        assertTrue(RueckkehrMemo.takePendingRoutes().isEmpty())
        assertFalse(RueckkehrMemo.takePendingCard("BlasenKarte:rueckblick#1"))
    }

    @Test
    fun pendingCardStaysInMemoUntilOpen() {
        val geschrieben = ArrayList<String>()
        RueckkehrMemo.speicher = { geschrieben += it }
        RueckkehrMemo.loadFrom(stand, stand.zeit + minute, ausUebersicht = true, hatGespeichertenZustand = false)
        // The first report of the stack is still empty: the marker must not lose page and card
        RueckkehrMemo.reportRoutes(emptyList())
        RueckkehrMemo.reportRoutes(listOf("x"))
        RueckkehrMemo.reportRoutes(emptyList())
        val z = RueckkehrMemo.decodeText(geschrieben.last())!!
        assertTrue(z.karten.contains("BlasenKarte:rueckblick#1"))
        assertEquals(listOf("markets"), z.routen)
        // Card opened and closed again: the marker no longer contains it
        assertTrue(RueckkehrMemo.takePendingCard("BlasenKarte:rueckblick#1"))
        RueckkehrMemo.reportCardOpen("BlasenKarte:rueckblick#1", true)
        RueckkehrMemo.reportCardOpen("BlasenKarte:rueckblick#1", false)
        assertFalse(RueckkehrMemo.decodeText(geschrieben.last())!!.karten.contains("BlasenKarte:rueckblick#1"))
    }

    @Test
    fun leavingRestartsTheDeadline() {
        val geschrieben = ArrayList<String>()
        RueckkehrMemo.speicher = { geschrieben += it }
        RueckkehrMemo.reportCardOpen("A:b#1", true)
        RueckkehrMemo.saveOnLeave(777L)
        assertEquals(777L, RueckkehrMemo.decodeText(geschrieben.last())!!.zeit)
    }

    @Test
    fun cardKeepsStateViaRememberSaveable() {
        // No marker in remember: the sheet markers of the pages run via rememberSheetOpen (source code check)
        val ui = File(DauerregelnHilfe.sourcesOf(), "ui")
        val q = File(ui, "BlasenKarte.kt").readText()
        assertTrue(q.contains("var rueckblick by rememberSheetOpen("))
        val w = File(ui, "WarnRueckblickScreen.kt").readText()
        assertTrue("Warnzeichen-Karte merkt ihren Zustand", w.contains("var offen by rememberSheetOpen("))
        val r = File(ui, "Rueckkehr.kt").readText()
        assertTrue(r.contains("rememberSaveable { mutableStateOf(false) }"))
    }

    @Test
    fun appNavAndActivityWireTheMemo() {
        val n = File(File(DauerregelnHilfe.sourcesOf(), "ui"), "AppNav.kt").readText()
        assertTrue("Sperre haelt die Karte zurueck", n.contains("RueckkehrMemo.frei = !gesperrt"))
        assertTrue("Stapel baut Seiten wieder auf", n.contains("RueckkehrMemo.takePendingRoutes()"))
        assertTrue("Stapel meldet Seiten", n.contains("RueckkehrMemo.reportRoutes(it)"))
    }
}
