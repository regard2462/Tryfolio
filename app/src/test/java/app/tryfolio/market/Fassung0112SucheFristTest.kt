package app.tryfolio.market

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.86: Zusatzsuchen neben Yahoo halten die Suche nicht auf (vorher bis 24 s, wenn Yahoo nach einer Sekunde antwortete)
class Fassung0112SucheFristTest {

    @Test fun fertigeTrefferStehenSofort() = runBlocking {
        val z = async { listOf("MOEX:SBER") }
        z.await()
        assertEquals(listOf("MOEX:SBER"), SucheFrist.abwarten(z, true, 900, externMs = 400, gnadeMs = 100))
    }

    @Test fun langsameZusatzsucheWirdNachDerGnadeAbgebrochen() = runBlocking {
        var abgebrochen = false
        val z = async { try { delay(5_000); listOf("MOEX:SBER") } finally { abgebrochen = true } }
        val t0 = System.currentTimeMillis()
        val r = SucheFrist.abwarten(z, true, 100, externMs = 4_000, gnadeMs = 150)
        val dauer = System.currentTimeMillis() - t0
        assertTrue(r.isEmpty())
        assertTrue("Dauer $dauer", dauer < 1_000)
        z.join()
        assertTrue(abgebrochen)
    }

    @Test fun ohneYahooTrefferWirdBisZurGrenzeGewartet() = runBlocking {
        val z = async { delay(250); listOf("MOEX:GAZP") }
        // Yahoo ohne Treffer: die Zusatzsuche hat bis externMs, die Gnade gilt nicht
        assertEquals(listOf("MOEX:GAZP"), SucheFrist.abwarten(z, false, 0, externMs = 2_000, gnadeMs = 50))
    }

    @Test fun nachAblaufDerGrenzeZaehltNurNochFertiges() = runBlocking {
        val fertig = CompletableDeferred(listOf("MOEX:LKOH"))
        assertEquals(listOf("MOEX:LKOH"), SucheFrist.abwarten(fertig, false, 5_000, externMs = 4_000))
        val offen = CompletableDeferred<List<String>>()
        assertTrue(SucheFrist.abwarten(offen, false, 5_000, externMs = 4_000).isEmpty())
        assertTrue(offen.isCancelled)
    }
}
