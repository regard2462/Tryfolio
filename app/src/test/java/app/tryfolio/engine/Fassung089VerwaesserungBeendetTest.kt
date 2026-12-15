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

// [0.89 Punkt 1] Beendete ATM-Programme. Die Texte sind nach dem ueblichen Wortlaut selbst formuliert (Probeabrufe bei EDGAR: bei IVDA, NNVC und
// BIAF steht keine Beendigung, die Programme laufen; 8-K mit Item 1.02 zu einem Sales Agreement gab es in den letzten Jahren nicht).
class Fassung089VerwaesserungBeendetTest {

    private val achtK102 = "Item 1.02 Termination of a Material Definitive Agreement. On November 12, 2026, Example Therapeutics, Inc. (the Company) delivered written notice " +
        "to Acme Securities LLC terminating the At Market Issuance Sales Agreement dated March 3, 2025. The Company has terminated the Sales Agreement effective " +
        "immediately and will not sell any further shares of its common stock under the Sales Agreement."

    private val bericht10Q = "On March 3, 2025, we entered into an at-the-market issuance sales agreement (the ATM Agreement) with Acme Securities LLC as sales agent, " +
        "providing for the sale of shares of our common stock from time to time in an at the market offering. "

    @Test
    fun achtKMitBeendigungWirdErkannt() {
        assertTrue(VerwaesserungText.atmBeendet(achtK102, streng = false))
    }

    @Test
    fun berichtMitBeendigungImNachtrag() {
        val t = bericht10Q + "In October 2026, we terminated the ATM Agreement and no shares remain available for sale under it."
        assertNotNull(VerwaesserungText.atm(t))
        assertTrue(VerwaesserungText.atmBeendet(t))
    }

    @Test
    fun prospektergaenzungMitBeendigung() {
        val t = "PROSPECTUS SUPPLEMENT Up to \$10,000,000 Common Stock. We have terminated the Equity Distribution Agreement with Piper dated June 1, 2025 relating to " +
            "at-the-market offerings of shares of our common stock, and no further sales will be made under it."
        assertTrue(VerwaesserungText.atmBeendet(t))
    }

    @Test
    fun vertragsklauselUndVerneinungSindKeineBeendigung() {
        val klausel = bericht10Q + "The ATM Agreement may be terminated by either party upon ten days notice, and terminates automatically when all shares are sold. " +
            "Unless earlier terminated, the Sales Agreement continues until the aggregate offering price is reached."
        assertNotNull(VerwaesserungText.atm(klausel))
        assertFalse(VerwaesserungText.atmBeendet(klausel))
        assertFalse(VerwaesserungText.atmBeendet(bericht10Q + "The Company has not terminated the ATM Agreement."))
        assertFalse(VerwaesserungText.atmBeendet(bericht10Q + "If the Sales Agreement is terminated, we would need other financing."))
    }

    @Test
    fun ersatzDurchNeuesProgrammIstKeineBeendigung() {
        val t = bericht10Q + "On May 5, 2026, we terminated the ATM Agreement and entered into a new sales agreement with Other Securities LLC for at-the-market sales of shares."
        assertFalse(VerwaesserungText.atmBeendet(t))
    }

    @Test
    fun beendigungOhneAtmBezugZaehltNicht() {
        // Berichtstext ohne ATM-Programm: ein beendeter Vertriebsvertrag ist keine Beendigung eines ATM
        assertFalse(VerwaesserungText.atmBeendet("In 2026 we terminated the Sales Agreement with our distributor in Spain, and shares of our common stock are listed.", streng = true))
    }

    private fun a(eingang: String, bits: Int, betrag: Double = 0.0) = VerwaesserungAbruf.Auswahl(eingang, bits, betrag)

    @Test
    fun juengsteAussageZumAtmGilt() {
        // Programm im Bericht, spaeter beendet: kein aktiver Fund
        val beendet = VerwaesserungAbruf.auswerten(listOf(a("2026-03-01", VerwaesserungText.ATM, 5e6), a("2026-11-12", VerwaesserungText.BEENDET)))
        assertNull(beendet.atm)
        assertEquals("2026-11-12", beendet.atmBeendet)
        // neues Programm nach der Beendigung: wieder aktiv, mit dem Betrag des neuen
        val neu = VerwaesserungAbruf.auswerten(listOf(a("2026-03-01", VerwaesserungText.ATM, 5e6), a("2026-06-01", VerwaesserungText.BEENDET), a("2026-09-01", VerwaesserungText.ATM, 2e6)))
        assertEquals(2e6, neu.atm!!.betrag!!, 1.0)
        assertNull(neu.atmBeendet)
        // Bericht nennt Programm und Beendigung zugleich, nichts Neueres: beendet
        assertNull(VerwaesserungAbruf.auswerten(listOf(a("2026-11-06", VerwaesserungText.ATM or VerwaesserungText.BEENDET, 5e6))).atm)
        // ohne Beendigung bleibt der Fund
        assertNotNull(VerwaesserungAbruf.auswerten(listOf(a("2026-11-06", VerwaesserungText.ATM, 5e6))).atm)
        // andere Funde bleiben unberuehrt
        assertTrue(VerwaesserungAbruf.auswerten(listOf(a("2026-11-12", VerwaesserungText.BEENDET or VerwaesserungText.WANDEL))).wandel)
    }

    @Test
    fun achtKMitItem102WirdAlsKandidatGelesen() {
        val l = listOf(AchtK.Meldung("0001-26-000001", "8-K", "2026-11-12", setOf("1.02", "9.01"), "x.htm"), AchtK.Meldung("0001-26-000002", "8-K", "2026-11-13", setOf("8.01"), "y.htm"))
        val k = VerwaesserungAbruf.kandidaten(l, LocalDate.of(2026, 12, 10))
        assertEquals(listOf("0001-26-000001"), k.map { it.accession })
    }
}
