package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.AchtK088Texte
import app.tryfolio.i18n.BullBear0912Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [0912 Agent F] Items 23 to 27 of the scale (BullBearLuecken). Edge cases: Umicore (all five items), retailer (thin margin without
// shrinking earnings), bank, chip maker (high volatility, beta already there), loss-making company.
class Fassung0912FBullBearTest {
    private fun candlesFor(rendite: List<Double>, start: Double = 100.0): List<Candle> {
        var k = start
        return listOf(Candle(0L, k, k, k, k)) + rendite.mapIndexed { i, r -> k *= (1.0 + r); Candle((i + 1) * 86_400_000L, k, k, k, k) }
    }

    private fun pointsOf(f: BullBear.Fakten) = BullBear.evaluate(f, emptyList(), 0L)

    private fun kz(p: List<BullBear.Punkt>, k: BullBear.Kennzahl) = p.firstOrNull { it.kennzahl == k }

    private val umicore = BullBearLuecken.Eingabe(
        vola = 46.0,
        bewertung = BullBearLuecken.Bewertung(3.0, false, -12.3, true),
        bilanz = BullBearLuecken.Bilanz(false, BullBearLuecken.G_PIOTROSKI_MITTEL or BullBearLuecken.G_ALTMAN_GRAU),
        trend = BullBearLuecken.Trend(18.0, true),
        marge = BullBearLuecken.Marge(2.0, -12.3, 3, 3),
    )

    // ------------------------------------------------------------ Inputs

    @Test
    fun volatilityFromDailyPrices() {
        // Alternating +3 % and -3 %: standard deviation about 3 % a day, extrapolated about 48 % a year
        val r = List(260) { if (it % 2 == 0) 0.03 else -0.03 }
        val v = BullBearLuecken.volaPercent(candlesFor(r))!!
        assertTrue("v=$v", v in 45.0..51.0)
        // calm price: below the threshold
        val ruhig = BullBearLuecken.volaPercent(candlesFor(List(260) { if (it % 2 == 0) 0.005 else -0.005 }))!!
        assertTrue(ruhig < BullBearLuecken.VOLA_AB)
        // series too short: no number
        assertNull(BullBearLuecken.volaPercent(candlesFor(List(10) { 0.01 })))
    }

    @Test
    fun volatilityUsesOnlyTheLastYear() {
        val wild = List(300) { if (it % 2 == 0) 0.06 else -0.06 }
        val still = List(260) { if (it % 2 == 0) 0.002 else -0.002 }
        assertTrue(BullBearLuecken.volaPercent(candlesFor(wild + still))!! < 10.0)
    }

    @Test
    fun trendNeedsPriceBelowLineAndFallingIndicators() {
        assertEquals(BullBearLuecken.Trend(8.0, true), BullBearLuecken.trend(-8.0, Gesamtrichtung.Wort.EHER_FALLEND))
        assertEquals(BullBearLuecken.Trend(8.0, true), BullBearLuecken.trend(-8.0, Gesamtrichtung.Wort.FALLEND))
        assertFalse(BullBearLuecken.trend(-8.0, Gesamtrichtung.Wort.OFFEN)!!.fallend)
        assertFalse(BullBearLuecken.trend(-8.0, Gesamtrichtung.Wort.EHER_STEIGEND)!!.fallend)
        // above the line or without line or without direction: nothing
        assertNull(BullBearLuecken.trend(4.0, Gesamtrichtung.Wort.FALLEND))
        assertNull(BullBearLuecken.trend(null, Gesamtrichtung.Wort.FALLEND))
        assertNull(BullBearLuecken.trend(-8.0, null))
    }

    @Test
    fun marginAndEarningsDeclineFromTheYears() {
        // Umicore-like: earnings 2022 to 2025 from 800 to 120 with revenue 6000
        val m = BullBearLuecken.marginOf(listOf(8_000.0 to 800.0, 7_000.0 to 500.0, 6_500.0 to 300.0, 6_000.0 to 120.0))!!
        assertEquals(2.0, m.marge, 1e-9)
        assertTrue(m.gewinnProJahr < -30.0)
        assertEquals(3, m.schritte)
        assertEquals(3, m.spanne)
        // two years are not enough, a loss at the start or end gives no growth figure
        assertNull(BullBearLuecken.marginOf(listOf(100.0 to 5.0, 100.0 to 4.0)))
        assertNull(BullBearLuecken.marginOf(listOf(100.0 to -5.0, 100.0 to 4.0, 100.0 to 3.0)))
        assertNull(BullBearLuecken.marginOf(listOf(100.0 to 5.0, 100.0 to 4.0, 0.0 to 3.0)))
    }

    // ------------------------------------------------------------ items in the scale

    @Test
    fun umicoreGetsFiveBearPoints() {
        val p = pointsOf(BullBear.Fakten(luecken = umicore, branche = "Basic Materials", industrie = "Specialty Chemicals"))
        for (k in listOf(BullBear.Kennzahl.SCHWANKUNG_EIGEN, BullBear.Kennzahl.BEWERTUNG_ROT, BullBear.Kennzahl.BILANZ_AMPEL,
            BullBear.Kennzahl.TREND_ABWAERTS, BullBear.Kennzahl.MARGE_SCHRUMPFT)) {
            val pt = kz(p, k)
            assertNotNull(k.name, pt)
            assertEquals(BullBear.Seite.BEAR, pt!!.seite)
        }
        // Yellow counts half
        assertEquals(0.5, kz(p, BullBear.Kennzahl.BILANZ_AMPEL)!!.gewicht, 1e-9)
        val w = BullBear.balanceScale(p)!!
        assertTrue(w.wert < 0)
    }

    @Test
    fun noPointWithoutInput() {
        val p = pointsOf(BullBear.Fakten())
        assertTrue(p.none { it.kennzahl in setOf(BullBear.Kennzahl.SCHWANKUNG_EIGEN, BullBear.Kennzahl.BEWERTUNG_ROT, BullBear.Kennzahl.BILANZ_AMPEL, BullBear.Kennzahl.TREND_ABWAERTS, BullBear.Kennzahl.MARGE_SCHRUMPFT) })
        val leer = pointsOf(BullBear.Fakten(luecken = BullBearLuecken.Eingabe()))
        assertTrue(leer.isEmpty())
    }

    @Test
    fun volatilityOnlyFromFortyPercentAndWithoutBeta() {
        assertNull(kz(pointsOf(BullBear.Fakten(luecken = BullBearLuecken.Eingabe(vola = 39.9))), BullBear.Kennzahl.SCHWANKUNG_EIGEN))
        assertNotNull(kz(pointsOf(BullBear.Fakten(luecken = BullBearLuecken.Eingabe(vola = 40.0))), BullBear.Kennzahl.SCHWANKUNG_EIGEN))
        // Chip maker with beta 1.8: the beta item applies, no second one
        val chip = pointsOf(BullBear.Fakten(beta = 1.8, luecken = BullBearLuecken.Eingabe(vola = 55.0), branche = "Technology", industrie = "Semiconductors"))
        assertNotNull(kz(chip, BullBear.Kennzahl.SCHWANKUNG))
        assertNull(kz(chip, BullBear.Kennzahl.SCHWANKUNG_EIGEN))
        // Beta below 1.5 and still 55 % volatility: the separate item
        assertNotNull(kz(pointsOf(BullBear.Fakten(beta = 1.2, luecken = BullBearLuecken.Eingabe(vola = 55.0))), BullBear.Kennzahl.SCHWANKUNG_EIGEN))
    }

    @Test
    fun valuationRedNotBesideHighPeAndHalfBesideLow() {
        val b = BullBearLuecken.Bewertung(12.0, false, 4.0, true)
        val e = BullBearLuecken.Eingabe(bewertung = b)
        assertEquals(1.0, kz(pointsOf(BullBear.Fakten(luecken = e)), BullBear.Kennzahl.BEWERTUNG_ROT)!!.gewicht, 1e-9)
        // P/E from 50 already reports the same expensiveness
        val hoch = pointsOf(BullBear.Fakten(kgv = 60.0, luecken = e))
        assertNotNull(kz(hoch, BullBear.Kennzahl.BEWERTUNG_HOCH))
        assertNull(kz(hoch, BullBear.Kennzahl.BEWERTUNG_ROT))
        // low expected P/E (plus point) next to a red light: the bear item counts half
        val niedrig = pointsOf(BullBear.Fakten(kgv = 12.0, kgvErwartet = 11.0, gewinnMarge = 0.1, luecken = e))
        assertEquals(0.5, kz(niedrig, BullBear.Kennzahl.BEWERTUNG_ROT)!!.gewicht, 1e-9)
        // Banks: no valuation light by reverse DCF
        assertNull(kz(pointsOf(BullBear.Fakten(luecken = e, branche = "Financial Services", industrie = "Banks - Regional")), BullBear.Kennzahl.BEWERTUNG_ROT))
    }

    @Test
    fun redBalanceLightCountsFullYellowHalf() {
        val gelb = BullBearLuecken.Eingabe(bilanz = BullBearLuecken.Bilanz(false, BullBearLuecken.G_ALTMAN_GRAU))
        val rot = BullBearLuecken.Eingabe(bilanz = BullBearLuecken.Bilanz(true, BullBearLuecken.G_SCHULDEN))
        assertEquals(0.5, kz(pointsOf(BullBear.Fakten(luecken = gelb)), BullBear.Kennzahl.BILANZ_AMPEL)!!.gewicht, 1e-9)
        assertEquals(1.0, kz(pointsOf(BullBear.Fakten(luecken = rot)), BullBear.Kennzahl.BILANZ_AMPEL)!!.gewicht, 1e-9)
        // Piotroski 2 of 9: the single item is already there, the light is not counted again
        val mitPiotroski = pointsOf(BullBear.Fakten(piotroski = 2, luecken = rot))
        assertNotNull(kz(mitPiotroski, BullBear.Kennzahl.PIOTROSKI_SCHWACH))
        assertNull(kz(mitPiotroski, BullBear.Kennzahl.BILANZ_AMPEL))
        // Bank with a yellow balance sheet (return on capital) gets the item, although Altman and Piotroski never apply there
        val bank = pointsOf(BullBear.Fakten(luecken = BullBearLuecken.Eingabe(bilanz = BullBearLuecken.Bilanz(false, BullBearLuecken.G_BANK)), branche = "Financial Services", industrie = "Banks - Regional"))
        assertNotNull(kz(bank, BullBear.Kennzahl.BILANZ_AMPEL))
    }

    @Test
    fun balanceClusterCaps() {
        // Debt 1.5 plus balance sheet light red 1.0 would give 2.5; the cluster caps at 2.5, with Altman (1.5) at 2.5
        val f = BullBear.Fakten(altman = null, schulden = 900.0, marktwert = 1000.0, luecken = BullBearLuecken.Eingabe(bilanz = BullBearLuecken.Bilanz(true, BullBearLuecken.G_SCHULDEN)))
        val p = BullBear.cappedPoints(pointsOf(f))
        assertTrue(p.filter { it.kennzahl in setOf(BullBear.Kennzahl.SCHULDEN, BullBear.Kennzahl.BILANZ_AMPEL) }.sumOf { it.gewicht } <= BullBear.CLUSTER_BILANZ_MAX + 1e-9)
    }

    @Test
    fun trendPointScalesWithDistanceToHighAtMostOneAndHalf() {
        val f = BullBear.Fakten(zumHoch = 0.5, luecken = BullBearLuecken.Eingabe(trend = BullBearLuecken.Trend(25.0, true)))
        val p = BullBear.cappedPoints(pointsOf(f))
        assertNotNull(kz(p, BullBear.Kennzahl.WEIT_UNTER_HOCH))
        assertNotNull(kz(p, BullBear.Kennzahl.TREND_ABWAERTS))
        assertEquals(BullBear.CLUSTER_TREND_MAX, p.filter { it.kennzahl == BullBear.Kennzahl.WEIT_UNTER_HOCH || it.kennzahl == BullBear.Kennzahl.TREND_ABWAERTS }.sumOf { it.gewicht }, 1e-9)
        // Price below the line, but indicators not falling: no item
        assertNull(kz(pointsOf(BullBear.Fakten(luecken = BullBearLuecken.Eingabe(trend = BullBearLuecken.Trend(25.0, false)))), BullBear.Kennzahl.TREND_ABWAERTS))
    }

    @Test
    fun marginPointEdgeCases() {
        fun m(marge: Double, wachstum: Double, schritte: Int = 3) = BullBear.Fakten(luecken = BullBearLuecken.Eingabe(marge = BullBearLuecken.Marge(marge, wachstum, schritte, 3)))
        assertNotNull(kz(pointsOf(m(2.0, -12.3)), BullBear.Kennzahl.MARGE_SCHRUMPFT))
        // Retailer: thin margin, earnings growing: no item
        assertNull(kz(pointsOf(m(2.4, 6.0)), BullBear.Kennzahl.MARGE_SCHRUMPFT))
        // Earnings fall only slightly (under 5 % a year): no item
        assertNull(kz(pointsOf(m(2.0, -4.0)), BullBear.Kennzahl.MARGE_SCHRUMPFT))
        // high margin: no item
        assertNull(kz(pointsOf(m(15.0, -12.3)), BullBear.Kennzahl.MARGE_SCHRUMPFT))
        // only one year of decline: no item
        assertNull(kz(pointsOf(m(2.0, -12.3, schritte = 1)), BullBear.Kennzahl.MARGE_SCHRUMPFT))
        // Loss-making company: the loss item applies, no second one
        val verlust = pointsOf(BullBear.Fakten(gewinnMarge = -0.1, luecken = BullBearLuecken.Eingabe(marge = BullBearLuecken.Marge(2.0, -12.3, 3, 3))))
        assertNotNull(kz(verlust, BullBear.Kennzahl.VERLUST))
        assertNull(kz(verlust, BullBear.Kennzahl.MARGE_SCHRUMPFT))
        // Bank: no net margin
        assertNull(kz(pointsOf(BullBear.Fakten(luecken = BullBearLuecken.Eingabe(marge = BullBearLuecken.Marge(2.0, -12.3, 3, 3)), branche = "Financial Services", industrie = "Banks - Regional")), BullBear.Kennzahl.MARGE_SCHRUMPFT))
    }

    @Test
    fun existingBalanceStaysWithoutNewInput() {
        // Facts without luecken calculate as before (finder scale without price history)
        val f = BullBear.Fakten(umsatzWachstum = 0.2, gewinnMarge = 0.25, kgv = 20.0, kgvErwartet = 18.0)
        val a = pointsOf(f)
        val b = pointsOf(f.copy(luecken = null))
        assertEquals(a.map { it.schluessel }, b.map { it.schluessel })
    }

    // ------------------------------------------------------------ Texts

    @Test
    fun textHasBothLanguagesAndExplanations() {
        assertEquals(BullBear0912Texte.keyOf(true), BullBear0912Texte.keyOf(false))
        for (k in listOf("SCHWANKUNG_EIGEN", "BEWERTUNG_ROT", "BILANZ_AMPEL", "TREND_ABWAERTS", "MARGE_SCHRUMPFT")) {
            assertTrue(k, !AchtK088Texte.reasonText(true, k).isNullOrBlank())
            assertTrue(k, !AchtK088Texte.reasonText(false, k).isNullOrBlank())
        }
        assertTrue(AchtK088Texte.metricOf(true, "SCHWANKUNG_EIGEN", listOf("46 %"))!!.contains("46 %"))
        assertTrue(AchtK088Texte.metricOf(false, "BEWERTUNG_ROT", listOf("12,0 %", "−12,3 %", "1"))!!.contains("so far"))
        assertTrue(AchtK088Texte.metricOf(true, "BEWERTUNG_ROT", listOf("12,0 %", "5,0 %", "2"))!!.contains("Analysten erwarten"))
        assertTrue(!AchtK088Texte.metricOf(true, "BEWERTUNG_ROT", listOf("12,0 %", "", "0"))!!.contains("bisher"))
        assertEquals("Bilanzampel gelb: Piotroski mittel, Altman im Grenzbereich", AchtK088Texte.metricOf(true, "BILANZ_AMPEL", listOf("0", "3")))
        assertTrue(AchtK088Texte.metricOf(false, "BILANZ_AMPEL", listOf("1", "32"))!!.contains("distressed"))
        assertTrue(AchtK088Texte.metricOf(true, "MARGE_SCHRUMPFT", listOf("2,0 %", "12,3 %", "3"))!!.contains("3 Jahren"))
        assertTrue(AchtK088Texte.metricOf(true, "TREND_ABWAERTS", listOf("18,0 %"))!!.contains("200-Tage-Linie"))
    }
}
