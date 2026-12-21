package app.tryfolio.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WertpapierWischTest {
    @Test fun nachUntenAmSeitenanfangGehoertDerSeite() {
        assertTrue(wischGehoertSeite(2f, 40f, oben = true, verbraucht = false))
    }

    @Test fun schraegOderWaagerechtBleibtBeimInhalt() {
        assertFalse(wischGehoertSeite(40f, 40f, oben = true, verbraucht = false))
        assertFalse(wischGehoertSeite(60f, 5f, oben = true, verbraucht = false))
    }

    @Test fun nachObenOderNichtObenOderVerbrauchtSchliesstNie() {
        assertFalse(wischGehoertSeite(0f, -40f, oben = true, verbraucht = false))
        assertFalse(wischGehoertSeite(0f, 40f, oben = false, verbraucht = false))
        assertFalse(wischGehoertSeite(0f, 40f, oben = true, verbraucht = true))
    }

    // Bug before this change: sheetDismiss was attached only to the TopAppBar, swiping on name, price and list never reached it.
    @Test fun wischAmGanzenBlattUndChartGesperrt() {
        val d = listOf("src/main/java/app/tryfolio/ui/InstrumentScreen.kt", "app/src/main/java/app/tryfolio/ui/InstrumentScreen.kt", "../app/src/main/java/app/tryfolio/ui/InstrumentScreen.kt").map { File(it) }.first { it.exists() }
        val q = d.readText().replace("\r\n", "\n")
        val scaffold = q.substringAfter("    Scaffold(\n").substringBefore("topBar = {")
        assertTrue(scaffold.contains("sheetDismiss(dismiss)"))
        val bar = q.substringAfter("TopAppBar(\n").substringBefore("title = {")
        assertFalse(bar.contains("sheetDismiss"))
        assertEquals(1, Regex("\\.sheetDismiss\\(").findAll(q).count())
        assertTrue(q.contains("height(210.dp).wischSperre()"))
    }
}
