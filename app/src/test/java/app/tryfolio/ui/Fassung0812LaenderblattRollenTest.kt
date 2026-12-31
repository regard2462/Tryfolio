package app.tryfolio.ui

import app.tryfolio.DauerregelnHilfe
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Country sheet: fast scrolling with expanded sections. Each section is an item of the LazyColumn and leaves the
// composition as soon as it scrolls out of view. What it has loaded or expanded therefore lives in the sheet's storage
// (rememberSheetState), otherwise it is empty when scrolling back, loads anew and grows (height jump, scroll position jumps).
class Fassung0812LaenderblattRollenTest {

    private fun text(rel: String): String = DauerregelnHilfe.sourcesOf().resolve(rel).readText().replace("\r\n", "\n")

    @Test fun sheetProvidesTheStore() {
        val s = text("ui/GlobusReiter.kt")
        assertTrue(s.contains("LocalBlattSpeicher provides blattSpeicher"))
        assertTrue(text("ui/LaenderBausteine.kt").contains("fun <T> rememberSheetState("))
    }

    @Test fun risksKeepDataOnReentry() {
        val s = text("ui/LaenderRisiken.kt")
        assertFalse(s.contains("        d = Daten()\n"))
        assertTrue(s.contains("rememberSheetState(\"risiken.daten\")"))
        assertTrue(s.contains("rememberSheetState(\"risiken.alleKat\")"))
    }

    @Test fun reloadingSectionsKeepTheirState() {
        val erwartet = mapOf(
            "ui/LaenderStrom.kt" to "rememberSheetState(\"strom.preise\")",
            "ui/LaenderStrukturen.kt" to "rememberSheetState(\"strukturen.hinweise\")",
            "ui/LaenderTrend.kt" to "rememberSheetState(\"trend.esi\")",
            "ui/LaenderUnternehmen.kt" to "rememberSheetState(\"firmen.mehr\")",
            "ui/Laender083Zeilen.kt" to "rememberSheetState(\"083.\$gruppe\")",
            "ui/EuropaEnergieAgrarKarte.kt" to "rememberSheetState(\"eea.eurostat\")",
            "ui/KlimaLaenderKarte.kt" to "rememberSheetState(\"klima.daten.",
            "ui/LaenderWaehrung.kt" to "rememberSheetState(\"waehrung.karte\")",
        )
        for ((datei, muster) in erwartet) assertTrue(datei, text(datei).contains(muster))
    }

    @Test fun countryDataReadOnlyOnce() {
        assertTrue(text("AppState.kt").contains("globusLaenderdatenStand"))
    }
}
