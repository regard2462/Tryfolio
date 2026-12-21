package app.tryfolio.engine

import app.tryfolio.FinderAlarm
import app.tryfolio.FinderStand
import app.tryfolio.data.Candle
import app.tryfolio.engine.Abhaengigkeiten.Eingabe
import app.tryfolio.engine.Abhaengigkeiten.Zeilentyp
import app.tryfolio.engine.Aktienfinder.Daten
import app.tryfolio.engine.Einflussverzeichnis.Wertbild
import app.tryfolio.engine.FinderVorlagen.Feld
import app.tryfolio.engine.FinderVorlagen.Grenze
import app.tryfolio.matchFinderAlert
import app.tryfolio.market.Praesident
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.sqrt

// Version 0.75: tools error-free and future-proof. All prices and events are invented.
class Fassung075WerkzeugeTest {

    private val tag = 86_400_000L

    private fun ms(j: Int, m: Int, t: Int): Long = LocalDate.of(j, m, t).atTime(14, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    // Weekday candles from to, price rises slowly (value irrelevant, coverage counts).
    private fun seriesOf(von: Long, bis: Long): List<Candle> {
        val aus = ArrayList<Candle>()
        var t = von
        var c = 100.0
        while (t <= bis) {
            val wt = java.time.Instant.ofEpochMilli(t).atZone(ZoneOffset.UTC).dayOfWeek.value
            if (wt <= 5) { aus += Candle(t, c, c, c, c); c *= 1.0002 }
            t += tag
        }
        return aus
    }

    // ------------------------------------------------------------ A3 crash test

    // Re-enacted for 2035: daily series rolling ten years, early series from December 1999 to earlyEnd. Every crisis
    // must lie entirely in one of the two, including COVID, rate turnaround and tariffs.
    @Test fun crashTestCoversAllCrisesEvenIn2035() {
        val jetzt = ms(2035, 6, 15)
        val taeglich = seriesOf(jetzt - 3652 * tag, jetzt)
        val frueh = seriesOf(ms(1999, 12, 1), PortfolioTools.earlyEnd(jetzt))
        for (k in PortfolioTools.CRASHES) {
            val r = PortfolioTools.windowReturn(taeglich, k.from, k.to) ?: PortfolioTools.windowReturn(frueh, k.from, k.to)
            assertNotNull("Krise ${k.key} fehlt 2035", r)
        }
        // With the old fixed end (31.12.2016) COVID, rate turnaround and tariffs were missing
        val alt = seriesOf(ms(1999, 12, 1), 1_483_228_800_000L)
        val fehlend = PortfolioTools.CRASHES.filter { k ->
            PortfolioTools.windowReturn(taeglich, k.from, k.to) == null && PortfolioTools.windowReturn(alt, k.from, k.to) == null
        }.map { it.key }
        assertEquals(listOf("COVID", "RATES", "TARIFFS"), fehlend)
    }

    @Test fun crashTestEveryYearUntil2060() {
        for (j in 2026..2060) {
            val jetzt = ms(j, 1, 2)
            val taeglich = seriesOf(jetzt - 3652 * tag, jetzt)
            val frueh = seriesOf(ms(1999, 12, 1), PortfolioTools.earlyEnd(jetzt))
            for (k in PortfolioTools.CRASHES) {
                assertNotNull("${k.key} $j", PortfolioTools.windowReturn(taeglich, k.from, k.to) ?: PortfolioTools.windowReturn(frueh, k.from, k.to))
            }
        }
        // Never before the end of 2016
        assertEquals(1_483_228_800_000L, PortfolioTools.earlyEnd(ms(2020, 1, 1)))
    }

    @Test fun recoveryAcrossBothSeries() {
        // Crisis 2020 in the early series (ends 2028), recovery only 2029 in the daily series (starts 2026)
        fun k(t: Long, c: Double) = Candle(t, c, c, c, c)
        val von = ms(2020, 2, 3)
        val bis = ms(2020, 6, 1)
        val frueh = listOf(k(ms(2019, 1, 7), 90.0), k(von, 100.0), k(bis, 60.0), k(ms(2026, 6, 1), 80.0), k(ms(2028, 1, 4), 95.0))
        val taeglich = listOf(k(ms(2026, 1, 5), 80.0), k(ms(2027, 1, 4), 90.0), k(ms(2029, 3, 1), 101.0))
        assertNull(PortfolioTools.recoveryDays(frueh, von, bis))
        val ganz = PortfolioTools.splicedCandles(frueh, taeglich)
        assertEquals(frueh.take(3) + taeglich, ganz)
        assertEquals((ms(2029, 3, 1) - bis) / tag, PortfolioTools.recoveryDays(ganz, von, bis))
        // Without a daily series the early one remains
        assertEquals(frueh, PortfolioTools.splicedCandles(frueh, emptyList()))
    }

    // ------------------------------------------------------------ A6 dividend forecast

    private val jetzt = ms(2026, 11, 10)

    private fun quelle(vararg tageZurueck: Int, betrag: Double = 1.0) =
        PortfolioTools.DividendSource("A", "Alpha", 10.0, tageZurueck.map { jetzt - it * tag to betrag })

    @Test fun annualPayerWithLaterExDateIsNotMissing() {
        // Previous year on the 370th day back, not yet paid this year (ex-date slips a few days later)
        val e = PortfolioTools.expectedDividends(listOf(quelle(370, 735)), jetzt)
        assertEquals(1, e.size)
        assertEquals(jetzt + tag, e[0].date)
        assertEquals(10.0, e[0].amount, 1e-9)
    }

    @Test fun annualPayerAlreadyPaidCountsOnce() {
        // Previous year 370 days ago, this year 3 days ago: only carry forward this year's payment
        val e = PortfolioTools.expectedDividends(listOf(quelle(370, 3)), jetzt)
        assertEquals(listOf(jetzt - 3 * tag + 365 * tag), e.map { it.date })
        // Paid earlier than in the previous year: also only once
        val f = PortfolioTools.expectedDividends(listOf(quelle(360, 3)), jetzt)
        assertEquals(1, f.size)
    }

    @Test fun quarterlyAndMonthlyPayersWithoutDuplicates() {
        val q = PortfolioTools.expectedDividends(listOf(quelle(380, 290, 200, 110, 20)), jetzt)
        assertEquals(4, q.size)
        val m = PortfolioTools.expectedDividends(listOf(quelle(*IntArray(14) { it * 30 })), jetzt)
        assertEquals(12, m.size)
        assertEquals(m.size, m.map { it.date }.distinct().size)
    }

    @Test fun toleranceByPayoutFrequency() {
        assertEquals(45 * tag, PortfolioTools.dividendTolerance(listOf(jetzt - 100 * tag), jetzt))
        assertEquals(45 * tag, PortfolioTools.dividendTolerance(listOf(jetzt - 400 * tag, jetzt - 35 * tag), jetzt))
        assertEquals(91 * tag / 4, PortfolioTools.dividendTolerance(listOf(jetzt - 273 * tag, jetzt - 182 * tag, jetzt - 91 * tag, jetzt), jetzt))
        assertEquals(7 * tag + tag / 2, PortfolioTools.dividendTolerance((0..12).map { jetzt - it * 30 * tag }, jetzt))
    }

    // ------------------------------------------------------------ A4/B1 other people's portfolios

    @Test fun volatilityOfHoldings() {
        val start = ms(2024, 1, 1)
        // Weekly prices: A fluctuates +-2 %, B opposite +-1 %
        val a = ArrayList<Candle>()
        val b = ArrayList<Candle>()
        var ca = 100.0
        var cb = 100.0
        for (w in 0 until 80) {
            val t = start + w * 7 * tag
            a += Candle(t, ca, ca, ca, ca)
            b += Candle(t, cb, cb, cb, cb)
            ca *= if (w % 2 == 0) 1.02 else 0.98
            cb *= if (w % 2 == 0) 0.99 else 1.01
        }
        val einzeln = PortfolioTools.holdingsVolatility(listOf(1.0), listOf(a), start)!!
        val r = Risikobeitrag.returnsOf(listOf(a), start)!!
        assertEquals(sqrt(Risikobeitrag.covarianceMatrix(r)[0][0]), einzeln, 1e-12)
        val beide = PortfolioTools.holdingsVolatility(listOf(500.0, 500.0), listOf(a, b), start)!!
        assertEquals(Risikobeitrag.calculate(listOf(500.0, 500.0), listOf(a, b), start)!!.schwankung, beide, 1e-12)
        // Opposing securities offset each other
        assertTrue(beide < einzeln)
        // Too few weeks: no statement
        assertNull(PortfolioTools.holdingsVolatility(listOf(1.0), listOf(a.take(10)), start))
        assertNull(PortfolioTools.holdingsVolatility(emptyList(), emptyList(), start))
    }

    // ------------------------------------------------------------ Withdrawal and reallocation

    @Test fun withdrawalFollowsValuationWithoutOwnChoice() {
        // Still empty at first opening: total assets, rate from 0
        assertEquals(1, PortfolioTools.withdrawalStart(-1, 0.0))
        assertEquals(0.0, PortfolioTools.withdrawalRate(-1.0, 0.0, 10.0), 0.0)
        // Valuation arrives: securities and 4 % per year
        assertEquals(0, PortfolioTools.withdrawalStart(-1, 120_000.0))
        assertEquals(400.0, PortfolioTools.withdrawalRate(-1.0, 120_000.0, 10.0), 1e-9)
        // Own choice stays
        assertEquals(1, PortfolioTools.withdrawalStart(1, 120_000.0))
        assertEquals(250.0, PortfolioTools.withdrawalRate(250.0, 120_000.0, 10.0), 0.0)
        assertEquals(0.0, PortfolioTools.withdrawalRate(0.0, 120_000.0, 10.0), 0.0)
    }

    @Test fun targetWeightsDependOnSetNotOrder() {
        assertEquals(PortfolioTools.positionSetKey(listOf("B", "A", "C")), PortfolioTools.positionSetKey(listOf("C", "B", "A")))
        assertFalse(PortfolioTools.positionSetKey(listOf("A", "B")) == PortfolioTools.positionSetKey(listOf("A", "B", "C")))
    }

    // ------------------------------------------------------------ C3 position size

    @Test fun oneShareTooMany() {
        val r = Analysis.positionSize(1_000.0, 500.0, 1.0, 8.0, wholeUnits = true)!!
        assertEquals(0.0, r.units, 0.0)
        assertTrue(r.einStueckZuViel)
        assertEquals(40.0, r.lossPerUnit, 1e-9)
        assertEquals(10.0, r.maxLoss, 1e-9)
        assertFalse(Analysis.positionSize(100_000.0, 500.0, 1.0, 8.0, wholeUnits = true)!!.einStueckZuViel)
    }

    // ------------------------------------------------------------ Derivatives: exchange holidays

    private val berlin = ZoneId.of("Europe/Berlin")

    private fun daysOf(now: Long) = Derivatives.expiries(now).map { java.time.Instant.ofEpochMilli(it).atZone(berlin).toLocalDate() }

    @Test fun expiriesOnlyOnTradingDays() {
        for (start in listOf(LocalDate.of(2026, 12, 10), LocalDate.of(2027, 3, 12), LocalDate.of(2027, 4, 20))) {
            val now = start.atTime(12, 0).atZone(berlin).toInstant().toEpochMilli()
            val t = daysOf(now)
            assertTrue(t.isNotEmpty())
            for (d in t) {
                assertTrue("$d", d.dayOfWeek.value <= 5)
                assertFalse("$d ist Feiertag", Boersenzeiten.isGermanHoliday(d))
            }
        }
        // Christmas 2026: Friday 25.12. is a holiday, 24.12. too; expiry slips to Wednesday 23.12.
        val dez = daysOf(LocalDate.of(2026, 12, 10).atTime(12, 0).atZone(berlin).toInstant().toEpochMilli())
        assertTrue(LocalDate.of(2026, 12, 23) in dez)
        assertFalse(LocalDate.of(2026, 12, 25) in dez)
        // Good Friday 2027 (26.03.) is not an expiry, instead the Thursday before
        val mrz = daysOf(LocalDate.of(2027, 3, 12).atTime(12, 0).atZone(berlin).toInstant().toEpochMilli())
        assertFalse(LocalDate.of(2027, 3, 26) in mrz)
        assertTrue(LocalDate.of(2027, 3, 25) in mrz)
    }

    // ------------------------------------------------------------ B8 president

    @Test fun presidentFetchReachesUntilToday() {
        val stich = 20_696L
        fun epochDayOf(range: String) = when (range) {
            "3mo" -> 90; "6mo" -> 180; "1y" -> 365; "2y" -> 730; "5y" -> 1826; "10y" -> 3652; else -> Int.MAX_VALUE
        }
        for (abstand in listOf(10, 100, 400, 800, 1_000, 2_000, 4_000, 8_000)) {
            val r = Praesident.periodFor(stich, stich + abstand)
            assertTrue("$abstand $r", epochDayOf(r) >= abstand)
        }
        assertEquals("2y", Praesident.periodFor(stich, stich + 500))
        assertEquals("5y" to "1d", Praesident.periodFor(stich, stich + 1_000) to Praesident.intervalOf(stich, stich + 1_000))
        assertEquals("10y" to "1wk", Praesident.periodFor(stich, stich + 2_000) to Praesident.intervalOf(stich, stich + 2_000))
        assertEquals("max" to "1mo", Praesident.periodFor(stich, stich + 4_000) to Praesident.intervalOf(stich, stich + 4_000))
        assertEquals("1d", Praesident.intervalOf(stich, stich + 300))
    }

    // ------------------------------------------------------------ B3 portfolio finder without connection

    @Test fun finderOutageAndAsOf() {
        assertTrue(FinderStand.isOutage(200, 0))
        assertFalse(FinderStand.isOutage(200, 1))
        assertFalse(FinderStand.isOutage(0, 0))
        assertEquals(5L, FinderStand.stateOf(listOf(9L, 5L, 7L), 100L))
        assertEquals(100L, FinderStand.stateOf(emptyList(), 100L))
    }

    @Test fun alertDoesNotReportEverythingAgainAfterOutage() {
        val v = FinderVorlagen.Vorlage("TEST", 1, listOf(Grenze(Feld.KGV, max = 15.0)))
        val a = FinderAlarm("US", "TEST", listOf(0), bekannt = listOf("A", "B"))
        // Without a response of the batch fetch: values stay open, the remembered hits stay remembered
        val ohne = listOf(Daten("A", "A", land = "US", mitSammel = false), Daten("B", "B", land = "US", mitSammel = false))
        val (bekannt, neu) = matchFinderAlert(ohne, v, a, 0L)
        assertEquals(setOf("A", "B"), bekannt.toSet())
        assertTrue(neu.isEmpty())
        // Connected again: nothing counts as new
        val mit = listOf(Daten("A", "A", land = "US", kgv = 10.0), Daten("B", "B", land = "US", kgv = 12.0))
        assertTrue(matchFinderAlert(mit, v, a.copy(bekannt = bekannt), 0L).second.isEmpty())
        // With a response but without a value: not met (as before)
        assertTrue(matchFinderAlert(listOf(Daten("A", "A", land = "US")), v, a, 0L).first.isEmpty())
    }

    // ------------------------------------------------------------ A7 einfluss.json after expiry

    private fun fileOf(name: String): String =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText()

    @Test(timeout = 20_000)
    fun expiredClassificationsShowAsGap() {
        val index = Einflussverzeichnis.buildIndex(fileOf(WeltDaten.EINFLUSS), fileOf(WeltDaten.ROHSTOFFE))
        val vw = Wertbild("VOW3.DE", "FAHRZEUGE", "DE", "DE")
        val vorher = Abhaengigkeiten.cardOf(index, Eingabe(vw), LocalDate.of(2026, 11, 10).toEpochDay())
        assertTrue(vorher.any { it.typ == Zeilentyp.GROESSE })
        assertTrue(vorher.none { it.typ == Zeilentyp.LUECKE_ABGELAUFEN })
        // Without a new file after 30.06.2028: classifications gone, but named as a gap (count, latest expiry)
        val nachher = Abhaengigkeiten.cardOf(index, Eingabe(vw), LocalDate.of(2028, 7, 1).toEpochDay())
        val l = nachher.filter { it.typ == Zeilentyp.LUECKE_ABGELAUFEN }
        assertEquals(1, l.size)
        assertTrue((l[0].ganz ?: 0) >= 1)
        val bis = l[0].zahl!!.toLong()
        assertTrue(bis in LocalDate.of(2027, 6, 30).toEpochDay()..LocalDate.of(2028, 6, 30).toEpochDay())
        val einordnungen = Einflussverzeichnis.isExpired(index, listOf(vw), LocalDate.of(2028, 7, 1).toEpochDay())!!
        assertEquals(l[0].ganz, einordnungen.first)
        assertNull(Einflussverzeichnis.isExpired(index, listOf(vw), LocalDate.of(2026, 11, 10).toEpochDay()))
    }

    // A7 also in what-if, notification and impact network: expired classifications are named, not silently omitted
    private fun dayFrom(j: Int, m: Int, t: Int) = LocalDate.of(j, m, t).toEpochDay()

    @Test(timeout = 20_000)
    fun scenariosNameExpiredClassifications() {
        val index = Einflussverzeichnis.buildIndex(fileOf(WeltDaten.EINFLUSS), fileOf(WeltDaten.ROHSTOFFE))
        val bestand = listOf(
            Einflussverzeichnis.Bestand(Wertbild("HLX.TEST", "HALBLEITER", "US", "US"), "Halbleiter", 0.6),
            Einflussverzeichnis.Bestand(Wertbild("BKX.TEST", "BANKEN", "DE", "DE"), "Bank", 0.4),
        )
        val vorher = Szenarien.eventOf(Szenarien.Ereignis.TAIWAN, index, bestand, dayFrom(2026, 11, 10))
        assertEquals(listOf("HLX.TEST"), vorher.betroffen.map { it.symbol })
        assertNull(vorher.abgelaufen)
        // After the expiry: no more hit, but count and expiry of the dropped classifications
        val nachher = Szenarien.eventOf(Szenarien.Ereignis.TAIWAN, index, bestand, dayFrom(2028, 7, 1))
        assertTrue(nachher.betroffen.isEmpty())
        val (n, bis) = nachher.abgelaufen!!
        assertEquals(3, n)
        assertEquals(dayFrom(2028, 6, 30), bis)
        // Commodity embargo does not depend on einfluss.json
        assertNull(Szenarien.eventOf(Szenarien.Ereignis.EMBARGO, index, bestand, dayFrom(2028, 7, 1)).abgelaufen)
    }

    @Test(timeout = 20_000)
    fun impactNetworkNamesHiddenFactors() {
        val index = Einflussverzeichnis.buildIndex(fileOf(WeltDaten.EINFLUSS), fileOf(WeltDaten.ROHSTOFFE))
        assertNull(Wirkungsnetz.isHiddenByAge(index, dayFrom(2026, 11, 10)))
        val sichtbar = Wirkungsnetz.overviewOf(index, emptyList(), emptyList(), emptyMap(), dayFrom(2026, 11, 10)).size
        val (n, bis) = Wirkungsnetz.isHiddenByAge(index, dayFrom(2028, 7, 1))!!
        val danach = Wirkungsnetz.overviewOf(index, emptyList(), emptyList(), emptyMap(), dayFrom(2028, 7, 1)).size
        // Exactly the hidden ones are missing from the overview
        assertEquals(sichtbar - danach, n)
        assertEquals(dayFrom(2028, 6, 30), bis)
        assertNull(Wirkungsnetz.entryFor(index, "spannung:TWN", emptyList(), emptyList(), emptyMap(), dayFrom(2028, 7, 1)))
        assertEquals(dayFrom(2028, 6, 30), Wirkungsnetz.isExpired(index, "spannung:TWN", dayFrom(2028, 7, 1)))
        assertNull(Wirkungsnetz.isExpired(index, "spannung:TWN", dayFrom(2026, 11, 10)))
    }

    @Test fun notificationNamesExpiredValues() {
        // Invented factor: a chokepoint that names a security, valid until 30.06.2027
        val einfluss = """{"v":1,"stand":"2026-06-01","groessen":[{"id":"engpass:test","typ":"ENGPASS","de":"Test","en":"Test",""" +
            """"stand":"2026-06-01","ablauf":"2027-06-30","gruppen":[{"werte":["AAA.TEST"]}]}]}"""
        val index = Einflussverzeichnis.buildIndex(einfluss, null, emptyList(), emptyList(), emptyList(), emptyList())
        val depot = listOf(Einflussverzeichnis.Bestand(Wertbild("AAA.TEST", null, "US"), "Alpha", 0.5))
        val ereignis = WeltMeldung.Ereignis("engpass:test", Einflussverzeichnis.Typ.ENGPASS, -30.0, 2.0)
        val vorher = dayFrom(2027, 6, 1)
        val nachher = dayFrom(2027, 7, 1)
        assertNotNull(WeltMeldung.pickFrom(index, listOf(ereignis), depot, WeltMeldung.Gemerkt(), vorher))
        assertNull(WeltMeldung.isHiddenByAge(index, depot, vorher))
        // After the expiry no more notification comes; that is stated
        assertNull(WeltMeldung.pickFrom(index, listOf(ereignis), depot, WeltMeldung.Gemerkt(), nachher))
        assertEquals(1 to dayFrom(2027, 6, 30), WeltMeldung.isHiddenByAge(index, depot, nachher))
        // Only on the watchlist (share 0): no notification, so also no note
        assertNull(WeltMeldung.isHiddenByAge(index, depot.map { Einflussverzeichnis.Bestand(it.wert, it.name, 0.0) }, nachher))
        // Impact network of the same factor
        assertEquals(1 to dayFrom(2027, 6, 30), Wirkungsnetz.isHiddenByAge(index, nachher))
    }
}
