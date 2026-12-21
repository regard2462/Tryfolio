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

// Faellt eine Quelle der Modelle aus, ist der Stand vorlaeufig: nie als fertig gemerkt, und ein frueherer voller Stand bleibt erhalten
// (Nvidia stand einmal mit elf, einmal mit sechs Modellen da).
class ModelldatenlageTest {
    @After fun ende() { ModellRohSpeicher.leeren(); Historie078Abruf.zuruecksetzen() }

    private val baender = mapOf(Historie078.Art.KGV to Historie078.Spanne(10.0, 30.0, 20.0, 22.0, 100, 0L, 1L, 8.0, 35.0))
    private fun roh(voll: Boolean) = ModellRoh(null, emptyList(), null, null, baender, vollstaendig = voll)

    @Test fun ausfaelleWerdenBenannt() {
        assertTrue(Modelldatenlage.ausgefallen(false, false, false, false, false).isEmpty())
        assertEquals(setOf(Modelldatenlage.Quelle.SEC, Modelldatenlage.Quelle.KURSE), Modelldatenlage.ausgefallen(false, true, false, true, false))
    }

    @Test fun vorlaeufigerStandMitKurzenBaendernGiltNichtAlsVoll() {
        ModellRohSpeicher.merken("NVDA", roh(false), jetzt = 1_000_000L)
        assertFalse(ModellRohSpeicher.liegtVor("NVDA", jetzt = 1_000_000L))
        assertNull(ModellRohSpeicher.holen("NVDA", jetzt = 1_000_000L + 3 * 60_000L))
        assertNull(ModellRohSpeicher.letzterVoller("NVDA", jetzt = 1_000_000L))
    }

    @Test fun letzterVollerStandUeberdauertEinenAusfall() {
        val voll = roh(true)
        ModellRohSpeicher.merken("NVDA", voll, jetzt = 1_000_000L)
        ModellRohSpeicher.merken("NVDA", roh(false), jetzt = 2_000_000L)
        assertTrue(ModellRohSpeicher.letzterVoller("NVDA", jetzt = 2_000_000L) === voll)
        assertNull(ModellRohSpeicher.letzterVoller("NVDA", jetzt = 1_000_000L + 25 * 3_600_000L))
    }

    @Test fun nachladenWartetDiePauseDerSecAb() {
        assertTrue(Modelldatenlage.NACHLADEN_MS.last() > 10 * 60_000L)
        assertEquals(Modelldatenlage.NACHLADEN_MS.sorted(), Modelldatenlage.NACHLADEN_MS.toList())
    }

    // Eine Sperre der SEC loest zehn Minuten Ruhe aus: kein weiterer Abruf, und der Wert gilt als ausgefallen
    @Test fun nachEinerSperreRuhtDieSec() = runBlocking {
        Historie078Abruf.secPauseMs = 0L; Historie078Abruf.secRueckoffMs = 0L
        var anfragen = 0
        Historie078Abruf.secAnfrage = { _, _ -> anfragen++; MarketApi.Antwort(429, null) }
        assertNull(Historie078Abruf.secReihen("AAA", "kennung", emptyList()))
        assertEquals(1, anfragen)
        assertNull(Historie078Abruf.secReihen("BBB", "kennung", emptyList()))
        assertEquals(1, anfragen)
        assertTrue(Historie078Abruf.secAusgefallen("BBB"))
    }
}
