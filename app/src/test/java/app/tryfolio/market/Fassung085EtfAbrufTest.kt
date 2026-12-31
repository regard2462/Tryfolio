package app.tryfolio.market

import app.tryfolio.engine.EtfRueckwaerts
import app.tryfolio.engine.ImportEtf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

// Reverse search "In which ETFs": holdings are fetched at runtime (with pause, cache in the app folder,
// once per week, abort on 403 and 429). No bundled holdings or price files in assets and daten/.
class Fassung085EtfAbrufTest {

    private val etfs = listOf("A.DE" to "Anbieter Eins", "B.DE" to "Anbieter Zwei")
    private val tag = 86_400_000L
    private val t0 = 20_000L * tag
    private lateinit var ordner: File

    @Before fun createNew() {
        EtfRueckwaertsAbruf.resetState()
        ordner = Files.createTempDirectory("etfabruf").toFile()
        EtfRueckwaertsAbruf.startUp(ordner)
    }

    @After fun cleanUp() {
        EtfRueckwaertsAbruf.resetState()
        ordner.deleteRecursively()
    }

    private fun answerFor(code: Int, vararg p: Pair<String, Double>) = MarketApi.EtfTop(code, p.toList())

    private fun runSync(
        jetzt: Long = t0, erlaubt: Boolean = true, liste: List<Pair<String, String>> = etfs,
        abruf: suspend (String) -> MarketApi.EtfTop,
    ): Int = runBlocking { EtfRueckwaertsAbruf.loadFrom(abruf, liste, { erlaubt }, pause = 0, jetzt = { jetzt }) }

    @Test fun pauseAndRenewalAreFixed() {
        assertEquals(2_000L, EtfRueckwaertsAbruf.PAUSE_MS)
        assertEquals(7L, EtfRueckwaertsAbruf.ERNEUERUNG_TAGE)
    }

    @Test fun loadingBuildsReverseSearchAndSavesInAppFolder() {
        val aufrufe = ArrayList<String>()
        val n = runSync { s ->
            aufrufe += s
            if (s == "A.DE") answerFor(200, "AAPL" to 5.0, "MSFT" to 4.0) else answerFor(200, "AAPL" to 9.5)
        }
        assertEquals(2, n)
        assertEquals(listOf("A.DE", "B.DE"), aufrufe)
        val d = EtfRueckwaertsAbruf.daten()!!
        val t = EtfRueckwaerts.findHits(d, "AAPL")
        assertEquals(listOf("B.DE", "A.DE"), t.map { it.etf })
        assertEquals(9.5, t.first().gewicht, 1e-9)
        assertEquals("Anbieter Zwei", t.first().name)
        assertTrue(File(ordner, EtfRueckwaertsAbruf.DATEI).exists())
        // After a restart the stored state is there, without fetch
        EtfRueckwaertsAbruf.resetState()
        assertNull(EtfRueckwaertsAbruf.daten())
        EtfRueckwaertsAbruf.startUp(ordner)
        assertEquals(2, EtfRueckwaerts.findHits(EtfRueckwaertsAbruf.daten()!!, "AAPL").size)
        assertEquals(0, runSync { error("kein Abruf noetig") })
    }

    @Test fun noFetchAndNoFileWithYahooOff() {
        val n = runSync(erlaubt = false) { error("Yahoo ist aus") }
        assertEquals(0, n)
        assertNull(EtfRueckwaertsAbruf.daten())
        assertFalse(File(ordner, EtfRueckwaertsAbruf.DATEI).exists())
    }

    @Test fun runAbortsOnBlockedOrTooManyRequests() {
        for (code in listOf(403, 429)) {
            EtfRueckwaertsAbruf.resetState()
            EtfRueckwaertsAbruf.startUp(Files.createTempDirectory("etfsperre").toFile())
            val aufrufe = ArrayList<String>()
            val n = runSync(liste = listOf("A.DE" to "Eins", "B.DE" to "Zwei", "C.DE" to "Drei")) { s ->
                aufrufe += s
                if (s == "A.DE") answerFor(200, "AAPL" to 1.0) else answerFor(code)
            }
            assertEquals(1, n)
            assertEquals("Abbruch nach der Sperre ($code)", listOf("A.DE", "B.DE"), aufrufe)
            assertTrue(EtfRueckwaertsAbruf.zustand.value.gesperrt)
            assertFalse(EtfRueckwaertsAbruf.zustand.value.laeuft)
        }
    }

    @Test fun noFetchForADayAfterBlockEvenAfterRestart() {
        var zaehler = 0
        assertEquals(0, runSync { zaehler++; answerFor(429) })
        assertEquals(1, zaehler)
        assertTrue(EtfRueckwaertsAbruf.zustand.value.gesperrt)
        assertEquals(0, runSync(t0 + 3_600_000L) { zaehler++; answerFor(200, "AAPL" to 1.0) })
        assertEquals(1, zaehler)
        // The block survives a restart
        EtfRueckwaertsAbruf.resetState()
        EtfRueckwaertsAbruf.startUp(ordner)
        assertEquals(0, runSync(t0 + 3_600_000L) { zaehler++; answerFor(200, "AAPL" to 1.0) })
        assertEquals(1, zaehler)
        // After one day it runs again
        assertEquals(2, runSync(t0 + blockMillis()) { zaehler++; answerFor(200, "AAPL" to 1.0) })
    }

    private fun blockMillis() = EtfRueckwaertsAbruf.SPERRE_MS + 1

    @Test fun abortsAfterThreeAttemptsWithoutResponse() {
        val aufrufe = ArrayList<String>()
        val n = runSync(liste = (1..6).map { "E$it.DE" to "ETF $it" }) { s -> aufrufe += s; answerFor(0) }
        assertEquals(0, n)
        assertEquals(3, aufrufe.size)
    }

    @Test fun eachEtfFetchedAtMostOncePerWeek() {
        var zaehler = 0
        val abruf: suspend (String) -> MarketApi.EtfTop = { zaehler++; answerFor(200, "AAPL" to 1.0) }
        assertEquals(2, runSync(t0, abruf = abruf))
        assertEquals(0, runSync(t0 + 1 * tag, abruf = abruf))
        assertEquals(0, runSync(t0 + 6 * tag, abruf = abruf))
        assertEquals(2, zaehler)
        assertEquals(2, runSync(t0 + 7 * tag, abruf = abruf))
        assertEquals(4, zaehler)
        // Partly outdated: only the older ETF
        EtfRueckwaertsAbruf.resetState()
        EtfRueckwaertsAbruf.startUp(Files.createTempDirectory("etfwoche").toFile())
        zaehler = 0
        assertEquals(1, runSync(t0, liste = listOf("A.DE" to "Eins"), abruf = abruf))
        assertEquals(1, runSync(t0 + 3 * tag, abruf = abruf))
        assertEquals(2, zaehler)
    }

    @Test fun etfWithoutPositionsIsNotedAndNotAskedAgainSoon() {
        var zaehler = 0
        // 200 without holdings and 404 are final answers
        val abruf: suspend (String) -> MarketApi.EtfTop = { s -> zaehler++; when (s) { "A.DE" -> answerFor(404); "C.DE" -> answerFor(200); else -> answerFor(200, "AAPL" to 2.0) } }
        val drei = etfs + ("C.DE" to "Anbieter Drei")
        assertEquals(3, runSync(liste = drei, abruf = abruf))
        assertEquals(0, runSync(t0 + tag, liste = drei, abruf = abruf))
        assertEquals(3, zaehler)
        // Server errors are not final: again on the next run
        var fehler = 0
        assertEquals(0, runSync(t0 + 30 * tag, liste = listOf("Z.DE" to "Zwei")) { fehler++; answerFor(503) })
        assertEquals(0, runSync(t0 + 30 * tag, liste = listOf("Z.DE" to "Zwei")) { fehler++; answerFor(503) })
        assertEquals(2, fehler)
        val d = EtfRueckwaertsAbruf.daten()!!
        assertEquals(listOf("B.DE"), EtfRueckwaerts.findHits(d, "AAPL").map { it.etf })
    }

    @Test fun stateCountsLoadedEtfs() {
        val gesehen = ArrayList<Int>()
        runSync { gesehen += EtfRueckwaertsAbruf.zustand.value.fertig; answerFor(200, "AAPL" to 1.0) }
        assertEquals(listOf(0, 1), gesehen)
        val z = EtfRueckwaertsAbruf.zustand.value
        assertEquals(2, z.fertig)
        assertEquals(2, z.gesamt)
        assertFalse(z.laeuft)
    }

    @Test fun ownCsvHoldingsFeedSameMap() {
        val basis = EtfRueckwaerts.aus(listOf(EtfRueckwaerts.Bestand("A.DE", "Anbieter Eins", listOf("AAPL" to 5.0))), "2026-11-28")
        val eigen = ImportEtf.Bestand("X.DE", "Eigener ETF", "Anbieter", "2026-11-01", listOf(ImportEtf.Position("AAPL", "Apple", "", 7.5)), 0)
        val d = EtfRueckwaerts.joinTogether(basis, listOf(eigen))!!
        val t = EtfRueckwaerts.findHits(d, "AAPL")
        assertEquals(listOf("X.DE", "A.DE"), t.map { it.etf })
        assertTrue(t.first().eigen)
        assertNotNull(EtfRueckwaerts.joinTogether(null, listOf(eigen)))
    }

    // ------------------------------------------------------------ Runtime fetch without shipped holdings or price files

    @Test fun noPricesInReviewTop20() {
        for (p in listOf("src/main/assets/indikatoren/finder_top20.json", "../daten/indikatoren/finder_top20.json", "daten/indikatoren/finder_top20.json")) {
            val f = File(p)
            if (!f.exists()) continue
            val text = f.readText(Charsets.UTF_8)
            val d = app.tryfolio.engine.FinderTop20.readFrom(text)!!
            assertTrue(p, d.kopf.werte.isEmpty())
            assertTrue(p, d.kopf.vergleichEnde.isEmpty())
            assertTrue(p, d.stichtage.all { it.ik.isEmpty() && it.ks == null && it.km == null && it.qs.isEmpty() && it.qm.isEmpty() })
            assertFalse(
                p,
                text.contains("\"werte\"") || text.contains("\"vergleichEnde\"") || text.contains("\"ik\"") ||
                    text.contains("\"ks\"") || text.contains("\"km\"") || text.contains("\"qs\"") || text.contains("\"qm\""),
            )
            // Returns, differences and portfolio series stay
            assertTrue(d.stichtage.size > 100)
            assertTrue(d.stichtage.all { it.r.isNotEmpty() && it.qp.isNotEmpty() })
        }
        assertTrue(File("src/main/assets/indikatoren/finder_top20.json").exists() || File("../app/src/main/assets/indikatoren/finder_top20.json").exists())
    }
}
