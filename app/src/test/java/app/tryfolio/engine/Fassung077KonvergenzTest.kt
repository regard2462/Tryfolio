package app.tryfolio.engine

import app.tryfolio.market.Gesamt13f
import app.tryfolio.market.HausDaten
import app.tryfolio.market.Politik
import app.tryfolio.market.SecInsider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// [0.77] Convergence: stocks where at least two of three groups are buying in the same window.
class Fassung077KonvergenzTest {

    private fun fileOf(name: String): String =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText()

    private fun ms(tag: String) = LocalDate.parse(tag).toEpochDay() * 86_400_000L

    private fun purchaseOf(k: String, person: String, tag: String, wert: Double = 50_000.0, kauf: Boolean = true) =
        SecInsider.Geschaeft(a = "$k-$person-$tag-$kauf", k = k, e = "$k Inc.", p = person, kauf = kauf, d = tag, f = tag, wert = wert)

    private fun congressOf(symbol: String, person: String, gemeldet: String, kauf: Boolean = true) =
        KongressAuswertung.Handel(person, person, 'H', symbol, kauf, ms(gemeldet) - 20 * 86_400_000L, ms(gemeldet), 15_000.0)

    // Excerpt from assets/copytrading/gesamt13f.json (quarter up to 30.06.2026), cut to one largest holder each:
    // A with 136 net buyers and inflow, AAL with 8, ABT with outflow
    private val g13 = Gesamt13f.readFrom(
        """{"stichtag":"2026-06-30","vorher":"2026-03-31","bis":"2026-08-31","melder":8827,"melderVorher":8839,"gruppe":8696,"aktien":{
        "A":{"h":1129,"hv":1075,"neu":132,"weg":78,"auf":421,"ab":339,"w":32950943882,"s":261625548,"sg":257453611,"sv":253074391,"f":581691796,"t":[["BlackRock, Inc.",25599001,3400315271,-1.2]],"n":"Agilent Technologies"},
        "AAL":{"h":577,"hv":570,"neu":88,"weg":84,"auf":177,"ab":173,"w":9152032116,"s":517915832,"sg":517306788,"sv":443493447,"f":1333807069,"t":[["Primecap Management Co/ca/",70732954,1278144480,44.4]],"n":"American Airlines Group Inc Com"},
        "ABT":{"h":2968,"hv":3115,"neu":148,"weg":277,"auf":972,"ab":1305,"w":120969294118,"s":1381230014,"sg":1348360557,"sv":1369298548,"f":-1899913309,"t":[["BlackRock, Inc.",152563476,13843609746,4.7]],"n":"Abbott Laboratories"}}}""",
    )!!

    private val fenster = Konvergenz.windowOf(LocalDate.parse("2026-09-30"))

    private val insider = listOf(
        purchaseOf("A", "Smith J", "2026-07-10"), purchaseOf("A", "Lee K", "2026-08-01"), purchaseOf("A", "Chen M", "2026-09-15"), purchaseOf("A", "Chen M", "2026-09-16"),
        purchaseOf("AAL", "Parker D", "2026-09-01"),
        purchaseOf("XYZ", "A1", "2026-07-05"), purchaseOf("XYZ", "A2", "2026-07-20"), purchaseOf("XYZ", "A3", "2026-08-20"), purchaseOf("XYZ", "A4", "2026-09-29"),
        purchaseOf("ABT", "Ford R", "2026-08-02"), purchaseOf("ABT", "Ford R", "2026-08-03"),
        // before the window, and sales do not count
        purchaseOf("OLD", "Z1", "2026-05-01"), purchaseOf("SELL", "S1", "2026-08-01", kauf = false),
    )

    private val handel = listOf(
        congressOf("AAL", "k:Pelosi", "2026-08-10"), congressOf("AAL", "k:Smith", "2026-09-02"), congressOf("AAL", "k:Smith", "2026-09-03"),
        congressOf("XYZ", "k:Jones", "2026-09-20"),
        congressOf("OLD", "k:Jones", "2026-05-02"), congressOf("SELL", "k:Jones", "2026-08-05", kauf = false),
        // reported after the window
        congressOf("A", "k:Late", "2026-10-15"),
    )

    @Test(timeout = 20_000)
    fun windowCountsNinetyDaysToEnd() {
        assertEquals("2026-07-02", fenster.ab)
        assertEquals("2026-09-30", fenster.bis)
    }

    @Test(timeout = 20_000)
    fun groupsCountDistinctPersonsInWindow() {
        val i = Konvergenz.insiderBuyers(insider, fenster.ab, fenster.bis)
        assertEquals(3, i.getValue("A").first)
        assertEquals(4, i.getValue("XYZ").first)
        assertEquals("XYZ Inc.", i.getValue("XYZ").second)
        assertNull(i["OLD"])
        assertNull(i["SELL"])
        val k = Konvergenz.congressBuyers(handel, fenster.abMs, fenster.bisMs)
        assertEquals(2, k.getValue("AAL"))
        assertEquals(1, k.getValue("XYZ"))
        assertNull(k["OLD"])
        assertNull(k["SELL"])
        assertNull(k["A"])
        val f = Konvergenz.fundBuyers(g13)
        assertEquals(setOf("A", "AAL"), f.keys)
        assertEquals(136, f.getValue("A").netto)
    }

    @Test(timeout = 20_000)
    fun listTakesTwoOfThreeAndRanksThreeOfThreeFirst() {
        val l = Konvergenz.listOfItems(
            Konvergenz.insiderBuyers(insider, fenster.ab, fenster.bis), Konvergenz.congressBuyers(handel, fenster.abMs, fenster.bisMs), Konvergenz.fundBuyers(g13),
        )
        assertEquals(listOf("AAL", "XYZ", "A"), l.map { it.symbol })
        val aal = l.first()
        assertEquals(3, aal.gruppen)
        assertEquals(1, aal.insider)
        assertEquals(2, aal.kongress)
        assertEquals(8, aal.fonds)
        // Name from the filings, otherwise from the 13F overview
        assertEquals("AAL Inc.", aal.name)
        // ABT: insiders only, funds are net sellers; no entry
        assertTrue(l.none { it.symbol == "ABT" })
    }

    @Test(timeout = 20_000)
    fun oneStockOnListForSecurityPage() {
        val z = Konvergenz.referencesFor("AAL", insider, 2, g13.werte["AAL"], fenster)
        assertNotNull(z)
        assertEquals(3, z!!.gruppen)
        // insiders only: not on the list
        assertNull(Konvergenz.referencesFor("ABT", insider, 0, g13.werte["ABT"], fenster))
        // Insiders and funds without Congress
        assertEquals(2, Konvergenz.referencesFor("A", insider, 0, g13.werte["A"], fenster)!!.gruppen)
    }

    @Test(timeout = 20_000)
    fun shareClassesAreMerged() {
        assertEquals("BRK-B", Konvergenz.tickerOf("BRK.B"))
        assertEquals("BRK-B", Konvergenz.tickerOf(" brk/b "))
        assertEquals("AAPL", Konvergenz.tickerOf("AAPL"))
    }
}
