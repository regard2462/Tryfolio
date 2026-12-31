package app.tryfolio.engine

import app.tryfolio.engine.TradeCalendar.AnleiheArt
import app.tryfolio.i18n.KalenderTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

// [30.11.] Maturity and next coupon of the bonds in the portfolio and on the watchlist are in the trading calendar.
class Fassung3011AnleiheKalenderTest {

    private fun d(j: Int, m: Int, t: Int) = LocalDate.of(j, m, t)
    private val heute = d(2026, 11, 30)

    private fun federalBondFixture(ausgabe: LocalDate, laufzeit: Int = 10) = Anleihen.Anleihe(Anleihen.Aussteller.DE, laufzeit, ausgabe, 2600).id
    private fun treasuryFixture(ausgabe: LocalDate, laufzeit: Int = 10) = Anleihen.Anleihe(Anleihen.Aussteller.US, laufzeit, ausgabe, 4125).id

    @Test
    fun maturityAndNextCouponOfHeldBond() {
        val b = federalBondFixture(d(2026, 2, 15))
        val t = TradeCalendar.bondSeries(listOf(b), emptyList(), heute)
        assertEquals(listOf(d(2027, 2, 15), d(2036, 2, 15)), t.map { it.datum })
        assertEquals(listOf(AnleiheArt.KUPON, AnleiheArt.FAELLIG), t.map { it.art })
        assertTrue(t.all { it.gehalten && it.symbol == b })
    }

    @Test
    fun semiannualCouponAndWatchlist() {
        val us = treasuryFixture(d(2026, 6, 10))
        val t = TradeCalendar.bondSeries(emptyList(), listOf(us), heute)
        assertEquals(d(2026, 12, 10), t.first { it.art == AnleiheArt.KUPON }.datum)
        assertEquals(d(2036, 6, 10), t.first { it.art == AnleiheArt.FAELLIG }.datum)
        assertTrue(t.none { it.gehalten })
        assertEquals(2, t.size)
    }

    @Test
    fun lastCouponFallsOnMaturityAndIsListedOnce() {
        // Two-year German government bond, issued almost two years ago: the next coupon is the redemption
        val b = federalBondFixture(d(2024, 12, 20), 2)
        val t = TradeCalendar.bondSeries(listOf(b), emptyList(), heute)
        assertEquals(listOf(AnleiheArt.FAELLIG), t.map { it.art })
        assertEquals(d(2026, 12, 20), t.single().datum)
        val ende = federalBondFixture(d(2024, 12, 5), 2)
        val t2 = TradeCalendar.bondSeries(listOf(ende), emptyList(), d(2026, 12, 1))
        assertEquals(listOf(AnleiheArt.FAELLIG), t2.map { it.art })
        assertEquals(d(2026, 12, 5), t2.single().datum)
    }

    @Test
    fun expiredBondNonStockAndDuplicatesAreDropped() {
        val alt = federalBondFixture(d(2010, 1, 1), 5)
        val b = federalBondFixture(d(2026, 2, 15))
        val t = TradeCalendar.bondSeries(listOf(b, "AAPL"), listOf(alt, b, "SAP.DE"), heute)
        assertEquals(2, t.size)
        assertTrue(t.all { it.symbol == b && it.gehalten })
    }

    @Test
    fun datesAppearAsMarkAndInDaySheet() {
        val b = federalBondFixture(d(2026, 2, 15))
        val anleihen = TradeCalendar.bondSeries(listOf(b), emptyList(), heute)
        val tage = TradeCalendar.daysOf(emptyList(), emptyList(), ZoneId.of("Europe/Berlin"), zusatz = TradeCalendar.Zusatz(anleihen = anleihen))
        val tag = tage.getValue(d(2036, 2, 15))
        assertEquals(listOf(TradeCalendar.Art.ANLEIHE), tag.kindsOf(false))
        assertEquals(listOf(TradeCalendar.Art.ANLEIHE), TradeCalendar.marksOf(tag, false, emptySet()))
        assertTrue(TradeCalendar.marksOf(tag, false, setOf(TradeCalendar.Art.ANLEIHE)).isEmpty())
        assertEquals(1, tag.zusatz.anleihen.size)
        assertEquals(TradeCalendar.Art.ANLEIHE, TradeCalendar.Art.kindFromKey("anleihe"))
    }

    @Test
    fun textsInBothLanguages() {
        for (k in listOf("anleihe", "anleihe.faellig.depot", "anleihe.faellig.watch", "anleihe.kupon.depot", "anleihe.kupon.watch")) {
            assertTrue(k, KalenderTexte.text(true, k).isNotBlank())
            assertTrue(k, KalenderTexte.text(false, k).isNotBlank())
        }
        assertEquals(KalenderTexte.keyOf(true), KalenderTexte.keyOf(false))
    }
}
