package app.tryfolio.engine

import app.tryfolio.engine.InsiderSeltenheit.Art
import app.tryfolio.market.SecInsider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// [0.77] Rare insider purchases: each recent purchase against the purchases of the same company in the available data.
class Fassung077SeltenTest {

    private val beginn = "2025-04-01"
    private val ende = "2026-09-30"

    private fun purchaseOf(k: String, person: String, tag: String, wert: Double) =
        SecInsider.Geschaeft(a = "$k-$person-$tag", k = k, e = "$k Inc.", p = person, kauf = true, d = tag, f = tag, wert = wert)

    // Excerpt from a stored state, shortened
    private val auszug = """{"stand":"2026-09-30","geschaefte":[
        {"a":"0001628280-26-064003","k":"AFCG","e":"Advanced Flower Capital Inc.","c":"1822523","p":"Tannenbaum Leonard M","r":"A","kauf":true,"d":"2026-09-30","f":"2026-09-30","n":95397.0,"wert":344047.49,"nach":7109614.0,"preis":3.6065},
        {"a":"0001493152-26-045053","k":"ANIX","e":"Anixa Biosciences Inc","c":"715446","p":"Catelani Michael","r":"S","t":"President, COO, & CFO","kauf":true,"d":"2026-09-30","f":"2026-09-30","n":5500.0,"wert":15620.0,"nach":50000.0,"preis":2.84}]}"""

    private fun saleOf(k: String, person: String, tag: String) =
        SecInsider.Geschaeft(a = "$k-$person-$tag-v", k = k, e = "$k Inc.", p = person, kauf = false, d = tag, f = tag, wert = 80_000.0)

    @Test(timeout = 20_000)
    fun firstBuyNamesPreviousBuy() {
        val l = listOf(purchaseOf("XYZ", "A", "2025-06-02", 50_000.0), purchaseOf("XYZ", "B", "2026-09-15", 800_000.0))
        val e = InsiderSeltenheit.findingsForCompany(l, ende, beginn).single { it.art == Art.ERSTER }
        assertEquals("2025-06-02", e.seit)
        assertFalse(e.seitBeginn)
        assertEquals(800_000.0, e.betrag, 0.0)
        assertEquals(470, e.luecke)
        assertEquals(15, e.monate)
    }

    @Test(timeout = 20_000)
    fun firstBuyNeedsEarlierFilingsOfCompany() {
        // without any earlier filing only the coverage is missing
        assertTrue(InsiderSeltenheit.findingsForCompany(listOf(purchaseOf("NEU", "A", "2026-09-20", 900_000.0)), ende, beginn).isEmpty())
        // with an earlier sale the start of the data applies, the gap counts from there
        val g = InsiderSeltenheit.findingsForCompany(listOf(saleOf("NEU", "B", "2025-08-01"), purchaseOf("NEU", "A", "2026-09-20", 900_000.0)), ende, beginn).single()
        assertTrue(g.seitBeginn)
        assertEquals(LocalDate.parse("2026-09-20").toEpochDay() - LocalDate.parse(beginn).toEpochDay(), g.luecke.toLong())
    }

    @Test(timeout = 20_000)
    fun largestBuyOnlyWithThreefoldMargin() {
        val l = listOf(
            purchaseOf("GRO", "A", "2025-05-05", 300_000.0), purchaseOf("GRO", "B", "2025-12-01", 400_000.0), purchaseOf("GRO", "C", "2026-07-01", 100_000.0),
            purchaseOf("GRO", "D", "2026-09-10", 1_300_000.0),
        )
        val g = InsiderSeltenheit.findingsForCompany(l, ende, beginn).single { it.art == Art.GROESSTER }
        assertEquals(1_300_000.0, g.betrag, 0.0)
        assertEquals(3.25, g.faktor, 1e-9)
        // only twice as much is not enough
        val zwei = l.dropLast(1) + purchaseOf("GRO", "D", "2026-09-10", 800_000.0)
        assertTrue(InsiderSeltenheit.findingsForCompany(zwei, ende, beginn).none { it.art == Art.GROESSTER })
    }

    @Test(timeout = 20_000)
    fun buyersInOneWeekNeedThree() {
        val l = listOf(
            purchaseOf("WOC", "A", "2025-10-01", 400_000.0), purchaseOf("WOC", "B", "2025-10-03", 400_000.0),
            purchaseOf("WOC", "C", "2026-09-22", 400_000.0), purchaseOf("WOC", "D", "2026-09-24", 400_000.0), purchaseOf("WOC", "E", "2026-09-28", 400_000.0),
        )
        val w = InsiderSeltenheit.findingsForCompany(l, ende, beginn).single { it.art == Art.WOCHE }
        assertEquals(3, w.zahl)
        assertTrue(w.seitBeginn)
        assertEquals("2026-09-28", w.tag)
        // two buyers are not enough
        assertTrue(InsiderSeltenheit.findingsForCompany(l.dropLast(1), ende, beginn).none { it.art == Art.WOCHE })
        // same number already in February: less than 365 days apart, no statement
        val mit = l + listOf(purchaseOf("WOC", "F", "2026-02-02", 400_000.0), purchaseOf("WOC", "G", "2026-02-03", 400_000.0), purchaseOf("WOC", "H", "2026-02-04", 400_000.0))
        assertTrue(InsiderSeltenheit.findingsForCompany(mit, ende, beginn).none { it.art == Art.WOCHE })
    }

    @Test(timeout = 20_000)
    fun smallAndOldBuysDoNotCount() {
        val frueher = saleOf("KLE", "B", "2025-06-01")
        assertTrue(InsiderSeltenheit.findingsForCompany(listOf(frueher, purchaseOf("KLE", "A", "2026-09-20", 99_000.0)), ende, beginn).isEmpty())
        assertTrue(InsiderSeltenheit.findingsForCompany(listOf(saleOf("ALT", "B", "2025-06-01"), purchaseOf("ALT", "A", "2026-08-01", 900_000.0)), ende, beginn).isEmpty())
        assertTrue(InsiderSeltenheit.findingsForCompany(listOf(saleOf("VER", "A", "2026-09-20")), ende, beginn).isEmpty())
        val l = listOf(purchaseOf("OFT", "A", "2026-03-20", 800_000.0), purchaseOf("OFT", "B", "2026-09-20", 800_000.0))
        assertTrue(InsiderSeltenheit.findingsForCompany(l, ende, beginn).none { it.art == Art.ERSTER })
    }

    @Test(timeout = 20_000)
    fun listSortedByRarityWithOneStatementPerCompany() {
        val l = listOf(
            purchaseOf("AAA", "A", "2025-06-02", 600_000.0), purchaseOf("AAA", "B", "2026-09-15", 900_000.0),
            saleOf("BBB", "A", "2025-05-01"), purchaseOf("BBB", "A", "2026-09-20", 700_000.0),
            purchaseOf("CCC", "A", "2025-09-10", 600_000.0), purchaseOf("CCC", "B", "2026-09-20", 700_000.0),
        )
        val liste = InsiderSeltenheit.bestPerCompany(InsiderSeltenheit.rarityFindings(l, ende, beginn))
        assertEquals(listOf("BBB", "AAA", "CCC"), liste.map { it.symbol })
        assertEquals(liste.map { it.luecke }, liste.map { it.luecke }.sortedDescending())
    }

    @Test(timeout = 20_000)
    fun fundsAreNoCompanies() {
        // real names from the holdings
        val fonds = listOf(
            "BPRE" to "Bluerock Private Real Estate Fund", "PMPEX" to "Primark Meketa Private Equity Investments Fund",
            "TPYTX" to "TCW Private Asset Income Fund", "GDV" to "Gabelli Dividend & Income Trust", "BFZ" to "Blackrock California Municipal Income Trust",
            "ACP" to "abrdn Income Credit Strategies Fund", "CCLFX" to "Cliffwater Corporate Lending Fund", "NFRX" to "2023 ETF Series Trust",
            "RMT" to "Royce Micro-Cap Trust, Inc.", "USO" to "United States Oil Fund, LP",
        )
        for ((k, n) in fonds) assertTrue("$k $n", InsiderSeltenheit.isFund(k, n))
        val firmen = listOf(
            "ARCC" to "Ares Capital Corp", "BXSL" to "Blackstone Secured Lending Fund", "BBDC" to "Barings BDC, Inc.", "GBDC" to "GOLUB CAPITAL BDC, Inc.",
            "HR" to "Healthcare Realty Trust Inc", "ARR" to "Arbor Realty Trust Inc", "NTRS" to "Northern Trust Corp", "UHT" to "Universal Health Realty Income Trust",
            "GME" to "GameStop Corp.", "PINE" to "Alpine Income Property Trust, Inc.", "PBT" to "Permian Basin Royalty Trust", "AAPL" to "Apple Inc.",
        )
        for ((k, n) in firmen) assertFalse("$k $n", InsiderSeltenheit.isFund(k, n))
        // a fund purchase produces no statement
        val f = SecInsider.Geschaeft(a = "f", k = "BPRE", e = "Bluerock Private Real Estate Fund", p = "A", kauf = true, d = "2026-09-20", f = "2026-09-20", wert = 9_000_000.0)
        assertTrue(InsiderSeltenheit.findingsForCompany(listOf(f, saleOf("BPRE", "B", "2025-06-01")), ende, beginn).isEmpty())
    }

    @Test(timeout = 20_000)
    fun readsExtractFromState() {
        val d = SecInsider.readFrom(auszug)
        assertNotNull(d)
        assertEquals(2, d!!.geschaefte.size)
        assertEquals("2026-09-30", InsiderSeltenheit.startOf(d.geschaefte))
    }
}
