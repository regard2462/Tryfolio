package app.tryfolio.engine

import app.tryfolio.engine.Aktienfinder.Bereich
import app.tryfolio.engine.Aktienfinder.Daten
import app.tryfolio.engine.Aktienfinder.Einordnung
import app.tryfolio.engine.Aktienfinder.Kennzahl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.92: stock finder with areas, weights, classification, reasons, filters and sorting.
class Fassung592FinderTest {

    // Five stocks of the same sector with P/E 10 to 40, so that the sector average is 20.
    private fun sectorOf(): List<Daten> = listOf(10.0, 15.0, 20.0, 30.0, 40.0).mapIndexed { i, kgv ->
        Daten("S$i", "Firma $i", land = "US", branche = "SOFTWARE", kgv = kgv, kgvErwartet = kgv, kbv = 2.0 + i)
    }

    @Test fun defaultWeightsSumToHundred() {
        assertEquals(100, Bereich.entries.sumOf { it.gewicht })
        Kennzahl.entries.forEach { assertTrue(it.bereich in Bereich.entries) }
    }

    @Test fun relativeToIndustryAverage() {
        assertEquals(50.0, Aktienfinder.relativeToMean(20.0, 20.0)!!, 1e-9)
        assertEquals(100.0, Aktienfinder.relativeToMean(10.0, 20.0)!!, 1e-9)
        assertEquals(0.0, Aktienfinder.relativeToMean(40.0, 20.0)!!, 1e-9)
        assertEquals(100.0, Aktienfinder.relativeToMean(2.0, 20.0)!!, 1e-9)
        // Loss or missing average: no value
        assertNull(Aktienfinder.relativeToMean(-5.0, 20.0))
        assertNull(Aktienfinder.relativeToMean(10.0, null))
        assertEquals(20.0, Aktienfinder.median(listOf(10.0, 15.0, 20.0, 30.0, 40.0))!!, 1e-9)
        assertNull(Aktienfinder.median(listOf(10.0, 15.0, 20.0, 30.0)))
        // Outliers above the limit do not count
        assertEquals(15.0, Aktienfinder.median(listOf(10.0, 15.0, 20.0, 30.0, 5000.0, -3.0, 12.0), min = 5)!!, 1e-9)
    }

    @Test fun pointsPerMetric() {
        assertEquals(70.0, Aktienfinder.pegPoints(0.5), 1e-9)
        assertEquals(50.0, Aktienfinder.pegPoints(1.0), 1e-9)
        assertEquals(0.0, Aktienfinder.pegPoints(3.0), 1e-9)
        assertEquals(100.0, Aktienfinder.yieldPoints(20.0), 1e-9)
        assertEquals(30.0, Aktienfinder.yieldPoints(0.0), 1e-9)
        assertEquals(50.0, Aktienfinder.growthPoints(0.0), 1e-9)
        assertEquals(100.0, Aktienfinder.gradePoints(1.5), 1e-9)
        assertEquals(50.0, Aktienfinder.gradePoints(2.5), 1e-9)
        assertEquals(0.0, Aktienfinder.gradePoints(3.5), 1e-9)
        assertEquals(60.0, Aktienfinder.insiderPoints(0, true), 1e-9)
        assertEquals(0.0, Aktienfinder.insiderPoints(-100, false), 1e-9)
        assertEquals(20.0, Aktienfinder.shortInterestPoints(10.0, us = true), 1e-9)
        assertEquals(85.0, Aktienfinder.shortInterestPoints(1.0, us = false), 1e-9)
        // What is in the price: required equal to expected growth is neutral, 10 points less required is full
        assertEquals(50.0, Aktienfinder.pricedInPoints(8.0, 8.0), 1e-9)
        assertEquals(100.0, Aktienfinder.pricedInPoints(0.0, 10.0), 1e-9)
        // Mentions: under five no value, doubled clearly above 50
        assertNull(Aktienfinder.mentionPoints(3, 1))
        assertTrue(Aktienfinder.mentionPoints(45, 20)!! > 65.0)
        assertTrue(Aktienfinder.mentionPoints(20, 45)!! < 35.0)
    }

    @Test fun growthAndGrade() {
        assertEquals(10.0, Aktienfinder.growthOf(2.0, 2.2)!!, 1e-9)
        assertNull(Aktienfinder.growthOf(-1.0, 2.0))
        assertEquals(100.0, Aktienfinder.growthOf(1.0, 9.0)!!, 1e-9)
        assertEquals(2.3, Aktienfinder.gradeFromText("2.3 - Buy")!!, 1e-9)
        assertNull(Aktienfinder.gradeFromText("Buy"))
        assertNull(Aktienfinder.gradeFromText("7.0 - ?"))
    }

    @Test fun ranksWithTies() {
        val r = Aktienfinder.percentileRanks(mapOf("a" to 1.0, "b" to 2.0, "c" to 2.0, "d" to 3.0))
        assertEquals(0.0, r.getValue("a"), 1e-9)
        assertEquals(r.getValue("b"), r.getValue("c"), 1e-9)
        assertEquals(100.0, r.getValue("d"), 1e-9)
        assertEquals(50.0, Aktienfinder.percentileRanks(mapOf("x" to 5.0)).getValue("x"), 1e-9)
    }

    @Test fun cheapStockOfIndustryFirst() {
        val e = Aktienfinder.assess(sectorOf()).associateBy { it.symbol }
        val billig = e.getValue("S0")
        val teuer = e.getValue("S4")
        assertTrue(billig.gesamt > teuer.gesamt)
        assertEquals(Einordnung.GUENSTIG, billig.einordnung)
        assertEquals(Einordnung.TEUER, teuer.einordnung)
        assertEquals(Einordnung.FAIR, e.getValue("S2").einordnung)
        // Reasons: at most three, by weight; for the expensive security they speak against it
        assertTrue(billig.gruende.size in 1..3)
        assertTrue(billig.gruende.all { it.gut })
        assertTrue(teuer.gruende.none { it.gut })
        assertEquals(Kennzahl.KGV, billig.gruende.first { it.kennzahl == Kennzahl.KGV }.kennzahl)
        assertEquals(20.0, billig.gruende.first { it.kennzahl == Kennzahl.KGV }.vergleich!!, 1e-9)
        // Only valuation has data: 25 % coverage, the other areas are left out (RM-24), factor 0.5 + 0.5 * 0.25
        assertEquals(0.25, billig.abdeckung, 1e-9)
        assertEquals(50.0 + (billig.bereiche.getValue(Bereich.BEWERTUNG)!! - 50.0) * (Aktienfinder.ABDECKUNG_MIN + (1.0 - Aktienfinder.ABDECKUNG_MIN) * 0.25), billig.gesamt, 1e-9)
        assertNull(billig.bereiche[Bereich.INSIDER])
    }

    @Test fun pricedInWithCappedGrowth() {
        // Earnings double next year: for ten years at most 25 % count
        val l = sectorOf() + Daten("W", "Erholung", branche = "SOFTWARE", kgv = 20.0, gewinn = 1.0, gewinnErwartet = 2.0)
        val g = Aktienfinder.assess(l).first { it.symbol == "W" }
        assertEquals(Aktienfinder.IM_KURS_HOECHSTENS, g.gruende.first { it.kennzahl == Kennzahl.IM_KURS }.vergleich!!, 1e-9)
        assertEquals(100.0, g.kennzahlen.getValue(Kennzahl.WACHSTUM), 1e-9)
    }

    @Test fun unclearWithoutTwoValuationFigures() {
        val l = sectorOf() + Daten("X", "Ohne Zahlen", branche = "SOFTWARE", kgv = 12.0)
        assertEquals(Einordnung.UNKLAR, Aktienfinder.assess(l).first { it.symbol == "X" }.einordnung)
    }

    @Test fun weightsShiftTheOrder() {
        val a = Daten("A", "Billig ohne Freunde", branche = "BAU", kgv = 8.0, kgvErwartet = 8.0, note = 4.0)
        val b = Daten("B", "Teuer, aber beliebt", branche = "BAU", kgv = 30.0, kgvErwartet = 30.0, note = 1.5)
        val fueller = (1..5).map { Daten("F$it", "F$it", branche = "BAU", kgv = 15.0, kgvErwartet = 15.0) }
        val nurBewertung = Bereich.entries.associateWith { if (it == Bereich.BEWERTUNG) 100.0 else 0.0 }
        val nurAnalysten = Bereich.entries.associateWith { if (it == Bereich.ANALYSTEN) 100.0 else 0.0 }
        fun firstEtfMatch(g: Map<Bereich, Double>) = Aktienfinder.assess(listOf(a, b) + fueller, g).filter { it.symbol in setOf("A", "B") }.maxByOrNull { it.gesamt }!!.symbol
        assertEquals("A", firstEtfMatch(nurBewertung))
        assertEquals("B", firstEtfMatch(nurAnalysten))
        // Without any weight no result
        assertTrue(Aktienfinder.assess(listOf(a), Bereich.entries.associateWith { 0.0 }).isEmpty())
    }

    @Test fun banksWithoutDebtAndBalanceSheet() {
        val bank = Daten("BK", "Bank", branche = "BANKEN", verschuldung = 8.0, bilanz = Bewertungsblick.Ampel.ROT)
        val firma = Daten("FI", "Firma", branche = "BAU", verschuldung = 8.0, bilanz = Bewertungsblick.Ampel.ROT)
        val e = Aktienfinder.assess(listOf(bank, firma)).associateBy { it.symbol }
        assertFalse(Kennzahl.SCHULDEN in e.getValue("BK").kennzahlen)
        assertFalse(Kennzahl.BILANZ in e.getValue("BK").kennzahlen)
        assertEquals(0.0, e.getValue("FI").kennzahlen.getValue(Kennzahl.SCHULDEN), 1e-9)
        assertEquals(15.0, e.getValue("FI").kennzahlen.getValue(Kennzahl.BILANZ), 1e-9)
    }

    @Test fun trendAsRankAndLine() {
        val l = listOf(
            Daten("A", "A", jahr = -20.0, linie200 = -20.0),
            Daten("B", "B", jahr = 5.0, linie200 = 0.0),
            Daten("C", "C", jahr = 60.0, linie200 = 20.0),
        )
        val e = Aktienfinder.assess(l).associateBy { it.symbol }
        assertEquals(0.0, e.getValue("A").bereiche.getValue(Bereich.TREND)!!, 1e-9)
        assertEquals(50.0, e.getValue("B").bereiche.getValue(Bereich.TREND)!!, 1e-9)
        assertEquals(100.0, e.getValue("C").bereiche.getValue(Bereich.TREND)!!, 1e-9)
    }

    @Test fun insiderValueDampedForFewPeople() {
        val eine = InsiderTrend.evaluate(listOf(InsiderTrend.Geschaeft("Chefin", InsiderTrend.Rolle.SPITZE, true, 50_000.0, "2026-09-01")), "2026-01-01")!!
        assertEquals(100, eine.wert)
        assertEquals(33, Aktienfinder.insiderScoreValue(eine))
        val drei = InsiderTrend.evaluate((1..3).map { InsiderTrend.Geschaeft("P$it", InsiderTrend.Rolle.AUFSICHT, false, 10_000.0, "2026-09-0$it") }, "2026-01-01")!!
        assertEquals(-100, Aktienfinder.insiderScoreValue(drei))
    }

    @Test fun filteredAndSorted() {
        val l = Aktienfinder.assess(
            sectorOf().mapIndexed { i, d ->
                d.copy(land = if (i % 2 == 0) "US" else "DE", dividende = i.toDouble(), boersenwert = (i + 1) * 3e9)
            },
        )
        val alle = Aktienfinder.selectionOf(l, Aktienfinder.Filter(), Aktienfinder.Sortierung.Gesamt)
        assertEquals(listOf("S0", "S1", "S2", "S3", "S4"), alle.map { it.symbol })
        assertEquals(listOf("S1", "S3"), Aktienfinder.selectionOf(l, Aktienfinder.Filter(land = "DE"), Aktienfinder.Sortierung.Gesamt).map { it.symbol })
        assertEquals(listOf("S4", "S3"), Aktienfinder.selectionOf(l, Aktienfinder.Filter(dividende = 3.0), Aktienfinder.Sortierung.Dividende).map { it.symbol })
        // Size: 3 bn medium, from 12 bn large
        assertEquals(listOf("S0", "S1", "S2"), Aktienfinder.selectionOf(l, Aktienfinder.Filter(groesse = Aktienfinder.Groesse.MITTEL), Aktienfinder.Sortierung.Gesamt).map { it.symbol })
        assertEquals(Aktienfinder.Groesse.KLEIN, Aktienfinder.sizeFor(1e9))
        assertNull(Aktienfinder.sizeFor(null))
        // Region via the mapping of the country
        assertEquals(2, Aktienfinder.selectionOf(l, Aktienfinder.Filter(region = "D"), Aktienfinder.Sortierung.Gesamt) { it.take(1) }.size)
        assertEquals(listOf("S0", "S1"), Aktienfinder.selectionOf(l, Aktienfinder.Filter(einordnung = Einordnung.GUENSTIG), Aktienfinder.Sortierung.Gesamt).map { it.symbol })
        // Minimum score in the sorted area
        val teil = Aktienfinder.selectionOf(l, Aktienfinder.Filter(mindest = 60.0), Aktienfinder.Sortierung.Teil(Bereich.BEWERTUNG))
        assertTrue(teil.isNotEmpty() && teil.all { it.bereiche.getValue(Bereich.BEWERTUNG)!! >= 60.0 })
        // Individual fetches for the best ones without details
        assertEquals(listOf("S0", "S1"), Aktienfinder.needingDetails(l, 2))
    }
}
