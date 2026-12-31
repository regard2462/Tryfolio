package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.EinstiegVergleich.Kosten
import app.tryfolio.i18n.EinstiegTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

// Savings plan review (0.78): lump sum against instalments over all start months, buying pullbacks against saving stubbornly.
class Fassung078SparplanRueckblickTest {

    private val zone = ZoneId.of("Europe/Berlin")
    private fun am(datum: String): Long = LocalDate.parse(datum).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private fun candleAt(datum: String, kurs: Double) = Candle(am(datum), kurs, kurs, kurs, kurs)
    private val frei = Kosten(0.0, 0.0, 0.0)

    @Test
    fun monthEndsTakeLastPriceAndFillGaps() {
        val m = EinstiegVergleich.monthEnds(
            listOf(candleAt("2024-01-10", 10.0), candleAt("2024-01-31", 11.0), candleAt("2024-02-15", 12.0), candleAt("2024-05-02", 15.0), candleAt("2024-05-03", 0.0)),
            zone,
        )
        // January, February, March and April with the state of February, May
        assertEquals(listOf(11.0, 12.0, 12.0, 12.0, 15.0), m.map { it.kurs })
        assertEquals(am("2024-01-31"), m.first().t)
        assertTrue(EinstiegVergleich.monthEnds(emptyList(), zone).isEmpty())
    }

    @Test
    fun lumpSumAgainstInstallmentsByHand() {
        val kurse = listOf(100.0, 200.0, 400.0) + List(12) { 400.0 }
        val v = EinstiegVergleich.lumpSumVsInstallments(kurse, 200.0, 2, 2, frei)!!
        assertEquals(13, v.faelle.size)
        val erster = v.faelle.first()
        // 2 shares against 1 + 0.5 shares, valued at 400
        assertEquals(800.0, erster.einmal, 1e-9)
        assertEquals(600.0, erster.raten, 1e-9)
        assertEquals(100.0 / 3, erster.vorsprung, 1e-9)
        assertEquals(0, v.bester.start)
        assertEquals(2, v.vorn)
        // A tie at a constant price does not count as ahead
        assertEquals(0.0, v.median, 1e-9)
    }

    @Test
    fun risingPricesFavorLumpSumFallingFavorInstallments() {
        val hoch = List(40) { 100.0 * Math.pow(1.01, it.toDouble()) }
        val runter = hoch.reversed()
        val a = EinstiegVergleich.lumpSumVsInstallments(hoch, 1200.0, 12)!!
        assertEquals(28, a.faelle.size)
        assertEquals(28, a.vorn)
        assertEquals(100.0, a.anteil, 1e-9)
        assertTrue(a.mittel > 0 && a.median > 0)
        val b = EinstiegVergleich.lumpSumVsInstallments(runter, 1200.0, 12)!!
        assertEquals(0, b.vorn)
        // Cash cushions the decline of the instalments
        assertTrue(b.rueckgangRaten > b.rueckgangEinmal)
        assertTrue(b.rueckgangEinmal < 0)
    }

    @Test
    fun costsLumpSumOrderInstallmentsSavingsPlan() {
        val flach = List(20) { 50.0 }
        val v = EinstiegVergleich.lumpSumVsInstallments(flach, 600.0, 6, 6, Kosten(0.0, 1.0, 0.0))!!
        // An order fee of 1 on 600, the instalments cost nothing
        assertEquals(599.0, v.faelle.first().einmal, 1e-9)
        assertEquals(600.0, v.faelle.first().raten, 1e-9)
        assertEquals(0, v.vorn)
        // Spread of 100 basis points: purchase 0.5 % above the price
        assertEquals(100.0 / 50.25, EinstiegVergleich.piecesOf(100.0, 50.0, 0.0, 100.0), 1e-9)
        assertEquals(0.0, EinstiegVergleich.piecesOf(1.0, 50.0, 1.0, 0.0), 0.0)
    }

    @Test
    fun tooShortSeriesYieldsNothing() {
        assertNull(EinstiegVergleich.lumpSumVsInstallments(List(20) { 10.0 }, 1200.0, 12))
        assertNull(EinstiegVergleich.lumpSumVsInstallments(List(40) { 10.0 }, 1200.0, 12, 6))
        assertNotNull(EinstiegVergleich.lumpSumVsInstallments(List(24) { 10.0 }, 1200.0, 12))
        assertNull(EinstiegVergleich.rollingDipBuying(List(40) { 10.0 }, 100.0, 0.1, 12, 36))
    }

    @Test
    fun longerHorizonCountsFewerStartMonths() {
        val kurse = List(100) { 100.0 + it }
        assertEquals(88, EinstiegVergleich.lumpSumVsInstallments(kurse, 1200.0, 12)!!.faelle.size)
        assertEquals(40, EinstiegVergleich.lumpSumVsInstallments(kurse, 1200.0, 12, 60)!!.faelle.size)
    }

    @Test
    fun histogramHasZeroAsBoundary() {
        val werte = listOf(-7.2, -3.1, -0.4, 0.3, 0.6, 2.2, 4.9, 12.5)
        val h = EinstiegVergleich.histogram(werte)!!
        assertEquals(werte.size, h.klassen.sumOf { it.anzahl })
        assertTrue(h.klassen.any { Math.abs(it.von) < 1e-9 })
        assertEquals(3, h.klassen.filter { it.von < 0 }.sumOf { it.anzahl })
        assertTrue(h.klassen.size in 8..24)
        assertNull(EinstiegVergleich.histogram(emptyList()))
        assertEquals(3, EinstiegVergleich.histogram(listOf(1.0, 1.0, 1.0))!!.klassen.sumOf { it.anzahl })
    }

    @Test
    fun pullbackByHand() {
        val kurse = listOf(100.0, 100.0, 80.0, 100.0, 100.0)
        val hoch = EinstiegVergleich.runningHighs(kurse)
        val l = EinstiegVergleich.dipBuying(kurse, hoch, 100.0, 0.1, null, frei)!!
        // stubborn: 1 + 1 + 1.25 + 1 shares; waiting: 300 at 80, the fourth instalment is left over
        assertEquals(425.0, l.endStur, 1e-9)
        assertEquals(475.0, l.endWarten, 1e-9)
        assertEquals(400.0, l.eingezahlt, 1e-9)
        assertEquals(1, l.kaeufe)
        assertEquals(100.0, l.restBar, 1e-9)
        // Waiting times of the four instalments: 2, 1, 0 and 1 month
        assertEquals(1.0, l.wartenMittel, 1e-9)
        assertEquals(2, l.wartenLaengste)
        assertEquals(5, l.verlaufStur.size)
        assertEquals(listOf(100.0, 200.0, 0.0, 100.0, 100.0), l.bargeld)
        assertEquals(l.endWarten, l.verlaufWarten.last(), 1e-9)
    }

    @Test
    fun maximumWaitForcesPurchase() {
        val kurse = listOf(100.0, 100.0, 80.0, 100.0, 100.0)
        val hoch = EinstiegVergleich.runningHighs(kurse)
        val l = EinstiegVergleich.dipBuying(kurse, hoch, 100.0, 0.1, 1, frei)!!
        // Purchase in the second month (the oldest instalment is one month old), then the pullback
        assertEquals(2, l.kaeufe)
        assertEquals(425.0, l.endWarten, 1e-9)
        assertEquals(1, l.wartenLaengste)
        // Without a waiting time the waiter buys like the stubborn saver
        val sofort = EinstiegVergleich.dipBuying(kurse, hoch, 100.0, 0.1, 0, frei)!!
        assertEquals(sofort.endStur, sofort.endWarten, 1e-9)
        assertEquals(0.0, sofort.wartenMittel, 0.0)
    }

    @Test
    fun risingPriceWithoutPullbackStaysCash() {
        val kurse = List(30) { 100.0 + it }
        val l = EinstiegVergleich.dipBuying(kurse, EinstiegVergleich.runningHighs(kurse), 50.0, 0.1, null, frei)!!
        assertEquals(0, l.kaeufe)
        assertEquals(l.eingezahlt, l.endWarten, 1e-9)
        assertEquals(29, l.wartenLaengste)
        assertTrue(l.vorsprung < 0)
        val r = EinstiegVergleich.rollingDipBuying(kurse, 50.0, 0.1, null, 12, frei)!!
        assertEquals(18, r.zeitraeume)
        assertEquals(0, r.vorn)
        assertTrue(r.median < 0)
    }

    @Test
    fun highCountsEvenBeforeTheStart() {
        // The high of 100 lies before the start month; from month 2 the price is 20 % below
        val kurse = listOf(100.0, 80.0, 80.0, 80.0, 80.0)
        val l = EinstiegVergleich.dipBuying(kurse, EinstiegVergleich.runningHighs(kurse), 100.0, 0.15, null, frei, von = 1)!!
        assertEquals(3, l.kaeufe)
        assertEquals(l.endStur, l.endWarten, 1e-9)
    }

    @Test
    fun invalidInputsYieldNull() {
        val kurse = listOf(1.0, 2.0, 3.0)
        val hoch = EinstiegVergleich.runningHighs(kurse)
        assertNull(EinstiegVergleich.dipBuying(kurse, hoch, 0.0, 0.1, null))
        assertNull(EinstiegVergleich.dipBuying(kurse, hoch, 10.0, 0.1, null, von = 2, bis = 2))
        assertNull(EinstiegVergleich.dipBuying(kurse, hoch.dropLast(1), 10.0, 0.1, null))
        assertNull(EinstiegVergleich.lumpSumVsInstallments(List(40) { 1.0 }, 0.0, 12))
    }

    @Test
    fun horizonByLengthOfSeries() {
        assertEquals(120, EinstiegVergleich.bestHorizon(132))
        assertEquals(60, EinstiegVergleich.bestHorizon(121))
        assertEquals(36, EinstiegVergleich.bestHorizon(60))
        assertNull(EinstiegVergleich.bestHorizon(40))
    }

    @Test
    fun medianEvenAndOdd() {
        assertEquals(2.0, EinstiegVergleich.median(listOf(3.0, 1.0, 2.0)), 0.0)
        assertEquals(2.5, EinstiegVergleich.median(listOf(4.0, 1.0, 2.0, 3.0)), 0.0)
    }

    @Test
    fun textsInBothLanguagesWithoutDash() {
        assertEquals(EinstiegTexte.keyOf(true), EinstiegTexte.keyOf(false))
        for (deutsch in listOf(true, false)) EinstiegTexte.keyOf(deutsch).forEach { k ->
            val t = EinstiegTexte.text(deutsch, k)
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains('–') || t.contains('—') || t.contains('?'))
        }
        assertEquals("Einmalanlage lag in 7 von 10 Zeiträumen vorn", EinstiegTexte.text(true, "einmal.satz", listOf("7", "10")))
        assertTrue(EinstiegTexte.text(true, "hinweis").startsWith("Historisch und hypothetisch"))
        assertTrue(EinstiegTexte.text(true, "hinweis").contains("unverzinst"))
    }
}
