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

// Welle 1 SEC [0.88]: Form 10 (10-12B, 10-12G) und S-4/F-4 als Ereigniszeile, 8-K Item 1.02 und 2.03 als Warnzeichen, 13F-HR/A NEW HOLDINGS,
// Wertpapierleihe im N-PORT, Absicht aus Item 4 der Schedule 13D, 10b5-1 in den Fussnoten von Form 4.
// Die Listen unter sec/welle1_*_submissions.json sind echte Antworten von data.sec.gov/submissions (HyOrc Corp, MOBIX LABS auf Zeilen ab
// 2022-06 gekuerzt, Phoenix Asset Management Partners), abgerufen am 08.12.2026 mit der Kennung "Tryfolio/0.88". Die Dokumente bei
// www.sec.gov (Form 4, Schedule 13D, N-PORT, primary_doc.xml der 13F) waren mit dieser Kennung nicht abrufbar (403, nichts umgangen):
// Die XML-Ausschnitte in den Tests unten sind nach den Elementnamen der SEC nachgebaut und keine echten Dateien.
class Fassung088Welle1SecTest {

    private fun res(name: String): String = javaClass.getResourceAsStream("/sec/$name")!!.readBytes().toString(Charsets.UTF_8)

    private val hyorc by lazy { AchtK.meldungen(res("welle1_hyorc_submissions.json")) }
    private val mobix by lazy { AchtK.meldungen(res("welle1_mobix_submissions.json")) }
    private val heute = LocalDate.of(2026, 12, 8)

    @Test fun anmeldungNachForm10WirdEreignis() {
        val e = AchtK.formEreignisse(hyorc, heute)
        val a = e.single { it.art == AchtK.EreignisArt.ABSPALTUNG }
        assertEquals("2025-09-22", a.tag)
        assertEquals("10-12G", a.form)
        // Die Anmeldung und fuenf Aenderungen (10-12G/A bis 2026-03-23) sind ein Ereignis
        assertEquals(6, a.anzahl)
        // Das Formular 15-12G von 2021 liegt ausserhalb von 24 Monaten und ist kein Ereignis dieser Art
        assertEquals(1, e.size)
    }

    @Test fun fusionsanmeldungFasstAenderungenZusammen() {
        val e = AchtK.formEreignisse(mobix, LocalDate.of(2023, 12, 1)).single { it.art == AchtK.EreignisArt.FUSIONSANMELDUNG }
        assertEquals("2023-04-10", e.tag)
        assertEquals("S-4", e.form)
        assertEquals(4, e.anzahl)
        // Ein Jahr spaeter ist das Ereignis aus dem Fenster
        assertTrue(AchtK.formEreignisse(mobix, LocalDate.of(2026, 12, 8)).none { it.art == AchtK.EreignisArt.FUSIONSANMELDUNG })
    }

    @Test fun kuendigungOhneNeueVereinbarungIstWarnzeichen() {
        val w = AchtK.warnzeichen(hyorc, heute, emptyMap()).single { it.art == Art.KUENDIGUNG }
        assertEquals("2026-10-26", w.tag)
        assertTrue(AchtK.zaehlt(w))
        assertFalse(AchtK.schwer(w))
        assertNull(w.detail?.routine?.takeIf { it })
    }

    @Test fun kuendigungMitNeuerVereinbarungIstErsatzUndSchuldenSindZusammengefasst() {
        val w = AchtK.warnzeichen(mobix, heute, emptyMap())
        // 2026-05-19: 1.01 + 1.02 + 2.03 in einer Meldung: Ersatz, zaehlt nicht; 2026-10-19 und 2026-11-13: 1.02 allein
        val k = w.filter { it.art == Art.KUENDIGUNG }
        assertEquals(setOf("2026-11-13", "2026-10-19", "2026-05-19"), k.map { it.tag }.toSet())
        assertTrue(k.single { it.tag == "2026-05-19" }.detail!!.routine)
        assertFalse(AchtK.zaehlt(k.single { it.tag == "2026-05-19" }))
        assertTrue(AchtK.zaehlt(k.single { it.tag == "2026-10-19" }))
        // 2.03 steht als eine Zeile mit der Zahl der Meldungen der letzten zwoelf Monate (2026-04-03, 05-19, 06-26, 08-28)
        val s = w.single { it.art == Art.NEUE_SCHULD }
        assertEquals("2026-08-28", s.tag)
        assertEquals(4, s.detail!!.anzahl)
        assertFalse(s.detail!!.routine)
        assertTrue(AchtK.zaehlt(s))
    }

    @Test fun schuldenGrosserFirmenSindRoutine() {
        val liste = mobix + AchtK.Meldung("0000000000-26-000001", "S-3ASR", "2026-03-01", emptySet(), "x.htm")
        val s = AchtK.warnzeichen(liste, heute, emptyMap()).single { it.art == Art.NEUE_SCHULD }
        assertTrue(s.detail!!.routine)
        assertFalse(AchtK.zaehlt(s))
    }

    @Test fun kuendigungBeimVollzugEinerUebernahmeZaehltNicht() {
        val m = AchtK.Meldung("0000000000-26-000002", "8-K", "2026-11-01", setOf("1.02", "2.01", "5.01"), "x.htm")
        assertFalse(Art.KUENDIGUNG in AchtK.arten(m))
    }

    @Test fun textePaarweise() {
        assertEquals(Welle1SecTexte.schluessel(true), Welle1SecTexte.schluessel(false))
        assertEquals("Item 2.03: 4 in 12 Monaten", Welle1SecTexte.detail(true, "NEUE_SCHULD", 4, false))
        assertEquals("Item 2.03: 4 in 12 months, large company, does not count", Welle1SecTexte.detail(false, "NEUE_SCHULD", 4, true))
        assertNull(Welle1SecTexte.detail(true, "KUENDIGUNG", 1, false))
        assertNotNull(Welle1SecTexte.detail(false, "KUENDIGUNG", 1, true))
    }

    // ------------------------------------------------------------ 13F-HR/A

    @Test fun berichtigungenAusDerListe() {
        val liste = Edgar13f.nachtraege(res("welle1_phoenix_submissions.json"))
        assertEquals(listOf("0001685660-26-000021", "0001685660-26-000022"), liste.map { it.accession })
        assertTrue(liste.all { it.stichtag == "2024-12-31" && it.eingang == "2026-10-06" })
        // Die erste Meldung zum Stichtag steht weiter nur in meldungen (13F-HR)
        val hr = Edgar13f.meldungen(res("welle1_phoenix_submissions.json")).first { it.stichtag == "2024-12-31" }
        assertEquals("0001685660-26-000017", hr.accession)
        assertTrue(liste.all { it.eingang >= hr.eingang })
    }

    @Test fun artDerBerichtigung() {
        val kopf = "<edgarSubmission xmlns=\"http://www.sec.gov/edgar/thirteenffiler\"><formData><coverPage><isAmendment>true</isAmendment><amendmentNo>1</amendmentNo>" +
            "<amendmentInfo><amendmentType>NEW HOLDINGS</amendmentType></amendmentInfo></coverPage></formData></edgarSubmission>"
        assertEquals("NEW HOLDINGS", Edgar13f.nachtragsArt(kopf))
        assertEquals("RESTATEMENT", Edgar13f.nachtragsArt(kopf.replace("NEW HOLDINGS", "RESTATEMENT")))
        assertEquals("", Edgar13f.nachtragsArt("<edgarSubmission></edgarSubmission>"))
    }

    @Test fun nachgemeldetePositionenWerdenGekennzeichnet() {
        fun p(cusip: String, wert: Double, stueck: Double) = Investoren.Position("Firma $cusip", "K$cusip", cusip, wert, stueck)
        val basis = listOf(p("AAA", 500.0, 50.0), p("BBB", 100.0, 10.0))
        val ohne = Edgar13f.mitNachtrag(basis, emptyList())
        assertEquals(basis, ohne)
        val mit = Edgar13f.mitNachtrag(basis, listOf(p("CCC", 900.0, 90.0), p("BBB", 20.0, 2.0)))
        assertEquals(listOf("CCC", "AAA", "BBB"), mit.map { it.cusip })
        assertTrue(mit.first { it.cusip == "CCC" }.nachgemeldet)
        assertFalse(mit.first { it.cusip == "AAA" }.nachgemeldet)
        // eine Position, die schon in der ersten Meldung stand, wird nur aufgestockt
        val b = mit.first { it.cusip == "BBB" }
        assertEquals(120.0, b.wert, 0.0)
        assertEquals(12.0, b.stueck, 0.0)
        assertFalse(b.nachgemeldet)
    }

    // ------------------------------------------------------------ N-PORT

    @Test fun wertpapierleiheAlsAttributOderElement() {
        fun pos(name: String, wert: Double, leihe: String) =
            "<invstOrSec><name>$name</name><title>$name</title><cusip>000000000</cusip><valUSD>$wert</valUSD><pctVal>${wert / 10}</pctVal><assetCat>EC</assetCat>$leihe</invstOrSec>"
        val attr = "<securityLending><loanByFundCondition isLoanByFund=\"Y\" loanVal=\"25.5\"/></securityLending>"
        val elem = "<securityLending><isLoanByFund>Y</isLoanByFund><loanVal>50</loanVal></securityLending>"
        val nein = "<securityLending><loanByFundCondition isLoanByFund=\"N\"/></securityLending>"
        val xml = "<invstOrSecs>" + pos("A", 500.0, attr) + pos("B", 300.0, elem) + pos("C", 200.0, nein) + "</invstOrSecs><seriesName>X ETF</seriesName><seriesId>S1</seriesId><repPdDate>2026-09-30</repPdDate>"
        val e = NportBestand.lesen(xml)!!
        assertEquals(0.0755, e.verliehen!!, 1e-9)
        // Ohne Leihe keine Angabe
        assertNull(NportBestand.lesen(xml.replace("loanVal=\"25.5\"", "loanVal=\"0\"").replace("<loanVal>50</loanVal>", "<loanVal>0</loanVal>"))!!.verliehen)
    }

    // ------------------------------------------------------------ Schedule 13D Item 4

    private fun item4(text: String) = "<edgarSubmission><formData><items1To7><item4><transactionPurpose>$text</transactionPurpose></item4></items1To7></formData></edgarSubmission>"

    @Test fun absichtAktivistischTrotzStandardsatz() {
        val t = "The Reporting Persons sent a letter to the Board of Directors requesting a review of strategic alternatives. " +
            "The Reporting Persons may from time to time acquire additional shares or dispose of shares."
        val (klasse, satz) = SecFormen.absicht(SecFormen.item4(item4(t)))
        assertEquals("AKTIVISTISCH", klasse)
        assertEquals("The Reporting Persons sent a letter to the Board of Directors requesting a review of strategic alternatives.", satz)
    }

    @Test fun absichtUebernahme() {
        val t = "On March 3, 2026, the Reporting Persons submitted a non-binding proposal to acquire all of the outstanding shares of the Issuer for $12.00 per share in cash."
        assertEquals("UEBERNAHME", SecFormen.absicht(SecFormen.item4(item4(t))).first)
    }

    @Test fun absichtPassivNurAusFesterAussage() {
        val passiv = "The shares were acquired solely for investment purposes. The Reporting Persons may from time to time review their investment and may engage in discussions with management."
        val (k, s) = SecFormen.absicht(SecFormen.item4(item4(passiv)))
        assertEquals("PASSIV", k)
        assertEquals("The shares were acquired solely for investment purposes.", s)
        // Nur Vorbehalte: keine Einstufung
        assertEquals("-" to "", SecFormen.absicht("The Reporting Persons may engage in discussions with the Board and reserve the right to nominate directors."))
        assertEquals("-" to "", SecFormen.absicht(""))
    }

    @Test fun absichtWirdBeimLesenDerMeldungGespeichert() {
        val xml = "<edgarSubmission><submissionType>SCHEDULE 13D</submissionType><issuerCik>0000001234</issuerCik><issuerName>Beispiel Corp</issuerName>" +
            "<item4><transactionPurpose>The Reporting Person has nominated two candidates for election to the Board.</transactionPurpose></item4>" +
            "<reportingPersonName>Muster Capital LP</reportingPersonName><classPercent>6.1</classPercent></edgarSubmission>"
        val h = SecFormen.schedule13(xml, "SCHEDULE 13D", "0001-26-000001", "2026-11-01").single()
        assertEquals("AKTIVISTISCH", h.absicht)
        // 13G zeigt keine Absicht
        assertEquals("", SecFormen.schedule13(xml.replace("SCHEDULE 13D", "SCHEDULE 13G"), "SCHEDULE 13G", "0001-26-000002", "2026-11-01").single().absicht)
    }

    // ------------------------------------------------------------ Form 4: 10b5-1

    private val kopf = "<ownershipDocument><issuer><issuerCik>0001234567</issuerCik><issuerName>Beispiel Corp</issuerName><issuerTradingSymbol>bsp</issuerTradingSymbol></issuer>" +
        "<reportingOwner><reportingOwnerId><rptOwnerName>Muster Anna</rptOwnerName></reportingOwnerId><reportingOwnerRelationship><isOfficer>1</isOfficer>" +
        "<officerTitle>CFO</officerTitle></reportingOwnerRelationship></reportingOwner><nonDerivativeTable><nonDerivativeTransaction>" +
        "<transactionDate><value>2022-03-01</value></transactionDate><transactionCoding><transactionCode>S</transactionCode></transactionCoding>" +
        "<transactionAmounts><transactionShares><value>100</value></transactionShares><transactionPricePerShare><value>10</value></transactionPricePerShare></transactionAmounts>" +
        "<postTransactionAmounts><sharesOwnedFollowingTransaction><value>900</value></sharesOwnedFollowingTransaction></postTransactionAmounts>" +
        "<ownershipNature><directOrIndirectOwnership><value>D</value></directOrIndirectOwnership></ownershipNature></nonDerivativeTransaction></nonDerivativeTable>"

    @Test fun planAusFussnoteNurOhneKaestchen() {
        val mitNotiz = kopf + "<footnotes><footnote id=\"F1\">The sales were effected pursuant to a Rule 10b5-1 trading plan adopted on January 3, 2022.</footnote></footnotes></ownershipDocument>"
        assertTrue(SecInsider.form4(mitNotiz, "0001-22-000001", "2022-03-02").single().plan)
        // Kaestchen ausdruecklich leer: es gilt das Kaestchen
        assertFalse(SecInsider.form4(mitNotiz.replace("</ownershipDocument>", "<aff10b5One>0</aff10b5One></ownershipDocument>"), "0001-22-000002", "2022-03-02").single().plan)
        // Kaestchen gesetzt
        assertTrue(SecInsider.form4(kopf + "<aff10b5One>1</aff10b5One></ownershipDocument>", "0001-22-000003", "2022-03-02").single().plan)
        // Verneinung in der Fussnote
        val nein = kopf + "<footnotes><footnote id=\"F1\">The sales were not made pursuant to a Rule 10b5-1 plan.</footnote></footnotes></ownershipDocument>"
        assertFalse(SecInsider.form4(nein, "0001-22-000004", "2022-03-02").single().plan)
    }
}
