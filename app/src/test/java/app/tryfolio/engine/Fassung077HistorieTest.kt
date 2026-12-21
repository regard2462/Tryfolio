package app.tryfolio.engine

import app.tryfolio.engine.InsiderSeltenheit.Art
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.market.SecInsider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.77] Rare buys against the condensed buy history from 2016 (tools/sec/historie.py).
class Fassung077HistorieTest {

    private val beginn = "2025-05-12"
    private val ende = "2026-09-30"

    // Excerpt in the format of the file: [number of buys, record chain newest first, weekly chain newest first]
    private val text = """{"stand":"2025-03-31","von":"2016-01-01","bis":"2025-03-31","quelle":"SEC","firmen":{
        "ALT":[3,[[20210301,200000],[20190611,900000]],[]],
        "NUR":[0,[],[]],
        "WOC":[5,[[20230102,100000]],[[20190305,4],[20170301,5]]],
        "GRO":[2,[[20240101,400000],[20230101,500000]],[]],
        "ZUL":[1,[[20250301,600000]],[]]}}"""

    private fun h() = InsiderHistorie.readFrom(text)!!

    private fun g(k: String, person: String, tag: String, wert: Double, kauf: Boolean = true) =
        SecInsider.Geschaeft(a = "$k-$person-$tag", k = k, e = "$k Inc.", p = person, kauf = kauf, d = tag, f = tag, wert = wert)

    @Test(timeout = 20_000)
    fun readsTheFile() {
        val x = h()
        assertEquals("2016-01-01", x.von)
        assertEquals(2016, x.jahr)
        assertEquals(5, x.firmen.size)
        val a = x.firmen.getValue("ALT")
        assertEquals(3, a.n)
        assertEquals(900_000.0, a.groesster, 0.0)
        assertEquals(java.time.LocalDate.of(2021, 3, 1).toEpochDay(), a.letzter!!.tag)
        assertEquals(java.time.LocalDate.of(2019, 6, 11).toEpochDay(), a.lastWithAmount(300_000.0)!!.tag)
        assertNull(a.lastWithAmount(1_000_000.0))
        assertEquals(java.time.LocalDate.of(2017, 3, 1).toEpochDay(), x.firmen.getValue("WOC").lastWeekWith(5)!!.tag)
        assertNull(InsiderHistorie.readFrom("kaputt"))
        assertNull(InsiderHistorie.readFrom("""{"firmen":{}}"""))
    }

    @Test(timeout = 20_000)
    fun firstBuyInYears() {
        val l = listOf(g("ALT", "A", "2026-09-20", 700_000.0))
        val f = InsiderSeltenheit.findingsForCompany(l, ende, beginn, historie = h()).single { it.art == Art.ERSTER }
        assertEquals("2021-03-01", f.seit)
        assertEquals(false, f.seitBeginn)
        assertEquals(5, f.monate / 12)
        // without history the previous statement: every earlier filing is missing, so none
        assertTrue(InsiderSeltenheit.findingsForCompany(l, ende, beginn).isEmpty())
    }

    @Test(timeout = 20_000)
    fun firstBuySinceStartOfHistory() {
        val l = listOf(g("NUR", "A", "2026-09-20", 700_000.0))
        val f = InsiderSeltenheit.findingsForCompany(l, ende, beginn, historie = h()).single()
        assertTrue(f.seitBeginn)
        assertEquals(2016, f.seitJahr)
        assertEquals("2016-01-01", f.seit)
        assertEquals("Erster Kauf seit 2016", De.skStatement(f.art.ordinal, f.monate, f.seitBeginn, f.zahl, "0,0", f.seitJahr))
        assertEquals("First buy since 2016", En.skStatement(f.art.ordinal, f.monate, f.seitBeginn, f.zahl, "0.0", f.seitJahr))
    }

    @Test(timeout = 20_000)
    fun recentBuyInHistoryGivesNoStatement() {
        // last buy 1 March 2025, new buy in December 2025: less than 365 days apart
        assertTrue(InsiderSeltenheit.findingsForCompany(listOf(g("ZUL", "A", "2025-12-01", 700_000.0)), "2025-12-15", beginn, historie = h()).isEmpty())
    }

    @Test(timeout = 20_000)
    fun largestBuySinceStartOnlyAgainstHistory() {
        val l = listOf(g("GRO", "A", "2026-09-20", 1_700_000.0))
        // 3.4 times the record of the history (500,000): largest buy since 2016
        val f = InsiderSeltenheit.findingsForCompany(l, ende, beginn, historie = h()).single { it.art == Art.GROESSTER }
        assertTrue(f.seitBeginn)
        assertEquals(2016, f.seitJahr)
        assertEquals(3.4, f.faktor, 1e-9)
        assertEquals("Größter Kauf, 3,4× der bisherige Rekord", De.skStatement(1, f.monate, true, 0, "3,4", 2016))
        // merely double the history record is not enough, even if it exceeds the own data
        assertTrue(InsiderSeltenheit.findingsForCompany(listOf(g("GRO", "A", "2026-09-20", 1_000_000.0)), ende, beginn, historie = h()).none { it.art == Art.GROESSTER })
        // without history the earlier buys are missing as comparison
        assertTrue(InsiderSeltenheit.findingsForCompany(l, ende, beginn).none { it.art == Art.GROESSTER })
    }

    @Test(timeout = 20_000)
    fun weekWithHistory() {
        val l = listOf(g("WOC", "A", "2026-09-22", 400_000.0), g("WOC", "B", "2026-09-24", 400_000.0), g("WOC", "C", "2026-09-28", 400_000.0))
        val f = InsiderSeltenheit.findingsForCompany(l, ende, beginn, historie = h()).single { it.art == Art.WOCHE }
        assertEquals(3, f.zahl)
        // last week with at least three buyers: 5 March 2019
        assertEquals("2019-03-05", f.seit)
        assertEquals(false, f.seitBeginn)
        assertTrue(f.monate >= 24)
    }

    @Test(timeout = 20_000)
    fun withoutEntryPreviousApplies() {
        val l = listOf(g("XYZ", "A", "2025-06-02", 50_000.0), g("XYZ", "B", "2026-09-15", 800_000.0))
        val a = InsiderSeltenheit.findingsForCompany(l, ende, beginn)
        val b = InsiderSeltenheit.findingsForCompany(l, ende, beginn, historie = h())
        assertEquals(a.map { it.art to it.luecke }, b.map { it.art to it.luecke })
        assertNotNull(b.firstOrNull())
        assertEquals(0, b.first().seitJahr)
    }

    @Test(timeout = 20_000)
    fun textsWithYears() {
        assertEquals("Erster Kauf seit 5 Jahren", De.skStatement(2, 62, false, 0, "0", 0))
        assertEquals("Erster Kauf seit 14 Monaten", De.skStatement(2, 14, false, 0, "0", 0))
        assertEquals("First buy in 5 years", En.skStatement(2, 62, false, 0, "0", 0))
        assertEquals("Erster Kauf in 15 Monaten", De.skStatement(2, 15, true, 0, "0", 0))
        assertEquals("3 Käufer in einer Woche, 6 J. Pause", De.skStatement(0, 75, false, 3, "0", 0))
    }
}
