package app.tryfolio.ui

import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.engine.Faktorzerlegung.Faktor
import app.tryfolio.engine.HebelSimulator
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.i18n.HebelGrenzeTexte
import app.tryfolio.i18n.I18n
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.pow

// Periods of Portfolio Performance by age of the portfolio, factors in everyday language, leverage as short and in the crises, names of the tools.
class Fassung078ZeitraeumeFaktorenTest {

    private val zone = ZoneOffset.UTC
    private val jetzt = LocalDate.of(2026, 11, 13).atTime(12, 0).toInstant(zone).toEpochMilli()

    private fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()

    @Test
    fun periodsOnlyAsFarAsPortfolioReaches() {
        assertEquals(listOf("MAX"), availablePerfPeriods(null, jetzt, zone))
        // Portfolio for two months: only total
        assertEquals(listOf("MAX"), availablePerfPeriods(ms(LocalDate.of(2026, 9, 21)), jetzt, zone))
        // Since February of this year: no „Seit 1.1.“, no year
        assertEquals(listOf("MAX"), availablePerfPeriods(ms(LocalDate.of(2026, 2, 1)), jetzt, zone))
        // Before 1.1., but less than a year
        assertEquals(listOf("YTD", "MAX"), availablePerfPeriods(ms(LocalDate.of(2025, 12, 1)), jetzt, zone))
        assertEquals(listOf("YTD", "Y1", "MAX"), availablePerfPeriods(ms(LocalDate.of(2024, 6, 1)), jetzt, zone))
        assertEquals(listOf("YTD", "Y1", "Y3", "MAX"), availablePerfPeriods(ms(LocalDate.of(2022, 6, 1)), jetzt, zone))
        assertEquals(listOf("YTD", "Y1", "Y3", "Y5", "MAX"), availablePerfPeriods(ms(LocalDate.of(2019, 1, 1)), jetzt, zone))
    }

    @Test
    fun periodBarInShortForm() {
        for (s in listOf(De, En)) {
            assertEquals(s.toolYearsShort(1), s.ppfPeriod("Y1"))
            assertEquals(s.toolYearsShort(3), s.ppfPeriod("Y3"))
            assertEquals(s.toolYearsShort(5), s.ppfPeriod("Y5"))
        }
        assertEquals("3J", De.ppfPeriod("Y3"))
        assertEquals("Gesamt", De.ppfPeriod("MAX"))
    }

    @Test
    fun factorsInEverydayLanguage() {
        val alt = I18n.lang
        try {
            I18n.lang = Lang.DE
            assertEquals("schwankt wie der Markt", factorWord(Faktor.MARKT, 1.02))
            assertEquals("schwankt stärker als der Markt", factorWord(Faktor.MARKT, 1.4))
            assertEquals("schwankt weniger als der Markt", factorWord(Faktor.MARKT, 0.5))
            assertEquals("eher große Firmen", factorWord(Faktor.GROESSE, -0.46))
            assertEquals("eher kleine Firmen", factorWord(Faktor.GROESSE, 0.3))
            assertEquals("neutral", factorWord(Faktor.WERT, 0.02))
            assertEquals("eher profitable Firmen", factorWord(Faktor.QUALITAET, 0.4))
            assertEquals("eher Verlierer der letzten 12 Monate", factorWord(Faktor.MOMENTUM, -0.3))
            I18n.lang = Lang.EN
            assertEquals("fluctuates like the market", factorWord(Faktor.MARKT, 1.0))
            assertEquals("neutral", factorWord(Faktor.GROESSE, 0.0))
        } finally {
            I18n.lang = alt
        }
    }

    @Test
    fun leverageTextsShortAndCrises() {
        assertEquals("−3× Short", HebelGrenzeTexte.text(true, "h.malShort", listOf("−3")))
        assertEquals("−3× short", HebelGrenzeTexte.text(false, "h.malShort", listOf("−3")))
        assertEquals("Totalverlust bei einem Tagesverlust von", HebelGrenzeTexte.text(true, "h.schwelle.long"))
        assertEquals("größter im Zeitraum: 2,3 %", HebelGrenzeTexte.text(true, "h.schwelle.hint.long", listOf("2,3 %")))
        assertEquals("2000 bis 2002", HebelGrenzeTexte.text(true, "h.krisen.zeit", listOf("2000", "2002")))
        assertTrue(HebelGrenzeTexte.text(true, "h.krisen.note", listOf("1.000 €")).contains("Historisch und hypothetisch"))
        assertTrue(HebelGrenzeTexte.text(false, "h.krisen.note", listOf("€1,000")).contains("Historical and hypothetical"))
    }

    // Weekdays from to, price from the function of the day; candles with the state of the open (13:30 UTC like New York)
    private fun seriesFor(von: LocalDate, bis: LocalDate, kurs: (LocalDate) -> Double): List<Candle> =
        generateSequence(von) { it.plusDays(1) }.takeWhile { !it.isAfter(bis) }.filter { it.dayOfWeek.value < 6 }.map {
            val c = kurs(it)
            Candle(it.atTime(13, 30).toInstant(zone).toEpochMilli(), c, c, c, c)
        }.toList()

    private val start = LocalDate.of(1999, 1, 1)
    // Index: steady rise, on 12.3.2020 one day with minus 30 percent
    private fun indexQuote(d: LocalDate): Double =
        100.0 * 1.0003.pow((d.toEpochDay() - start.toEpochDay()).toDouble()) * (if (d >= LocalDate.of(2020, 3, 12) && d < LocalDate.of(2020, 3, 24)) 0.7 else 1.0)

    @Test
    fun crisesUseIndexWhereStockMissing() {
        val index = seriesFor(start, LocalDate.of(2026, 11, 13), ::indexQuote)
        val wert = seriesFor(LocalDate.of(2019, 1, 1), LocalDate.of(2026, 11, 13)) { d -> 50.0 + (d.toEpochDay() - LocalDate.of(2019, 1, 1).toEpochDay()) * 0.01 }
        val a = HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsFest = 0.0)
        val k = HebelSimulator.crisisPeriods(wert, index, 5.0, a).associateBy { it.schluessel }
        assertEquals(HebelSimulator.KRISEN.toSet(), k.keys)
        // Dotcom and financial crisis lie before the security: prices of the index
        assertTrue(k.getValue("DOTCOM").aus)
        assertTrue(k.getValue("FINANCIAL").aus)
        // Corona and rate turnaround calculate with the security
        assertFalse(k.getValue("COVID").aus)
        assertFalse(k.getValue("RATES").aus)
        // Steady rise without costs: the leverage gains more than the price
        assertTrue(k.getValue("DOTCOM").ergebnis.endMit > k.getValue("DOTCOM").ergebnis.endOhne)
        assertNull(k.getValue("DOTCOM").ergebnis.totalverlustAm)
    }

    @Test
    fun crisesWithTotalLoss() {
        val index = seriesFor(start, LocalDate.of(2026, 11, 13), ::indexQuote)
        val a = HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsFest = 0.0)
        val covid = HebelSimulator.crisisPeriods(emptyList(), index, 5.0, a).first { it.schluessel == "COVID" }
        // Minus 30 percent in one day, times five: gone
        assertNotNull(covid.ergebnis.totalverlustAm)
        assertEquals(0.0, covid.ergebnis.endMit, 0.0)
        assertTrue(covid.ergebnis.endOhne < 0.8)
        // Short wins in the same window
        val kurz = HebelSimulator.crisisPeriods(emptyList(), index, -1.0, a).first { it.schluessel == "COVID" }
        assertTrue(kurz.ergebnis.endMit > 1.0)
    }

    @Test
    fun crisisSeriesOnlyWhereSeriesCoversWindow() {
        val kurz = seriesFor(LocalDate.of(2021, 1, 1), LocalDate.of(2026, 11, 13), ::indexQuote)
        val crash = app.tryfolio.engine.PortfolioTools.CRASHES.first { it.key == "DOTCOM" }
        assertNull(HebelSimulator.crisisSeries(kurz, crash.from, crash.to))
        val lang = seriesFor(start, LocalDate.of(2026, 11, 13), ::indexQuote)
        val r = HebelSimulator.crisisSeries(lang, crash.from, crash.to)
        assertNotNull(r)
        // First point is the day of the high, last the day of the low
        assertEquals(LocalDate.of(2000, 3, 24), java.time.Instant.ofEpochMilli(r!!.first().first).atZone(zone).toLocalDate())
        assertEquals(LocalDate.of(2002, 10, 9), java.time.Instant.ofEpochMilli(r.last().first).atZone(zone).toLocalDate())
    }

    @Test
    fun toolNamesAndDelimitation() {
        val name = PortfolioTool.LANGSICHT.name
        assertEquals("Börsengeschichte", De.ptTitle(name))
        assertEquals("Market history", En.ptTitle(name))
        // The withdrawal plan no longer mentions the market history, otherwise the name would be used twice
        for (s in listOf(De, En)) {
            assertFalse(s.ptSubtitle("WITHDRAWAL").contains("Börsengeschichte"))
            assertFalse(s.ptSubtitle("WITHDRAWAL").contains("market history", ignoreCase = true))
        }
        // Every subline is a statement without a question and without a dash
        for (k in PortfolioTool.entries) for (s in listOf(De, En)) {
            val t = s.ptSubtitle(k.name)
            assertFalse("$k", t.contains('?') || t.contains('–') || t.contains('—'))
        }
        assertTrue(De.ptSubtitle("BACKTEST").contains("Tageskurse"))
        assertTrue(De.ptSubtitle("LANGSICHT").contains("Jahreswerte"))
        assertTrue(De.dvSubtitle.contains("Ein- und Auszahlungen"))
    }
}
