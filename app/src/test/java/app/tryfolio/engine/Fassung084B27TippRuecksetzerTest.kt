package app.tryfolio.engine

import app.tryfolio.ui.TippRuecksetzer
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Fassung084B27TippRuecksetzerTest {

    @Test
    fun ruecksetzerMeldetSignalSofortUndBlockiertNicht() = runBlocking {
        withTimeout(2_000L) {
            var erhalten = 0
            val job = launch(start = CoroutineStart.UNDISPATCHED) {
                TippRuecksetzer.signale.first()
                erhalten++
            }
            // Mehrfach ausloesen darf nicht blockieren
            repeat(5) { TippRuecksetzer.ausloesen() }
            job.join()
            assertEquals(1, erhalten)
        }
    }

    @Test
    fun seitenwechselLoestRuecksetzerAus() {
        val basis = listOf(
            File("app/src/main/java/app/tryfolio/ui"),
            File("src/main/java/app/tryfolio/ui"),
            File("../app/src/main/java/app/tryfolio/ui"),
        ).first { it.isDirectory }
        val stapel = File(basis, "Seitenstapel.kt").readText()
        val nav = File(basis, "AppNav.kt").readText()
        val tipp = File(basis, "Tippflaeche.kt").readText()
        assertTrue("Seitenstapel muss TippRuecksetzer.ausloesen() rufen", stapel.contains("TippRuecksetzer.ausloesen()"))
        assertTrue("AppNav muss TippRuecksetzer.ausloesen() rufen", nav.contains("TippRuecksetzer.ausloesen()"))
        assertTrue("TippKnoten muss TippRuecksetzer.signale sammeln", tipp.contains("TippRuecksetzer.signale.collect"))
        assertTrue("TippKnoten muss Sicherheitsfrist besitzen", tipp.contains("TIPP_SICHER_MS"))
    }
}
