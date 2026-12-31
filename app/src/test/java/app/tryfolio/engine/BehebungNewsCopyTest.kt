package app.tryfolio.engine

import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.market.Kongress
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.market.Rss
import app.tryfolio.market.Strategien
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.parseAmountText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.TreeMap

// News, notifications, review, analyses and inputs of copy trading: numeric examples for the fixes.
class BehebungNewsCopyTest {

    @After
    fun navigateBack() { I18n.lang = Lang.DE }

    // ------------------------------------------------------------ Input of amounts

    @Test(timeout = 20_000)
    fun amountsByLanguage() {
        assertEquals(1000.0, parseAmountText("1.000", ',')!!, 1e-9)
        assertEquals(1000.5, parseAmountText("1.000,50", ',')!!, 1e-9)
        assertEquals(1_234_567.0, parseAmountText("1.234.567", ',')!!, 1e-9)
        assertEquals(1000.0, parseAmountText("1,000", '.')!!, 1e-9)
        assertEquals(1000.5, parseAmountText("1,000.50", '.')!!, 1e-9)
        assertEquals(12.5, parseAmountText("12,5", ',')!!, 1e-9)
        assertEquals(12.5, parseAmountText("12.5", '.')!!, 1e-9)
        // The other character alone with one or two digits after it is a decimal separator
        assertEquals(1.5, parseAmountText("1.5", ',')!!, 1e-9)
        assertEquals(2.5, parseAmountText("2,50", '.')!!, 1e-9)
        assertEquals(0.5, parseAmountText("0.500", ',')!!, 1e-9)
        assertEquals(200.0, parseAmountText("200", ',')!!, 1e-9)
        assertNull(parseAmountText("", ','))
        assertNull(parseAmountText(",", ','))
        assertNull(parseAmountText("1,2,3", ','))
        assertNull(parseAmountText("1,000,00", '.'))
        assertNull(parseAmountText("12a", ','))
    }

    @Test(timeout = 20_000)
    fun noNegativeZero() {
        I18n.lang = Lang.DE
        assertEquals("0,00", Fmt.num(-0.0001))
        assertFalse(Fmt.parseEuroAmount(-0.004).let { it.contains('-') || it.contains('−') })
        assertFalse(Fmt.pct(-0.001, 2).contains('-'))
        // Genuine negative values keep the sign
        assertTrue(Fmt.parseEuroAmount(-0.006).contains('−'))
        assertEquals("−1,50", Fmt.num(-1.5))
        assertEquals("NaN", Fmt.num(Double.NaN))
    }

    // ------------------------------------------------------------ Notification numbers

    @Test(timeout = 20_000)
    fun notificationIdsIncreaseAcrossProcesses() {
        val a = Mitteilungsnummer.nextAfter(0, 1_790_000_000L)
        assertEquals(1_790_000_000, a)
        // several at the same moment
        assertEquals(1_790_000_001, Mitteilungsnummer.nextAfter(a, 1_790_000_000L))
        // new process ten minutes later: no number of the old process (counter starts at 0 again)
        val b = Mitteilungsnummer.nextAfter(0, 1_790_000_600L)
        assertTrue(b > 1_790_000_001 + 100)
        // Counting continues even if the clock stands still
        assertEquals(b + 1, Mitteilungsnummer.nextAfter(b, 1_790_000_600L))
    }

    // ------------------------------------------------------------ Daily review

    private val berlin = ZoneId.of("Europe/Berlin")
    private fun berlinMillis(tag: LocalDate, h: Int, m: Int) = ZonedDateTime.of(tag.atTime(h, m), berlin).toInstant().toEpochMilli()
    private val mittwoch = LocalDate.of(2026, 11, 4)

    @Test(timeout = 20_000)
    fun reviewBeforeUsCloseIsPreliminary() {
        val tag = mittwoch.toEpochDay()
        val us = listOf("SP500")
        // 19 o'clock Berlin: New York is still open (close 16 o'clock there, 22 o'clock here)
        assertTrue(Tagesrueckblick.shouldScheduleProvisional(berlinMillis(mittwoch, 19, 0), tag, us))
        assertFalse(Tagesrueckblick.shouldScheduleProvisional(berlinMillis(mittwoch, 22, 10), tag, us))
        // A pure DAX portfolio is already finished at 19 o'clock
        assertFalse(Tagesrueckblick.shouldScheduleProvisional(berlinMillis(mittwoch, 19, 0), tag, listOf("DAX")))
        // Bitcoin has no close
        assertFalse(Tagesrueckblick.shouldScheduleProvisional(berlinMillis(mittwoch, 12, 0), tag, listOf("BTC")))
        assertEquals(listOf("SP500", "DAX"), Tagesrueckblick.marketsOfPositions(listOf("AAPL", "SAP.DE", "MSFT")))
        assertEquals(listOf("SP500"), Tagesrueckblick.marketsOfPositions(emptyList()))
    }

    @Test(timeout = 20_000)
    fun preliminaryReviewIsReplacedAfterCloseWithoutSecondNotification() {
        val tag = mittwoch.toEpochDay()
        val ab = 19 * 60
        val us = listOf("SP500")
        val neunzehn = berlinMillis(mittwoch, 19, 0)
        // Nothing there yet: due at 19 o'clock
        assertEquals(tag, Tagesrueckblick.dueOnes(neunzehn, Tagesrueckblick.Archiv(), berlin, ab, us))
        // Created at 19 o'clock, provisional: not again until the US close
        val archiv = Tagesrueckblick.Archiv(listOf(Tagesrueckblick.Rueckblick(tag, neunzehn, vorlaeufig = true)))
        assertNull(Tagesrueckblick.dueOnes(berlinMillis(mittwoch, 19, 30), archiv, berlin, ab, us))
        assertNull(Tagesrueckblick.dueOnes(berlinMillis(mittwoch, 22, 0), archiv, berlin, ab, us))
        // After the close (22:05) it is replaced, also still the next morning
        assertEquals(tag, Tagesrueckblick.dueOnes(berlinMillis(mittwoch, 22, 10), archiv, berlin, ab, us))
        assertEquals(tag, Tagesrueckblick.dueOnes(berlinMillis(mittwoch.plusDays(1), 7, 0), archiv, berlin, ab, us))
        // The final one settles the matter
        val fertig = Tagesrueckblick.Archiv(listOf(Tagesrueckblick.Rueckblick(tag, berlinMillis(mittwoch, 22, 10), vorlaeufig = false)))
        assertNull(Tagesrueckblick.dueOnes(berlinMillis(mittwoch, 23, 0), fertig, berlin, ab, us))
        // A provisional one created by hand before the chosen time is replaced at that time (notification comes then)
        val vonHand = Tagesrueckblick.Archiv(listOf(Tagesrueckblick.Rueckblick(tag, berlinMillis(mittwoch, 18, 0), vorlaeufig = true)))
        assertEquals(tag, Tagesrueckblick.dueOnes(neunzehn, vonHand, berlin, ab, us))
        assertTrue(berlinMillis(mittwoch, 18, 0) < Tagesrueckblick.scheduledTime(tag, ab, berlin))
        assertEquals(neunzehn, Tagesrueckblick.scheduledTime(tag, ab, berlin))
    }

    // ------------------------------------------------------------ Headlines

    private val t0 = 1_790_000_000_000L
    private fun e(titel: String, link: String, zeit: Long, kat: Set<Rss.Kategorie> = setOf(Rss.Kategorie.MAERKTE)) =
        Rss.Eintrag(titel, link, zeit, kategorien = kat)

    @Test(timeout = 20_000)
    fun lateDeliveredFilingIsReported() {
        val now = t0
        val schnell = e("Schnell", "s", now - 10 * 60_000L)
        val spaet = e("Spaet geliefert", "l", now - 3_600_000L)
        // The mark from the time of the last notified headline would have discarded „spaet“; by ID it still gets notified
        assertEquals(listOf("l"), Rss.toNotify(listOf(schnell, spaet), 0L, now, schon = setOf("s")).map { it.link })
        assertEquals(listOf("l", "s"), Rss.toNotify(listOf(schnell, spaet), 0L, now).map { it.link })
        // Never older than twelve hours
        assertTrue(Rss.toNotify(listOf(e("Alt", "a", now - 13 * 3_600_000L)), 0L, now).isEmpty())
        // What had already been read when the page was opened, no
        assertTrue(Rss.toNotify(listOf(spaet), now - 30 * 60_000L, now).isEmpty())
    }

    @Test(timeout = 20_000)
    fun ownFeedsKeepEntriesLonger() {
        val now = t0
        val tag = 86_400_000L
        val eigener = e("Newsletter vom Monatsanfang", "https://blog.test/a", now - 20 * tag, setOf(Rss.Kategorie.EIGENE))
        val markt = e("Alte Marktmeldung", "https://m.test/a", now - 20 * tag)
        val z = Rss.joinTogether(listOf(listOf(eigener, markt)), now)
        assertEquals(listOf("https://blog.test/a"), z.map { it.link })
    }

    @Test(timeout = 20_000)
    fun sameTitleOnlyWithinTwentyFourHours() {
        val now = t0
        val tag = 86_400_000L
        val gestern = e("Marktbericht", "https://a.test/1", now - 3 * tag)
        val heute = e("Marktbericht", "https://b.test/2", now - 3_600_000L)
        assertEquals(2, Rss.joinTogether(listOf(listOf(gestern), listOf(heute)), now).size)
        val gleichzeitig = e("Marktbericht", "https://c.test/3", now - 3_000_000L)
        val z = Rss.joinTogether(listOf(listOf(heute), listOf(gleichzeitig)), now)
        assertEquals(1, z.size)
    }

    @Test(timeout = 20_000)
    fun futureTimestampStaysSameAcrossReloads() {
        val now = t0
        val zukunft = e("Spaetere Zeit", "https://z.test/1", now + 30 * 60_000L)
        val erst = Rss.joinTogether(listOf(listOf(zukunft)), now).single().zeit
        val spaeter = Rss.joinTogether(listOf(listOf(zukunft)), now + 10 * 60_000L).single().zeit
        assertEquals(now, erst)
        assertEquals(erst, spaeter)
    }

    @Test(timeout = 20_000)
    fun timeZonesAndTimeWithoutZone() {
        val soll = Rss.timeOf("Tue, 03 Nov 2026 14:00:00 GMT")
        assertTrue(soll > 0)
        assertEquals(soll, Rss.timeOf("Tue, 03 Nov 2026 07:00:00 MST"))
        assertEquals(soll, Rss.timeOf("Tue, 03 Nov 2026 08:00:00 MDT"))
        assertEquals(soll, Rss.timeOf("Tue, 03 Nov 2026 15:00:00 CET"))
        assertEquals(soll, Rss.timeOf("Tue, 03 Nov 2026 16:00:00 CEST"))
        assertEquals(soll, Rss.timeOf("Tue, 03 Nov 2026 15:00:00 BST"))
        assertEquals(soll, Rss.timeOf("Tue, 03 Nov 2026 14:00:00"))
        assertEquals(soll, Rss.timeOf("2026-11-03T14:00:00"))
        assertEquals(soll, Rss.timeOf("2026-11-03T15:00:00+01:00"))
    }

    @Test(timeout = 20_000)
    fun atomUsesPublishedNotUpdated() {
        val xml = "<feed><entry><title>Alter Beitrag</title><link href=\"https://a.test/x\"/>" +
            "<updated>2026-11-05T10:00:00Z</updated><published>2026-11-01T10:00:00Z</published></entry></feed>"
        val l = Rss.readFrom(xml, "Blog", Rss.Kategorie.EIGENE)
        assertEquals(Rss.timeOf("2026-11-01T10:00:00Z"), l.single().zeit)
        // Without published, updated applies
        val ohne = Rss.readFrom(xml.replace("<published>2026-11-01T10:00:00Z</published>", ""), "Blog", Rss.Kategorie.EIGENE)
        assertEquals(Rss.timeOf("2026-11-05T10:00:00Z"), ohne.single().zeit)
    }

    @Test(timeout = 20_000)
    fun linkIsCleanedOnlyInPath() {
        assertEquals("https://a.test/p/q?next=//x&id=3#top", Rss.cleanLink("https://a.test//p//q?next=//x&utm_source=a&id=3#top"))
        assertEquals("https://a.test/a", Rss.cleanLink("https://a.test/a?utm_source=x&utm_medium=y"))
        assertEquals("https://beincrypto.com/x/", Rss.cleanLink("https://beincrypto.com/x/?.tsrc=rss"))
        assertEquals("https://a.test/a?id=1", Rss.cleanLink("https://a.test/a?id=1&utm_campaign=z"))
    }

    // ------------------------------------------------------------ Bell, sums, savings plans, history

    private fun messageOf(id: String, tag: Int) = Kongress.Meldung(id, "Muster", "Max", "", "CA11", tag * 86_400_000L, 2026)

    @Test(timeout = 20_000)
    fun newFilingsByOrderInIndex() {
        val l = Kongress.newestFirst(listOf(messageOf("20000001", 10), messageOf("20000003", 12), messageOf("20000002", 12), messageOf("20000004", 12)))
        assertEquals(listOf("20000004", "20000003", "20000002", "20000001"), l.map { it.docId })
        // Everything before the last seen one, also on the same day; not the seen one itself
        assertEquals(listOf("20000004", "20000003"), Kongress.newFilingsSince(l, "20000002").map { it.docId })
        assertTrue(Kongress.newFilingsSince(l, "20000004").isEmpty())
        // Seen item no longer in the directory: only the latest, not every one of the person
        assertEquals(listOf("20000004"), Kongress.newFilingsSince(l, "19999999").map { it.docId })
    }

    @Test(timeout = 20_000)
    fun totalNamesWhatIsMissingWithoutPrice() {
        val b = listOf(10.0 to "EUR", 5.0 to "USD", 2.5 to "EUR")
        assertEquals(1, InsiderBetraege.countWithoutRate(b, "EUR"))
        assertEquals(0, InsiderBetraege.countWithoutRate(listOf(10.0 to "EUR"), "EUR"))
    }

    @Test(timeout = 20_000)
    fun savingsPlanNeedsOneEuroPerShare() {
        val allwetter = Strategien.alle.first { it.id == "allwetter" }.anteile
        val mindest = Strategien.minimumAmount(allwetter)
        fun createdPlanMillis(monat: Double) = allwetter.count { (_, w) -> Math.round(monat * w * 100) / 100.0 >= 1.0 }
        assertEquals(allwetter.size, createdPlanMillis(mindest))
        assertTrue(createdPlanMillis(mindest - 0.01) < allwetter.size)
        // The report's example: 13 euros a month are not enough for gold and commodities (7.5 %)
        assertTrue(mindest > 13.0)
        assertEquals(0.0, Strategien.minimumAmount(emptyList()), 0.0)
    }

    @Test(timeout = 20_000)
    fun identicalRowsInFilingStayRefilingsCountOnce() {
        fun h(tag: Long) = Portfolioverlauf.Handel(tag, "NVDA", "Nvidia", true, 15_000.0, false, false)
        val a = listOf(h(1), h(1), h(1))
        val neueinreichung = listOf(h(1), h(1), h(1), h(2))
        val z = Portfolioverlauf.deduplicateHeatmap(listOf(a, neueinreichung))
        assertEquals(4, z.size)
        assertEquals(3, z.count { it.t == 1L })
        assertEquals(3, Portfolioverlauf.deduplicateHeatmap(listOf(a)).size)
    }

    // ------------------------------------------------------------ Congress: daily prices and entry

    private fun pricesOf(f: (Int) -> Double, bis: Int = 400) =
        KongressAuswertung.Kurse.aus(TreeMap<Long, Double>().apply { for (d in 0..bis) put(d.toLong(), f(d)) })

    @Test(timeout = 20_000)
    fun firstTradingDayAfterDay() {
        val k = KongressAuswertung.Kurse.aus(TreeMap<Long, Double>(mapOf(100L to 1.0, 101L to 2.0, 103L to 3.0)))
        val t = KongressAuswertung.TAG
        assertEquals(2.0, k.nach(100 * t)!!, 0.0)
        assertEquals(3.0, k.nach(101 * t + 5)!!, 0.0)
        assertEquals(1.0, k.nach(99 * t)!!, 0.0)
        assertNull(k.nach(103 * t))
        assertEquals(2.0, k.am(101 * t)!!, 0.0)
    }

    @Test(timeout = 20_000)
    fun congressBuyEntryOnlyAfterFiling() {
        val t = KongressAuswertung.TAG
        val handel = listOf(
            KongressAuswertung.Handel("k:A", "A", 'H', "S", true, 18 * t, 20 * t, 1_000.0),
            KongressAuswertung.Handel("k:A", "A", 'H', "S", true, 24 * t, 25 * t, 1_000.0),
        )
        // On day 51 (first trading day after the reporting date 50) the price jumps, then it stays put
        val k = mapOf("S" to pricesOf({ d -> if (d <= 50) 100.0 else 110.0 }))
        val s = KongressAuswertung.strategyOf(handel, k, null, 300 * t)
        assertNotNull(s)
        // The jump on the day after the reporting date does not belong to the copier: only then is the buy made
        assertEquals(100.0, s!!.verlauf[1].second, 1e-9)
        assertEquals(100.0, s.verlauf.last().second, 1e-9)
    }

    @Test(timeout = 20_000)
    fun rankingWithDailyPricesOfTradeDate() {
        val t = KongressAuswertung.TAG
        val jetzt = 300 * t
        // Stock doubles on day 281 (the buy on day 280 lies before it), index stays the same
        val aktie = pricesOf({ d -> if (d <= 280) 100.0 else 200.0 })
        val index = pricesOf({ 100.0 })
        val handel = (0 until 3).map { KongressAuswertung.Handel("k:A", "A", 'H', "S", true, (280 - it).toLong() * t, (281 - it).toLong() * t, 10_000.0) }
        val r = KongressAuswertung.rankingOf(handel, mapOf("S" to aktie), index, jetzt)
        assertEquals(1, r.size)
        // From the closing price on the day of the transaction (100) to the last (200): +100 percent, index 0
        assertEquals(1.0, r[0].vorsprung, 1e-9)
    }
}
