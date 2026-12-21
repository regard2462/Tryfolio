package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Aktienfinder.Daten
import app.tryfolio.engine.EtfAnbieterBestand.Anbieter
import app.tryfolio.i18n.Offene3011Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// [30.11. open items] ROE calculation, fallback note of the valuation models, replication of the ETFs, rounded dividend threshold, texts.
class Fassung3011OffeneTest {

    @Test fun textKeysEqualInBothLanguages() {
        assertEquals(Offene3011Texte.keyOf(true), Offene3011Texte.keyOf(false))
        for (k in Offene3011Texte.keyOf(true)) {
            assertTrue(k, Offene3011Texte.text(true, k, "x").isNotBlank() && Offene3011Texte.text(false, k, "x").isNotBlank())
        }
    }

    @Test fun roeFromStatementAndFallback() {
        // 50 earnings on 200 equity: 25 percent
        assertEquals(25.0, RoeEinheitlich.roeFromStatement(50.0, 200.0)!!, 1e-9)
        // Negative or missing equity, no earnings: no statement value
        assertNull(RoeEinheitlich.roeFromStatement(50.0, -10.0))
        assertNull(RoeEinheitlich.roeFromStatement(50.0, 0.0))
        assertNull(RoeEinheitlich.roeFromStatement(0.0, 200.0))
        assertNull(RoeEinheitlich.roeFromStatement(Double.NaN, 200.0))
        // Loss gives a negative value
        assertEquals(-10.0, RoeEinheitlich.roeFromStatement(-20.0, 200.0)!!, 1e-9)
        // Percent: statement value if it fits the return of the source
        assertEquals(25.0, RoeEinheitlich.percentOf(50.0, 200.0, 22.0), 1e-9)
        // Without statement the return of the source
        assertEquals(22.0, RoeEinheitlich.percentOf(50.0, -5.0, 22.0), 1e-9)
        // More than ten times or different sign (currency of earnings and equity differ): return of the source
        assertEquals(12.0, RoeEinheitlich.percentOf(5000.0, 200.0, 12.0), 1e-9)
        assertEquals(12.0, RoeEinheitlich.percentOf(-50.0, 200.0, 12.0), 1e-9)
        // Without a return of the source the statement value applies
        assertEquals(25.0, RoeEinheitlich.percentOf(50.0, 200.0, 0.0), 1e-9)
        // The DuPont decomposition gives the same number
        val d = FinanzAnalyse084.dupontYears(listOf(Qualitaet.Jahr(ende = "2023-12-31", umsatz = 1000.0, nettogewinn = 50.0, bilanzsumme = 500.0, verbindlichkeiten = 300.0)))
        assertEquals(25.0, d.single().roePct, 1e-9)
    }

    @Test fun replicationFromProviderData() {
        // Swap in the name or in the Invesco list
        assertEquals(false, EtfAnbieterBestand.isPhysicalReplication("Invesco S&P 500 UCITS ETF", "IE00B3YCGJ38", Anbieter.INVESCO, false))
        assertEquals(false, EtfAnbieterBestand.isPhysicalReplication("iShares S&P 500 Swap UCITS ETF", "IE00B3YCGJ38x", Anbieter.ISHARES, true))
        assertEquals(false, EtfAnbieterBestand.isPhysicalReplication("Xtrackers Synthetic ETF", "LU0000000000", null, false))
        // Physical only with a real holdings list of the provider, otherwise no data
        assertEquals(true, EtfAnbieterBestand.isPhysicalReplication("iShares Core MSCI World", "IE00B4L5Y983", Anbieter.ISHARES, true))
        assertNull(EtfAnbieterBestand.isPhysicalReplication("iShares Core MSCI World", "IE00B4L5Y983", Anbieter.ISHARES, false))
        assertNull(EtfAnbieterBestand.isPhysicalReplication("SPDR MSCI World", "IE00BFY0GT14", Anbieter.SPDR, false))
        assertEquals(true, EtfAnbieterBestand.isPhysicalReplication("SPDR MSCI World", "IE00BFY0GT14", Anbieter.SPDR, true))
        assertEquals(true, EtfAnbieterBestand.isPhysicalReplication("Amundi Core MSCI World", "IE000BI8OT95", Anbieter.AMUNDI, true))
        assertNull(EtfAnbieterBestand.isPhysicalReplication("Amundi Core MSCI World", "IE000BI8OT95", Anbieter.AMUNDI, false))
        assertNull(EtfAnbieterBestand.isPhysicalReplication("Vanguard FTSE All-World", "IE00BK5BQT80", null, false))
    }

    // ------------------------------------------------------------ fallback note RM-12
    private fun yearFor(ende: String, umsatz: Double? = null, ebit: Double? = null, schulden: Double? = null, kasse: Double? = null) = Qualitaet.Jahr(
        ende = ende, aktien = 100.0, umsatz = umsatz, ebit = ebit, gesamtschulden = schulden, kasse = kasse,
    )

    private fun candleAt(tag: String, close: Double) = Candle(LocalDate.parse(tag).toEpochDay() * 86_400_000L, close, close, close, close)
    private val kurse = listOf(candleAt("2021-12-31", 40.0), candleAt("2022-12-31", 75.0), candleAt("2023-12-31", 90.0))

    private fun inputFor(j: List<Qualitaet.Jahr>, kasse: Double? = null, schulden: Double? = null, umsatzTtm: Double? = null, ebitTtm: Double? = null) =
        Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 20.0, verlust = false, jahre = j, aktien = 100.0, kasse = kasse,
            schulden = schulden, ekRendite = null, buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0,
            beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null, kursHistorie = kurse, umsatzTtm = umsatzTtm, ebitTtm = ebitTtm,
        )

    private fun hasNote(e: Bewertungsmodelle.Ergebnis) = e.annahmen.any { it.art == Bewertungsmodelle.Art.ABSCHLUSS_STATT_TTM }

    @Test fun statementFallbackCarriesNote() {
        val ev = (2021..2023).map { yearFor("$it-12-31", ebit = 500.0, schulden = 200.0, kasse = 100.0) }
        assertTrue(hasNote(Bewertungsmodelle.historicalEvEbit(inputFor(ev))))
        assertTrue(hasNote(Bewertungsmodelle.historicalEvEbit(inputFor(ev, ebitTtm = 600.0))))
        assertTrue(hasNote(Bewertungsmodelle.historicalEvEbit(inputFor(ev, kasse = 300.0, schulden = 100.0))))
        assertFalse(hasNote(Bewertungsmodelle.historicalEvEbit(inputFor(ev, kasse = 300.0, schulden = 100.0, ebitTtm = 600.0))))
        val kuv = (2021..2023).map { yearFor("$it-12-31", umsatz = 1000.0) }
        assertTrue(hasNote(Bewertungsmodelle.historicalPs(inputFor(kuv))))
        assertFalse(hasNote(Bewertungsmodelle.historicalPs(inputFor(kuv, umsatzTtm = 1200.0))))
    }

    @Test fun bafinNameInNormalOrder() {
        fun g(p: String) = app.tryfolio.market.Bafin.Geschaeft(id = "1", e = "Muster AG", p = p, d = "2026-01-01")
        assertEquals("Hans Müller", g("Müller, Hans").anzeigeName)
        // Companies and names without exactly one comma stay
        assertEquals("Beteiligungs GmbH", g("Beteiligungs GmbH").anzeigeName)
        assertEquals("Müller, Hans, Dr.", g("Müller, Hans, Dr.").anzeigeName)
    }

    // ------------------------------------------------------------ stock finder: dividend threshold as displayed
    @Test fun dividendFilterRoundsAsDisplayed() {
        val l = Aktienfinder.assess(
            listOf(
                Daten("A", "A", branche = "BAU", gewinn = 1.0, buchwert = 10.0, dividende = 2.96),
                Daten("B", "B", branche = "BAU", gewinn = 1.0, buchwert = 10.0, dividende = 2.94),
                Daten("C", "C", branche = "BAU", gewinn = 1.0, buchwert = 10.0, dividende = 3.2),
            ),
        )
        val treffer = Aktienfinder.selectionOf(l, Aktienfinder.Filter(dividende = 3.0), Aktienfinder.Sortierung.Gesamt).map { it.symbol }.toSet()
        // 2.96 is displayed as 3.0 and meets the threshold 3.0, 2.94 is displayed as 2.9
        assertEquals(setOf("A", "C"), treffer)
    }
}
