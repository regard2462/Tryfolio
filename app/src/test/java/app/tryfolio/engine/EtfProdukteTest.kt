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

// ETF-Produkte: Hebel aus dem Namen, Profil bei Yahoo, Zusammenfuehren, Filter und Sortierung (Handrechnung), Ablage, Texte.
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
    fun faktorAusDemNamen() {
        assertEquals(3.0, EtfProdukte.faktorAusName("Direxion Daily Semiconductor Bull 3X Shares")!!, 0.0)
        assertEquals(2.0, EtfProdukte.faktorAusName("ProShares Ultra QQQ")!!, 0.0)
        assertEquals(3.0, EtfProdukte.faktorAusName("ProShares UltraPro S&P500")!!, 0.0)
        assertEquals(-2.0, EtfProdukte.faktorAusName("ProShares UltraShort S&P500")!!, 0.0)
        assertEquals(-3.0, EtfProdukte.faktorAusName("Direxion Daily S&P 500 Bear 3X Shares")!!, 0.0)
        assertEquals(-1.0, EtfProdukte.faktorAusName("ProShares Short S&P500")!!, 0.0)
        assertEquals(1.5, EtfProdukte.faktorAusName("Fonds 1,5x Index")!!, 0.0)
        // Kurzlaufende Anleihen sind nicht gehebelt
        assertNull(EtfProdukte.faktorAusName("JPMorgan Ultra-Short Income ETF"))
        assertNull(EtfProdukte.faktorAusName("Vanguard Short-Term Bond Index Fund"))
        assertEquals(Art.INVERS, EtfProdukte.artAusName("ProShares UltraPro Short QQQ"))
        assertEquals(Art.GEHEBELT, EtfProdukte.artAusName("ProShares Ultra QQQ"))
    }

    @Test
    fun indexAusDemNamen() {
        assertEquals("S&P 500", EtfProdukte.indexAusName("iShares Core S&P 500 ETF"))
        assertEquals("Nasdaq-100", EtfProdukte.indexAusName("Invesco QQQ Trust"))
        assertEquals("MSCI World", EtfProdukte.indexAusName("Xtrackers MSCI World UCITS ETF"))
        assertNull(EtfProdukte.indexAusName("ARK Innovation ETF"))
    }

    @Test
    fun profilVonYahooLesen() {
        val json = """{"quoteSummary":{"result":[{"fundProfile":{"family":"State Street Investment Management","categoryName":"Large Blend","legalType":"Exchange Traded Fund",
            "feesExpensesInvestment":{"annualReportExpenseRatio":{"raw":0.000945,"fmt":"0.09%"}}},
            "summaryDetail":{"totalAssets":{"raw":783604776960,"fmt":"783.6B"},"yield":{"raw":0.010299999,"fmt":"1.03%"},"currency":"USD"}}],"error":null}}"""
        val pr = EtfProdukte.profilLesen(json)!!
        assertEquals("State Street Investment Management", pr.familie)
        assertEquals("Large Blend", pr.kategorie)
        // 0,000945 als Anteil sind 0,0945 Prozent, 0,0103 sind 1,03 Prozent
        assertEquals(0.0945, pr.kosten!!, 1e-9)
        assertEquals(1.0299999, pr.rendite!!, 1e-6)
        assertEquals(783_604_776_960.0, pr.volumen!!, 1.0)
        val ergebnis = EtfProdukte.mitProfil(p("SPY", "SPDR S&P 500 ETF Trust", null, null), pr)
        assertEquals(783_604.776960, ergebnis.volumenMio!!, 1e-3)
        assertEquals(Ausschuettung.AUSSCHUETTEND, ergebnis.ausschuettung)
        assertNull(EtfProdukte.profilLesen("""{"quoteSummary":{"result":[{}]}}"""))
        assertNull(EtfProdukte.profilLesen("kein json"))
        // Kosten ueber 5 Prozent sind ein Fehler der Quelle
        assertNull(EtfProdukte.profilLesen("""{"quoteSummary":{"result":[{"fundProfile":{"feesExpensesInvestment":{"annualReportExpenseRatio":{"raw":0.2}}}}]}}""")?.kosten)
    }

    @Test
    fun kategorieBestimmtDieArt() {
        val pr = EtfProdukte.Profil("ProShares", "Trading--Leveraged Equity", null, 0.9, 1e9, "USD", 0.0)
        val e = EtfProdukte.mitProfil(p("XX", "Beispiel Fonds 2X", null, null), pr)
        assertEquals(Art.GEHEBELT, e.art)
        // Rendite null heisst: keine Ausschuettung
        assertEquals(Ausschuettung.THESAURIEREND, e.ausschuettung)
        val inv = EtfProdukte.mitProfil(p("YY", "Beispiel Short Fonds", null, null), EtfProdukte.Profil(null, "Trading--Inverse Equity", null, null, null, null, null))
        assertEquals(Art.INVERS, inv.art)
    }

    @Test
    fun filterNachKostenquote() {
        // Kosten bis 0,10 Prozent: VOO 0,03, IVV 0,03, SPY 0,0945. Nicht EUNL (0,20), TQQQ, SQQQ. XYZ hat keine Angabe und faellt heraus.
        val r = EtfProdukte.filtern(liste, Filter(kostenMax = 0.10))
        assertEquals(listOf("VOO", "IVV", "SPY"), r.map { it.symbol })
        // Genau auf der Grenze zaehlt mit
        assertEquals(listOf("VOO", "IVV"), EtfProdukte.filtern(liste, Filter(kostenMax = 0.03)).map { it.symbol })
    }

    @Test
    fun filterNachVolumenHebelUndAusschuettung() {
        // Mindestens 500.000 Mio: VOO, IVV, SPY
        assertEquals(setOf("VOO", "IVV", "SPY"), EtfProdukte.filtern(liste, Filter(volumenMinMio = 500_000.0)).map { it.symbol }.toSet())
        assertEquals(listOf("TQQQ"), EtfProdukte.filtern(liste, Filter(hebel = HebelWahl.GEHEBELT)).map { it.symbol })
        assertEquals(listOf("SQQQ"), EtfProdukte.filtern(liste, Filter(hebel = HebelWahl.INVERS)).map { it.symbol })
        assertEquals(5, EtfProdukte.filtern(liste, Filter(hebel = HebelWahl.OHNE)).size)
        assertEquals(listOf("EUNL.DE"), EtfProdukte.filtern(liste, Filter(ausschuettung = AusWahl.THESAURIEREND)).map { it.symbol })
        assertEquals(5, EtfProdukte.filtern(liste, Filter(ausschuettung = AusWahl.AUSSCHUETTEND)).size)
        // Kombination: ohne Hebel, ausschuettend, unter 0,05 Prozent Kosten: VOO und IVV
        assertEquals(
            setOf("VOO", "IVV"),
            EtfProdukte.filtern(liste, Filter(kostenMax = 0.05, hebel = HebelWahl.OHNE, ausschuettung = AusWahl.AUSSCHUETTEND)).map { it.symbol }.toSet(),
        )
    }

    @Test
    fun filterNachAnbieterUndSuche() {
        val iShares = EtfProdukte.anbieterSchluessel("BlackRock Fund Advisors")
        assertEquals("ishares", iShares)
        assertEquals(iShares, EtfProdukte.anbieterSchluessel("iShares"))
        assertEquals("vanguard", EtfProdukte.anbieterSchluessel("The Vanguard Group"))
        assertEquals(setOf("IVV", "EUNL.DE"), EtfProdukte.filtern(liste, Filter(anbieter = setOf("ishares"))).map { it.symbol }.toSet())
        // Suche im Index, im Namen und im Kuerzel
        assertEquals(3, EtfProdukte.filtern(liste, Filter(suche = "s&p 500")).size)
        assertEquals(listOf("TQQQ", "SQQQ").toSet(), EtfProdukte.filtern(liste, Filter(suche = "nasdaq-100")).map { it.symbol }.toSet())
        assertEquals(listOf("EUNL.DE"), EtfProdukte.filtern(liste, Filter(suche = "eunl")).map { it.symbol })
        assertTrue(EtfProdukte.anbieterListe(liste).first().first == "ishares" || EtfProdukte.anbieterListe(liste).first().first == "proshares")
    }

    @Test
    fun sortierung() {
        // Kosten aufsteigend, bei Gleichstand (0,03) das groessere Volumen zuerst, unbekannte Kosten zuletzt
        assertEquals(listOf("VOO", "IVV", "SPY", "EUNL.DE", "TQQQ", "SQQQ", "XYZ"), EtfProdukte.filtern(liste, Filter(), Sortierung.KOSTEN).map { it.symbol })
        assertEquals(listOf("VOO", "SPY", "IVV"), EtfProdukte.filtern(liste, Filter(), Sortierung.VOLUMEN).take(3).map { it.symbol })
        assertEquals("XYZ", EtfProdukte.filtern(liste, Filter(), Sortierung.VOLUMEN).last().symbol)
    }

    @Test
    fun zusammenfuehren() {
        val sec = listOf(Produkt("SPY", "SPDR S&P 500 ETF Trust", "State Street Global Advisors", 700_000.0, null, "S&P 500", true))
        val kat = EtfProdukte.ausKatalog(listOf(EtfProdukte.KatalogEtf("EUNL.DE", "Core MSCI World USD (Acc)", "iShares", 0.2, "MSCI World", true)))
        val profil = mapOf("SPY" to EtfProdukte.Profil("State Street Investment Management", "Large Blend", null, 0.0945, 7.8e11, "USD", 1.03))
        val z = EtfProdukte.zusammen(sec, kat, emptyList(), profil)
        assertEquals(2, z.size)
        val spy = z.first { it.symbol == "SPY" }
        assertEquals(0.0945, spy.kosten!!, 1e-12)
        assertEquals(780_000.0, spy.volumenMio!!, 1e-6)
        assertEquals("State Street Investment Management", spy.anbieter)
        assertEquals(Ausschuettung.THESAURIEREND, z.first { it.symbol == "EUNL.DE" }.ausschuettung)
        assertEquals(0.2, z.first { it.symbol == "EUNL.DE" }.kosten!!, 0.0)
    }

    @Test
    fun ablageHinUndZurueck() {
        val a = EtfProdukte.Gespeichert("SPY", 123L, EtfProdukte.Profil("Fam", "Large Blend", null, 0.0945, 7.8e11, "USD", null))
        val b = EtfProdukte.Gespeichert("QQQ", 456L, EtfProdukte.Profil(null, null, "ETF", null, null, null, 0.5))
        val r = EtfProdukte.laden(EtfProdukte.speichern(listOf(a, b)))
        assertEquals(2, r.size)
        assertEquals(0.0945, r[0].profil.kosten!!, 0.0)
        assertEquals("Large Blend", r[0].profil.kategorie)
        assertNull(r[0].profil.rendite)
        assertEquals(456L, r[1].zeit)
        assertEquals(0.5, r[1].profil.rendite!!, 0.0)
        assertTrue(EtfProdukte.laden("kaputt\n\n").isEmpty())
    }

    @Test
    fun dateiLesen() {
        val t = """{"stand":"2026q3","p":[["TQQQ","ProShares UltraPro QQQ","ProShares",30000,1,1],["VOO","VANGUARD 500 INDEX FUND","The Vanguard Group",1400000,1,0],["","x","",0,0,0]]}"""
        val d = EtfProdukte.lesen(t)!!
        assertEquals(2, d.produkte.size)
        assertEquals(Art.GEHEBELT, d.produkte[0].art)
        assertEquals(3.0, d.produkte[0].faktor!!, 0.0)
        assertEquals("Vanguard 500 Index Fund", d.produkte[1].name)
        assertNull(d.produkte[1].index)
        assertNull(EtfProdukte.lesen("x"))
    }

    @Test
    fun mitgelieferteDateiIstLesbar() {
        val f = listOf("src/main/assets/${EtfProdukte.DATEI}", "app/src/main/assets/${EtfProdukte.DATEI}", "../app/src/main/assets/${EtfProdukte.DATEI}").map { java.io.File(it) }.first { it.isFile }
        val d = EtfProdukte.lesen(f.readText())
        assertNotNull(d)
        assertTrue(d!!.produkte.size > 3000)
        assertTrue(d.produkte.any { it.symbol == "VOO" })
        assertTrue(d.produkte.count { it.art != Art.NORMAL } > 100)
    }

    @Test
    fun textePassen() {
        assertEquals(EtfProdukteTexte.schluessel(true), EtfProdukteTexte.schluessel(false))
    }
}
