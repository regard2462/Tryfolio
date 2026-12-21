package app.tryfolio.engine

import app.tryfolio.engine.FinderVorlagen.Feld
import app.tryfolio.engine.FinderVorlagen.Grenze
import app.tryfolio.engine.FinderVorlagen.Pruefung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

// Selection grid in the stock finder (0.78) with invented values: rank sum, share limits, „mindestens n von m“ (at least n of m), top group,
// fields from the annual statements and the nine presets.
class Fassung078RasterTest {

    private val jetzt = LocalDate.of(2026, 6, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun d(
        symbol: String, branche: String = "MASCHINEN", werte: Map<Feld, Double> = emptyMap(), kgv: Double? = null, kbv: Double? = null,
        boersenwert: Double? = 2e9, dividende: Double? = null, insider: Int? = null, mitAbschluss: Boolean = true, mitDetails: Boolean = false,
        sektor: String = "", freierCashflow: Double? = null,
    ) = Aktienfinder.Daten(
        symbol, symbol, "US", branche, kgv = kgv, kbv = kbv, boersenwert = boersenwert, dividende = dividende, insider = insider,
        mitAbschluss = mitAbschluss, mitDetails = mitDetails, sektor = sektor, freierCashflow = freierCashflow, werte = werte,
    )

    private fun v(id: String) = FinderVorlagen.templateOf(id)!!

    private fun verify(liste: List<Aktienfinder.Daten>, id: String) = FinderRaster.verify(liste, v(id).grenzen, v(id), jetzt)

    // ------------------------------------------------------------ Building blocks

    @Test
    fun ranksWithTies() {
        val r = FinderRaster.percentileRanks(mapOf("A" to 30.0, "B" to 10.0, "C" to 30.0, "D" to 20.0))
        assertEquals(1.5, r.getValue("A"), 1e-9)
        assertEquals(1.5, r.getValue("C"), 1e-9)
        assertEquals(3.0, r.getValue("D"), 1e-9)
        assertEquals(4.0, r.getValue("B"), 1e-9)
        // Ascending: the smallest value is the best
        assertEquals(1.0, FinderRaster.percentileRanks(mapOf("A" to 30.0, "B" to 10.0), oben = false).getValue("B"), 1e-9)
    }

    @Test
    fun rankSumOnlyWithAllValues() {
        val rendite = mapOf("A" to 12.0, "B" to 8.0, "C" to 20.0, "OHNE" to 99.0)
        val kapital = mapOf("A" to 40.0, "B" to 10.0, "C" to 25.0)
        val s = FinderRaster.rankSum(listOf(rendite to true, kapital to true))
        assertEquals(setOf("A", "B", "C"), s.keys)
        // A: rank 2 + 1, C: 1 + 2, B: 3 + 3. OHNE does not count and does not shift any rank
        assertEquals(3.0, s.getValue("A"), 1e-9)
        assertEquals(3.0, s.getValue("C"), 1e-9)
        assertEquals(6.0, s.getValue("B"), 1e-9)
        assertTrue(FinderRaster.rankSum(emptyList()).isEmpty())
    }

    @Test
    fun thresholdOfTheShare() {
        val werte = (1..10).map { it.toDouble() }
        assertEquals(3.0, FinderRaster.quantileThreshold(werte, 0.3)!!, 1e-9)
        assertEquals(4.0, FinderRaster.quantileThreshold(werte, 0.4)!!, 1e-9)
        assertEquals(8.0, FinderRaster.quantileThreshold(werte, 0.3, oben = true)!!, 1e-9)
        // Rounded up: 30 % of seven securities are three
        assertEquals(3.0, FinderRaster.quantileThreshold((1..7).map { it.toDouble() }, 0.3)!!, 1e-9)
        assertNull(FinderRaster.quantileThreshold(listOf(1.0, 2.0, 3.0, 4.0), 0.5))
    }

    @Test
    fun atLeastNOfM() {
        val ja = Pruefung.JA
        val nein = Pruefung.NEIN
        val offen = Pruefung.OFFEN
        assertEquals(ja, FinderRaster.minimumMetricCount(listOf(ja, nein, ja, nein), 2))
        assertEquals(nein, FinderRaster.minimumMetricCount(listOf(ja, nein, nein, nein), 2))
        assertEquals(offen, FinderRaster.minimumMetricCount(listOf(ja, nein, offen, nein), 2))
        assertEquals(ja, FinderRaster.minimumMetricCount(listOf(ja, ja, offen, offen), 2))
    }

    @Test
    fun topHighestAndLowest() {
        val w = mapOf("A" to 5.0, "B" to 9.0, "C" to 7.0, "D" to 9.0)
        assertEquals(setOf("B", "D"), FinderRaster.topOf(w, 2, oben = true))
        assertEquals(setOf("A", "C"), FinderRaster.topOf(w, 2, oben = false))
        // Tie: the key decides
        assertEquals(setOf("B"), FinderRaster.topOf(w, 1, oben = true))
    }

    // ------------------------------------------------------------ Fields from the annual financial statements

    private fun yearsOf() = listOf(
        Qualitaet.Jahr("2023-12-31", "USD", nettogewinn = 80.0, umsatz = 1800.0),
        Qualitaet.Jahr("2024-12-31", "USD", nettogewinn = 100.0, umsatz = 1900.0),
        Qualitaet.Jahr(
            "2025-12-31", "USD", nettogewinn = 120.0, umsatz = 2000.0, bilanzsumme = 3000.0, umlaufvermoegen = 1500.0, kurzfristSchulden = 500.0,
            verbindlichkeiten = 900.0, ebit = 200.0, cashflow = 250.0, freierCashflow = 150.0, sachanlagen = 600.0, gesamtschulden = 400.0, kasse = 300.0,
        ),
    )

    @Test
    fun calculatesBalanceSheetValues() {
        val w = FinderRaster.balanceSheetValues(yearsOf(), boersenwert = 1200.0, jeEuro = 1.25, mitNeuenFeldern = true, jetzt = jetzt)
        assertEquals(12.0, w.getValue(Feld.KGV_SCHNITT3), 1e-9)
        assertEquals(1600.0, w.getValue(Feld.UMSATZ), 1e-9)
        assertEquals(6.0, w.getValue(Feld.MARGE), 1e-9)
        assertEquals(0.6, w.getValue(Feld.KUV), 1e-9)
        assertEquals(50.0, w.getValue(Feld.NETTO_UMLAUF), 1e-9)
        assertEquals(4.8, w.getValue(Feld.KCF), 1e-9)
        assertEquals(8.0, w.getValue(Feld.KFCF), 1e-9)
        // EBIT 200 divided by enterprise value 1200 + 400 - 300 and by net working capital without cash (1500 - 500 - 300 = 700) plus property, plant and equipment 600 (0.90)
        assertEquals(200.0 / 1300.0 * 100.0, w.getValue(Feld.GEWINNRENDITE), 1e-9)
        assertEquals(200.0 / 1300.0 * 100.0, w.getValue(Feld.KAPITALRENDITE), 1e-9)
    }

    @Test
    fun balanceSheetValuesMissingWithoutBasis() {
        // Fetch without the new fields: no returns of the magic formula, the rest stands
        val alt = FinderRaster.balanceSheetValues(yearsOf(), 1200.0, 1.25, mitNeuenFeldern = false, jetzt = jetzt)
        assertNull(alt[Feld.GEWINNRENDITE])
        assertNull(alt[Feld.KAPITALRENDITE])
        assertNotNull(alt[Feld.KUV])
        // Without cash and without property, plant and equipment nothing is estimated; missing debt counts as zero
        val j = yearsOf()
        val ohne = FinderRaster.balanceSheetValues(j.dropLast(1) + j.last().copy(kasse = null, sachanlagen = null), 1200.0, 1.25, true, jetzt)
        assertNull(ohne[Feld.GEWINNRENDITE])
        assertNull(ohne[Feld.KAPITALRENDITE])
        val schuldenfrei = FinderRaster.balanceSheetValues(j.dropLast(1) + j.last().copy(gesamtschulden = null), 1200.0, 1.25, true, jetzt)
        assertEquals(200.0 / 900.0 * 100.0, schuldenfrei.getValue(Feld.GEWINNRENDITE), 1e-9)
        // Loss on average, only two years or a gap in the series: no P/E on the average
        assertNull(FinderRaster.balanceSheetValues(j.map { it.copy(nettogewinn = -50.0) }, 1200.0, 1.25, true, jetzt)[Feld.KGV_SCHNITT3])
        assertNull(FinderRaster.balanceSheetValues(j.takeLast(2), 1200.0, 1.25, true, jetzt)[Feld.KGV_SCHNITT3])
        assertNull(FinderRaster.balanceSheetValues(listOf(j[0].copy(ende = "2021-12-31"), j[1], j[2]), 1200.0, 1.25, true, jetzt)[Feld.KGV_SCHNITT3])
        // Without market value only what does not need it; an old last year yields nothing
        val ohneWert = FinderRaster.balanceSheetValues(j, null, 1.25, true, jetzt)
        assertEquals(setOf(Feld.UMSATZ, Feld.MARGE, Feld.KAPITALRENDITE), ohneWert.keys)
        assertTrue(FinderRaster.balanceSheetValues(j, 1200.0, 1.25, true, jetzt + 900L * 86_400_000L).isEmpty())
        assertTrue(FinderRaster.balanceSheetValues(emptyList(), 1200.0, 1.25, true, jetzt).isEmpty())
    }

    @Test
    fun statementParsesNewFields() {
        fun seriesOf(typ: String, wert: Double) =
            """{"meta":{"type":["$typ"]},"$typ":[{"asOfDate":"2025-12-31","currencyCode":"USD","reportedValue":{"raw":$wert}}]}"""
        val text = """{"timeseries":{"result":[""" + listOf(
            seriesOf("annualNetPPE", 600.0), seriesOf("annualTotalDebt", 400.0), seriesOf("annualCashAndCashEquivalents", 250.0),
            seriesOf("annualCashCashEquivalentsAndShortTermInvestments", 300.0),
        ).joinToString(",") + "]}}"
        val j = Qualitaet.readFrom(text).single()
        assertEquals(600.0, j.sachanlagen!!, 1e-9)
        assertEquals(400.0, j.gesamtschulden!!, 1e-9)
        // Cash including short-term investments takes precedence
        assertEquals(300.0, j.kasse!!, 1e-9)
        listOf("annualNetPPE", "annualTotalDebt", "annualCashCashEquivalentsAndShortTermInvestments", "annualCashAndCashEquivalents")
            .forEach { assertTrue(it, it in Qualitaet.FELDER) }
    }

    @Test
    fun oldEntryStaysValidAndIsBackfilled() {
        val alt = FinderBilanz.Eintrag(jetzt - 86_400_000L, yearsOf())
        assertTrue(FinderBilanz.validated(alt, jetzt))
        assertFalse(FinderBilanz.currentOne(alt, jetzt))
        assertTrue(FinderBilanz.currentOne(FinderBilanz.entryFor(yearsOf(), jetzt), jetzt))
        // Without years there is nothing to catch up on
        assertTrue(FinderBilanz.currentOne(FinderBilanz.Eintrag(jetzt - 86_400_000L), jetzt))
        // The field state survives writing and reading
        val zurueck = FinderBilanz.readFrom(FinderBilanz.writeOut(mapOf("A" to FinderBilanz.entryFor(yearsOf(), jetzt), "B" to alt), jetzt))
        assertEquals(FinderBilanz.SCORE_STAND, zurueck.getValue("A").f)
        assertEquals(0, zurueck.getValue("B").f)
    }

    // ------------------------------------------------------------ Templates

    @Test
    fun grahamDefensive() {
        fun w(kgv3: Double, umsatz: Double) = mapOf(Feld.KGV_SCHNITT3 to kgv3, Feld.UMSATZ to umsatz)
        val liste = listOf(
            d("JA", werte = w(12.0, 2e9), kbv = 1.4),
            // P/E and P/B each within the limit, the product 15 times 1.5 = 22.5 only just
            d("RAND", werte = w(15.0, 2e9), kbv = 1.5),
            d("PRODUKT", werte = w(14.0, 2e9), kbv = 1.7),
            d("KLEIN", werte = w(10.0, 5e8), kbv = 1.0),
            d("TEUER", werte = w(18.0, 2e9), kbv = 1.0),
            d("OFFEN", kbv = 1.0, mitAbschluss = false),
            d("BANK", branche = "BANKEN", kbv = 0.8),
        )
        val p = verify(liste, "GRAHAM")
        assertEquals(Pruefung.JA, p["JA"])
        assertEquals(Pruefung.JA, p["RAND"])
        assertEquals(Pruefung.NEIN, p["PRODUKT"])
        assertEquals(Pruefung.NEIN, p["KLEIN"])
        assertEquals(Pruefung.NEIN, p["TEUER"])
        assertEquals(Pruefung.OFFEN, p["OFFEN"])
        // There are no annual statements to load for banks: not open but eliminated
        assertEquals(Pruefung.NEIN, p["BANK"])
        assertEquals(16.8, FinderVorlagen.valueFor(liste[0], Feld.GRAHAM_PRODUKT)!!, 1e-9)
    }

    @Test
    fun netNets() {
        val p = verify(listOf(d("JA", werte = mapOf(Feld.NETTO_UMLAUF to 130.0)), d("NEIN", werte = mapOf(Feld.NETTO_UMLAUF to 80.0)), d("OHNE")), "NETNETS")
        assertEquals(Pruefung.JA, p["JA"])
        assertEquals(Pruefung.NEIN, p["NEIN"])
        assertEquals(Pruefung.NEIN, p["OHNE"])
    }

    @Test
    fun magicFormulaOrdersByRankSum() {
        fun w(rendite: Double, kapital: Double) = mapOf(Feld.GEWINNRENDITE to rendite, Feld.KAPITALRENDITE to kapital)
        val liste = listOf(
            d("A", werte = w(12.0, 40.0)), d("B", werte = w(8.0, 10.0)), d("C", werte = w(20.0, 60.0)), d("D", werte = w(15.0, 15.0)),
            d("VERLUST", werte = w(-3.0, -5.0)),
            d("BANK", branche = "BANKEN", werte = w(50.0, 90.0)), d("STROM", branche = "VERSORGER", werte = w(50.0, 90.0)),
            // The catalogue's industry fits, Yahoo's sector states a financial company or utility
            d("FINANZ", branche = "HOLDINGS", sektor = "Financial Services", werte = w(50.0, 90.0)),
            d("WASSER", branche = "UMWELT", sektor = "Utilities", werte = w(50.0, 90.0)),
            d("OFFEN", mitAbschluss = false),
        )
        val z = v("ZAUBERFORMEL")
        assertEquals(2, z.rang.size)
        val f = Aktienfinder.Filter(grenzen = z.grenzen, vorlage = z.id)
        val a = Aktienfinder.filterAndSortChecked(Aktienfinder.assess(liste), f, Aktienfinder.Sortierung.Rang(z.rang), jetzt)
        // C: 1 + 1, A: 3 + 2, D: 2 + 3, B: 4 + 4; A before D with an equal sum by symbol. Unchecked ones at the end
        assertEquals(listOf("C", "A", "D", "B", "OFFEN"), a.liste.map { it.symbol })
        listOf("VERLUST", "BANK", "STROM", "FINANZ", "WASSER").forEach { assertEquals(it, Pruefung.NEIN, a.pruefung[it]) }
        assertEquals(Pruefung.OFFEN, a.pruefung["OFFEN"])
        // The export takes only securely matching values
        assertEquals(listOf("C", "A", "D", "B"), FinderExport.matchFor(a.liste, a.pruefung).map { it.symbol })
    }

    @Test
    fun galleaTwoOfFour() {
        fun w(hoch: Double, kfcf: Double? = null, kuv: Double? = null) =
            listOfNotNull(Feld.HOCH52 to hoch, kfcf?.let { Feld.KFCF to it }, kuv?.let { Feld.KUV to it }).toMap()
        val liste = listOf(
            // P/E and P/S cheap
            d("ZWEI", insider = 20, kgv = 9.0, kbv = 2.0, werte = w(-60.0, kfcf = 30.0, kuv = 0.7)),
            // Only the P/B
            d("EINS", insider = 20, kgv = 25.0, kbv = 0.8, werte = w(-60.0, kfcf = 30.0, kuv = 3.0)),
            // One met, the annual statements still missing: open
            d("WARTET", insider = 20, kgv = 9.0, kbv = 2.0, werte = w(-60.0), mitAbschluss = false),
            // Two from the batch fetch met: certain, even without annual statements
            d("SCHON", insider = 20, kgv = 9.0, kbv = 0.8, werte = w(-60.0), mitAbschluss = false),
            d("VERKAUF", insider = -10, kgv = 9.0, kbv = 0.8, werte = w(-60.0)),
            d("KEINE", kgv = 9.0, kbv = 0.8, werte = w(-60.0)),
            d("HOCH", insider = 20, kgv = 9.0, kbv = 0.8, werte = w(-30.0)),
            d("KLEIN", insider = 20, kgv = 9.0, kbv = 0.8, werte = w(-60.0), boersenwert = 1e8),
        )
        val p = verify(liste, "GALLEA")
        assertEquals(Pruefung.JA, p["ZWEI"])
        assertEquals(Pruefung.NEIN, p["EINS"])
        assertEquals(Pruefung.OFFEN, p["WARTET"])
        assertEquals(Pruefung.JA, p["SCHON"])
        listOf("VERKAUF", "KEINE", "HOCH", "KLEIN").forEach { assertEquals(it, Pruefung.NEIN, p[it]) }
        // One optional limit deselected: two of the remaining three
        val g = v("GALLEA").grenzen.filter { !(it.wahl && it.feld == Feld.KUV) }
        assertEquals(Pruefung.NEIN, FinderRaster.verify(liste, g, v("GALLEA"), jetzt)["ZWEI"])
    }

    @Test
    fun shareLimitsDreman() {
        // Ten securities with P/E 10, P/B 1 to 10 and price to cash flow 10 to 1: the lowest four each
        val liste = (1..10).map { i -> d("W$i", kgv = 10.0, kbv = i.toDouble(), werte = mapOf(Feld.KCF to (11 - i).toDouble())) } +
            d("TEUER", kgv = 20.0, kbv = 0.5, werte = mapOf(Feld.KCF to 0.5))
        val nurKbv = FinderRaster.verify(liste, v("DREMAN").grenzen.filter { it.feld != Feld.KCF }, v("DREMAN"), jetzt)
        // TEUER counts in the threshold (P/B 0.5) but is eliminated on P/E: eleven securities, 40 % are five, so up to P/B 4
        assertEquals(listOf("W1", "W2", "W3", "W4"), liste.filter { nurKbv[it.symbol] == Pruefung.JA }.map { it.symbol })
        // Both shares together are mutually exclusive here
        assertTrue(verify(liste, "DREMAN").values.none { it == Pruefung.JA })
        // Too few securities for a share: eliminated
        assertTrue(verify(liste.take(3), "DREMAN").values.all { it == Pruefung.NEIN })
        // If the annual statements are still missing, the securities that already pass the P/B stay open
        val wartend = verify(liste.take(10).map { it.copy(mitAbschluss = false, werte = emptyMap()) }, "DREMAN")
        assertEquals(listOf("W1", "W2", "W3", "W4"), liste.filter { wartend[it.symbol] == Pruefung.OFFEN }.map { it.symbol })
        assertEquals(6, wartend.values.count { it == Pruefung.NEIN })
    }

    @Test
    fun oShaughnessyAndNeff() {
        val liste = (1..10).map { i -> d("W$i", werte = mapOf(Feld.KUV to i * 0.5), boersenwert = if (i == 2) 5e8 else 3e9) }
        val p = verify(liste, "OSHAUGHNESSY")
        // The lowest 30 % are W1 to W3, W2 is too small
        assertEquals(listOf("W1", "W3"), liste.filter { p[it.symbol] == Pruefung.JA }.map { it.symbol })
        val neff = (1..10).map { i ->
            d("N$i", kgv = 5.0 + i, dividende = if (i == 1) 1.0 else 3.0, mitDetails = true, werte = mapOf(Feld.GEWINN_FUENF to if (i == 3) 4.0 else 9.0))
        }
        val pn = verify(neff, "NEFF")
        // P/E among the lowest 40 %: N1 to N4; N1 pays too little dividend, N3 grows too slowly
        assertEquals(listOf("N2", "N4"), neff.filter { pn[it.symbol] == Pruefung.JA }.map { it.symbol })
        // Without a profile the growth is still open
        assertEquals(Pruefung.OFFEN, verify(neff.map { it.copy(mitDetails = false, werte = emptyMap()) }, "NEFF")["N2"])
    }

    @Test
    fun fisher() {
        fun w(kuv: Double, marge: Double, wachstum: Double) = mapOf(Feld.KUV to kuv, Feld.MARGE to marge, Feld.GEWINN_FUENF to wachstum)
        val liste = listOf(
            d("JA", werte = w(1.2, 8.0, 18.0), freierCashflow = 5e7, mitDetails = true),
            d("TEUER", werte = w(2.0, 8.0, 18.0), freierCashflow = 5e7, mitDetails = true),
            d("MARGE", werte = w(1.2, 3.0, 18.0), freierCashflow = 5e7, mitDetails = true),
            d("LANGSAM", werte = w(1.2, 8.0, 10.0), freierCashflow = 5e7, mitDetails = true),
            d("ABFLUSS", werte = w(1.2, 8.0, 18.0), freierCashflow = -5e7, mitDetails = true),
        )
        val p = verify(liste, "FISHER")
        assertEquals(listOf("JA"), liste.filter { p[it.symbol] == Pruefung.JA }.map { it.symbol })
    }

    @Test
    fun dividendDogs() {
        // Twelve securities: yield 1 to 12 %, price 120 to 10. The ten highest yields are W3 to W12, of those the five
        // lowest prices W8 to W12
        val liste = (1..12).map { i -> d("W$i", dividende = i.toDouble(), werte = mapOf(Feld.KURS to (130 - i * 10).toDouble())) } +
            d("OHNE", dividende = null, kgv = 10.0, werte = mapOf(Feld.KURS to 1.0))
        val h = v("DIVIDENDEN_HUNDE")
        val a = Aktienfinder.filterAndSortChecked(
            Aktienfinder.assess(liste), Aktienfinder.Filter(grenzen = h.grenzen, vorlage = h.id),
            Aktienfinder.Sortierung.NachFeld(h.sortierung!!, h.aufsteigend), jetzt,
        )
        assertEquals(listOf("W12", "W11", "W10", "W9", "W8"), a.liste.map { it.symbol })
        // Only the first stage: the ten highest yields
        val zehn = FinderRaster.verify(liste, h.grenzen.take(1), h, jetzt)
        assertEquals(10, zehn.values.count { it == Pruefung.JA })
        assertEquals(Pruefung.NEIN, zehn["W2"])
        assertEquals(Pruefung.NEIN, zehn["OHNE"])
        // A security without loaded metrics does not count once the top group is full: exactly five remain
        val mitOffen = liste + d("OFFEN", dividende = null, werte = mapOf(Feld.KURS to 2.0)).copy(mitSammel = false)
        val p = verify(mitOffen, "DIVIDENDEN_HUNDE")
        assertEquals(Pruefung.NEIN, p["OFFEN"])
        assertEquals(5, p.values.count { it != Pruefung.NEIN })
    }

    @Test
    fun fixedLimitsAsBefore() {
        // Without a preset and without new rules FinderRaster decides like FinderVorlagen.pruefen
        val g = listOf(Grenze(Feld.KURS, 5.0), Grenze(Feld.LEER, max = 20.0), Grenze(Feld.RSI, max = 30.0))
        val liste = listOf(
            Aktienfinder.Daten("A", "A", "US", werte = mapOf(Feld.KURS to 10.0)),
            Aktienfinder.Daten("B", "B", "US", mitDetails = true, mitKerzen = true, werte = mapOf(Feld.KURS to 10.0, Feld.RSI to 25.0)),
            Aktienfinder.Daten("C", "C", "US", mitDetails = true, leer = 30.0, werte = mapOf(Feld.KURS to 10.0)),
            Aktienfinder.Daten("D", "D", "US", werte = mapOf(Feld.KURS to 2.0)),
        )
        val p = FinderRaster.verify(liste, g, null, jetzt)
        liste.forEach { assertEquals(it.symbol, FinderVorlagen.verify(it, g, jetzt), p[it.symbol]) }
    }

    @Test
    fun newTemplatesWithTexts() {
        val ids = listOf("GRAHAM", "NETNETS", "ZAUBERFORMEL", "GALLEA", "NEFF", "FISHER", "DREMAN", "OSHAUGHNESSY", "DIVIDENDEN_HUNDE")
        assertEquals(ids, FinderVorlagen.VORLAGEN.filter { it.nummer in 32..40 }.map { it.id })
        for (id in ids) for (s in listOf(app.tryfolio.i18n.De, app.tryfolio.i18n.En)) {
            val vorlage = v(id)
            assertTrue(id, s.afTemplate(id) != id)
            assertTrue(id, s.afTemplateIdea(id).isNotBlank())
            if (vorlage.unvollstaendig) assertNotNull(id, s.afTemplateMissing(id))
            vorlage.grenzen.forEach { assertTrue(it.feld.name, s.afField(it.feld.name).isNotBlank()) }
            // Every new field has a label (KUV is called in German like its key)
            Feld.entries.filter { it.ordinal >= Feld.INSIDER.ordinal && it != Feld.KUV }.forEach { assertTrue(it.name, s.afField(it.name) != it.name) }
            // No dashes and no ellipses in the new texts
            listOfNotNull(s.afTemplate(id), s.afTemplateIdea(id), s.afTemplateMissing(id)).forEach { t ->
                assertFalse(t, t.contains('–') || t.contains('—') || t.contains('…'))
            }
        }
        assertEquals(2, v("GALLEA").mindestens)
        assertEquals(4, v("GALLEA").grenzen.count { it.wahl })
        // Fields of the new presets do without an individual fetch for every security, except growth and free cash flow
        assertEquals(emptySet<FinderVorlagen.Stufe>(), FinderVorlagen.levelsOf(v("DIVIDENDEN_HUNDE").grenzen))
        assertEquals(setOf(FinderVorlagen.Stufe.BILANZ), FinderVorlagen.levelsOf(v("ZAUBERFORMEL").grenzen))
    }
}
