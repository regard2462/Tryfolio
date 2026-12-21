package app.tryfolio.engine

import app.tryfolio.engine.ChartEreignisse.Art
import app.tryfolio.engine.ChartEreignisse.Ereignis
import app.tryfolio.i18n.Welle1SecTexte
import app.tryfolio.market.AchtK
import app.tryfolio.market.AchtKAbruf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// [0912 Agent K1] Dilution sharpened on real wordings (numbers with a period, abbreviations with a period, amount on the cover page),
// cover page checkbox for error correction in inline XBRL, events in the chart's event sheet. The texts are our own phrasing, not copies.
class Fassung0912K1Test {

    // ------------------------------------------------------------ ATM

    // Structure of a prospectus supplement: amount on the cover page, then program in quotation marks, a number with a period, contract with another name
    private val ergaenzung = "SUPPLEMENT NO. 4 DATED JUNE 2, 2027 To Prospectus dated March 1, 2027 Filed pursuant to Rule 424(b)(5) BEISPIEL HOLDINGS, INC. " +
        "Up to \$3,250,000 Common Stock This supplement relates to our “at the market offering” program and raises the amount of shares of common " +
        "stock, par value \$0.0001 per share, that we may sell from time to time through Muster Securities & Co., LLC (the “Agent”) under our At Market " +
        "Issuance Sales Agreement, dated March 1, 2027."

    @Test
    fun numberWithDotDoesNotBreakTheSentence() {
        val a = VerwaesserungText.detectAtmProgram(ergaenzung)
        assertNotNull(a)
        // Amount is on the cover page, far ahead of the contract
        assertEquals(3_250_000.0, a!!.betrag!!, 1.0)
    }

    @Test
    fun abbreviationsWithDotDoNotBreak() {
        val t = "We entered into an at the market offering program through H.C. Muster & Co., LLC, as sales agent of our common stock, and a Sales Agreement with them dated March 2, 2027."
        assertNotNull(VerwaesserungText.detectAtmProgram(t))
    }

    @Test
    fun creditLineOnCoverPageIsNoAtmAmount() {
        val t = "Item 1.01 Entry into a Material Definitive Agreement. Up to \$20,000,000 may be drawn under the revolving credit facility. The company also entered into an " +
            "at the market sales agreement with Muster Securities LLC to sell shares of its common stock from time to time."
        val a = VerwaesserungText.detectAtmProgram(t)
        assertNotNull(a)
        assertNull(a!!.betrag)
    }

    @Test
    fun bareAtTheMarketWithoutSharesStillNotEnough() {
        assertNull(VerwaesserungText.detectAtmProgram("Orders are executed at the market price on the exchange."))
        assertNull(VerwaesserungText.detectAtmProgram("The bank trades its own bonds at the market. No sales agreement is involved."))
    }

    // ------------------------------------------------------------ cover page checkbox

    private fun dayOf(name: String, format: String, inhalt: String) =
        "<ix:nonNumeric contextRef=\"c-1\" name=\"$name\" format=\"$format\" id=\"f-1\">$inhalt</ix:nonNumeric>"

    @Test
    fun boxChecked() {
        val html = "<html>" + dayOf("dei:DocumentFinStmtErrorCorrectionFlag", "ixt:fixed-true", "&#9746;") +
            dayOf("dei:DocumentFinStmtRestatementRecoveryAnalysisFlag", "ixt:fixed-true", "&#9746;") + "</html>"
        assertEquals(BerichtKorrektur.KORREKTUR or BerichtKorrektur.RUECKFORDERUNG, BerichtKorrektur.readFrom(html))
    }

    @Test
    fun onlyCorrectionBoxChecked() {
        val html = dayOf("dei:DocumentFinStmtErrorCorrectionFlag", "ixt:booleantrue", "x") + dayOf("dei:DocumentFinStmtRestatementRecoveryAnalysisFlag", "ixt:booleanfalse", "x")
        assertEquals(BerichtKorrektur.KORREKTUR, BerichtKorrektur.readFrom(html))
    }

    @Test
    fun boxUncheckedOrMissing() {
        // Apple, Microsoft and Super Micro have the first checkbox unchecked
        assertEquals(0, BerichtKorrektur.readFrom(dayOf("dei:DocumentFinStmtErrorCorrectionFlag", "ixt:fixed-false", "&#9744;")))
        assertEquals(0, BerichtKorrektur.readFrom("<ix:nonNumeric name=\"dei:EntityRegistrantName\">Beispiel</ix:nonNumeric>"))
        assertEquals(0, BerichtKorrektur.readFrom(""))
    }

    @Test
    fun checkboxFieldWithoutFormatReadsTheCharacter() {
        assertEquals(BerichtKorrektur.KORREKTUR, BerichtKorrektur.readFrom("<ix:nonNumeric name='dei:DocumentFinStmtErrorCorrectionFlag' format='ixt-sec:boolballotbox'>&#9746;</ix:nonNumeric>"))
        assertEquals(0, BerichtKorrektur.readFrom("<ix:nonNumeric name='dei:DocumentFinStmtErrorCorrectionFlag' format='ixt-sec:boolballotbox'>&#9744;</ix:nonNumeric>"))
    }

    // ------------------------------------------------------------ warning signs from reports read

    private val liste = listOf(
        AchtK.Meldung("0001-26-000001", "10-K/A", "2026-10-02", emptySet(), "form10ka.htm"),
        AchtK.Meldung("0001-26-000002", "10-Q", "2026-08-01", emptySet(), "form10q.htm"),
        AchtK.Meldung("0001-26-000004", "10-K", "2026-03-01", emptySet(), "form10k.htm"),
        AchtK.Meldung("0001-26-000003", "8-K", "2026-07-01", setOf("5.02"), "form8k.htm"),
        AchtK.Meldung("0001-20-000009", "10-K", "2020-03-01", emptySet(), "alt.htm"),
    )

    @Test
    fun candidatesAreUnreadAnnualReportsOfLastTwoYears() {
        val heute = LocalDate.of(2026, 12, 9)
        // 10-Q do not carry the checkboxes, 8-K and old reports do not count
        val k = AchtK.reportCandidates(liste, heute, emptySet(), 3)
        assertEquals(listOf("0001-26-000001", "0001-26-000004"), k.map { it.accession })
        val schon = setOf(AchtK.detailKey("0001-26-000001", AchtK.Art.BERICHT_KORREKTUR))
        assertEquals(listOf("0001-26-000004"), AchtK.reportCandidates(liste, heute, schon, 3).map { it.accession })
    }

    @Test
    fun reportWithoutCheckIsNoWarningSign() {
        val heute = LocalDate.of(2026, 12, 9)
        val d = mapOf(AchtK.detailKey("0001-26-000001", AchtK.Art.BERICHT_KORREKTUR) to AchtK.Detail(form = "10-K/A", routine = true))
        assertTrue(AchtK.reportRestatements(liste, heute, d).isEmpty())
    }

    @Test
    fun severalCheckedReportsAreOneWarningSign() {
        val heute = LocalDate.of(2026, 12, 9)
        val d = mapOf(
            AchtK.detailKey("0001-26-000001", AchtK.Art.BERICHT_KORREKTUR) to AchtK.Detail(form = "10-K/A", ernst = true),
            AchtK.detailKey("0001-26-000004", AchtK.Art.BERICHT_KORREKTUR) to AchtK.Detail(form = "10-K"),
        )
        val w = AchtK.reportRestatements(liste, heute, d)
        assertEquals(1, w.size)
        assertEquals("0001-26-000001", w[0].accession)
        assertEquals(2, w[0].detail!!.anzahl)
        assertTrue(AchtK.countsMetric(w[0]))
        // severe with a recovery analysis
        assertTrue(AchtK.isSevere(w[0]))
        assertEquals(1, AchtK.countOf(w))
        // the same list also goes through the general warning sign calculation
        assertEquals(1, AchtK.warningFlagsCard(liste, heute, emptyMap(), d).count { it.art == AchtK.Art.BERICHT_KORREKTUR })
    }

    @Test
    fun eightKAnnouncementNotCountedTwice() {
        val heute = LocalDate.of(2026, 12, 9)
        val mit = liste + AchtK.Meldung("0001-26-000007", "8-K", "2026-09-20", setOf("4.02"), "form8k402.htm")
        val d = mapOf(AchtK.detailKey("0001-26-000001", AchtK.Art.BERICHT_KORREKTUR) to AchtK.Detail(form = "10-K/A", ernst = true))
        val w = AchtK.reportRestatements(mit, heute, d)
        // Row stays (shows the recovery analysis) but does not count, because Item 4.02 already reports the same restatement
        assertEquals(1, w.size)
        assertFalse(AchtK.countsMetric(w[0]))
        assertEquals(0, AchtK.countOf(w))
        // an 8-K 4.02 long before does not belong to it
        val alt = liste + AchtK.Meldung("0001-26-000008", "8-K", "2026-01-05", setOf("4.02"), "form8k402b.htm")
        assertTrue(AchtK.countsMetric(AchtK.reportRestatements(alt, heute, d)[0]))
    }

    @Test
    fun coverPageReadOnlyPastTheCheckboxes() {
        val filler = " ".repeat(200_000)
        val html = filler + dayOf("dei:DocumentFinStmtErrorCorrectionFlag", "ixt:fixed-true", "x") +
            dayOf("dei:DocumentFinStmtRestatementRecoveryAnalysisFlag", "ixt:fixed-true", "x") + " ".repeat(2_000_000)
        val roh = AchtKAbruf.parseCoverPage(java.io.ByteArrayInputStream(html.toByteArray())).bytes
        assertTrue("Lesen endet kurz hinter den Haken, war " + roh.size, roh.size < 230_000)
        assertEquals(BerichtKorrektur.KORREKTUR or BerichtKorrektur.RUECKFORDERUNG, BerichtKorrektur.readFrom(String(roh, Charsets.UTF_8)))
    }

    @Test
    fun checkboxesAtChunkBoundaryAreFound() {
        // The name lies across the boundary of the first read chunk (16 384 bytes)
        val html = " ".repeat(16_384 - 30) + dayOf("dei:DocumentFinStmtErrorCorrectionFlag", "ixt:fixed-true", "x") + " ".repeat(100_000)
        val roh = AchtKAbruf.parseCoverPage(java.io.ByteArrayInputStream(html.toByteArray())).bytes
        assertEquals(BerichtKorrektur.KORREKTUR, BerichtKorrektur.readFrom(String(roh, Charsets.UTF_8)))
        assertTrue(roh.size < 60_000)
    }

    @Test
    fun withoutCheckboxReadUpToLimit() {
        val d = AchtKAbruf.parseCoverPage(java.io.ByteArrayInputStream(ByteArray(BerichtKorrektur.LESE_BYTES + 500_000) { 32 }))
        assertTrue(d.abgeschnitten)
        assertFalse(BerichtKorrektur.isTagged(String(d.bytes, Charsets.UTF_8)))
        // End before the boundary without checkbox: not cut off, the report is simply not tagged
        assertFalse(AchtKAbruf.parseCoverPage(java.io.ByteArrayInputStream(ByteArray(300_000) { 32 })).abgeschnitten)
    }

    @Test
    fun checkboxesBeyondTwoAndHalfMegabytesReadWithoutHoldingReport() {
        val html = " ".repeat(3_100_000) + dayOf("dei:DocumentFinStmtErrorCorrectionFlag", "ixt:fixed-true", "x") +
            dayOf("dei:DocumentFinStmtRestatementRecoveryAnalysisFlag", "ixt:fixed-true", "x") + " ".repeat(3_000_000)
        val d = AchtKAbruf.parseCoverPage(java.io.ByteArrayInputStream(html.toByteArray()))
        assertFalse(d.abgeschnitten)
        assertTrue("Fenster klein, war " + d.bytes.size, d.bytes.size < 20_000)
        assertEquals(BerichtKorrektur.KORREKTUR or BerichtKorrektur.RUECKFORDERUNG, BerichtKorrektur.readFrom(String(d.bytes, Charsets.UTF_8)))
    }

    @Test
    fun truncatedReadWithoutCheckboxIsNoFinding() {
        assertFalse(BerichtKorrektur.isTagged("<html>nur der Anfang eines langen Berichts</html>"))
        assertTrue(BerichtKorrektur.isTagged(dayOf("dei:DocumentFinStmtErrorCorrectionFlag", "ixt:fixed-false", "&#9744;")))
    }

    @Test
    fun textsInBothLanguages() {
        for (de in listOf(true, false)) {
            assertFalse(Welle1SecTexte.text(de, "art.BERICHT_KORREKTUR").isNullOrBlank())
            assertFalse(Welle1SecTexte.text(de, "erkl.BERICHT_KORREKTUR").isNullOrBlank())
            assertTrue(Welle1SecTexte.reportDetail(de, "10-k/a", true)!!.contains("10-K/A"))
            assertFalse(Welle1SecTexte.reportDetail(de, "10-Q", false)!!.contains("{0}"))
        }
    }

    // ------------------------------------------------------------ upcoming events in the event sheet

    @Test
    fun futureDatesDoNotBelongToCandleDate() {
        val kerze = LocalDate.of(2026, 12, 8).toEpochDay()
        val zahlen = Ereignis(LocalDate.of(2027, 2, 24).toEpochDay(), Art.TERMIN, "Quartalszahlen, Termin")
        val heutigerTermin = Ereignis(kerze, Art.TERMIN, "Ex-Dividendentag, Termin")
        val news = Ereignis(kerze, Art.NEWS, "Schlagzeile")
        assertTrue(ChartEreignisseZusatz.isComingUp(zahlen, kerze))
        assertFalse(ChartEreignisseZusatz.isComingUp(heutigerTermin, kerze))
        assertFalse(ChartEreignisseZusatz.isComingUp(news, kerze))
        // a future event of another kind (e.g. a dividend) is not an event of this kind
        assertFalse(ChartEreignisseZusatz.isComingUp(Ereignis(kerze + 90, Art.DIVIDENDE, "x"), kerze))
    }
}
