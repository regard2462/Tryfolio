package app.tryfolio.market

import app.tryfolio.engine.NportBestand
import app.tryfolio.i18n.Welle1SecTexte
import app.tryfolio.market.AchtK.Art
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Wave 1 SEC [0.88]: Form 10 (10-12B, 10-12G) and S-4/F-4 as event row, 8-K Item 1.02 and 2.03 as warning signs, 13F-HR/A NEW HOLDINGS,
// securities lending in N-PORT, intent from Item 4 of Schedule 13D, 10b5-1 in the footnotes of Form 4.
// The lists under sec/welle1_*_submissions.json are real responses from data.sec.gov/submissions (HyOrc Corp, MOBIX LABS shortened to rows
// from 2022-06, Phoenix Asset Management Partners), fetched on 08.12.2026 with the user agent "Tryfolio/0.88". The documents at
// www.sec.gov (Form 4, Schedule 13D, N-PORT, primary_doc.xml of the 13F) could not be fetched with this user agent (403, nothing circumvented):
// The XML excerpts in the tests below are reconstructed from the SEC's element names and are not real files.
class Fassung088Welle1SecTest {

    private fun res(name: String): String = javaClass.getResourceAsStream("/sec/$name")!!.readBytes().toString(Charsets.UTF_8)

    private val hyorc by lazy { AchtK.messagesOf(res("welle1_hyorc_submissions.json")) }
    private val mobix by lazy { AchtK.messagesOf(res("welle1_mobix_submissions.json")) }
    private val heute = LocalDate.of(2026, 12, 8)

    @Test fun registrationByForm10BecomesEvent() {
        val e = AchtK.formEvents(hyorc, heute)
        val a = e.single { it.art == AchtK.EreignisArt.ABSPALTUNG }
        assertEquals("2025-09-22", a.tag)
        assertEquals("10-12G", a.form)
        // The registration and five amendments (10-12G/A up to 2026-03-23) are one event
        assertEquals(6, a.anzahl)
        // The form 15-12G of 2021 lies outside 24 months and is not an event of this kind
        assertEquals(1, e.size)
    }

    @Test fun mergerRegistrationSummarizesAmendments() {
        val e = AchtK.formEvents(mobix, LocalDate.of(2023, 12, 1)).single { it.art == AchtK.EreignisArt.FUSIONSANMELDUNG }
        assertEquals("2023-04-10", e.tag)
        assertEquals("S-4", e.form)
        assertEquals(4, e.anzahl)
        // One year later the event is out of the window
        assertTrue(AchtK.formEvents(mobix, LocalDate.of(2026, 12, 8)).none { it.art == AchtK.EreignisArt.FUSIONSANMELDUNG })
    }

    @Test fun terminationWithoutNewAgreementIsWarning() {
        val w = AchtK.warningFlagsCard(hyorc, heute, emptyMap()).single { it.art == Art.KUENDIGUNG }
        assertEquals("2026-10-26", w.tag)
        assertTrue(AchtK.countsMetric(w))
        assertFalse(AchtK.isSevere(w))
        assertNull(w.detail?.routine?.takeIf { it })
    }

    @Test fun terminationWithNewAgreementIsReplacementDebtGrouped() {
        val w = AchtK.warningFlagsCard(mobix, heute, emptyMap())
        // 2026-05-19: 1.01 + 1.02 + 2.03 in one filing: replacement, does not count; 2026-10-19 and 2026-11-13: 1.02 alone
        val k = w.filter { it.art == Art.KUENDIGUNG }
        assertEquals(setOf("2026-11-13", "2026-10-19", "2026-05-19"), k.map { it.tag }.toSet())
        assertTrue(k.single { it.tag == "2026-05-19" }.detail!!.routine)
        assertFalse(AchtK.countsMetric(k.single { it.tag == "2026-05-19" }))
        assertTrue(AchtK.countsMetric(k.single { it.tag == "2026-10-19" }))
        // 2.03 is one row with the number of filings of the last twelve months (2026-04-03, 05-19, 06-26, 08-28)
        val s = w.single { it.art == Art.NEUE_SCHULD }
        assertEquals("2026-08-28", s.tag)
        assertEquals(4, s.detail!!.anzahl)
        assertFalse(s.detail!!.routine)
        assertTrue(AchtK.countsMetric(s))
    }

    @Test fun debtOfLargeCompaniesIsRoutine() {
        val liste = mobix + AchtK.Meldung("0000000000-26-000001", "S-3ASR", "2026-03-01", emptySet(), "x.htm")
        val s = AchtK.warningFlagsCard(liste, heute, emptyMap()).single { it.art == Art.NEUE_SCHULD }
        assertTrue(s.detail!!.routine)
        assertFalse(AchtK.countsMetric(s))
    }

    @Test fun terminationAtAcquisitionCloseDoesNotCount() {
        val m = AchtK.Meldung("0000000000-26-000002", "8-K", "2026-11-01", setOf("1.02", "2.01", "5.01"), "x.htm")
        assertFalse(Art.KUENDIGUNG in AchtK.kindsOf(m))
    }

    @Test fun textsInPairs() {
        assertEquals(Welle1SecTexte.keyOf(true), Welle1SecTexte.keyOf(false))
        assertEquals("Item 2.03: 4 in 12 Monaten", Welle1SecTexte.eightKDetail(true, "NEUE_SCHULD", 4, false))
        assertEquals("Item 2.03: 4 in 12 months, large company, does not count", Welle1SecTexte.eightKDetail(false, "NEUE_SCHULD", 4, true))
        assertNull(Welle1SecTexte.eightKDetail(true, "KUENDIGUNG", 1, false))
        assertNotNull(Welle1SecTexte.eightKDetail(false, "KUENDIGUNG", 1, true))
    }

    // ------------------------------------------------------------ 13F-HR/A

    @Test fun correctionsFromList() {
        val liste = Edgar13f.amendments(res("welle1_phoenix_submissions.json"))
        assertEquals(listOf("0001685660-26-000021", "0001685660-26-000022"), liste.map { it.accession })
        assertTrue(liste.all { it.stichtag == "2024-12-31" && it.eingang == "2026-10-06" })
        // The first filing for the reporting date is still only in meldungen (13F-HR)
        val hr = Edgar13f.messagesOf(res("welle1_phoenix_submissions.json")).first { it.stichtag == "2024-12-31" }
        assertEquals("0001685660-26-000017", hr.accession)
        assertTrue(liste.all { it.eingang >= hr.eingang })
    }

    @Test fun kindOfTheCorrection() {
        val kopf = "<edgarSubmission xmlns=\"http://www.sec.gov/edgar/thirteenffiler\"><formData><coverPage><isAmendment>true</isAmendment><amendmentNo>1</amendmentNo>" +
            "<amendmentInfo><amendmentType>NEW HOLDINGS</amendmentType></amendmentInfo></coverPage></formData></edgarSubmission>"
        assertEquals("NEW HOLDINGS", Edgar13f.amendmentType(kopf))
        assertEquals("RESTATEMENT", Edgar13f.amendmentType(kopf.replace("NEW HOLDINGS", "RESTATEMENT")))
        assertEquals("", Edgar13f.amendmentType("<edgarSubmission></edgarSubmission>"))
    }

    @Test fun lateReportedPositionsAreMarked() {
        fun p(cusip: String, wert: Double, stueck: Double) = Investoren.Position("Firma $cusip", "K$cusip", cusip, wert, stueck)
        val basis = listOf(p("AAA", 500.0, 50.0), p("BBB", 100.0, 10.0))
        val ohne = Edgar13f.withAmendment(basis, emptyList())
        assertEquals(basis, ohne)
        val mit = Edgar13f.withAmendment(basis, listOf(p("CCC", 900.0, 90.0), p("BBB", 20.0, 2.0)))
        assertEquals(listOf("CCC", "AAA", "BBB"), mit.map { it.cusip })
        assertTrue(mit.first { it.cusip == "CCC" }.nachgemeldet)
        assertFalse(mit.first { it.cusip == "AAA" }.nachgemeldet)
        // a position that was already in the first filing is only increased
        val b = mit.first { it.cusip == "BBB" }
        assertEquals(120.0, b.wert, 0.0)
        assertEquals(12.0, b.stueck, 0.0)
        assertFalse(b.nachgemeldet)
    }

    // ------------------------------------------------------------ N-PORT

    @Test fun securitiesLendingAsAttributeOrElement() {
        fun positionOrValue(name: String, wert: Double, leihe: String) =
            "<invstOrSec><name>$name</name><title>$name</title><cusip>000000000</cusip><valUSD>$wert</valUSD><pctVal>${wert / 10}</pctVal><assetCat>EC</assetCat>$leihe</invstOrSec>"
        val attr = "<securityLending><loanByFundCondition isLoanByFund=\"Y\" loanVal=\"25.5\"/></securityLending>"
        val elem = "<securityLending><isLoanByFund>Y</isLoanByFund><loanVal>50</loanVal></securityLending>"
        val nein = "<securityLending><loanByFundCondition isLoanByFund=\"N\"/></securityLending>"
        val xml = "<invstOrSecs>" + positionOrValue("A", 500.0, attr) + positionOrValue("B", 300.0, elem) + positionOrValue("C", 200.0, nein) + "</invstOrSecs><seriesName>X ETF</seriesName><seriesId>S1</seriesId><repPdDate>2026-09-30</repPdDate>"
        val e = NportBestand.readFrom(xml)!!
        assertEquals(0.0755, e.verliehen!!, 1e-9)
        // Without lending no value
        assertNull(NportBestand.readFrom(xml.replace("loanVal=\"25.5\"", "loanVal=\"0\"").replace("<loanVal>50</loanVal>", "<loanVal>0</loanVal>"))!!.verliehen)
    }

    // ------------------------------------------------------------ Schedule 13D Item 4

    private fun extractItem4(text: String) = "<edgarSubmission><formData><items1To7><item4><transactionPurpose>$text</transactionPurpose></item4></items1To7></formData></edgarSubmission>"

    @Test fun activistIntentDespiteBoilerplate() {
        val t = "The Reporting Persons sent a letter to the Board of Directors requesting a review of strategic alternatives. " +
            "The Reporting Persons may from time to time acquire additional shares or dispose of shares."
        val (klasse, satz) = SecFormen.intentions(SecFormen.extractItem4(extractItem4(t)))
        assertEquals("AKTIVISTISCH", klasse)
        assertEquals("The Reporting Persons sent a letter to the Board of Directors requesting a review of strategic alternatives.", satz)
    }

    @Test fun takeoverIntent() {
        val t = "On March 3, 2026, the Reporting Persons submitted a non-binding proposal to acquire all of the outstanding shares of the Issuer for $12.00 per share in cash."
        assertEquals("UEBERNAHME", SecFormen.intentions(SecFormen.extractItem4(extractItem4(t))).first)
    }

    @Test fun passiveIntentOnlyFromFirmStatement() {
        val passiv = "The shares were acquired solely for investment purposes. The Reporting Persons may from time to time review their investment and may engage in discussions with management."
        val (k, s) = SecFormen.intentions(SecFormen.extractItem4(extractItem4(passiv)))
        assertEquals("PASSIV", k)
        assertEquals("The shares were acquired solely for investment purposes.", s)
        // Only reservations: no classification
        assertEquals("-" to "", SecFormen.intentions("The Reporting Persons may engage in discussions with the Board and reserve the right to nominate directors."))
        assertEquals("-" to "", SecFormen.intentions(""))
    }

    @Test fun intentIsStoredWhenReadingFiling() {
        val xml = "<edgarSubmission><submissionType>SCHEDULE 13D</submissionType><issuerCik>0000001234</issuerCik><issuerName>Beispiel Corp</issuerName>" +
            "<item4><transactionPurpose>The Reporting Person has nominated two candidates for election to the Board.</transactionPurpose></item4>" +
            "<reportingPersonName>Muster Capital LP</reportingPersonName><classPercent>6.1</classPercent></edgarSubmission>"
        val h = SecFormen.readSchedule13(xml, "SCHEDULE 13D", "0001-26-000001", "2026-11-01").single()
        assertEquals("AKTIVISTISCH", h.absicht)
        // 13G shows no intent
        assertEquals("", SecFormen.readSchedule13(xml.replace("SCHEDULE 13D", "SCHEDULE 13G"), "SCHEDULE 13G", "0001-26-000002", "2026-11-01").single().absicht)
    }

    // ------------------------------------------------------------ Form 4: 10b5-1

    private val kopf = "<ownershipDocument><issuer><issuerCik>0001234567</issuerCik><issuerName>Beispiel Corp</issuerName><issuerTradingSymbol>bsp</issuerTradingSymbol></issuer>" +
        "<reportingOwner><reportingOwnerId><rptOwnerName>Muster Anna</rptOwnerName></reportingOwnerId><reportingOwnerRelationship><isOfficer>1</isOfficer>" +
        "<officerTitle>CFO</officerTitle></reportingOwnerRelationship></reportingOwner><nonDerivativeTable><nonDerivativeTransaction>" +
        "<transactionDate><value>2022-03-01</value></transactionDate><transactionCoding><transactionCode>S</transactionCode></transactionCoding>" +
        "<transactionAmounts><transactionShares><value>100</value></transactionShares><transactionPricePerShare><value>10</value></transactionPricePerShare></transactionAmounts>" +
        "<postTransactionAmounts><sharesOwnedFollowingTransaction><value>900</value></sharesOwnedFollowingTransaction></postTransactionAmounts>" +
        "<ownershipNature><directOrIndirectOwnership><value>D</value></directOrIndirectOwnership></ownershipNature></nonDerivativeTransaction></nonDerivativeTable>"

    @Test fun planFromFootnoteOnlyWithoutCheckbox() {
        val mitNotiz = kopf + "<footnotes><footnote id=\"F1\">The sales were effected pursuant to a Rule 10b5-1 trading plan adopted on January 3, 2022.</footnote></footnotes></ownershipDocument>"
        assertTrue(SecInsider.parseForm4(mitNotiz, "0001-22-000001", "2022-03-02").single().plan)
        // Checkbox explicitly empty: the checkbox applies
        assertFalse(SecInsider.parseForm4(mitNotiz.replace("</ownershipDocument>", "<aff10b5One>0</aff10b5One></ownershipDocument>"), "0001-22-000002", "2022-03-02").single().plan)
        // Checkbox set
        assertTrue(SecInsider.parseForm4(kopf + "<aff10b5One>1</aff10b5One></ownershipDocument>", "0001-22-000003", "2022-03-02").single().plan)
        // Negation in the footnote
        val nein = kopf + "<footnotes><footnote id=\"F1\">The sales were not made pursuant to a Rule 10b5-1 plan.</footnote></footnotes></ownershipDocument>"
        assertFalse(SecInsider.parseForm4(nein, "0001-22-000004", "2022-03-02").single().plan)
    }
}
