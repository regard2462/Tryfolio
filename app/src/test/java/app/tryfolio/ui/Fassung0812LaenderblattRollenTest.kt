package app.tryfolio.ui

import app.tryfolio.DauerregelnHilfe
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Country sheet: fast scrolling with expanded sections. Each section is an item of the LazyColumn and leaves the
// composition as soon as it scrolls out of view. What it has loaded or expanded therefore lives in the sheet's storage
// (rememberBlatt), otherwise it is empty when scrolling back, loads anew and grows (height jump, scroll position jumps).
class Fassung0812LaenderblattRollenTest {

    private fun text(rel: String): String = DauerregelnHilfe.quellen().resolve(rel).readText().replace("\r\n", "\n")

    @Test fun blattStelltDenSpeicherBereit() {
        val s = text("ui/GlobusReiter.kt")
        assertTrue(s.contains("LocalBlattSpeicher provides blattSpeicher"))
        assertTrue(text("ui/LaenderBausteine.kt").contains("fun <T> rememberBlatt("))
    }

    @Test fun risikenLeertSeineDatenNichtBeimWiedereintritt() {
        val s = text("ui/LaenderRisiken.kt")
        assertFalse(s.contains("        d = Daten()\n"))
        assertTrue(s.contains("rememberBlatt(\"risiken.daten\")"))
        assertTrue(s.contains("rememberBlatt(\"risiken.alleKat\")"))
    }

    @Test fun nachladendeAbschnitteHaltenIhrenStand() {
        val erwartet = mapOf(
            "ui/LaenderStrom.kt" to "rememberBlatt(\"strom.preise\")",
            "ui/LaenderStrukturen.kt" to "rememberBlatt(\"strukturen.hinweise\")",
            "ui/LaenderTrend.kt" to "rememberBlatt(\"trend.esi\")",
            "ui/LaenderUnternehmen.kt" to "rememberBlatt(\"firmen.mehr\")",
            "ui/Laender083Zeilen.kt" to "rememberBlatt(\"083.\$gruppe\")",
            "ui/EuropaEnergieAgrarKarte.kt" to "rememberBlatt(\"eea.eurostat\")",
            "ui/KlimaLaenderKarte.kt" to "rememberBlatt(\"klima.daten.",
            "ui/LaenderWaehrung.kt" to "rememberBlatt(\"waehrung.karte\")",
        )
        for ((datei, muster) in erwartet) assertTrue(datei, text(datei).contains(muster))
    }

    @Test fun landesdatenWerdenNurEinmalGelesen() {
        assertTrue(text("AppState.kt").contains("globusLaenderdatenStand"))
    }
}
