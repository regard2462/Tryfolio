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
    fun resetSignalsImmediatelyAndDoesNotBlock() = runBlocking {
        withTimeout(2_000L) {
            var erhalten = 0
            val job = launch(start = CoroutineStart.UNDISPATCHED) {
                TippRuecksetzer.signale.first()
                erhalten++
            }
            // triggering multiple times must not block
            repeat(5) { TippRuecksetzer.trigger() }
            job.join()
            assertEquals(1, erhalten)
        }
    }

    @Test
    fun pageChangeTriggersReset() {
        val basis = listOf(
            File("app/src/main/java/app/tryfolio/ui"),
            File("src/main/java/app/tryfolio/ui"),
            File("../app/src/main/java/app/tryfolio/ui"),
        ).first { it.isDirectory }
        val stapel = File(basis, "Seitenstapel.kt").readText()
        val nav = File(basis, "AppNav.kt").readText()
        val tipp = File(basis, "Tippflaeche.kt").readText()
        assertTrue("Seitenstapel muss TippRuecksetzer.trigger() rufen", stapel.contains("TippRuecksetzer.trigger()"))
        assertTrue("AppNav muss TippRuecksetzer.trigger() rufen", nav.contains("TippRuecksetzer.trigger()"))
        assertTrue("TippKnoten muss TippRuecksetzer.signale sammeln", tipp.contains("TippRuecksetzer.signale.collect"))
        assertTrue("TippKnoten muss Sicherheitsfrist besitzen", tipp.contains("TIPP_SICHER_MS"))
    }
}
