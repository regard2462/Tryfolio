package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.i18n.LangeSichtTexte
import app.tryfolio.i18n.TaktikTexte
import app.tryfolio.ui.isNoteBlock
import app.tryfolio.ui.splitFirstLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.pow

// Version 0.78 (u50): the comparison table of the other reviews computes over the same period as the key figure,
// dative after "nach", short notes and a hint block with a first line.
class Fassung078RueckblickTabelleTest {

    private val ms = 86_400_000L
    private val ohneKosten = StrategieLabor.Kosten(0.0, 0.0)

    private fun workdays(n: Int): List<LocalDate> {
        val aus = ArrayList<LocalDate>()
        var d = LocalDate.of(2018, 1, 1)
        while (aus.size < n) {
            if (d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY) aus += d
            d = d.plusDays(1)
        }
        return aus
    }

    private fun growthOf(n: Int, jeTag: Double): List<Candle> {
        val tage = workdays(n)
        val schluss = (0 until n).map { 100.0 * (1.0 + jeTag).pow(it) }
        return schluss.mapIndexed { i, c ->
            val o = if (i == 0) c else schluss[i - 1]
            Candle(tage[i].toEpochDay() * ms, o, maxOf(o, c), minOf(o, c), c)
        }
    }

    private fun risingCandleSeries(n: Int = 1200) = Rotation.daten(listOf(growthOf(n, 0.001), growthOf(n, 0.0006), growthOf(n, 0.0003)), null)

    @Test fun rowOfChosenLookbackShowsMainCalculationReturn() {
        val d = risingCandleSeries()
        for (m in Rotation.MONATE) {
            val w = Rotation.Wahl(monate = m, halten = 1)
            val haupt = Rotation.mainReport(d, 0, ohneKosten, w)
            assertNotNull(haupt)
            val zeile = Rotation.lookbackReports(d, 0, ohneKosten, w).first { it.first == m }.second
            assertEquals(haupt!!.von, zeile.von)
            assertEquals(haupt.gesamt.renditeJahr!!, zeile.gesamt.renditeJahr!!, 0.0)
            assertEquals(haupt.pruef.renditeJahr!!, zeile.pruef.renditeJahr!!, 0.0)
            assertEquals(haupt.haltenGesamt.renditeJahr!!, zeile.haltenGesamt.renditeJahr!!, 0.0)
        }
    }

    @Test fun buyAndHoldIsNonZeroForRisingPrice() {
        val d = risingCandleSeries()
        val w = Rotation.Wahl(monate = 6, halten = 1)
        val zeilen = Rotation.lookbackReports(d, 0, ohneKosten, w)
        assertTrue(zeilen.isNotEmpty())
        for ((_, b) in zeilen) {
            assertTrue(b.haltenGesamt.renditeJahr!! > 0.05)
            assertTrue(b.haltenPruef.renditeJahr!! > 0.05)
            assertTrue(b.haltenGesamt.endwert > StrategieLabor.START)
        }
        // All rows share the period and buy and hold
        assertEquals(1, zeilen.map { it.second.von }.distinct().size)
        assertEquals(1, zeilen.map { it.second.haltenGesamt.endwert }.distinct().size)
    }

    @Test fun mainCalculationStartsOnSharedDay() {
        val d = risingCandleSeries()
        val w = Rotation.Wahl(monate = 3, halten = 1)
        assertEquals(Rotation.firstDayOfMonthIndex(d, w.copy(monate = 12)), Rotation.commonStart(d, w))
        assertEquals(Rotation.commonStart(d, w), Rotation.mainReport(d, 0, ohneKosten, w)!!.von)
    }

    @Test fun yearsUseDativeAfterNach() {
        assertEquals("10 Jahren", De.toolYearsDative(10))
        assertEquals("1 Jahr", De.toolYearsDative(1))
        assertEquals("10 years", En.toolYearsDative(10))
        assertEquals("1 year", En.toolYearsDative(1))
        assertEquals("Anteil mit realem Verlust nach 10 Jahren", LangeSichtTexte.text(true, "t.verlust", listOf(De.toolYearsDative(10))))
        assertEquals("Anteil mit realem Verlust nach 1 Jahr", LangeSichtTexte.text(true, "t.verlust", listOf(De.toolYearsDative(1))))
        assertEquals("Share of periods with a real loss after 10 years", LangeSichtTexte.text(false, "t.verlust", listOf(En.toolYearsDative(10))))
        assertTrue(LangeSichtTexte.text(true, "rueckgang.erholt", listOf("1990", "1992", "1995", De.toolYearsDative(5))).endsWith("nach 5 Jahren"))
    }

    @Test fun noteDoesNotRepeatTheSubtitle() {
        for (deutsch in listOf(true, false)) {
            val kurz = TaktikTexte.text(deutsch, "vt.andere.kurz", emptyList())
            val info = TaktikTexte.text(deutsch, "rot.andere.info", emptyList())
            assertTrue(info.isNotBlank())
            assertFalse(info.startsWith(kurz))
            assertFalse(info.contains(kurz))
            assertFalse(info.contains('—') || info.contains('–') || info.contains('?'))
            assertTrue(TaktikTexte.text(deutsch, "vt.gesamt", emptyList()).startsWith("p. a."))
            assertTrue(TaktikTexte.text(deutsch, "vt.pruefzeit", emptyList()).startsWith("p. a."))
        }
        assertFalse(De.slAndereText.startsWith("Dieselbe Regel"))
        assertFalse(En.slWfText.startsWith("Instead of one fixed split, the window moves"))
        assertFalse(De.slWfText.contains("wandert das Fenster durch die Geschichte"))
    }

    @Test fun noteBlockShowsOnlyFirstLineWhenCollapsed() {
        val text = "Historisch und hypothetisch, nicht tatsächlich erzielt.\n" + "• Am letzten Handelstag jedes Monats zählt die Rendite im Rückblick.\n".repeat(5)
        assertTrue(isNoteBlock(text))
        assertEquals("Historisch und hypothetisch, nicht tatsächlich erzielt.", splitFirstLine(text).first)
        assertFalse(isNoteBlock("Ein Satz. Noch ein Satz, ganz ohne Stichpunkte."))
        assertFalse(isNoteBlock("• Punkt eins\n• Punkt zwei"))
        assertFalse(isNoteBlock("Kopf\nFließtext ohne Punkt"))
        // Short hint blocks stay whole (rule: short text is not collapsed)
        assertEquals("", splitFirstLine("Kopf\n• Punkt\n").second)
        for (deutsch in listOf(true, false)) {
            val m = TaktikTexte.text(deutsch, "rot.methode", listOf("0,10 %"))
            assertTrue(isNoteBlock(m))
        }
    }

    @Test fun headerWidthStaysInFrame() {
        assertEquals(12f, Vergleich.PUNKT_DP)
        assertTrue(Vergleich.columnWidth(10f) >= Vergleich.MIN_SPALTE_DP)
    }
}
