package app.tryfolio.engine

import app.tryfolio.engine.Aktienfinder.Daten
import app.tryfolio.engine.Aktienfinder.Kennzahl
import app.tryfolio.engine.Bewertungsmodelle.Gattung
import app.tryfolio.engine.Bewertungsmodelle.Grund
import app.tryfolio.engine.GlobusGesamt.Bereich
import app.tryfolio.i18n.BewertungsmodelleTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Gordon only from a sensible payout, EV/EBITDA and P/S not for financials, PV in the globe only once, magic formula as a metric.
class Fassung085KorrekturenModelleTest {

    private fun yearFor(ende: String, netto: Double) = Qualitaet.Jahr(ende = ende, nettogewinn = netto, bilanzsumme = 1000.0, verbindlichkeiten = 600.0, aktien = 100.0)

    private fun gordon(ausschuettung: Double, gattung: Gattung = Gattung.NORMAL) = Bewertungsmodelle.gordon(
        Bewertungsmodelle.Eingabe(
            gattung = gattung, kurs = 100.0, kgv = 20.0, verlust = false,
            jahre = listOf(yearFor("2021-12-31", 100.0), yearFor("2022-12-31", 110.0), yearFor("2023-12-31", 121.0)),
            aktien = 100.0, kasse = null, schulden = null, ekRendite = 10.0, buchwertJeAktie = null, dividendenrendite = 3.0,
            ausschuettung = ausschuettung, dividendenrendite5J = 2.5, beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null,
            kursHistorie = emptyList(), brancheKgv = null,
        ),
    )

    @Test fun gordonOnlyFromQuarterOfEarnings() {
        val zu = gordon(20.0)
        assertEquals(Grund.AUSSCHUETTUNG_NIEDRIG, zu.grund)
        assertNull(zu.wertJeAktie)
        // limit and unknown ratio still compute
        assertNotNull(gordon(25.0).wertJeAktie)
        assertNotNull(gordon(50.0).wertJeAktie)
        assertNotNull(gordon(0.0).wertJeAktie)
        // REITs have no payout ratio
        assertNotNull(gordon(10.0, Gattung.REIT).wertJeAktie)
        // too high a payout stays unstable
        assertEquals(Grund.DIVIDENDE_INSTABIL, gordon(95.0).grund)
        assertTrue(BewertungsmodelleTexte.text(true, "g.AUSSCHUETTUNG_NIEDRIG").isNotBlank())
        assertTrue(BewertungsmodelleTexte.text(false, "g.AUSSCHUETTUNG_NIEDRIG").isNotBlank())
    }

    private fun companyFor(symbol: String, branche: String = "BAU", sektor: String = "", industrie: String = "") =
        Daten(symbol, symbol, branche = branche, gewinn = 1.0, buchwert = 10.0, kuv = 2.0, evEbitda = 10.0, sektor = sektor, industrie = industrie)

    @Test fun noRevenueMultiplesForBanksAndInsurers() {
        val liste = (1..6).map { companyFor("N$it") } + listOf(
            companyFor("KATALOG", branche = "BANKEN"), companyFor("VERS", branche = "VERSICHERUNG"),
            companyFor("QUELLE", branche = "", sektor = "Financial Services", industrie = "Banks - Regional"),
            companyFor("QUELLE2", branche = "SONSTIGE", sektor = "Financial Services", industrie = "Insurance - Life"),
        )
        val e = Aktienfinder.assess(liste).associateBy { it.symbol }
        assertTrue(Aktienfinder.usesRevenueMultiples(liste.first()))
        assertTrue(Aktienfinder.usesRevenueMultiples(companyFor("VERMOEGEN", sektor = "Financial Services", industrie = "Asset Management")))
        for (s in listOf("KATALOG", "VERS", "QUELLE", "QUELLE2")) {
            assertFalse(s, Aktienfinder.usesRevenueMultiples(liste.first { it.symbol == s }))
            assertFalse(s, Kennzahl.KUV in e.getValue(s).kennzahlen)
            assertFalse(s, Kennzahl.EV_EBITDA in e.getValue(s).kennzahlen)
        }
        assertTrue(Kennzahl.KUV in e.getValue("N1").kennzahlen)
        assertTrue(Kennzahl.EV_EBITDA in e.getValue("N1").kennzahlen)
        // the coverage of the single-fetch metrics measures only the non-financial stocks
        assertTrue(Kennzahl.KUV in Aktienfinder.countedMetrics(liste))
    }

    @Test fun politicalStabilityOnlyOnce() {
        val d = Imf.Datensatz(0L, mapOf(Imf.BIP_KOPF_KKP to mapOf("USA" to mapOf(2026 to 85000.0))), 3)
        fun securityFixture(wgi: Map<String, Double>) =
            GlobusGesamt.countryCategories(d, "USA", 2026, GlobusGesamt.Zusatz(wgi = wgi, sicherheit = GlobusGesamt.Sicherheit(0, 0, 0, 0))).first { it.bereich == Bereich.SICHERHEIT }
        // with three WGI values PV is already in the governance: no second deduction in safety
        val voll = securityFixture(mapOf("PV" to 34.0, "GE" to 80.0, "RL" to 85.0))
        assertEquals(100.0, voll.punkte, 1e-9)
        assertEquals(listOf(GlobusGesamt.Art.KEINE_ABZUEGE), voll.zutaten.map { it.art })
        // without governance (fewer than three values) the safety deduction stays
        val duenn = securityFixture(mapOf("PV" to 34.0))
        assertEquals(92.0, duenn.punkte, 1e-9)
        assertEquals(8, GlobusGesamt.deductionOf(duenn.zutaten.first { it.art == GlobusGesamt.Art.WGI }))
    }

    @Test fun magicFormulaFromStatement() {
        val jetzt = LocalDate.parse("2026-03-01").toEpochDay() * 86_400_000L
        val j = Qualitaet.Jahr(
            "2025-12-31", "USD", nettogewinn = 120.0, umsatz = 2000.0, bilanzsumme = 3000.0, umlaufvermoegen = 1500.0, kurzfristSchulden = 500.0,
            verbindlichkeiten = 900.0, ebit = 200.0, sachanlagen = 600.0, gesamtschulden = 400.0, kasse = 300.0,
        )
        // EBIT 200 divided by enterprise value 1200 + 400 - 300, and by net working capital 1000 minus excess cash 300 (0.90) plus property, plant and equipment 600
        val z = FinderRaster.magicFormula(listOf(j), 1200.0, jetzt)!!
        assertEquals(200.0 / 1300.0 * 100.0, z.first, 1e-9)
        assertEquals(200.0 / 1300.0 * 100.0, z.second, 1e-9)
        assertNull(FinderRaster.magicFormula(listOf(j), null, jetzt))
        assertNull(FinderRaster.magicFormula(listOf(j.copy(sachanlagen = null)), 1200.0, jetzt))
        assertNull(FinderRaster.magicFormula(emptyList(), 1200.0, jetzt))
    }
}
