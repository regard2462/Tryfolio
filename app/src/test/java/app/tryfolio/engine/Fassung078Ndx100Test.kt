package app.tryfolio.engine

import app.tryfolio.i18n.UniversumTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Version 0.78: members of the Nasdaq-100 since 2007 (jmccarrell/n100tickers, MIT) as the second universe of the
// finder review. The file has the same structure as the list of the S&P 500.
class Fassung078Ndx100Test {

    private fun t(d: String) = LocalDate.parse(d).toEpochDay()

    private val datei = listOf("src/main/assets/indizes/ndx100_mitglieder.json", "../app/src/main/assets/indizes/ndx100_mitglieder.json")
        .map { File(it) }.first { it.exists() }

    @Test
    fun mitgelieferteListe() {
        val text = datei.readText(Charsets.UTF_8)
        // MIT: copyright line and permission text are included with the file
        assertTrue(text.contains("Copyright (c) 2021 - 2025 Jeff McCarrell"))
        assertTrue(text.contains("The above copyright notice and this permission notice shall be included"))
        assertTrue(text.contains("https://github.com/jmccarrell/n100tickers"))
        assertTrue("Datei zu gross: ${datei.length()}", datei.length() < 100_000)
        val m = FinderRueckblick.mitgliederLesen(text)!!
        assertEquals(t("2007-01-01"), m.beginn)
        assertTrue(m.stand >= "2026-10-09")
        // Between 99 and 110 members at every month end (second share classes count individually)
        var tag = LocalDate.of(2007, 1, 31)
        while (tag.toString() <= m.stand) {
            val n = m.zum(tag.toEpochDay()).size
            assertTrue("$tag: $n", n in 99..110)
            tag = tag.plusMonths(1).withDayOfMonth(1).plusMonths(1).minusDays(1)
        }
        // Per symbol the sections do not overlap
        m.abschnitte.groupBy { it.kuerzel }.values.forEach { l ->
            l.sortedBy { it.ab }.zipWithNext().forEach { (a, b) -> assertTrue("${a.kuerzel}", a.bis != null && a.bis!! <= b.ab) }
        }
    }

    @Test
    fun mitgliederVonDamals() {
        val m = FinderRueckblick.mitgliederLesen(datei.readText(Charsets.UTF_8))!!
        fun am(d: String) = m.zum(t(d)).map { it.kuerzel }.toSet()
        // Change as of 1 February 2007 per the list: CMVT leaves, LOGI is added
        assertTrue("CMVT" in am("2007-01-31") && "LOGI" !in am("2007-01-31"))
        assertTrue("CMVT" !in am("2007-02-01") && "LOGI" in am("2007-02-01"))
        // Securities removed today count on their day
        assertTrue("YHOO" in am("2015-06-30"))
        assertFalse("YHOO" in am("2026-10-30"))
        // Without an admission day before 2007: every symbol keeps its own
        assertTrue(m.seit.isEmpty())
        val y = FinderRueckblick.yahooJeAbschnitt(m)
        assertEquals(m.abschnitte.size, y.size)
        val (soll, messbar) = FinderRueckblick.zumStichtag(m, y, { true }, t("2020-12-31"))
        assertTrue(soll in 99..110)
        assertTrue("AAPL" in messbar)
    }

    @Test
    fun texteInBeidenSprachen() {
        assertEquals(UniversumTexte.schluessel(true), UniversumTexte.schluessel(false))
        for (k in UniversumTexte.schluessel(true)) for (d in listOf(true, false)) {
            val text = UniversumTexte.text(d, k, listOf("1", "2", "3"))
            assertTrue(k, text.isNotBlank())
            assertFalse(k, text.contains("{"))
            listOf("—", "–", "…").forEach { assertFalse("$k: $it", text.contains(it)) }
        }
    }
}
