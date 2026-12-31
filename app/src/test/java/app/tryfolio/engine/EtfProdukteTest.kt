package app.tryfolio.engine

import app.tryfolio.engine.EtfProdukte.Art
import app.tryfolio.engine.EtfProdukte.Ausschuettung
import app.tryfolio.engine.EtfProdukte.AusWahl
import app.tryfolio.engine.EtfProdukte.Filter
import app.tryfolio.engine.EtfProdukte.HebelWahl
import app.tryfolio.engine.EtfProdukte.Produkt
import app.tryfolio.engine.EtfProdukte.Sortierung
import app.tryfolio.i18n.EtfProdukteTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// ETF products: leverage from the name, profile at Yahoo, merging, filter and sorting (hand calculation), storage, texts.
class EtfProdukteTest {

    private fun p(s: String, n: String, kosten: Double?, vol: Double?, art: Art = Art.NORMAL, anbieter: String = "", aus: Ausschuettung? = null, index: String? = null) =
        Produkt(s, n, anbieter, vol, kosten, index, true, art, null, ausschuettung = aus)

    private val liste = listOf(
        p("VOO", "Vanguard 500 Index Fund", 0.03, 1_400_000.0, anbieter = "The Vanguard Group", aus = Ausschuettung.AUSSCHUETTEND, index = "S&P 500"),
        p("IVV", "iShares Core S&P 500 ETF", 0.03, 677_000.0, anbieter = "BlackRock Fund Advisors", aus = Ausschuettung.AUSSCHUETTEND, index = "S&P 500"),
        p("SPY", "SPDR S&P 500 ETF Trust", 0.0945, 783_000.0, anbieter = "State Street Investment Management", aus = Ausschuettung.AUSSCHUETTEND, index = "S&P 500"),
        p("TQQQ", "ProShares UltraPro QQQ", 0.84, 30_000.0, Art.GEHEBELT, "ProShares", Ausschuettung.AUSSCHUETTEND, "Nasdaq-100"),
        p("SQQQ", "ProShares UltraPro Short QQQ", 0.95, 2_000.0, Art.INVERS, "ProShares", Ausschuettung.AUSSCHUETTEND, "Nasdaq-100"),
        p("EUNL.DE", "Core MSCI World USD (Acc)", 0.20, null, anbieter = "iShares", aus = Ausschuettung.THESAURIEREND, index = "MSCI World"),
        p("XYZ", "Neuer ETF ohne Angaben", null, null),
    )

    @Test
    fun leverageFactorFromName() {
        assertEquals(3.0, EtfProdukte.factorFromName("Direxion Daily Semiconductor Bull 3X Shares")!!, 0.0)
        assertEquals(2.0, EtfProdukte.factorFromName("ProShares Ultra QQQ")!!, 0.0)
        assertEquals(3.0, EtfProdukte.factorFromName("ProShares UltraPro S&P500")!!, 0.0)
        assertEquals(-2.0, EtfProdukte.factorFromName("ProShares UltraShort S&P500")!!, 0.0)
        assertEquals(-3.0, EtfProdukte.factorFromName("Direxion Daily S&P 500 Bear 3X Shares")!!, 0.0)
        assertEquals(-1.0, EtfProdukte.factorFromName("ProShares Short S&P500")!!, 0.0)
        assertEquals(1.5, EtfProdukte.factorFromName("Fonds 1,5x Index")!!, 0.0)
        // Short-term bonds are not leveraged
        assertNull(EtfProdukte.factorFromName("JPMorgan Ultra-Short Income ETF"))
        assertNull(EtfProdukte.factorFromName("Vanguard Short-Term Bond Index Fund"))
        assertEquals(Art.INVERS, EtfProdukte.kindFromName("ProShares UltraPro Short QQQ"))
        assertEquals(Art.GEHEBELT, EtfProdukte.kindFromName("ProShares Ultra QQQ"))
    }

    @Test
    fun indexFromName() {
        assertEquals("S&P 500", EtfProdukte.indexByName("iShares Core S&P 500 ETF"))
        assertEquals("Nasdaq-100", EtfProdukte.indexByName("Invesco QQQ Trust"))
        assertEquals("MSCI World", EtfProdukte.indexByName("Xtrackers MSCI World UCITS ETF"))
        assertNull(EtfProdukte.indexByName("ARK Innovation ETF"))
    }

    @Test
    fun parseProfileFromYahoo() {
        val json = """{"quoteSummary":{"result":[{"fundProfile":{"family":"State Street Investment Management","categoryName":"Large Blend","legalType":"Exchange Traded Fund",
            "feesExpensesInvestment":{"annualReportExpenseRatio":{"raw":0.000945,"fmt":"0.09%"}}},
            "summaryDetail":{"totalAssets":{"raw":783604776960,"fmt":"783.6B"},"yield":{"raw":0.010299999,"fmt":"1.03%"},"currency":"USD"}}],"error":null}}"""
        val pr = EtfProdukte.parseEtfProfile(json)!!
        assertEquals("State Street Investment Management", pr.familie)
        assertEquals("Large Blend", pr.kategorie)
        // 0.000945 as a fraction is 0.0945 percent, 0.0103 is 1.03 percent
        assertEquals(0.0945, pr.kosten!!, 1e-9)
        assertEquals(1.0299999, pr.rendite!!, 1e-6)
        assertEquals(783_604_776_960.0, pr.volumen!!, 1.0)
        val ergebnis = EtfProdukte.withProfile(p("SPY", "SPDR S&P 500 ETF Trust", null, null), pr)
        assertEquals(783_604.776960, ergebnis.volumenMio!!, 1e-3)
        assertEquals(Ausschuettung.AUSSCHUETTEND, ergebnis.ausschuettung)
        assertNull(EtfProdukte.parseEtfProfile("""{"quoteSummary":{"result":[{}]}}"""))
        assertNull(EtfProdukte.parseEtfProfile("kein json"))
        // Costs above 5 percent are a source error
        assertNull(EtfProdukte.parseEtfProfile("""{"quoteSummary":{"result":[{"fundProfile":{"feesExpensesInvestment":{"annualReportExpenseRatio":{"raw":0.2}}}}]}}""")?.kosten)
    }

    @Test
    fun categoryDeterminesKind() {
        val pr = EtfProdukte.Profil("ProShares", "Trading--Leveraged Equity", null, 0.9, 1e9, "USD", 0.0)
        val e = EtfProdukte.withProfile(p("XX", "Beispiel Fonds 2X", null, null), pr)
        assertEquals(Art.GEHEBELT, e.art)
        // A yield of zero means: no distribution
        assertEquals(Ausschuettung.THESAURIEREND, e.ausschuettung)
        val inv = EtfProdukte.withProfile(p("YY", "Beispiel Short Fonds", null, null), EtfProdukte.Profil(null, "Trading--Inverse Equity", null, null, null, null, null))
        assertEquals(Art.INVERS, inv.art)
    }

    @Test
    fun filterByExpenseRatio() {
        // Costs up to 0.10 percent: VOO 0.03, IVV 0.03, SPY 0.0945. Not EUNL (0.20), TQQQ, SQQQ. XYZ has no figure and drops out.
        val r = EtfProdukte.filterItems(liste, Filter(kostenMax = 0.10))
        assertEquals(listOf("VOO", "IVV", "SPY"), r.map { it.symbol })
        // Exactly on the limit counts
        assertEquals(listOf("VOO", "IVV"), EtfProdukte.filterItems(liste, Filter(kostenMax = 0.03)).map { it.symbol })
    }

    @Test
    fun filterByVolumeLeverageAndDistribution() {
        // At least 500,000 million: VOO, IVV, SPY
        assertEquals(setOf("VOO", "IVV", "SPY"), EtfProdukte.filterItems(liste, Filter(volumenMinMio = 500_000.0)).map { it.symbol }.toSet())
        assertEquals(listOf("TQQQ"), EtfProdukte.filterItems(liste, Filter(hebel = HebelWahl.GEHEBELT)).map { it.symbol })
        assertEquals(listOf("SQQQ"), EtfProdukte.filterItems(liste, Filter(hebel = HebelWahl.INVERS)).map { it.symbol })
        assertEquals(5, EtfProdukte.filterItems(liste, Filter(hebel = HebelWahl.OHNE)).size)
        assertEquals(listOf("EUNL.DE"), EtfProdukte.filterItems(liste, Filter(ausschuettung = AusWahl.THESAURIEREND)).map { it.symbol })
        assertEquals(5, EtfProdukte.filterItems(liste, Filter(ausschuettung = AusWahl.AUSSCHUETTEND)).size)
        // Combination: without leverage, distributing, below 0.05 percent costs: VOO and IVV
        assertEquals(
            setOf("VOO", "IVV"),
            EtfProdukte.filterItems(liste, Filter(kostenMax = 0.05, hebel = HebelWahl.OHNE, ausschuettung = AusWahl.AUSSCHUETTEND)).map { it.symbol }.toSet(),
        )
    }

    @Test
    fun filterByProviderAndSearch() {
        val iShares = EtfProdukte.providerKey("BlackRock Fund Advisors")
        assertEquals("ishares", iShares)
        assertEquals(iShares, EtfProdukte.providerKey("iShares"))
        assertEquals("vanguard", EtfProdukte.providerKey("The Vanguard Group"))
        assertEquals(setOf("IVV", "EUNL.DE"), EtfProdukte.filterItems(liste, Filter(anbieter = setOf("ishares"))).map { it.symbol }.toSet())
        // Search in the index, in the name and in the ticker
        assertEquals(3, EtfProdukte.filterItems(liste, Filter(suche = "s&p 500")).size)
        assertEquals(listOf("TQQQ", "SQQQ").toSet(), EtfProdukte.filterItems(liste, Filter(suche = "nasdaq-100")).map { it.symbol }.toSet())
        assertEquals(listOf("EUNL.DE"), EtfProdukte.filterItems(liste, Filter(suche = "eunl")).map { it.symbol })
        assertTrue(EtfProdukte.providerList(liste).first().first == "ishares" || EtfProdukte.providerList(liste).first().first == "proshares")
    }

    @Test
    fun sortingFrom() {
        // Costs ascending, on a tie (0.03) the larger volume first, unknown costs last
        assertEquals(listOf("VOO", "IVV", "SPY", "EUNL.DE", "TQQQ", "SQQQ", "XYZ"), EtfProdukte.filterItems(liste, Filter(), Sortierung.KOSTEN).map { it.symbol })
        assertEquals(listOf("VOO", "SPY", "IVV"), EtfProdukte.filterItems(liste, Filter(), Sortierung.VOLUMEN).take(3).map { it.symbol })
        assertEquals("XYZ", EtfProdukte.filterItems(liste, Filter(), Sortierung.VOLUMEN).last().symbol)
    }

    @Test
    fun mergeEntries() {
        val sec = listOf(Produkt("SPY", "SPDR S&P 500 ETF Trust", "State Street Global Advisors", 700_000.0, null, "S&P 500", true))
        val kat = EtfProdukte.fromCatalog(listOf(EtfProdukte.KatalogEtf("EUNL.DE", "Core MSCI World USD (Acc)", "iShares", 0.2, "MSCI World", true)))
        val profil = mapOf("SPY" to EtfProdukte.Profil("State Street Investment Management", "Large Blend", null, 0.0945, 7.8e11, "USD", 1.03))
        val z = EtfProdukte.joinTogether(sec, kat, emptyList(), profil)
        assertEquals(2, z.size)
        val spy = z.first { it.symbol == "SPY" }
        assertEquals(0.0945, spy.kosten!!, 1e-12)
        assertEquals(780_000.0, spy.volumenMio!!, 1e-6)
        assertEquals("State Street Investment Management", spy.anbieter)
        assertEquals(Ausschuettung.THESAURIEREND, z.first { it.symbol == "EUNL.DE" }.ausschuettung)
        assertEquals(0.2, z.first { it.symbol == "EUNL.DE" }.kosten!!, 0.0)
    }

    @Test
    fun storeAndReload() {
        val a = EtfProdukte.Gespeichert("SPY", 123L, EtfProdukte.Profil("Fam", "Large Blend", null, 0.0945, 7.8e11, "USD", null))
        val b = EtfProdukte.Gespeichert("QQQ", 456L, EtfProdukte.Profil(null, null, "ETF", null, null, null, 0.5))
        val r = EtfProdukte.loadFrom(EtfProdukte.persist(listOf(a, b)))
        assertEquals(2, r.size)
        assertEquals(0.0945, r[0].profil.kosten!!, 0.0)
        assertEquals("Large Blend", r[0].profil.kategorie)
        assertNull(r[0].profil.rendite)
        assertEquals(456L, r[1].zeit)
        assertEquals(0.5, r[1].profil.rendite!!, 0.0)
        assertTrue(EtfProdukte.loadFrom("kaputt\n\n").isEmpty())
    }

    @Test
    fun parseDataFile() {
        val t = """{"stand":"2026q3","p":[["TQQQ","ProShares UltraPro QQQ","ProShares",30000,1,1],["VOO","VANGUARD 500 INDEX FUND","The Vanguard Group",1400000,1,0],["","x","",0,0,0]]}"""
        val d = EtfProdukte.readFrom(t)!!
        assertEquals(2, d.produkte.size)
        assertEquals(Art.GEHEBELT, d.produkte[0].art)
        assertEquals(3.0, d.produkte[0].faktor!!, 0.0)
        assertEquals("Vanguard 500 Index Fund", d.produkte[1].name)
        assertNull(d.produkte[1].index)
        assertNull(EtfProdukte.readFrom("x"))
    }

    @Test
    fun bundledFileIsReadable() {
        val f = listOf("src/main/assets/${EtfProdukte.DATEI}", "app/src/main/assets/${EtfProdukte.DATEI}", "../app/src/main/assets/${EtfProdukte.DATEI}").map { java.io.File(it) }.first { it.isFile }
        val d = EtfProdukte.readFrom(f.readText())
        assertNotNull(d)
        assertTrue(d!!.produkte.size > 3000)
        assertTrue(d.produkte.any { it.symbol == "VOO" })
        assertTrue(d.produkte.count { it.art != Art.NORMAL } > 100)
    }

    @Test
    fun textsFit() {
        assertEquals(EtfProdukteTexte.keyOf(true), EtfProdukteTexte.keyOf(false))
    }
}
