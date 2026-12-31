package app.tryfolio.market

import app.tryfolio.engine.Boersenlinks
import app.tryfolio.engine.MarktSchlagen
import app.tryfolio.i18n.MarktTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// 0.78: LuSE Zambia as direct source (self-written excerpts of the page structure), Azerbaijan link,
// Fama/French in "Markt schlagen" (beat the market). Qatar is not a direct source.
class Fassung078LuseFamaTest {
    private fun headerOf(zahl: String, punkte: String, datum: String = "10/11/2026") =
        "<div>Market Data as of $datum</div><table><tr><th>LASI Current Value</th><th>Change</th><th>% Change</th></tr>" +
            "<tr><td>LASI Current Value $zahl Change $punkte % Change 0</td></tr></table>"

    @Test(timeout = 20_000)
    fun luseDeclineFromMarketReport() {
        val html = "<p>The LuSE All Share Index (LASI) closed at 24,613.67, 0.05% drop from the previous session. Market capitalization stood at K1.</p>" +
            "<div>Market Data as of 10/11/2026</div>"
        val s = BoersenDirekt.luse(html)
        assertNotNull(s)
        assertEquals(-0.05, s!!.prozent, 1e-9)
        assertEquals(24613.67, s.wert!!, 1e-6)
        assertEquals(LocalDate.of(2026, 11, 10), s.datum)
    }

    @Test(timeout = 20_000)
    fun luseRiseAndOtherWordsForDecline() {
        val rauf = BoersenDirekt.luse("<p>The LuSE All Share Index (LASI) closed at 24,700.10, 0.35% gain from the previous session.</p>")!!
        assertEquals(0.35, rauf.prozent, 1e-9)
        assertEquals(24700.10, rauf.wert!!, 1e-6)
        assertNull(rauf.datum)
        for (w in listOf("fall", "decline", "down")) {
            assertEquals(w, -1.2, BoersenDirekt.luse("<p>The LuSE All Share Index (LASI) closed at 24,000.00, 1.2% $w from the previous session.</p>")!!.prozent, 1e-9)
        }
    }

    @Test(timeout = 20_000)
    fun luseFallbackToHeaderWithPoints() {
        val minus = BoersenDirekt.luse(headerOf("24613.67", "-12.68"))!!
        assertEquals(24613.67, minus.wert!!, 1e-6)
        assertEquals((24613.67 / (24613.67 + 12.68) - 1) * 100, minus.prozent, 1e-9)
        assertEquals(LocalDate.of(2026, 11, 10), minus.datum)
        val plus = BoersenDirekt.luse(headerOf("24613.67", "12.68"))!!
        assertTrue(plus.prozent > 0)
    }

    @Test(timeout = 20_000)
    fun luseWithoutMatchOrCheckPageGivesNoValue() {
        assertNull(BoersenDirekt.luse("<html><head><title>Just a moment...</title></head><body>Checking your browser before accessing the site.</body></html>"))
        assertNull(BoersenDirekt.luse(""))
        assertNull(BoersenDirekt.luse("<p>The LuSE All Share Index (LASI) was not published today.</p>"))
    }

    @Test(timeout = 20_000)
    fun luseIsDirectSourceAndSelfFetchStays() {
        val q = BoersenDirekt.QUELLEN.first { it.id == "luse" }
        assertEquals(listOf("ZM"), q.laender)
        assertEquals("https://luse.co.zm/trading/market-data/", q.url)
        assertEquals(500_000, q.max)
        assertEquals("luse", BoersenDirekt.countriesOf()["ZM"]!!.id)
        assertNotNull(IndexSelbst.forItem("ZM"))
        assertNotNull(Boersenlinks.forItem("ZM"))
    }

    @Test(timeout = 20_000)
    fun qatarIsNoDirectSource() {
        assertNull(BoersenDirekt.countriesOf()["QA"])
        assertNull(Boersenlinks.forItem("QA"))
    }

    @Test(timeout = 20_000)
    fun azerbaijanPointsToBfb() {
        val l = Boersenlinks.forItem("AZ")!!
        assertTrue(l.adresse.startsWith("https://www.bfb.az/"))
        assertFalse(l.selbst)
    }

    @Test(timeout = 20_000)
    fun famaFrenchWithDoiInFundModule() {
        val q = MarktSchlagen.FAMA_FRENCH_2010
        assertEquals("https://doi.org/10.1111/j.1540-6261.2010.01598.x", q.url)
        assertEquals(2010, q.jahr)
        assertTrue(q in MarktSchlagen.sourcesOf(MarktSchlagen.Baustein.FONDS))
        assertTrue(q in MarktSchlagen.QUELLEN && q in MarktSchlagen.AUSSAGEQUELLEN)
        for (d in listOf(true, false)) assertTrue(MarktTexte.text(d, "fonds.info").contains("2010"))
        assertEquals(MarktTexte.keyOf(true), MarktTexte.keyOf(false))
    }
}
