package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// r29c: scale (for and against) and verdict: banks and insurers, duplicate future quantity, weight of insider purchases, main reason on page 1.
class Fassung082BerichtWaageTest {

    private val jetzt = 1_795_000_000_000L

    // ------------------------------------------------------------ Scale

    private fun parseCompanyFacts(
        branche: String = "Technology", industrie: String = "Software", kasse: Double = 0.0, schulden: Double = 0.0, fcf: Double = 0.0, markt: Double = 0.0,
        altman: Double? = null, beneish: Double? = null, piotroski: Int? = null, insider: Int? = null, insiderKauf: Double? = null,
        kgv: Double = 0.0, kgvErw: Double = 0.0, marge: Double = 0.0,
    ) = BullBear.Fakten(
        altman = altman, beneish = beneish, piotroski = piotroski, insider = insider, insiderKauf = insiderKauf, kasse = kasse, schulden = schulden,
        freierCashflow = fcf, marktwert = markt, kgv = kgv, kgvErwartet = kgvErw, gewinnMarge = marge, branche = branche, industrie = industrie,
    )

    private fun namesOf(f: BullBear.Fakten) = BullBear.evaluate(f, emptyList(), jetzt).mapNotNull { it.kennzahl }

    @Test fun insurerWithoutCashCashflowAndBalanceValues() {
        val f = parseCompanyFacts(branche = "Financial Services", industrie = "Insurance - Life", kasse = 70e9, schulden = 1e9, fcf = -30e9, markt = 15e9, altman = 1.0, beneish = -1.0, piotroski = 3)
        val n = namesOf(f)
        assertFalse(BullBear.Kennzahl.NETTOKASSE in n)
        assertFalse(BullBear.Kennzahl.CASHFLOW_NEGATIV in n)
        assertFalse(BullBear.Kennzahl.BILANZ_GEFAEHRDET in n)
        assertFalse(BullBear.Kennzahl.BILANZ_AUFFAELLIG in n)
        assertFalse(BullBear.Kennzahl.PIOTROSKI_SCHWACH in n)
        // the same numbers count for an industrial company
        val i = namesOf(parseCompanyFacts(kasse = 70e9, schulden = 1e9, fcf = -30e9, markt = 15e9, altman = 1.0, beneish = -1.0, piotroski = 3))
        assertTrue(BullBear.Kennzahl.NETTOKASSE in i)
        assertTrue(BullBear.Kennzahl.CASHFLOW_NEGATIV in i)
        assertTrue(BullBear.Kennzahl.BILANZ_GEFAEHRDET in i)
        assertTrue(BullBear.Kennzahl.PIOTROSKI_SCHWACH in i)
    }

    @Test fun piotroskiCounterpointOnlyUpToThree() {
        assertTrue(BullBear.Kennzahl.PIOTROSKI_SCHWACH in namesOf(parseCompanyFacts(piotroski = 3)))
        assertFalse(BullBear.Kennzahl.PIOTROSKI_SCHWACH in namesOf(parseCompanyFacts(piotroski = 4)))
        assertFalse(BullBear.Kennzahl.PIOTROSKI_SCHWACH in namesOf(parseCompanyFacts(piotroski = null)))
        val w = BullBear.balanceScale(BullBear.evaluate(parseCompanyFacts(piotroski = 2), emptyList(), jetzt))!!
        assertEquals(1.0, w.dagegen, 1e-9)
    }

    @Test fun forwardPeAndEarningsGrowthCountOnce() {
        // P/E 28 against expected 11: both conditions apply, but only one point
        val n = namesOf(parseCompanyFacts(kgv = 28.0, kgvErw = 11.0, marge = 0.1))
        assertTrue(BullBear.Kennzahl.GEWINNE_STEIGEN in n)
        assertFalse(BullBear.Kennzahl.BEWERTUNG_NIEDRIG in n)
        // without growth condition the low expected P/E remains
        val m = namesOf(parseCompanyFacts(kgv = 12.0, kgvErw = 11.0, marge = 0.1))
        assertFalse(BullBear.Kennzahl.GEWINNE_STEIGEN in m)
        assertTrue(BullBear.Kennzahl.BEWERTUNG_NIEDRIG in m)
    }

    @Test fun insiderBuysWeightedByAmount() {
        assertEquals(1.0, BullBear.insiderBuyFactor(null), 1e-9)
        assertEquals(1.0, BullBear.insiderBuyFactor(100_000.0), 1e-9)
        assertEquals(1.0, BullBear.insiderBuyFactor(0.0), 1e-9)
        assertEquals(0.5 / 1.5, BullBear.insiderBuyFactor(24_500.0), 1e-9)
        val klein = BullBear.evaluate(parseCompanyFacts(insider = 100, insiderKauf = 24_500.0), emptyList(), jetzt).first { it.kennzahl == BullBear.Kennzahl.INSIDER_KAUFEN }
        assertEquals(0.5, klein.gewicht, 1e-9)
        val gross = BullBear.evaluate(parseCompanyFacts(insider = 100, insiderKauf = 2_000_000.0), emptyList(), jetzt).first { it.kennzahl == BullBear.Kennzahl.INSIDER_KAUFEN }
        assertEquals(1.5, gross.gewicht, 1e-9)
        val unbekannt = BullBear.evaluate(parseCompanyFacts(insider = 100), emptyList(), jetzt).first { it.kennzahl == BullBear.Kennzahl.INSIDER_KAUFEN }
        assertEquals(1.5, unbekannt.gewicht, 1e-9)
    }

    @Test fun payoutRatioOneNumber() {
        // ASR: 3.53 EUR dividend, 2.72 EUR EPS: 130 %, not the provider's 66 %
        assertEquals(3.53 / 2.72, BullBear.payoutQuote(0.66, 3.53, 2.72), 1e-9)
        assertEquals(0.66, BullBear.payoutQuote(0.66, 0.0, 2.72), 1e-9)
        assertEquals(0.66, BullBear.payoutQuote(0.66, 3.53, -1.0), 1e-9)
        val ungedeckt = namesOf(BullBear.Fakten(dividendenRendite = 0.046, ausschuettung = BullBear.payoutQuote(0.66, 3.53, 2.72)))
        assertTrue(BullBear.Kennzahl.DIVIDENDE_UNGEDECKT in ungedeckt)
        assertFalse(BullBear.Kennzahl.DIVIDENDE_SOLIDE in ungedeckt)
    }

    @Test fun bankModelsWithoutUsIndustryPeAndGrahamFormula() {
        assertFalse(Bewertungsmodelle.fitsTo(Bewertungsmodelle.Gattung.BANK, Bewertungsmodelle.Modell.KGV_BRANCHE))
        assertFalse(Bewertungsmodelle.fitsTo(Bewertungsmodelle.Gattung.BANK, Bewertungsmodelle.Modell.GRAHAM_FORMEL))
        assertFalse(Bewertungsmodelle.fitsTo(Bewertungsmodelle.Gattung.BANK, Bewertungsmodelle.Modell.GRAHAM_ZAHL))
        assertTrue(Bewertungsmodelle.fitsTo(Bewertungsmodelle.Gattung.BANK, Bewertungsmodelle.Modell.RESIDUAL))
        assertTrue(Bewertungsmodelle.fitsTo(Bewertungsmodelle.Gattung.NORMAL, Bewertungsmodelle.Modell.KGV_BRANCHE))
    }

    private fun verdictData(marge: Double, waage: ExportDaten.WaageDaten? = null) = ExportDaten(
        symbol = "TST", name = "Testfirma", waehrung = "USD", kurs = 125.0,
        urteil = ExportDaten.Urteil("Kaufen", 200.0, marge, "Unterbewertet", "Methode", stufe = Bewertungsmodelle.Einstufung.KAUFEN, grund = "Warum", anzahl = 4),
        waage = waage,
    )

    @Test fun mainReasonOfVerdictIsInProOrCon() {
        val w = ExportDaten.WaageDaten(60, listOf(ExportDaten.WaagePunkt(true, 1.5, "Wachstum"), ExportDaten.WaagePunkt(false, 0.5, "Insider verkaufen")))
        val teuer = ExportSchnellblick.calculate(verdictData(-0.489, w), true)
        assertTrue(teuer.kontra.first().contains("über dem Median"))
        assertTrue(teuer.kontra.first().contains("48,9"))
        assertEquals("Wachstum", teuer.pro.first())
        val billig = ExportSchnellblick.calculate(verdictData(0.374, w), true)
        assertTrue(billig.pro.first().contains("unter dem Median"))
        // small distance: no additional point
        val nah = ExportSchnellblick.calculate(verdictData(0.05, w), true)
        assertEquals(listOf("Wachstum"), nah.pro)
        assertEquals(listOf("Insider verkaufen"), nah.kontra)
        assertNull(ExportSchnellblick.medianScalePoint(verdictData(0.05, w), true))
        // the usual distance speaks neither for nor against, the limits are those of the rating
        assertNull(ExportSchnellblick.medianScalePoint(verdictData(-Bewertungsmodelle.USUAL_ABOVE / 100.0, w), true))
        assertNull(ExportSchnellblick.medianScalePoint(verdictData(-0.399, w), true))
        assertEquals(false, ExportSchnellblick.medianScalePoint(verdictData(-0.40, w), true)?.first)
        assertEquals(true, ExportSchnellblick.medianScalePoint(verdictData(0.10, w), true)?.first)
    }
}
