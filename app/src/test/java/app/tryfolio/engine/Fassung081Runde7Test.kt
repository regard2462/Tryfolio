package app.tryfolio.engine

import app.tryfolio.i18n.Runde7Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// round 7: holdings of small US ETFs from the N-PORT filing (search via the name, short names, share classes), reference price after market close,
// remembered comparison in the chart, suggestion "Meintest du" (did you mean).
class Fassung081Runde7Test {

    // excerpt of the filing of a small fund with series in a shared trust (values from a real response, shortened); the fund list
    // of the SEC does not carry its ticker, the search via the name finds the filing.
    private val copj = """<?xml version="1.0" encoding="UTF-8"?><edgarSubmission xmlns="http://www.sec.gov/edgar/nport">
      <headerData><filerInfo><seriesClassInfo><seriesId>S000078981</seriesId><classId>C000239801</classId></seriesClassInfo></filerInfo></headerData>
      <formData><genInfo><regName>SPROTT FUNDS TRUST</regName><seriesName>Sprott Junior Copper Miners ETF</seriesName><seriesId>S000078981</seriesId>
      <repPdEnd>2026-12-31</repPdEnd><repPdDate>2026-06-30</repPdDate></genInfo>
      <invstOrSecs>
      <invstOrSec><name>Faraday Copper Corp</name><lei>X</lei><title>Faraday Copper Corp.</title><cusip>307357103</cusip>
        <identifiers><isin value="CA3073571034"/></identifiers><balance>1</balance><units>NS</units>
        <currencyConditional curCd="CAD" exchangeRt="1.37"/><valUSD>7500000.0</valUSD><pctVal>4.984180110084</pctVal>
        <payoffProfile>Long</payoffProfile><assetCat>EC</assetCat><issuerCat>CORP</issuerCat><invCountry>CA</invCountry></invstOrSec>
      <invstOrSec><name>Atalaya Mining Copper Sa</name><title>Atalaya Mining Copper SA</title><cusip>N/A</cusip>
        <identifiers><isin value="CY0106002112"/></identifiers><balance>1</balance><units>NS</units>
        <currencyConditional curCd="GBP" exchangeRt="0.76"/><valUSD>7300000.0</valUSD><pctVal>4.830202528362</pctVal>
        <payoffProfile>Long</payoffProfile><assetCat>EC</assetCat><issuerCat>CORP</issuerCat><invCountry>CY</invCountry></invstOrSec>
      <invstOrSec><name>Ivanhoe Electric Inc / Us</name><title>Ivanhoe Electric, Inc. / US</title><cusip>46578C108</cusip>
        <identifiers><isin value="US46578C1080"/></identifiers><balance>1</balance><units>NS</units>
        <currencyConditional curCd="USD" exchangeRt="1"/><valUSD>5600000.0</valUSD><pctVal>3.755441870466</pctVal>
        <payoffProfile>Long</payoffProfile><assetCat>EC</assetCat><issuerCat>CORP</issuerCat><invCountry>US</invCountry></invstOrSec>
      <invstOrSec><name>Kgl Resources Ltd/australia</name><title>KGL Resources, Ltd.</title><cusip>Q5275H259</cusip>
        <identifiers><isin value="AU0000476541"/></identifiers><balance>1</balance><units>NC</units>
        <currencyConditional curCd="AUD" exchangeRt="1.5"/><valUSD>100.0</valUSD><pctVal>0.000110737245</pctVal>
        <payoffProfile>Long</payoffProfile><assetCat>DE</assetCat></invstOrSec>
      <invstOrSec><name>N/A</name><title>SECURITIES LENDING - GENERAL</title><cusip>N/A</cusip><balance>1</balance><units>NS</units>
        <valUSD>0.0</valUSD><pctVal>0.0</pctVal><payoffProfile>Long</payoffProfile><assetCat>STIV</assetCat></invstOrSec>
      </invstOrSecs></formData></edgarSubmission>"""

    @Test fun meldungEinesKleinenFondsWirdGelesen() {
        val e = NportBestand.lesen(copj)
        assertNotNull(e)
        assertEquals("Sprott Junior Copper Miners ETF", e!!.fonds)
        assertEquals("S000078981", e.serie)
        // repPdDate is the report date, repPdEnd the end of the fiscal year
        assertEquals("2026-06-30", e.stand)
        assertEquals(5, e.positionen.size)
        assertEquals("CA3073571034", e.positionen[0].isin)
        assertEquals("N/A", e.positionen[1].cusip)
        // only stocks with positive weight get a tile, derivative and money market do not
        assertEquals(listOf("Faraday Copper Corp", "Atalaya Mining Copper Sa", "Ivanhoe Electric Inc / Us"), NportBestand.aktien(e).map { it.name })
    }

    @Test fun volltextsucheFindetDieNeuesteMeldungDerSerie() {
        val antwort = """{"hits":{"total":{"value":4},"hits":[
          {"_id":"0001049169-25-000953:primary_doc.xml","_source":{"ciks":["0001728683"],"adsh":"0001049169-25-000953","file_date":"2025-11-28","period_ending":"2025-09-30"}},
          {"_id":"0001049169-26-001631:fp0099265-1_nportex.htm","_source":{"ciks":["0001728683"],"adsh":"0001049169-26-001631","file_date":"2026-06-02","period_ending":"2026-03-31"}},
          {"_id":"0001049169-26-001965:primary_doc.xml","_source":{"ciks":["0001728683"],"adsh":"0001049169-26-001965","file_date":"2026-08-20","period_ending":"2026-06-30"}},
          {"_id":"0001049169-26-001612:primary_doc.xml","_source":{"ciks":["0001728683"],"adsh":"0001049169-26-001612","file_date":"2026-06-01","period_ending":"2026-03-31"}}]}}"""
        val f = NportBestand.fundstellen(antwort)
        // exhibits (nportex.htm) do not count, the latest submission is first
        assertEquals(listOf("0001049169-26-001965", "0001049169-26-001612", "0001049169-25-000953"), f.map { it.nummer })
        assertEquals("1728683", f[0].cik)
        assertEquals("https://www.sec.gov/Archives/edgar/data/1728683/000104916926001965/primary_doc.xml", NportBestand.dokumentAdresse(f[0].cik, f[0].nummer))
        assertTrue(NportBestand.fundstellen("kein JSON").isEmpty())
        assertTrue(NportBestand.fundstellen("""{"hits":{"hits":[]}}""").isEmpty())
    }

    @Test fun suchadresseNenntDenNamenAlsPhraseUndNurFormNportP() {
        assertEquals(
            "https://efts.sec.gov/LATEST/search-index?q=%22Sprott%20Junior%20Copper%20Miners%20ETF%22&forms=NPORT-P",
            NportBestand.volltextAdresse("Sprott Junior Copper Miners ETF"),
        )
        assertEquals(listOf("Sprott Uranium Miners ETF", "Sprott Uranium Miners"), NportBestand.suchnamen("Sprott Uranium Miners ETF"))
        assertEquals(listOf("Global X Uranium"), NportBestand.suchnamen("Global X Uranium"))
        assertTrue(NportBestand.suchnamen(" ").isEmpty())
    }

    @Test fun nurDieSerieMitGleichemNamenZaehlt() {
        assertTrue(NportBestand.namePasst("Sprott Junior Copper Miners ETF", "Sprott Junior Copper Miners ETF"))
        assertTrue(NportBestand.namePasst("iShares Core S&P 500 ETF", "iShares Core S&P 500 ETF"))
        assertTrue(NportBestand.namePasst("Invesco QQQ Trust, Series 1", "Invesco QQQ Trust Series 1"))
        // the fund without "Junior" is a different fund
        assertFalse(NportBestand.namePasst("Sprott Copper Miners ETF", "Sprott Junior Copper Miners ETF"))
        assertFalse(NportBestand.namePasst("Sprott Uranium Miners ETF", "Sprott Junior Copper Miners ETF"))
        assertFalse(NportBestand.namePasst("", "Sprott Junior Copper Miners ETF"))
        assertTrue(NportBestand.usKuerzel("COPJ"))
        assertTrue(NportBestand.usKuerzel("BRK-B"))
        assertFalse(NportBestand.usKuerzel("EUNL.DE"))
        assertFalse(NportBestand.usKuerzel("^GSPC"))
    }

    @Test fun kurznamenOhneRechtsform() {
        assertEquals("Micron Technology", NportBestand.kurzname("Micron Technology, Inc."))
        assertEquals("Eli Lilly", NportBestand.kurzname("Eli Lilly & Co"))
        assertEquals("Brown & Brown", NportBestand.kurzname("Brown & Brown, Inc."))
        assertEquals("Amazon.com", NportBestand.kurzname("Amazon.com, Inc."))
        assertEquals("Faraday Copper", NportBestand.kurzname("Faraday Copper Corp"))
        assertEquals("Atalaya Mining Copper", NportBestand.kurzname("Atalaya Mining Copper Sa"))
        assertEquals("Minsur", NportBestand.kurzname("Minsur SA Class I"))
        assertEquals("Ivanhoe Electric", NportBestand.kurzname("Ivanhoe Electric Inc / Us"))
        assertEquals("Kgl Resources", NportBestand.kurzname("Kgl Resources Ltd/australia"))
        assertEquals("NVIDIA", NportBestand.kurzname("NVIDIA Corp"))
        // a name consisting only of the legal form stays
        assertEquals("Inc", NportBestand.kurzname("Inc"))
    }

    @Test fun gattungenGleicherFirmenBleibenUnterscheidbar() {
        fun pos(titel: String, isin: String) = NportBestand.Position("Alphabet, Inc.", titel, isin, "", 3.0, "EC", 1.0)
        val ps = listOf(pos("Alphabet, Inc., Class A", "US02079K3059"), pos("Alphabet, Inc., Class C", "US02079K1079"), NportBestand.Position("Apple, Inc.", "Apple, Inc.", "US0378331005", "", 5.0, "EC", 1.0))
        assertEquals(listOf("Alphabet A", "Alphabet C", "Apple"), NportBestand.anzeigeNamen(ps))
        val e = NportBestand.Ergebnis("Fonds", "S1", "2026-06-30", ps)
        // the mapping via the ISIN separates the share classes; without an ISIN match the name applies
        val k = NportBestand.komponenten(e, mapOf("US02079K3059" to "GOOGL", "US02079K1079" to "GOOG", "Apple, Inc." to "AAPL"), mapOf("GOOGL" to 1.0, "GOOG" to 1.2, "AAPL" to -0.5))
        assertEquals(listOf("AAPL", "GOOGL", "GOOG"), k.map { it.symbol })
        assertEquals(listOf("Apple", "Alphabet A", "Alphabet C"), k.map { it.name })
        assertEquals(1.2, k[2].aenderung!!, 1e-9)
        assertEquals("US02079K1079", k[2].isin)
        // without ticker no change, the ISIN stays for the search on tapping. The share classes of Alphabet already carry their fixed ticker
        // from the ISIN (round 15), Apple stays without.
        val ohne = NportBestand.komponenten(e, emptyMap(), emptyMap())
        assertEquals(listOf("", "GOOGL", "GOOG"), ohne.map { it.symbol })
        assertTrue(ohne.all { it.aenderung == null })
        assertEquals(listOf("US0378331005", "US02079K3059", "US02079K1079"), ohne.map { it.isin })
    }

    @Test fun kachelnTragenDieIsinFuerDieSuche() {
        val liste = (1..5).map { Komponenten.Komponente("", "Firma $it", 0.1, null, "ISIN$it") }
        val k = Komponenten.kacheln(liste, true, "Sonstige", hoechstens = 3)
        assertEquals(listOf("ISIN1", "ISIN2", "ISIN3", ""), k.map { it.isin })
        assertTrue(k.last().rest)
        // what the card does not show individually stands in the list behind "other", by weight
        assertEquals(listOf("Firma 4", "Firma 5"), Komponenten.sortiert(liste).drop(3).map { it.name })
        assertEquals(0.5, Komponenten.restAnteil(liste.sumOf { it.anteil }), 1e-9)
    }

    // ------------------------------------------------------------ reference price (EUNL showed 0.00 %)

    @Test fun bezugskursNachHandelsschlussDesselbenTags() {
        // Xetra, 17.11.2026: last price 16:36 UTC, Yahoo reports PREPRE in the evening; close before 129.975, last price 127.08
        val letzter = 1_794_933_369_000L
        val versatz = 3_600_000L
        val abend = letzter + 16_920_000L
        assertEquals(129.975, Runde7Logik.bezugskurs(true, 127.08, 129.975, letzter, versatz, abend), 1e-9)
        // after midnight local time it is a new day: no movement today yet, the reference is the last close
        val nachts = letzter + 7 * 3_600_000L + 8 * 60_000L
        assertEquals(127.08, Runde7Logik.bezugskurs(true, 127.08, 129.975, letzter, versatz, nachts), 1e-9)
        // US pre-market in the morning: yesterday's close is the reference
        assertEquals(735.7, Runde7Logik.bezugskurs(true, 735.7, 743.33, letzter, -18_000_000L, letzter + 3_600_000L * 14), 1e-9)
        // during and after trading the previous close applies; if it is missing, the last price
        assertEquals(743.33, Runde7Logik.bezugskurs(false, 735.7, 743.33, letzter, versatz, abend), 1e-9)
        assertEquals(735.7, Runde7Logik.bezugskurs(false, 735.7, null, letzter, versatz, abend), 1e-9)
        assertEquals(735.7, Runde7Logik.bezugskurs(false, 735.7, 0.0, letzter, versatz, abend), 1e-9)
        // without time data the old behavior stays
        assertEquals(127.08, Runde7Logik.bezugskurs(true, 127.08, 129.975, null, null, abend), 1e-9)
    }

    // ------------------------------------------------------------ comparison in the advanced chart

    @Test fun vergleichWirdJeWertGemerkt() {
        var t = ""
        t = ChartVergleich.schreiben(t, "NVDA", listOf("^GSPC", "^NDX"))
        t = ChartVergleich.schreiben(t, "AAPL", listOf("MSFT"))
        assertEquals("NVDA|^GSPC,^NDX;AAPL|MSFT", t)
        assertEquals(listOf("^GSPC", "^NDX"), ChartVergleich.lesen(t, "NVDA"))
        assertEquals(listOf("MSFT"), ChartVergleich.lesen(t, "AAPL"))
        assertTrue(ChartVergleich.lesen(t, "TSLA").isEmpty())
        // removing: empty list deletes the entry; symbols with "=" stay intact
        t = ChartVergleich.schreiben(t, "NVDA", emptyList())
        assertEquals("AAPL|MSFT", t)
        t = ChartVergleich.schreiben(t, "EURUSD=X", listOf("GC=F", "EURUSD=X", "GC=F"))
        assertEquals(listOf("GC=F"), ChartVergleich.lesen(t, "EURUSD=X"))
        assertTrue(ChartVergleich.lesen("kaputt;|;x|", "x").isEmpty())
    }

    @Test fun zeichnungenBleibenImVergleichUndStehenInProzent() {
        val zs = listOf(
            Zeichnung(ChartZeichnungen.WAAGERECHT, 1L, 110.0),
            Zeichnung(ChartZeichnungen.LINIE, 1L, 100.0, 2L, 120.0),
            Zeichnung(ChartZeichnungen.NOTIZ, 1L, 90.0, text = "Hier verkauft"),
        )
        val p = ChartVergleich.inProzent(zs, 100.0)
        assertEquals(3, p.size)
        assertEquals(10.0, p[0].p1, 1e-9)
        assertEquals(0.0, p[1].p1, 1e-9)
        assertEquals(20.0, p[1].p2, 1e-9)
        assertEquals(-10.0, p[2].p1, 1e-9)
        // text and time stay, a single anchor has no second price
        assertEquals("Hier verkauft", p[2].text)
        assertEquals(0.0, p[2].p2, 1e-9)
        // without base everything stays as it is
        assertEquals(zs, ChartVergleich.inProzent(zs, 0.0))
    }

    @Test fun wischNachUntenSchliesstNichtBeiAktivemWerkzeug() {
        assertTrue(ChartVergleich.seiteDarfSchliessen(false, false, false))
        assertFalse(ChartVergleich.seiteDarfSchliessen(true, false, false))
        assertFalse(ChartVergleich.seiteDarfSchliessen(false, true, false))
        assertFalse(ChartVergleich.seiteDarfSchliessen(false, false, true))
    }

    // ------------------------------------------------------------ Search

    @Test fun vorschlagNurOhneGenauenTreffer() {
        val aecom = listOf("ACM" to "AECOM", "ACM.L" to "AECOM")
        assertTrue(Runde7Logik.genauerTreffer("AECOM", aecom))
        assertTrue(Runde7Logik.genauerTreffer("aecom", aecom))
        assertTrue(Runde7Logik.genauerTreffer("Tesla", listOf("TSLA" to "Tesla, Inc.")))
        assertTrue(Runde7Logik.genauerTreffer("TSLA", listOf("TSLA" to "Tesla, Inc.")))
        assertFalse(Runde7Logik.genauerTreffer("Teslla", listOf("TSLA" to "Tesla, Inc.")))
        assertFalse(Runde7Logik.genauerTreffer("AE", aecom))
        // AECOM: the stock exists, so no "Meintest du Secom"
        assertFalse(Runde7Logik.vorschlagZeigen("AECOM", true, aecom, false))
        // typo without match after the search has finished: suggestion
        assertTrue(Runde7Logik.vorschlagZeigen("Teslla", true, emptyList(), false))
        // while the search is running, there is no suggestion (it would disappear again with the first match)
        assertFalse(Runde7Logik.vorschlagZeigen("Teslla", true, emptyList(), true))
        // with catalog matches there is no suggestion
        assertFalse(Runde7Logik.vorschlagZeigen("Teslla", false, emptyList(), false))
    }

    // ------------------------------------------------------------ Texts

    @Test fun texteInBeidenSprachen() {
        assertEquals(Runde7Texte.schluessel(true), Runde7Texte.schluessel(false))
        for (k in Runde7Texte.schluessel(true)) for (d in listOf(true, false)) {
            val text = Runde7Texte.text(d, k, "1", "2", "3")
            assertTrue(k, text.isNotBlank())
            assertFalse(k, text.contains("{"))
            listOf("—", "–", ";", "…", "?").forEach { assertFalse("$k: $it", text.contains(it)) }
        }
        assertEquals("Grau: kein Kurs", Runde7Texte.text(true, "hm.legendeGrau"))
        assertEquals("Grey: no price", Runde7Texte.text(false, "hm.legendeGrau"))
    }
}
