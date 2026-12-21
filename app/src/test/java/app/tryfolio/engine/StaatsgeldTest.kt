package app.tryfolio.engine

import app.tryfolio.i18n.StaatsgeldTexte
import app.tryfolio.market.FirmaName
import app.tryfolio.market.Staatsgeld
import app.tryfolio.market.Staatsgeld.Art
import app.tryfolio.market.Staatsgeld.Quelle
import app.tryfolio.ui.usdPerUnitForPublicFunds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// State money (Staatsgeld): readers (USAspending, TED, Contracts Finder, EU budget), matching of names and analysis. Excerpts are short
// and worded ourselves.
class StaatsgeldTest {

    private val lockheed = FirmaName.keyOf(listOf("Lockheed Martin"))

    @Test
    fun usParentIsChosen() {
        val text = """{"results":[
            {"id":"a-C","name":"SIKORSKY AIRCRAFT CORPORATION","recipient_level":"C","amount":9.0e9},
            {"id":"b-P","name":"LOCKHEED MARTIN CORP","recipient_level":"P","amount":5.0e10},
            {"id":"c-C","name":"LOCKHEED MARTIN CORPORATION","recipient_level":"C","amount":1.5e10},
            {"id":"d-R","name":"LOCKHEED MARTIN ENERGY LOAN BORROWER LLC","recipient_level":"R","amount":0.0},
            {"id":"e-R","name":"LOCKHEED MARTIN CORPORATION","recipient_level":"R","amount":1.0e6}]}"""
        val liste = Staatsgeld.parseUsaRecipients(text)
        assertEquals(5, liste.size)
        // Parent with the highest amount; subsidiaries under own name and foreign suffixes do not count
        assertEquals("b-P", Staatsgeld.chooseUsaRecipient(liste, lockheed)?.id)
        assertNull(Staatsgeld.chooseUsaRecipient(liste, FirmaName.keyOf(listOf("Sikorsky"))))
        assertNull(Staatsgeld.chooseUsaRecipient(liste, emptyList()))
        assertTrue(Staatsgeld.parseUsaRecipients("kein json").isEmpty())
    }

    @Test
    fun fiscalMonthsToCalendarMonths() {
        // Fiscal year starts in October: month 1 is the October of the previous year, month 12 the September
        assertEquals(2025 to 10, Staatsgeld.fiscalToCalendarMonth(2026, 1))
        assertEquals(2025 to 12, Staatsgeld.fiscalToCalendarMonth(2026, 3))
        assertEquals(2026 to 1, Staatsgeld.fiscalToCalendarMonth(2026, 4))
        assertEquals(2025 to 9, Staatsgeld.fiscalToCalendarMonth(2025, 12))
    }

    @Test
    fun usHistoryByType() {
        val text = """{"group":"month","results":[
            {"aggregated_amount":1,"time_period":{"fiscal_year":"2025","month":"12"},"Contract_Obligations":100.0,"Direct_Obligations":0,"Grant_Obligations":5.0,"Idv_Obligations":0,"Loan_Obligations":0,"Other_Obligations":0},
            {"aggregated_amount":1,"time_period":{"fiscal_year":"2026","month":"4"},"Contract_Obligations":40.0,"Direct_Obligations":2.0,"Grant_Obligations":3.0,"Idv_Obligations":0,"Loan_Obligations":900.0,"Other_Obligations":1.0},
            {"aggregated_amount":0,"time_period":{"fiscal_year":"2026","month":"2"},"Contract_Obligations":0,"Direct_Obligations":0,"Grant_Obligations":0,"Loan_Obligations":0,"Other_Obligations":0}]}"""
        val p = Staatsgeld.parseUsaHistory(text)
        // Zero values are dropped
        assertEquals(5, p.size)
        val sep = p.filter { it.jahr == 2025 && it.monat == 9 }
        assertEquals(100.0, sep.first { it.art == Art.AUFTRAG }.betrag, 1e-9)
        assertEquals(5.0, sep.first { it.art == Art.ZUSCHUSS }.betrag, 1e-9)
        val jan = p.filter { it.jahr == 2026 && it.monat == 1 }
        // Grants with direct payments and other aid
        assertEquals(6.0, jan.first { it.art == Art.ZUSCHUSS }.betrag, 1e-9)
        assertEquals(900.0, jan.first { it.art == Art.KREDIT }.betrag, 1e-9)
        assertTrue(p.all { it.quelle == Quelle.USA && it.waehrung == "USD" })
        assertTrue(Staatsgeld.parseUsaHistory("{").isEmpty())
    }

    @Test
    fun usCategoriesWithoutAmountAreDropped() {
        val text = """{"results":[{"name":"Department of Defense","amount":79.0e9},{"name":"NASA","amount":0.0},{"name":"  ","amount":5.0},{"name":"Department of Energy","amount":2.5e9}]}"""
        val l = Staatsgeld.parseUsaCategory(text)
        assertEquals(listOf("Department of Defense", "Department of Energy"), l.map { it.first })
    }

    @Test
    fun requestBody() {
        assertTrue(Staatsgeld.usaRecipientBody("lockheed martin").contains("\"keyword\":\"lockheed martin\""))
        val v = Staatsgeld.usaHistoryBody("b-P", "2021-01-01", "2026-11-14")
        assertTrue(v.contains("\"recipient_id\":\"b-P\"") && v.contains("\"group\":\"month\"") && v.contains("\"11\""))
        val t = Staatsgeld.tedRequestBody("deutsche telekom", LocalDate.of(2024, 1, 1), 2)
        assertTrue(t.contains("winner-name=\\\"deutsche telekom*\\\"") && t.contains("publication-date>=20240101") && t.contains("\"page\":2"))
        val u = Staatsgeld.ukRequestBody("serco", LocalDate.of(2024, 1, 1))
        assertTrue(u.contains("\"keyword\":\"serco\"") && u.contains("\"publishedFrom\":\"2024-01-01\"") && u.contains("\"statuses\":[\"Awarded\"]"))
    }

    @Test
    fun searchWordWithoutLegalForm() {
        assertEquals("lockheed martin", Staatsgeld.searchKeyword("Lockheed Martin Corp"))
        assertEquals("deutsche telekom", Staatsgeld.searchKeyword("Deutsche Telekom AG"))
    }

    @Test
    fun decodeHtmlCharacters() {
        assertEquals("Peterborough & \"Co\"", Staatsgeld.decrypt("Peterborough &amp; &quot;Co&quot;"))
    }

    @Test
    fun tedOnlySoleWinnersWithAmount() {
        val text = """{"totalNoticeCount":5,"notices":[
            {"publication-number":"1-2025","publication-date":"2025-03-14+01:00","winner-name":{"deu":["Deutsche Telekom Services GmbH"]},"total-value":839389,"tender-value-cur":["EUR"],"buyer-name":{"deu":["Bundesamt &amp; Co"]}},
            {"publication-number":"2-2025","publication-date":"2025-04-02+01:00","winner-name":{"deu":["Deutsche Telekom AG","Fremde Firma GmbH"]},"total-value":100000,"tender-value-cur":["EUR"]},
            {"publication-number":"3-2025","publication-date":"2025-05-02+01:00","winner-name":{"deu":["Deutsche Telekom AG","Deutsche Telekom AG"]},"tender-value-cur":["EUR"]},
            {"publication-number":"4-2024","publication-date":"2024-05-02+01:00","winner-name":{"deu":["Deutsche Telekom AG"],"eng":["Deutsche Telekom AG"]},"total-value":500000,"tender-value-cur":["EUR"]},
            {"publication-number":"5-2025","publication-date":"2025-06-01+01:00","winner-name":{"deu":["Deutsche Telekom AG"]},"total-value":70000}]}"""
        val s = Staatsgeld.parseTed(text)!!
        assertEquals(5, s.gesamt)
        assertEquals(5, s.zuschlaege.size)
        assertEquals("Bundesamt & Co", s.zuschlaege[0].kaeufer)
        // Duplicate names from several languages count once
        assertEquals(listOf("Deutsche Telekom AG"), s.zuschlaege[3].gewinner)
        val telekom = FirmaName.keyOf(listOf("Deutsche Telekom"))
        val p = Staatsgeld.tedItems(s.zuschlaege, telekom)
        // Number 2 has a foreign co-winner, 3 no amount, 5 no currency
        assertEquals(2, p.size)
        assertEquals(839389.0, p[0].betrag, 1e-9)
        assertEquals(3, p[0].monat)
        assertEquals("EUR", p[0].waehrung)
        assertEquals(Quelle.TED, p[0].quelle)
        // Truncated list: only years from the boundary year
        assertEquals(1, Staatsgeld.tedItems(s.zuschlaege, telekom, abJahr = 2025).size)
        assertNull(Staatsgeld.parseTed("{\"x\":1}"))
        assertEquals("https://ted.europa.eu/en/notice/-/detail/1-2025", Staatsgeld.tedNoticeUrl("1-2025"))
    }

    @Test
    fun ukOnlySingleSupplierWithAmount() {
        val text = """{"hitCount":5,"noticeList":[
            {"item":{"id":"g1","noticeIdentifier":"N1","organisationName":"Kent County Council","awardedSupplier":"Serco Group plc","awardedValue":9142634,"awardedDate":"2025-12-19T00:00:00+00:00","publishedDate":"2025-12-20T10:00:00+00:00"}},
            {"item":{"id":"g1b","noticeIdentifier":"N1","organisationName":"Kent County Council","awardedSupplier":"Serco Group plc","awardedValue":9142634,"awardedDate":"2025-12-19T00:00:00+00:00"}},
            {"item":{"id":"g2","noticeIdentifier":"N2","organisationName":"DWP","awardedSupplier":"Maximus UK Services Limited,Serco Limited","awardedValue":2769913640,"awardedDate":"2025-12-22T00:00:00+00:00"}},
            {"item":{"id":"g3","noticeIdentifier":"N3","organisationName":"Home Office","awardedSupplier":"Serco Limited","awardedValue":1,"awardedDate":"2026-11-09T00:00:00+00:00"}},
            {"item":{"id":"g4","noticeIdentifier":"N4","organisationName":"Plymouth City Council","awardedSupplier":"Delt Shared Services Ltd","awardedValue":120878,"awardedDate":"2025-01-20T00:00:00+00:00"}},
            {"item":{"id":"g5","noticeIdentifier":"N5","organisationName":"Redcar &amp; Cleveland","awardedSupplier":"Serco Ltd","awardedValue":250000,"publishedDate":"2025-03-28T15:00:00+01:00"}}]}"""
        val l = Staatsgeld.parseUkAwards(text)
        assertEquals(6, l.size)
        assertEquals("Redcar & Cleveland", l.last().kaeufer)
        val p = Staatsgeld.ukItems(l, FirmaName.keyOf(listOf("Serco")))
        // N1 once; N2 several suppliers; N3 placeholder amount; N4 foreign company
        assertEquals(listOf(9142634.0, 250000.0), p.map { it.betrag })
        assertEquals(12, p[0].monat)
        assertEquals(3, p[1].monat)
        assertTrue(p.all { it.quelle == Quelle.UK && it.waehrung == "GBP" && it.art == Art.AUFTRAG })
        assertEquals("https://www.contractsfinder.service.gov.uk/notice/g1", Staatsgeld.ukNoticeUrl("g1"))
    }

    private val euText = """{"format":1,"gebiet":"EU","stand":"2026-11-14","jahr0":2022,"jahre":3,"firmen":[
        {"y":["SIE.DE"],"n":"Siemens","f":[0,1000000,2500000],"p":[["Horizon Europe",2000000],["Digital Europe",500000]]},
        {"n":"Alpha Beta Gamma","f":[10,20,30],"p":[]},
        {"n":"Alpha Beta Gamma AG","f":[1,2,3],"p":[]},
        {"n":"Falsch","f":[1,2],"p":[]}]}"""

    @Test
    fun readAndAssignEuBudget() {
        val d = Staatsgeld.parseEuCases(euText)!!
        assertEquals(2022, d.jahr0)
        // Row with wrong length is discarded
        assertEquals(setOf("y:SIE.DE", "alphabetagamma"), d.firmen.keys)
        val s = Staatsgeld.euCompanyFor(d, listOf("Siemens AG"), "SIE.DE")
        assertNotNull(s)
        assertEquals(listOf(0.0, 1000000.0, 2500000.0), s!!.betraege)
        assertEquals("Horizon Europe", s.programme.first().first)
        // without ticker via the name, only if unique
        assertNotNull(Staatsgeld.euCompanyFor(d, listOf("Alpha Beta Gamma"), "XYZ"))
        assertNull(Staatsgeld.euCompanyFor(d, listOf("Unbekannt Firma"), "XYZ"))
        assertNull(Staatsgeld.euCompanyFor(null, listOf("Siemens"), "SIE.DE"))
        val p = Staatsgeld.euItems(d, s)
        assertEquals(listOf(2023, 2024), p.map { it.jahr })
        assertTrue(p.all { it.quelle == Quelle.EU && it.monat == 0 && it.waehrung == "EUR" && it.art == Art.ZUSCHUSS })
        assertNull(Staatsgeld.parseEuCases("{\"format\":2}"))
        assertNull(Staatsgeld.parseEuCases("kaputt"))
    }

    @Test
    fun evaluationWindowYearsAndLoans() {
        val heute = LocalDate.of(2026, 11, 14)
        // The last twelve complete months: November 2025 to October 2026; before that November 2024 to October 2025
        val p = listOf(
            Staatsgeld.Posten(Quelle.USA, Art.AUFTRAG, 2026, 10, 600.0, "USD"),
            Staatsgeld.Posten(Quelle.USA, Art.AUFTRAG, 2025, 11, 300.0, "USD"),
            // current month does not count yet
            Staatsgeld.Posten(Quelle.USA, Art.AUFTRAG, 2026, 11, 5000.0, "USD"),
            Staatsgeld.Posten(Quelle.USA, Art.ZUSCHUSS, 2026, 2, 100.0, "USD"),
            Staatsgeld.Posten(Quelle.USA, Art.KREDIT, 2026, 3, 7000.0, "USD"),
            Staatsgeld.Posten(Quelle.USA, Art.AUFTRAG, 2025, 5, 450.0, "USD"),
            Staatsgeld.Posten(Quelle.USA, Art.AUFTRAG, 2024, 12, 200.0, "USD"),
            Staatsgeld.Posten(Quelle.TED, Art.AUFTRAG, 2026, 1, 100.0, "EUR", "Bundesamt"),
            Staatsgeld.Posten(Quelle.TED, Art.AUFTRAG, 2026, 2, 50.0, "EUR", "Bundesamt"),
            Staatsgeld.Posten(Quelle.UK, Art.AUFTRAG, 2026, 2, 999.0, "XXX"),
            Staatsgeld.Posten(Quelle.EU, Art.ZUSCHUSS, 2025, 0, 400.0, "EUR"),
        )
        val kurs = { w: String -> when (w) { "USD" -> 1.0; "EUR" -> 2.0; else -> null } }
        val s = Staatsgeld.evaluate(p, heute, kurs, extraAuftraggeber = listOf("DoD" to 900.0), extraProgramme = listOf("Forschung" to 50.0), programmeEu = listOf("Horizon" to 70.0))!!
        // Contracts 600 + 300 + 2 * 150 = 1200, grants 100; loan not in the sum
        assertEquals(1300.0, s.zwoelf, 1e-9)
        assertEquals(1200.0, s.auftraege, 1e-9)
        assertEquals(100.0, s.zuschuesse, 1e-9)
        assertEquals(7000.0, s.kredite, 1e-9)
        // Before: 450 in May 2025 (December 2024 lies in the window before: 200)
        assertEquals(650.0, s.vorher!!, 1e-9)
        assertEquals((1300.0 / 650.0 - 1) * 100, s.aenderung!!, 1e-9)
        // Years without the current one, EU budget in euros converted: 2025 = 300 + 450 + 800, 2024 = 200
        assertEquals(listOf(2024 to 200.0, 2025 to 1550.0), s.jahre)
        // Source without rate stays out of the calculation, the rows name USA, TED and EU
        assertEquals(listOf(Quelle.USA, Quelle.TED, Quelle.EU), s.zeilen.map { it.quelle })
        assertEquals(2025, s.zeilen.last().jahr)
        assertEquals(800.0, s.zeilen.last().zuschuesse, 1e-9)
        // Contracting bodies: US agency and buyers from TED (twelve months), by amount
        assertEquals(listOf("DoD" to 900.0, "Bundesamt" to 300.0), s.auftraggeber)
        assertEquals(listOf("Horizon" to 70.0, "Forschung" to 50.0), s.programme)
    }

    @Test
    fun evaluationWithoutDataIsNull() {
        val heute = LocalDate.of(2026, 11, 14)
        assertNull(Staatsgeld.evaluate(emptyList(), heute, { 1.0 }))
        // Only items without rate
        assertNull(Staatsgeld.evaluate(listOf(Staatsgeld.Posten(Quelle.UK, Art.AUFTRAG, 2026, 2, 5.0, "GBP")), heute, usd = { null }))
        // Only old items: no amount in twelve months, but a year to display
        val alt = Staatsgeld.evaluate(listOf(Staatsgeld.Posten(Quelle.USA, Art.AUFTRAG, 2023, 5, 80.0, "USD")), heute, usd = { 1.0 })!!
        assertEquals(0.0, alt.zwoelf, 1e-9)
        assertNull(alt.aenderung)
        assertEquals(listOf(2023 to 80.0), alt.jahre)
    }

    @Test
    fun europeanLegalFormsAndForeignNames() {
        val telekom = FirmaName.keyOf(listOf("Deutsche Telekom"))
        assertTrue(Staatsgeld.fitsTo("Deutsche Telekom GmbH", telekom))
        assertTrue(Staatsgeld.fitsTo("DEUTSCHE TELEKOM AG", telekom))
        assertTrue(Staatsgeld.fitsTo("Deutsche Telekom Services GmbH & Co. KG", telekom))
        // Own companies with the name as prefix and subsidiary under a foreign suffix do not count
        assertFalse(Staatsgeld.fitsTo("Deutsche Telekom Security GmbH", telekom))
        assertFalse(Staatsgeld.fitsTo("Telekom Austria AG", telekom))
        assertFalse(Staatsgeld.fitsTo("Schneider und Partner Computervernetzung GmbH", telekom))
        assertFalse(Staatsgeld.fitsTo("Deutsche Telekom GmbH", emptyList()))
    }

    @Test
    fun shareOfRevenue() {
        assertEquals(10.0, Staatsgeld.shareOf(100.0, 1000.0)!!, 1e-9)
        assertNull(Staatsgeld.shareOf(100.0, null))
        assertNull(Staatsgeld.shareOf(100.0, 0.0))
        assertNull(Staatsgeld.shareOf(0.0, 1000.0))
        // Multi-year amounts can exceed revenue, then no share
        assertNull(Staatsgeld.shareOf(2000.0, 1000.0))
    }

    @Test
    fun dollarsPerCurrency() {
        val fx = mapOf("USD" to 1.1, "GBP" to 0.85)
        assertEquals(1.0, usdPerUnitForPublicFunds("USD", fx)!!, 1e-9)
        assertEquals(1.1, usdPerUnitForPublicFunds("EUR", fx)!!, 1e-9)
        assertEquals(1.1 / 0.85, usdPerUnitForPublicFunds("GBP", fx)!!, 1e-9)
        assertNull(usdPerUnitForPublicFunds("JPY", fx))
        assertNull(usdPerUnitForPublicFunds("EUR", emptyMap()))
    }

    @Test
    fun textsEqualInBothLanguages() {
        assertEquals(StaatsgeldTexte.keyOf(true), StaatsgeldTexte.keyOf(false))
        for (k in StaatsgeldTexte.keyOf(true)) {
            for (deutsch in listOf(true, false)) {
                val t = StaatsgeldTexte.text(deutsch, k)
                assertTrue(k, t.isNotBlank())
                assertFalse(k, t.contains('—') || t.contains(';'))
            }
        }
        // Every source has a name and a note
        for (q in Quelle.values()) {
            assertTrue(q.name, "q.${q.name}" in StaatsgeldTexte.keyOf(true))
            assertTrue(q.name, "q.${q.name}.hinweis" in StaatsgeldTexte.keyOf(true))
        }
        assertEquals("1,2 Mrd. in 12 Monaten", StaatsgeldTexte.text(true, "kern.zwoelf", listOf("1,2 Mrd.")))
        assertEquals("EU budget 2025", StaatsgeldTexte.text(false, "q.EU", listOf("2025")))
    }
}
