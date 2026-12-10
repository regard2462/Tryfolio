package app.tryfolio.engine

import app.tryfolio.market.Catalog
import app.tryfolio.namenZuSymbolen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Bestandsliste aus der N-PORT-Meldung (Auszug einer echten Antwort, gekuerzt), Zuordnung der Positionen zu Kuerzeln, Kacheln der Heatmap.
class Fassung081Runde4NportTest {

    private val xml = """<?xml version="1.0" encoding="UTF-8"?><edgarSubmission xmlns="http://www.sec.gov/edgar/nport">
      <headerData><filerInfo><seriesClassInfo><seriesId>S000004310</seriesId><classId>C000012040</classId></seriesClassInfo></filerInfo></headerData>
      <formData><genInfo><regName>iShares Trust</regName><seriesName>iShares Core S&amp;P 500 ETF</seriesName><seriesId>S000004310</seriesId>
      <repPdEnd>2027-03-31</repPdEnd><repPdDate>2026-06-30</repPdDate></genInfo>
      <invstOrSecs>
      <invstOrSec><name>CBRE Group, Inc.</name><title>CBRE Group, Inc., Class A</title><cusip>12504L109</cusip>
        <identifiers><isin value="US12504L1098"/><other otherDesc="Inhouse Asset ID" value="12504L109"/></identifiers>
        <balance>4027521.00000000</balance><units>NS</units><curCd>USD</curCd><valUSD>542466803.49000000</valUSD><pctVal>0.061079735228</pctVal>
        <payoffProfile>Long</payoffProfile><assetCat>EC</assetCat></invstOrSec>
      <invstOrSec><name>Brown &amp; Brown, Inc.</name><title>Brown &amp; Brown, Inc.</title><cusip>115236101</cusip>
        <identifiers><isin value="US1152361010"/></identifiers>
        <balance>4009031.00000000</balance><units>NS</units><curCd>USD</curCd><valUSD>257179338.65000000</valUSD><pctVal>0.028957432620</pctVal>
        <payoffProfile>Long</payoffProfile><assetCat>EC</assetCat></invstOrSec>
      <invstOrSec><name>BlackRock Cash Fund</name><title>Cash</title><cusip>000000000</cusip>
        <balance>1.0</balance><units>NS</units><curCd>USD</curCd><valUSD>1000.0</valUSD><pctVal>0.5</pctVal>
        <payoffProfile>Long</payoffProfile><assetCat>STIV</assetCat></invstOrSec>
      <invstOrSec><name>S&amp;P 500 E-Mini Future</name><title>Future</title><balance>10</balance><units>NC</units><curCd>USD</curCd>
        <valUSD>-5.0</valUSD><pctVal>-0.01</pctVal><payoffProfile>Long</payoffProfile><assetCat>DE</assetCat></invstOrSec>
      </invstOrSecs></formData></edgarSubmission>"""

    @Test fun positionenUndStandWerdenGelesen() {
        val e = NportBestand.lesen(xml)
        assertNotNull(e)
        assertEquals("iShares Core S&P 500 ETF", e!!.fonds)
        assertEquals("S000004310", e.serie)
        assertEquals("2026-06-30", e.stand)
        assertEquals(4, e.positionen.size)
        val cbre = e.positionen[0]
        assertEquals("CBRE Group, Inc.", cbre.name)
        assertEquals("US12504L1098", cbre.isin)
        assertEquals("12504L109", cbre.cusip)
        assertEquals(0.061079735228, cbre.anteil, 1e-12)
        assertEquals("EC", cbre.art)
        assertEquals("Brown & Brown, Inc.", e.positionen[1].name)
    }

    @Test fun nurAktienMitPositivemGewichtBekommenEineKachel() {
        val e = NportBestand.lesen(xml)!!
        assertEquals(listOf("CBRE Group, Inc.", "Brown & Brown, Inc."), NportBestand.aktien(e).map { it.name })
        // Der Rest: 100 Prozent minus die Aktien (hier 0,09 Prozent), also fast alles
        assertEquals(1.0 - (0.061079735228 + 0.028957432620) / 100.0, NportBestand.restAnteil(e), 1e-12)
    }

    @Test fun keineMeldungOhnePositionen() {
        assertNull(NportBestand.lesen("<html>Fehler</html>"))
        assertNull(NportBestand.lesen("<edgarSubmission><seriesName>X</seriesName></edgarSubmission>"))
    }

    @Test fun komponentenMitSymbolOderOhne() {
        val e = NportBestand.lesen(xml)!!
        val k = NportBestand.komponenten(e, mapOf("CBRE Group, Inc." to "CBRE"), mapOf("CBRE" to 1.5))
        assertEquals(2, k.size)
        assertEquals("CBRE", k[0].symbol)
        assertEquals(1.5, k[0].aenderung!!, 1e-9)
        assertEquals(0.00061079735228, k[0].anteil, 1e-15)
        // Nicht aufloesbar: kein Symbol, keine Aenderung, die Kachel bleibt ohne Tipp
        assertEquals("", k[1].symbol)
        assertNull(k[1].aenderung)
        assertEquals("Brown & Brown", k[1].name)
    }

    @Test fun kachelnMitSonstigemNurFuerDenWirklichenRest() {
        val liste = (1..5).map { Komponenten.Komponente("S$it", "Firma $it", 0.1, null) }
        // Fuenf Werte zu je 10 Prozent: bei drei Kacheln fehlen zwei davon und der unbekannte Rest von 50 Prozent
        val klein = Komponenten.kacheln(liste, true, "Sonstige", hoechstens = 3)
        assertEquals(4, klein.size)
        assertTrue(klein.last().rest)
        assertEquals(0.7, klein.last().gewicht, 1e-9)
        // In der grossen Ansicht stehen alle fuenf einzeln, Sonstige nur noch fuer die fehlenden 50 Prozent
        val gross = Komponenten.kacheln(liste, true, "Sonstige", hoechstens = 60)
        assertEquals(6, gross.size)
        assertEquals(0.5, gross.last().gewicht, 1e-9)
        // Ist die Summe voll, gibt es keine Restkachel
        val voll = Komponenten.kacheln((1..4).map { Komponenten.Komponente("S$it", "F$it", 0.25, null) }, true, "Sonstige")
        assertFalse(voll.any { it.rest })
    }

    @Test fun zuordnungBestandteilZuSymbol() {
        val aktien = listOf(
            Catalog.Stock("CBRE", "CBRE Group, Inc.", "US"), Catalog.Stock("BRO", "Brown & Brown, Inc.", "US"),
            Catalog.Stock("AAA", "Alpha Corp", "US"), Catalog.Stock("AAB", "Alpha Corp.", "US"),
        )
        val m = namenZuSymbolen(listOf("CBRE Group, Inc.", "Brown & Brown, Inc.", "Alpha Corp", "Unbekannt Firma"), aktien)
        assertEquals("CBRE", m["CBRE Group, Inc."])
        assertEquals("BRO", m["Brown & Brown, Inc."])
        // Mehrdeutig oder unbekannt: kein Symbol, die Kachel bleibt ohne Tipp
        assertNull(m["Alpha Corp"])
        assertNull(m["Unbekannt Firma"])
        // Aus der Zuordnung werden die Komponenten der Heatmap: aufloesbare mit Symbol, die uebrigen ohne
        val e = NportBestand.lesen(xml)!!
        val k = NportBestand.komponenten(e, m, emptyMap())
        assertEquals(listOf("CBRE", "BRO"), k.map { it.symbol })
    }

    @Test fun fondslisteUndMeldungssuche() {
        val json = """{"fields":["cik","seriesId","classId","symbol"],"data":[[36405,"S000002839","C000092055","VOO"],[1100663,"S000004310","C000012040","IVV"]]}"""
        val serien = NportBestand.serien(json)
        assertEquals("S000004310", serien["IVV"]!!.serieId)
        assertEquals("1100663", serien["IVV"]!!.cik)
        assertEquals("S000002839", NportBestand.serieZu(serien, "voo")!!.serieId)
        // Europaeische und sonstige Kuerzel haben keine Serie
        assertNull(NportBestand.serieZu(serien, "EUNL.DE"))
        assertNull(NportBestand.serieZu(serien, "EURUSD=X"))
        val atom = """<feed><entry><content><accession-number>0002071691-26-015790</accession-number><filing-date>2026-07-13</filing-date><filing-type>NPORT-P/A</filing-type></content></entry>
            <entry><content><accession-number>0002071691-26-019760</accession-number><filing-date>2026-08-25</filing-date><filing-type>NPORT-P</filing-type></content></entry>
            <entry><content><accession-number>0002071691-26-011111</accession-number><filing-date>2026-05-20</filing-date><filing-type>NPORT-P</filing-type></content></entry></feed>"""
        val m = NportBestand.neuesteMeldung(atom)!!
        assertEquals("0002071691-26-019760", m.nummer)
        assertEquals("2026-08-25", m.tag)
        assertEquals("https://www.sec.gov/Archives/edgar/data/1100663/000207169126019760/primary_doc.xml", NportBestand.dokumentAdresse("0001100663", m.nummer))
        assertNull(NportBestand.neuesteMeldung("<feed></feed>"))
    }
}
