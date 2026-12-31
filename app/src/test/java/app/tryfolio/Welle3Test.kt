package app.tryfolio

import app.tryfolio.engine.Dossier
import app.tryfolio.engine.ExportDaten
import app.tryfolio.engine.SignalTrefferquote
import app.tryfolio.engine.SignalTrefferquote.Art
import app.tryfolio.engine.SignalTrefferquote.Ereignis
import app.tryfolio.i18n.Welle3Texte
import app.tryfolio.market.EsefRueckfall
import app.tryfolio.market.MarketApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Wave 3 (0.88): ESEF metrics, look back of the signals, dossier and the texts of both languages.
class Welle3Test {

    private fun parseFact(id: String, begriff: String, wert: String, periode: String, einheit: String = "iso4217:EUR", extra: String = "") =
        """"$id":{"value":"$wert","decimals":-3,"dimensions":{"concept":"$begriff","entity":"scheme:LEI","period":"$periode","unit":"$einheit"$extra}}"""

    // An xBRL JSON file as at filings.xbrl.org: first documentInfo, then facts (previous year, segment value and text come along)
    private val datei = """{"documentInfo":{"documentType":"https://xbrl.org/2021/xbrl-json","namespaces":{"ifrs-full":"x"},"taxonomy":["a","b"]},"facts":{""" +
        listOf(
            parseFact("f1", "ifrs-full:Revenue", "1000000", "2023-01-01T00:00:00/2024-01-01T00:00:00"),
            parseFact("f2", "ifrs-full:Revenue", "900000", "2022-01-01T00:00:00/2023-01-01T00:00:00"),
            parseFact("f3", "ifrs-full:Revenue", "400000", "2023-01-01T00:00:00/2024-01-01T00:00:00", extra = ""","ifrs-full:SegmentsAxis":"x:A""""),
            parseFact("f4", "ifrs-full:ProfitLoss", "120000", "2023-01-01T00:00:00/2024-01-01T00:00:00"),
            parseFact("f5", "ifrs-full:ProfitLossAttributableToOwnersOfParent", "110000", "2023-01-01T00:00:00/2024-01-01T00:00:00"),
            parseFact("f6", "ifrs-full:Equity", "500000", "2023-12-31T00:00:00"),
            parseFact("f7", "ifrs-full:Equity", "450000", "2022-12-31T00:00:00"),
            parseFact("f8", "ifrs-full:EquityAttributableToOwnersOfParent", "480000", "2023-12-31T00:00:00"),
            parseFact("f9", "ifrs-full:CurrentBorrowingsAndCurrentPortionOfNoncurrentBorrowings", "30000", "2023-12-31T00:00:00"),
            parseFact("f10", "ifrs-full:NoncurrentPortionOfNoncurrentBorrowings", "170000", "2023-12-31T00:00:00"),
            """"f11":{"value":"Text mit { und } und \"Anf\"","dimensions":{"concept":"ifrs-full:DescriptionOfNature","entity":"e","period":"2023-12-31T00:00:00"}}""",
        ).joinToString(",") + "}}"

    @Test
    fun esefMetricsFromXbrlJson() {
        val s = EsefRueckfall.metricsFor(datei, 5L)!!
        assertEquals("EUR", s.waehrung)
        assertEquals(1_000_000.0, s.umsatz!!, 0.0)
        // Profit of the parent's shareholders before total comprehensive income
        assertEquals(110_000.0, s.gewinn!!, 0.0)
        assertEquals(480_000.0, s.eigenkapital!!, 0.0)
        // Short and long-term loans together
        assertEquals(200_000.0, s.schulden!!, 0.0)
        assertEquals("2023-12-31", s.ende)
    }

    @Test
    fun esefInstantAsEndOfDayT24() {
        // Reference date as 24:00 of the balance sheet day instead of 00:00 of the following day
        val d = """{"facts":{""" + listOf(
            parseFact("f1", "ifrs-full:Revenue", "50", "2023-01-01T00:00:00/2023-12-31T24:00:00"),
            parseFact("f2", "ifrs-full:Equity", "70", "2023-12-31T24:00:00"),
        ).joinToString(",") + "}}"
        val s = EsefRueckfall.metricsFor(d, 1L)!!
        assertEquals(50.0, s.umsatz!!, 0.0)
        assertEquals(70.0, s.eigenkapital!!, 0.0)
        assertEquals("2023-12-31", s.ende)
    }

    @Test
    fun esefWithoutAnnualValueIsEmpty() {
        val nurQuartal = """{"facts":{""" + parseFact("f1", "ifrs-full:Revenue", "10", "2023-01-01T00:00:00/2023-04-01T00:00:00") + "}}"
        assertNull(EsefRueckfall.metricsFor(nurQuartal, 1L))
        assertNull(EsefRueckfall.metricsFor("""{"documentInfo":{}}""", 1L))
    }

    @Test
    fun esefFillsOnlyEmptyFieldsInSameCurrency() {
        val s = EsefRueckfall.metricsFor(datei, 5L)!!
        val leer = MarketApi.Profile(revenue = 0.0, netIncome = 5.0, equity = 0.0, totalDebt = 0.0)
        val p = EsefRueckfall.supplement(leer, s)
        assertEquals(1_000_000.0, p.revenue, 0.0)
        assertEquals(5.0, p.netIncome, 0.0)
        assertEquals(480_000.0, p.equity, 0.0)
        assertEquals(200_000.0, p.totalDebt, 0.0)
        assertEquals(listOf("umsatz", "eigenkapital", "schulden"), p.esefFelder)
        assertEquals("EUR", p.financialCurrency)
        // Different reporting currency at Yahoo: take over nothing
        val chf = MarketApi.Profile(financialCurrency = "CHF")
        assertTrue(EsefRueckfall.supplement(chf, s).esefFelder.isEmpty())
        assertTrue(EsefRueckfall.gapIn(leer))
    }

    @Test
    fun esefStateSurvivesSaving() {
        val s = EsefRueckfall.metricsFor(datei, 77L)!!
        val z = EsefRueckfall.readFrom(EsefRueckfall.writeOut(s))!!
        assertEquals(s.umsatz, z.umsatz)
        assertEquals(77L, z.abgerufen)
        assertTrue(EsefRueckfall.emptyOne(1L).leer)
    }

    @Test
    fun esefFilingsFromResponseOnlyFromFilingsXbrlOrg() {
        val antwort = """{"data":[
            {"id":"1","type":"filing","attributes":{"period_end":"2022-12-31","json_url":"/L/2022-12-31/ESEF/DE/0/a.json"}},
            {"id":"2","type":"filing","attributes":{"period_end":"2023-12-31","json_url":"/L/2023-12-31/ESEF/DE/0/b.json"}},
            {"id":"3","type":"filing","attributes":{"period_end":"2024-12-31","json_url":"https://fremd.example/x.json"}},
            {"id":"4","type":"filing","attributes":{"period_end":"kaputt","json_url":"/x.json"}}]}"""
        val l = EsefRueckfall.filings(antwort)
        assertEquals(2, l.size)
        assertEquals("2023-12-31", l[0].periodeEnde)
        assertEquals("https://filings.xbrl.org/L/2023-12-31/ESEF/DE/0/b.json", l[0].jsonUrl)
        assertTrue(EsefRueckfall.filingsUrl("ABC").contains("entity.identifier"))
        assertTrue(EsefRueckfall.filingsUrl("ABC", 1).contains("fxo_id"))
        assertTrue(EsefRueckfall.filings("kein json").isEmpty())
    }

    @Test
    fun esefOnlyEuropeanIsins() {
        assertTrue(EsefRueckfall.isEuropeanIsin("DE0007164600"))
        assertTrue(EsefRueckfall.isEuropeanIsin("GB0002374006"))
        assertTrue(!EsefRueckfall.isEuropeanIsin("US0378331005"))
        assertTrue(!EsefRueckfall.isEuropeanIsin(""))
    }

    // Series with rising price: day i has price 100 + i
    private fun risingCandleSeries(tage: Int) = (0 until tage).map { it.toLong() to 100.0 + it }

    @Test
    fun hitRateCountsDirectionAndComparison() {
        val reihe = risingCandleSeries(400)
        val ereignisse = listOf(Ereignis(10, 1), Ereignis(60, 1), Ereignis(120, 1), Ereignis(150, -1))
        val m = SignalTrefferquote.measureUp(Art.INSIDER_KAUF, 1, ereignisse, reihe, 3, 91)!!
        assertEquals(3, m.faelle)
        assertEquals(3, m.treffer)
        assertEquals(1.0, m.vergleich!!, 0.0)
        val ab = SignalTrefferquote.measureUp(Art.INSIDER_VERKAUF, -1, ereignisse, reihe, 3, 91)!!
        // Downgrade (-1) with a rising price: no hit, comparison zero percent
        assertEquals(1, ab.faelle)
        assertEquals(0, ab.treffer)
        assertEquals(0.0, ab.vergleich!!, 0.0)
        assertTrue(!ab.zeigen)
    }

    @Test
    fun hitRateSkipsImmatureSignalsAndCloseFilings() {
        val reihe = risingCandleSeries(200)
        // Last filing is less than 91 days before the end of the series: not measurable
        val spaet = SignalTrefferquote.measureUp(Art.INSIDER_KAUF, 1, listOf(Ereignis(150, 1), Ereignis(10, 1)), reihe, 3, 91)!!
        assertEquals(1, spaet.faelle)
        // Filings less than 30 days apart count once
        assertEquals(2, SignalTrefferquote.declutterBoxes(listOf(Ereignis(1, 1), Ereignis(10, 1), Ereignis(40, 1))).size)
        assertNull(SignalTrefferquote.measureUp(Art.INSIDER_KAUF, 1, emptyList(), listOf(0L to 1.0), 3, 91))
    }

    @Test
    fun hitRateFallingPrice() {
        val fallend = (0 until 300).map { it.toLong() to 500.0 - it }
        val e = listOf(Ereignis(5, -1), Ereignis(50, -1), Ereignis(100, -1), Ereignis(150, 1))
        val alle = SignalTrefferquote.allOf(Art.ACHTK, -1, e, fallend)
        assertEquals(2, alle.size)
        assertEquals(listOf(3, 6), alle.map { it.monate })
        assertTrue(alle.all { it.treffer == it.faelle })
    }

    @Test
    fun textsHaveSameKeysInBothLanguages() {
        assertEquals(Welle3Texte.keyOf(true), Welle3Texte.keyOf(false))
        assertEquals("Dossier kopieren", Welle3Texte.text(true, "do.menue"))
        assertEquals("Copy dossier", Welle3Texte.text(false, "do.menue"))
        assertEquals("3 von 8", Welle3Texte.text(true, "tq.wert", "3", "8"))
    }

    @Test
    fun dossierNamesMetricsSignalsAndSources() {
        val d = ExportDaten(
            symbol = "SAP.DE", name = "SAP SE", waehrung = "EUR", kurs = 180.5, aenderung = 1.25, stand = "08.12.2026",
            sektor = "Software", land = "Deutschland",
            multiplikatoren = ExportDaten.Multiplikatoren(kgv = 35.2, kbv = 6.1),
            analysten = ExportDaten.Analysten(30, 1.8, 150.0, 200.0, 250.0),
            insider = listOf(ExportDaten.InsiderZeile("2026-11-20", "Max Muster", "CFO", true, 250_000.0, "EUR")),
        )
        d.quellen = listOf("Yahoo Finance" to "Nutzungsbedingungen", "SEC" to "")
        val de = Dossier.text(d, true)
        assertTrue(de.startsWith("SAP SE (SAP.DE)"))
        assertTrue(de, de.contains("Kurs: 180,50 EUR (+1,25 %)"))
        assertTrue(de.contains("- KGV: 35,2"))
        assertTrue(de.contains("30 Analysten, Note 1,8"))
        assertTrue(de.contains("2026-11-20, Max Muster (CFO), Kauf"))
        assertTrue(de.contains("Quellen:\nYahoo Finance (Nutzungsbedingungen), SEC"))
        val en = Dossier.text(d, false)
        assertTrue(en.contains("Price: 180.50 EUR (+1.25%)"))
        assertTrue(en.contains("- P/E: 35.2"))
        assertNotNull(en)
    }
}
