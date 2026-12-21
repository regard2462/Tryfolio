package app.tryfolio.engine

import app.tryfolio.i18n.FinderScoreTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Further scores in the stock finder: warning signs with deduction, sort values, filters and the search for a single stock.
class FinderScoresTest {

    private fun daten(
        symbol: String, kgv: Double = 15.0, fScore: Double? = 7.0, zone: Qualitaet.Zone? = Qualitaet.Zone.SICHER,
        beneish: Double? = -3.0, branche: String = "COMPUTER", sektor: String = "", industrie: String = "", altmanZ: Double? = 4.0,
    ) = Aktienfinder.Daten(
        symbol = symbol, name = symbol, branche = branche, kgv = kgv, kgvErwartet = kgv, kbv = 3.0, note = 2.0,
        fScore = fScore, zone = zone, sektor = sektor, industrie = industrie,
        scores = FinderScores.Scores(altmanZ = altmanZ, beneish = beneish),
    )

    @Test
    fun beneishAboveThresholdDeductsButThresholdDoesNot() {
        val auf = Aktienfinder.assess(listOf(daten("A", beneish = Beneish.SCHWELLE + 0.01))).single()
        assertEquals(listOf(FinderScores.Warnung.BENEISH), auf.warnungen)
        assertEquals(15.0, auf.abzug, 1e-9)
        assertEquals(auf.roh - 15.0, auf.gesamt, 1e-9)
        val genau = Aktienfinder.assess(listOf(daten("B", beneish = Beneish.SCHWELLE))).single()
        assertTrue(genau.warnungen.isEmpty())
        assertEquals(0.0, genau.abzug, 1e-9)
    }

    @Test
    fun altmanDistressAndPiotroskiThresholds() {
        val krise = Aktienfinder.assess(listOf(daten("A", zone = Qualitaet.Zone.GEFAEHRDET))).single()
        assertEquals(listOf(FinderScores.Warnung.ALTMAN), krise.warnungen)
        val drei = Aktienfinder.assess(listOf(daten("B", fScore = 3.0))).single()
        assertEquals(listOf(FinderScores.Warnung.PIOTROSKI), drei.warnungen)
        assertEquals(10.0, drei.abzug, 1e-9)
        val vier = Aktienfinder.assess(listOf(daten("C", fScore = 4.0))).single()
        assertTrue(vier.warnungen.isEmpty())
    }

    @Test
    fun deductionIsCappedAtThirty() {
        val alle = Aktienfinder.assess(listOf(daten("A", fScore = 1.0, zone = Qualitaet.Zone.GEFAEHRDET, beneish = 0.0))).single()
        assertEquals(3, alle.warnungen.size)
        assertEquals(FinderScores.ABZUG_MAX, alle.abzug, 1e-9)
        assertEquals(alle.roh - 30.0, alle.gesamt, 1e-9)
    }

    @Test
    fun flaggedStockWithTopRawScoreIsNoLongerOnTop() {
        // Same balance sheet figures, Y is cheaper and has the higher raw score, but Beneish warns
        val x = daten("X", kgv = 15.0, beneish = -3.0)
        val y = daten("Y", kgv = 12.0, beneish = 0.5)
        // Sector median needs at least five values
        val fueller = (1..5).map { daten("F$it", kgv = 15.0) }
        val erg = Aktienfinder.assess(listOf(x, y) + fueller)
        val ex = erg.first { it.symbol == "X" }
        val ey = erg.first { it.symbol == "Y" }
        assertTrue("Y hat die hoehere Rohpunktzahl", ey.roh > ex.roh)
        val reihe = Aktienfinder.selectionOf(erg, Aktienfinder.Filter(), Aktienfinder.Sortierung.Gesamt).map { it.symbol }
        assertTrue("X vor Y", reihe.indexOf("X") < reihe.indexOf("Y"))
        assertTrue("Y steht nicht an der Spitze", reihe.first() != "Y")
    }

    @Test
    fun noWarningSignWithoutIndustryOrForFinancials() {
        assertTrue(Aktienfinder.assess(listOf(daten("A", branche = "", beneish = 1.0, zone = Qualitaet.Zone.GEFAEHRDET, fScore = 0.0))).single().warnungen.isEmpty())
        assertTrue(Aktienfinder.assess(listOf(daten("B", branche = "BANKEN", beneish = 1.0, zone = Qualitaet.Zone.GEFAEHRDET, fScore = 0.0))).single().warnungen.isEmpty())
        // Sector unknown, but the source's sector says financial stock
        assertTrue(Aktienfinder.assess(listOf(daten("C", branche = "", sektor = "Financial Services", industrie = "Banks - Regional", beneish = 1.0))).single().warnungen.isEmpty())
        // Sector unknown, sector known and no financial stock: warning signs apply
        assertEquals(1, Aktienfinder.assess(listOf(daten("D", branche = "", sektor = "Technology", industrie = "Software", beneish = 1.0))).single().warnungen.size)
    }

    @Test
    fun filterHidesWarningSigns() {
        val erg = Aktienfinder.assess(listOf(daten("A"), daten("B", beneish = 1.0), daten("C", zone = Qualitaet.Zone.GEFAEHRDET)))
        val alle = Aktienfinder.selectionOf(erg, Aktienfinder.Filter(), Aktienfinder.Sortierung.Gesamt).map { it.symbol }
        assertEquals(setOf("A", "B", "C"), alle.toSet())
        val ohne = Aktienfinder.selectionOf(erg, Aktienfinder.Filter(ohneWarnung = true), Aktienfinder.Sortierung.Gesamt).map { it.symbol }
        assertEquals(listOf("A"), ohne)
    }

    @Test
    fun sortingByScoresWithMissingLast() {
        val erg = Aktienfinder.assess(listOf(
            daten("NIEDRIG", beneish = -3.5), daten("HOCH", beneish = -1.0), daten("FEHLT", beneish = null),
        ))
        fun seriesOf(art: FinderScores.Art) = Aktienfinder.selectionOf(erg, Aktienfinder.Filter(), Aktienfinder.Sortierung.Score(art)).map { it.symbol }
        // Beneish: the smaller the better; without value at the end
        assertEquals(listOf("NIEDRIG", "HOCH", "FEHLT"), seriesOf(FinderScores.Art.BENEISH).let { r -> r.filter { it != "FEHLT" } + r.filter { it == "FEHLT" } })
        assertEquals("FEHLT", seriesOf(FinderScores.Art.BENEISH).last())
        // Levermann and models: without value all equal, ordered by score
        assertEquals(3, seriesOf(FinderScores.Art.LEVERMANN).size)
    }

    @Test
    fun altmanSortsByZoneThenValue() {
        val erg = Aktienfinder.assess(listOf(
            daten("GRAU_HOCH", zone = Qualitaet.Zone.GRAU, altmanZ = 50.0),
            daten("SICHER_NIEDRIG", zone = Qualitaet.Zone.SICHER, altmanZ = 1.0),
            daten("KRISE", zone = Qualitaet.Zone.GEFAEHRDET, altmanZ = 1.0),
        ))
        val reihe = Aktienfinder.selectionOf(erg, Aktienfinder.Filter(), Aktienfinder.Sortierung.Score(FinderScores.Art.ALTMAN)).map { it.symbol }
        assertEquals(listOf("SICHER_NIEDRIG", "GRAU_HOCH", "KRISE"), reihe)
    }

    @Test
    fun piotroskiAndLevermannSortDescending() {
        val a = daten("A", fScore = 9.0).copy(scores = FinderScores.Scores(bewertung = FinderScores.Bewertung(6, 12, 13, 10.0, 5)))
        val b = daten("B", fScore = 5.0).copy(scores = FinderScores.Scores(bewertung = FinderScores.Bewertung(2, 12, 13, 40.0, 5)))
        val erg = Aktienfinder.assess(listOf(b, a))
        fun seriesOf(art: FinderScores.Art) = Aktienfinder.selectionOf(erg, Aktienfinder.Filter(), Aktienfinder.Sortierung.Score(art)).map { it.symbol }
        assertEquals(listOf("A", "B"), seriesOf(FinderScores.Art.PIOTROSKI))
        assertEquals(listOf("A", "B"), seriesOf(FinderScores.Art.LEVERMANN))
        assertEquals(listOf("B", "A"), seriesOf(FinderScores.Art.MODELLE))
    }

    @Test
    fun searchForListedStockShowsListResult() {
        val liste = listOf(daten("A", kgv = 10.0), daten("B", kgv = 20.0), daten("C", kgv = 30.0))
        val ausListe = Aktienfinder.assess(liste).first { it.symbol == "B" }
        val gesucht = FinderScores.singleOf(liste, liste[1])
        assertNotNull(gesucht)
        assertEquals(ausListe.gesamt, gesucht!!.gesamt, 1e-9)
        assertEquals(ausListe.warnungen, gesucht.warnungen)
    }

    @Test
    fun searchForUnlistedStockMeasuresItAgainstList() {
        val liste = listOf(daten("A", kgv = 10.0), daten("B", kgv = 20.0), daten("C", kgv = 30.0))
        val neu = daten("NEU", kgv = 9.0, beneish = 1.0)
        val e = FinderScores.singleOf(liste, neu)
        assertNotNull(e)
        assertEquals("NEU", e!!.symbol)
        assertEquals(listOf(FinderScores.Warnung.BENEISH), e.warnungen)
        // The list itself stays unchanged
        assertEquals(3, liste.size)
        // With the new data of the stock from the list it replaces its entry, the number of values stays the same
        val ersetzt = FinderScores.singleOf(liste, liste[0].copy(scores = FinderScores.Scores(beneish = 1.0)))
        assertEquals(listOf(FinderScores.Warnung.BENEISH), ersetzt!!.warnungen)
    }

    @Test
    fun textsHaveEqualKeysInBothLanguages() {
        assertEquals(FinderScoreTexte.keyOf(true), FinderScoreTexte.keyOf(false))
        FinderScores.Art.entries.forEach { assertTrue(FinderScoreTexte.text(true, "sort." + it.name).isNotBlank()) }
        FinderScores.Warnung.entries.forEach {
            assertTrue(FinderScoreTexte.text(true, "warn." + it.name + ".text", "1", "2").isNotBlank())
            assertTrue(FinderScoreTexte.text(false, "warn." + it.name + ".text", "1", "2").isNotBlank())
        }
    }

    // Made-up values: scale from the finder data (with profile), sorting more positive on top, without profile at the end
    private fun withProfile(symbol: String, marge: Double, wachstum: Double, kasse: Double, schulden: Double) = daten(symbol).copy(
        mitDetails = true, marge = marge, kasse = kasse, schulden = schulden, boersenwert = 1_000.0, kursziel = 20.0, analysten = 10,
        werte = mapOf(FinderVorlagen.Feld.UMSATZ_QUARTAL to wachstum),
    )

    @Test
    fun balanceSortsMorePositiveFirstWithoutProfileLast() {
        val gut = withProfile("GUT", marge = 25.0, wachstum = 20.0, kasse = 500.0, schulden = 100.0)
        val schlecht = withProfile("SCHLECHT", marge = -10.0, wachstum = -20.0, kasse = 10.0, schulden = 900.0)
        val ohne = daten("OHNE")
        val erg = Aktienfinder.assess(listOf(schlecht, ohne, gut))
        val wg = FinderScores.sortValue(gut, FinderScores.Art.WAAGE)
        val ws = FinderScores.sortValue(schlecht, FinderScores.Art.WAAGE)
        assertNotNull(wg)
        assertNotNull(ws)
        assertTrue("GUT hat den hoeheren Saldo", wg!! > ws!!)
        assertEquals(null, FinderScores.sortValue(ohne, FinderScores.Art.WAAGE))
        val reihe = Aktienfinder.selectionOf(erg, Aktienfinder.Filter(), Aktienfinder.Sortierung.Score(FinderScores.Art.WAAGE)).map { it.symbol }
        assertEquals(listOf("GUT", "SCHLECHT", "OHNE"), reihe)
        // The same value as the field Waage and the scale from BullBear
        assertEquals(wg, FinderVorlagen.valueFor(gut, FinderVorlagen.Feld.WAAGE))
        assertEquals(BullBear.scaleFromFinderData(gut, System.currentTimeMillis())!!.wert.toDouble(), wg, 1e-9)
    }

    @Test
    fun balanceTextsInBothLanguages() {
        assertTrue(FinderScoreTexte.text(true, "wert.WAAGE", "Etwas mehr Positives").contains("Etwas mehr Positives"))
        assertTrue(FinderScoreTexte.text(false, "wert.WAAGE", "Somewhat more positive").contains("Somewhat more positive"))
    }
}
