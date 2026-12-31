package app.tryfolio.engine

import app.tryfolio.market.Historie078Abruf
import app.tryfolio.market.MarketApi
import app.tryfolio.ui.ModellRoh
import app.tryfolio.ui.ModellRohSpeicher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// If a source of the models fails, the state is provisional: never remembered as finished, and an earlier full state is kept
// (Nvidia once appeared with eleven, once with six models).
class ModelldatenlageTest {
    @After fun endOf() { ModellRohSpeicher.clearAll(); Historie078Abruf.resetState() }

    private val baender = mapOf(Historie078.Art.KGV to Historie078.Spanne(10.0, 30.0, 20.0, 22.0, 100, 0L, 1L, 8.0, 35.0))
    private fun rawForm(voll: Boolean) = ModellRoh(null, emptyList(), null, null, baender, vollstaendig = voll)

    @Test fun outagesAreNamed() {
        assertTrue(Modelldatenlage.failedSources(false, false, false, false, false).isEmpty())
        assertEquals(setOf(Modelldatenlage.Quelle.SEC, Modelldatenlage.Quelle.KURSE), Modelldatenlage.failedSources(false, true, false, true, false))
    }

    @Test fun preliminaryStateWithShortBandsIsNotComplete() {
        ModellRohSpeicher.rememberIt("NVDA", rawForm(false), jetzt = 1_000_000L)
        assertFalse(ModellRohSpeicher.hasModelData("NVDA", jetzt = 1_000_000L))
        assertNull(ModellRohSpeicher.fetchOrGet("NVDA", jetzt = 1_000_000L + 3 * 60_000L))
        assertNull(ModellRohSpeicher.lastCompleteModelData("NVDA", jetzt = 1_000_000L))
    }

    @Test fun lastCompleteStateSurvivesAnOutage() {
        val voll = rawForm(true)
        ModellRohSpeicher.rememberIt("NVDA", voll, jetzt = 1_000_000L)
        ModellRohSpeicher.rememberIt("NVDA", rawForm(false), jetzt = 2_000_000L)
        assertTrue(ModellRohSpeicher.lastCompleteModelData("NVDA", jetzt = 2_000_000L) === voll)
        assertNull(ModellRohSpeicher.lastCompleteModelData("NVDA", jetzt = 1_000_000L + 25 * 3_600_000L))
    }

    @Test fun reloadWaitsOutSecPause() {
        assertTrue(Modelldatenlage.NACHLADEN_MS.last() > 10 * 60_000L)
        assertEquals(Modelldatenlage.NACHLADEN_MS.sorted(), Modelldatenlage.NACHLADEN_MS.toList())
    }

    // A block by the SEC triggers ten minutes of silence: no further fetch, and the security counts as failed
    @Test fun secRestsAfterABlock() = runBlocking {
        Historie078Abruf.secPauseMs = 0L; Historie078Abruf.secRueckoffMs = 0L
        var anfragen = 0
        Historie078Abruf.secAnfrage = { _, _ -> anfragen++; MarketApi.Antwort(429, null) }
        assertNull(Historie078Abruf.secSeries("AAA", "kennung", emptyList()))
        assertEquals(1, anfragen)
        assertNull(Historie078Abruf.secSeries("BBB", "kennung", emptyList()))
        assertEquals(1, anfragen)
        assertTrue(Historie078Abruf.hasSecFailed("BBB"))
    }
}
