package app.tryfolio.engine

import app.tryfolio.i18n.AchtK088Texte
import app.tryfolio.i18n.BullBear0912Texte
import app.tryfolio.market.AchtK
import app.tryfolio.market.VerwaesserungAbruf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// [0912 Agent F, item 1] Dilution through contracts: ATM program, variable conversion price, authorized vs. issued shares, proposal for
// more authorized shares. The fixture texts are built after the usual wording of such filings, not copied from real documents:
// www.sec.gov answered the test fetch with 403 (aborted, nothing circumvented). The companyfacts structure is verified on a real file.
class Fassung0912FVerwaesserungTest {

    private val deckblatt424 = "PROSPECTUS SUPPLEMENT (To Prospectus dated May 5, 2025) Up to \$50,000,000 Common Stock. We have entered into an At The Market Offering " +
        "Agreement (the \"Sales Agreement\") with a sales agent relating to shares of our common stock offered by this prospectus supplement. Sales of our common " +
        "stock under this prospectus supplement, if any, will be made by any method deemed to be an \"at the market offering\" as defined in Rule 415."

    // ------------------------------------------------------------ ATM

    @Test
    fun atmOnTheCoverPage() {
        val a = VerwaesserungText.detectAtmProgram(deckblatt424)
        assertNotNull(a)
        assertEquals(50_000_000.0, a!!.betrag!!, 1.0)
    }

    @Test
    fun atmInAnEightK() {
        val t = "Item 1.01 Entry into a Material Definitive Agreement. On November 4, 2026, the Company entered into an Equity Distribution Agreement with Piper, " +
            "pursuant to which the Company may offer and sell shares of its common stock having an aggregate offering price of up to \$75 million in at-the-market offerings."
        assertEquals(75_000_000.0, VerwaesserungText.detectAtmProgram(t)!!.betrag!!, 1.0)
        // The contract name alone (Open Market Sale Agreement) suffices if shares are mentioned with it; the amount is then missing
        val ohne = VerwaesserungText.detectAtmProgram("The Company entered into an Open Market Sale Agreement with Jefferies LLC to sell shares of common stock from time to time.")
        assertNotNull(ohne)
        assertNull(ohne!!.betrag)
    }

    @Test
    fun atmInLiquidityTextOfTheReport() {
        val t = "Liquidity. In June 2025 we entered into an ATM Agreement under which we may sell shares of our common stock through an at-the-market program. " +
            "We sold 1.2 million shares under the ATM Program during the quarter."
        assertNotNull(VerwaesserungText.detectAtmProgram(t))
    }

    @Test
    fun noAtmWithoutContractOrShares() {
        // ordinary offering with underwriter
        assertNull(VerwaesserungText.detectAtmProgram("We are offering 5,000,000 shares of our common stock in an underwritten public offering. The underwriting agreement with the underwriters provides for a closing in two days."))
        // Risk text on the shelf without a contract
        assertNull(VerwaesserungText.detectAtmProgram("We may sell securities under our shelf registration statement in at-the-market offerings, directly to investors or through underwriters."))
        // "am Markt" (at the market) price without a share sale
        assertNull(VerwaesserungText.detectAtmProgram("The Bank placed orders at the market price. The Sales Agreement for the building was signed in March."))
        assertNull(VerwaesserungText.detectAtmProgram(""))
    }

    // ------------------------------------------------------------ variable conversion

    @Test
    fun variableConversionIsDetected() {
        assertTrue(VerwaesserungText.isVariableConversion("The notes are convertible into common stock at a conversion price equal to 75% of the lowest volume-weighted average price during the ten trading days prior to conversion."))
        assertTrue(VerwaesserungText.isVariableConversion("The Series B preferred stock is convertible at a variable conversion price."))
        assertTrue(VerwaesserungText.isVariableConversion("The convertible debenture may be converted at a 20% discount to the average closing price of the common stock over the prior five trading days."))
        assertTrue(VerwaesserungText.isVariableConversion("The warrants contain a full ratchet anti-dilution provision that resets the exercise price."))
    }

    @Test
    fun plainConvertibleAndAccountingTextReportNothing() {
        // Standard convertible bond of large companies: fixed conversion price, threshold 130 % only for early conversion
        assertFalse(VerwaesserungText.isVariableConversion("The Notes are convertible at an initial conversion rate of 12.5 shares per \$1,000 principal amount, equal to a conversion price of about \$80. " +
            "Holders may convert if the last reported sale price of the common stock exceeds 130% of the conversion price for at least 20 trading days in a quarter."))
        // Accounting for down-round clauses
        assertFalse(VerwaesserungText.isVariableConversion("We adopted ASU 2017-11, which changes the accounting for down round features in warrants. The exercise price is reset only for stock splits."))
        assertFalse(VerwaesserungText.isVariableConversion("Foreign currency translation: amounts were converted at the market rate on the balance sheet date."))
        assertFalse(VerwaesserungText.isVariableConversion(""))
    }

    @Test
    fun proposalForMoreAuthorizedShares() {
        assertTrue(VerwaesserungText.isIncreaseApproved("Proposal 3: Approval of an amendment to our certificate of incorporation to increase the number of authorized shares of common stock from 100,000,000 to 200,000,000."))
        assertFalse(VerwaesserungText.isIncreaseApproved("Proposal 2: Ratification of the appointment of our independent registered public accounting firm. The number of shares authorized under the equity plan is unchanged."))
    }

    // ------------------------------------------------------------ authorized shares

    private fun facts(auth: String, aus: String, dei: String = "") =
        "{\"cik\":1,\"facts\":{\"dei\":{" + dei + "},\"us-gaap\":{\"CommonStockSharesAuthorized\":{\"units\":{\"shares\":[$auth]}}," +
            "\"CommonStockSharesOutstanding\":{\"units\":{\"shares\":[$aus]}}}}}"

    private fun p(ende: String, v: Long, accn: String) = "{\"end\":\"$ende\",\"val\":$v,\"accn\":\"$accn\",\"fy\":2026,\"fp\":\"Q3\",\"form\":\"10-Q\",\"filed\":\"2026-11-05\"}"

    @Test
    fun authorizedSharesAgainstIssued() {
        val g = VerwaesserungText.authorizedShares(facts(p("2026-09-30", 100_000_000, "A") + "," + p("2026-06-30", 100_000_000, "B"), p("2026-09-30", 96_000_000, "A") + "," + p("2026-06-30", 80_000_000, "B")), "2026-12-09")!!
        assertEquals(0.96, g.anteil, 1e-9)
        assertEquals("2026-09-30", g.ende)
        // Apple-like: far below the limit
        val klein = VerwaesserungText.authorizedShares(facts(p("2026-09-26", 50_400_000_000, "A"), p("2026-09-26", 14_532_259_000, "A")), "2026-12-09")!!
        assertTrue(klein.anteil < 0.3)
        // Several share classes: only one named, share above 100 %: no result
        assertNull(VerwaesserungText.authorizedShares(facts(p("2026-09-30", 100_000_000, "A"), p("2026-09-30", 250_000_000, "A")), "2026-12-09"))
        // too old (over 18 months)
        assertNull(VerwaesserungText.authorizedShares(facts(p("2024-12-31", 100_000_000, "A"), p("2024-12-31", 96_000_000, "A")), "2026-12-09"))
        // Cover page (dei) as substitute for issued shares
        val dei = "\"EntityCommonStockSharesOutstanding\":{\"units\":{\"shares\":[" + p("2026-11-01", 97_000_000, "A") + "]}}"
        assertEquals(0.97, VerwaesserungText.authorizedShares(facts(p("2026-09-30", 100_000_000, "A"), "", dei), "2026-12-09")!!.anteil, 1e-9)
        // without us-gaap data or broken JSON
        assertNull(VerwaesserungText.authorizedShares("{\"facts\":{\"dei\":{}}}", "2026-12-09"))
        assertNull(VerwaesserungText.authorizedShares("kein json", "2026-12-09"))
    }

    @Test
    fun contractsFromTheFindings() {
        val v = VerwaesserungText.contractMap(VerwaesserungText.Atm(50e6), false, VerwaesserungText.Genehmigt(100.0, 96.0, 0.96, "2026-09-30"), false)
        assertEquals(VerwaesserungText.ATM or VerwaesserungText.GENEHMIGT, v.maske)
        assertEquals(50e6, v.atmBetrag, 1.0)
        assertEquals(0.96, v.genehmigtAnteil, 1e-9)
        // under 90 %: no finding, without a proposal the share is not shown
        val locker = VerwaesserungText.contractMap(null, false, VerwaesserungText.Genehmigt(100.0, 60.0, 0.6, "2026-09-30"), false)
        assertTrue(locker.leer)
        assertEquals(0.0, locker.genehmigtAnteil, 0.0)
        // A proposal for more shares also names the share
        val antrag = VerwaesserungText.contractMap(null, false, VerwaesserungText.Genehmigt(100.0, 60.0, 0.6, "2026-09-30"), true)
        assertEquals(VerwaesserungText.ERHOEHUNG, antrag.maske)
        assertEquals(0.6, antrag.genehmigtAnteil, 1e-9)
    }

    // ------------------------------------------------------------ Scale

    private fun pointsOf(f: BullBear.Fakten) = BullBear.evaluate(f, emptyList(), 0L)

    @Test
    fun contractsAreABearPoint() {
        val e = BullBearLuecken.Eingabe(vertraege = VerwaesserungText.Vertraege(VerwaesserungText.ATM, 50e6, 0.0))
        val p = pointsOf(BullBear.Fakten(luecken = e)).single { it.kennzahl == BullBear.Kennzahl.VERWAESSERUNG_VERTRAG }
        assertEquals(BullBear.Seite.BEAR, p.seite)
        assertEquals(1.0, p.gewicht, 1e-9)
        // The share count has already risen: the contract item counts half
        val doppelt = pointsOf(BullBear.Fakten(luecken = e, aktienPlus = 8.0))
        assertEquals(0.5, doppelt.single { it.kennzahl == BullBear.Kennzahl.VERWAESSERUNG_VERTRAG }.gewicht, 1e-9)
        // empty or bank: nothing
        assertTrue(pointsOf(BullBear.Fakten(luecken = BullBearLuecken.Eingabe(vertraege = VerwaesserungText.Vertraege()))).none { it.kennzahl == BullBear.Kennzahl.VERWAESSERUNG_VERTRAG })
        assertTrue(pointsOf(BullBear.Fakten(luecken = e, branche = "Financial Services", industrie = "Banks - Regional")).none { it.kennzahl == BullBear.Kennzahl.VERWAESSERUNG_VERTRAG })
    }

    // ------------------------------------------------------------ selection of documents

    @Test
    fun candidatesByKindAndAge() {
        fun m(nr: String, form: String, tag: String, vararg items: String) = AchtK.Meldung(nr, form, tag, items.toSet(), "doc.htm")
        val liste = listOf(
            m("a1", "10-Q", "2026-11-05"), m("a2", "10-Q", "2026-08-05"), m("a3", "10-K", "2024-02-01"),
            m("b1", "424B5", "2026-10-01"), m("b2", "424B5", "2026-06-01"), m("b3", "424B5", "2026-03-01"), m("b4", "424B5", "2025-01-01"),
            m("c1", "DEF 14A", "2026-04-20"), m("c2", "DEF 14A", "2025-04-20"),
            m("d1", "8-K", "2026-11-20", "1.01"), m("d2", "8-K", "2026-09-20", "5.02"), m("d3", "8-K", "2026-08-20", "1.01"), m("d4", "8-K", "2026-05-20", "1.01"),
            m("e1", "4", "2026-11-25"),
        )
        val k = VerwaesserungAbruf.candidatesFor(liste, LocalDate.of(2026, 12, 9)).map { it.accession }
        assertEquals(listOf("a1", "b1", "b2", "c1", "d1", "d3"), k)
        // too old reports (more than 15 months) do not count
        assertTrue(VerwaesserungAbruf.candidatesFor(listOf(m("x", "10-K", "2025-01-10")), LocalDate.of(2026, 12, 9)).isEmpty())
    }

    // ------------------------------------------------------------ Texts

    @Test
    fun textsInBothLanguages() {
        assertEquals(BullBear0912Texte.keyOf(true), BullBear0912Texte.keyOf(false))
        val de = AchtK088Texte.metricOf(true, "VERWAESSERUNG_VERTRAG", listOf("5", "50 Mio. \$", "96 %"))!!
        assertTrue(de, de.contains("ATM-Programm über bis zu 50 Mio. \$") && de.contains("genehmigte Aktien zu 96 % ausgegeben"))
        val en = AchtK088Texte.metricOf(false, "VERWAESSERUNG_VERTRAG", listOf("3", "", ""))!!
        assertTrue(en, en.contains("at-the-market program") && en.contains("variable price"))
        assertTrue(AchtK088Texte.metricOf(true, "VERWAESSERUNG_VERTRAG", listOf("8", "", ""))!!.contains("Antrag auf mehr genehmigte Aktien"))
        assertTrue(!AchtK088Texte.reasonText(true, "VERWAESSERUNG_VERTRAG").isNullOrBlank() && !AchtK088Texte.reasonText(false, "VERWAESSERUNG_VERTRAG").isNullOrBlank())
    }
}
