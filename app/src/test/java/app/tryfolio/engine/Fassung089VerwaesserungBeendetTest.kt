package app.tryfolio.engine

import app.tryfolio.market.AchtK
import app.tryfolio.market.VerwaesserungAbruf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// [0.89 item 1] Ended ATM programs. The texts are phrased by ourselves following the usual wording (test fetches at EDGAR: IVDA, NNVC and
// BIAF show no termination, the programs are running; there were no 8-K filings with Item 1.02 for a Sales Agreement in recent years).
class Fassung089VerwaesserungBeendetTest {

    private val achtK102 = "Item 1.02 Termination of a Material Definitive Agreement. On November 12, 2026, Example Therapeutics, Inc. (the Company) delivered written notice " +
        "to Acme Securities LLC terminating the At Market Issuance Sales Agreement dated March 3, 2025. The Company has terminated the Sales Agreement effective " +
        "immediately and will not sell any further shares of its common stock under the Sales Agreement."

    private val bericht10Q = "On March 3, 2025, we entered into an at-the-market issuance sales agreement (the ATM Agreement) with Acme Securities LLC as sales agent, " +
        "providing for the sale of shares of our common stock from time to time in an at the market offering. "

    @Test
    fun eightKWithTerminationIsDetected() {
        assertTrue(VerwaesserungText.isAtmEnded(achtK102, streng = false))
    }

    @Test
    fun reportWithTerminationInSubsequentEvents() {
        val t = bericht10Q + "In October 2026, we terminated the ATM Agreement and no shares remain available for sale under it."
        assertNotNull(VerwaesserungText.detectAtmProgram(t))
        assertTrue(VerwaesserungText.isAtmEnded(t))
    }

    @Test
    fun prospectusSupplementWithTermination() {
        val t = "PROSPECTUS SUPPLEMENT Up to \$10,000,000 Common Stock. We have terminated the Equity Distribution Agreement with Piper dated June 1, 2025 relating to " +
            "at-the-market offerings of shares of our common stock, and no further sales will be made under it."
        assertTrue(VerwaesserungText.isAtmEnded(t))
    }

    @Test
    fun contractClauseAndNegationAreNoTermination() {
        val klausel = bericht10Q + "The ATM Agreement may be terminated by either party upon ten days notice, and terminates automatically when all shares are sold. " +
            "Unless earlier terminated, the Sales Agreement continues until the aggregate offering price is reached."
        assertNotNull(VerwaesserungText.detectAtmProgram(klausel))
        assertFalse(VerwaesserungText.isAtmEnded(klausel))
        assertFalse(VerwaesserungText.isAtmEnded(bericht10Q + "The Company has not terminated the ATM Agreement."))
        assertFalse(VerwaesserungText.isAtmEnded(bericht10Q + "If the Sales Agreement is terminated, we would need other financing."))
    }

    @Test
    fun replacementByNewProgramIsNoTermination() {
        val t = bericht10Q + "On May 5, 2026, we terminated the ATM Agreement and entered into a new sales agreement with Other Securities LLC for at-the-market sales of shares."
        assertFalse(VerwaesserungText.isAtmEnded(t))
    }

    @Test
    fun terminationUnrelatedToAtmDoesNotCount() {
        // Report text without an ATM program: a terminated distribution agreement is not a termination of an ATM
        assertFalse(VerwaesserungText.isAtmEnded("In 2026 we terminated the Sales Agreement with our distributor in Spain, and shares of our common stock are listed.", streng = true))
    }

    private fun a(eingang: String, bits: Int, betrag: Double = 0.0) = VerwaesserungAbruf.Auswahl(eingang, bits, betrag)

    @Test
    fun latestStatementOnAtmApplies() {
        // Program in the report, ended later: no active finding
        val beendet = VerwaesserungAbruf.evaluate(listOf(a("2026-03-01", VerwaesserungText.ATM, 5e6), a("2026-11-12", VerwaesserungText.BEENDET)))
        assertNull(beendet.atm)
        assertEquals("2026-11-12", beendet.atmBeendet)
        // new program after the termination: active again, with the amount of the new one
        val neu = VerwaesserungAbruf.evaluate(listOf(a("2026-03-01", VerwaesserungText.ATM, 5e6), a("2026-06-01", VerwaesserungText.BEENDET), a("2026-09-01", VerwaesserungText.ATM, 2e6)))
        assertEquals(2e6, neu.atm!!.betrag!!, 1.0)
        assertNull(neu.atmBeendet)
        // Report names program and termination at once, nothing newer: ended
        assertNull(VerwaesserungAbruf.evaluate(listOf(a("2026-11-06", VerwaesserungText.ATM or VerwaesserungText.BEENDET, 5e6))).atm)
        // without termination the finding stays
        assertNotNull(VerwaesserungAbruf.evaluate(listOf(a("2026-11-06", VerwaesserungText.ATM, 5e6))).atm)
        // other findings stay untouched
        assertTrue(VerwaesserungAbruf.evaluate(listOf(a("2026-11-12", VerwaesserungText.BEENDET or VerwaesserungText.WANDEL))).wandel)
    }

    @Test
    fun eightKWithItem102IsReadAsCandidate() {
        val l = listOf(AchtK.Meldung("0001-26-000001", "8-K", "2026-11-12", setOf("1.02", "9.01"), "x.htm"), AchtK.Meldung("0001-26-000002", "8-K", "2026-11-13", setOf("8.01"), "y.htm"))
        val k = VerwaesserungAbruf.candidatesFor(l, LocalDate.of(2026, 12, 10))
        assertEquals(listOf("0001-26-000001"), k.map { it.accession })
    }
}
