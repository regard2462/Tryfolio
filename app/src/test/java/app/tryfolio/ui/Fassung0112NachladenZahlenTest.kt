package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.data.Range
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.NetzTexte
import app.tryfolio.i18n.S
import app.tryfolio.engine.Signale
import app.tryfolio.market.CopyRepository
import app.tryfolio.market.Handelnde
import app.tryfolio.market.Kongress
import app.tryfolio.market.MarketApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.86: numbers of the header rows only appear after loading, distance to dates is rounded to months, Max shows the whole history.
class Fassung0112NachladenZahlenTest {

    @After
    fun navigateBack() { I18n.lang = Lang.DE }

    @Test fun dateDistanceRoundsToNearestMonth() {
        I18n.lang = Lang.DE
        assertEquals("heute", Fmt.untilDays(0))
        assertEquals("morgen", Fmt.untilDays(1))
        assertEquals("in 14 Tagen", Fmt.untilDays(14))
        assertEquals("in 45 Tagen", Fmt.untilDays(45))
        assertEquals("in 2 Monaten", Fmt.untilDays(46))
        assertEquals("in 2 Monaten", Fmt.untilDays(58))
        assertEquals("in 2 Monaten", Fmt.untilDays(71))
        assertEquals("in 3 Monaten", Fmt.untilDays(90))
        assertEquals("in 12 Monaten", Fmt.untilDays(365))
    }

    @Test fun dateDistanceEnglish() {
        I18n.lang = Lang.EN
        assertEquals("in 2 months", Fmt.untilDays(58))
        assertEquals("in 45 days", Fmt.untilDays(45))
    }

    @Test fun neverOneMonthBeyond45Days() {
        I18n.lang = Lang.DE
        for (d in 46L..400L) assertTrue("$d", Fmt.untilDays(d).let { it.startsWith("in ") && !it.startsWith("in 1 Monat") })
    }

    @Test fun dependenciesHeaderNamesOnlyTopicsWithoutNumbers() {
        I18n.lang = Lang.DE
        assertEquals("Land  Kursempfindlichkeit  Rohstoffe  Einflüsse  Politik", S.abhSummary(true, 8, 4, true, true, false))
        assertEquals("Land  Kursempfindlichkeit  8 Rohstoffe  4 Einflüsse  Politik", S.abhSummary(true, 8, 4, true, true, true))
        assertEquals("Land  Kursempfindlichkeit", S.abhSummary(true, 0, 0, false, true, true))
        assertEquals("Land  Kursempfindlichkeit", S.abhSummary(true, 0, 0, false, true, false))
        assertEquals("Land  Kursempfindlichkeit  1 Rohstoff  1 Einfluss", S.abhSummary(true, 1, 1, false, true))
    }

    @Test fun dependenciesHeaderEnglish() {
        I18n.lang = Lang.EN
        assertEquals("Country  Price sensitivity  2 raw materials  1 influence", S.abhSummary(true, 2, 1, false, true, true))
        assertEquals("Country  Price sensitivity  Raw materials  Influences", S.abhSummary(true, 2, 1, false, true, false))
    }

    @Test fun interconnectionsHavePresetNamesInBothLanguages() {
        for (k in listOf("vorab.zulieferer", "vorab.abnehmer", "vorab.bet", "vorab.wett")) {
            assertTrue(k, NetzTexte.t(k).isNotBlank())
            assertTrue(k, k in NetzTexte.keyOf(true) && k in NetzTexte.keyOf(false))
        }
    }

    @Test fun maxLoadsTheWholeHistory() {
        assertEquals("max", Range.MAX.yahooRange)
        assertEquals("1wk", Range.MAX.yahooInterval)
    }

    private fun g(kauf: Boolean, meldung: Long) = Kongress.Geschaeft(
        inhaber = "", wert = "", kuerzel = "AAA", typ = "ST", art = if (kauf) Kongress.Art.KAUF else Kongress.Art.VERKAUF,
        datum = meldung, gemeldet = meldung, von = 1_000, bis = 15_000,
    )

    // Row, balance and list count from the same trades: newly read filings raise both sides equally
    @Test fun congressLineCountsSameTradesAsList() {
        val tag = 86_400_000L
        val f = Signale.windowOf("2026-11-06", java.time.LocalDate.of(2026, 11, 12))
        val mitte = f.abMs + 10 * tag
        val vorher = Handelnde.Eintrag(Handelnde.Gruppe.HAUS, "h", "n", geschaefte = listOf(g(true, mitte), g(false, mitte), g(false, mitte)))
        val nachher = vorher.copy(geschaefte = vorher.geschaefte + listOf(g(true, mitte), g(true, mitte), g(false, mitte)))
        for (e in listOf(vorher, nachher)) {
            val liste = Signale.congressTrades(listOf(e), f)
            assertEquals(Signale.Kongress(liste.count { it.kauf }, liste.count { it.verkauf }), Signale.congressOf(listOf(e), f))
        }
        assertEquals(Signale.Kongress(1, 2), Signale.congressOf(listOf(vorher), f))
        assertEquals(Signale.Kongress(3, 3), Signale.congressOf(listOf(nachher), f))
    }

    @Test fun newlyReadFilingsAreACounter() {
        val dir = kotlin.io.path.createTempDirectory("kongress").toFile()
        val repo = CopyRepository(MarketApi(), dir)
        assertEquals(0, repo.gelesen.value)
        dir.deleteRecursively()
    }
}
