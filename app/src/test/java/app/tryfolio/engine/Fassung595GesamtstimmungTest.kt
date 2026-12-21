package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Tests of the overall sentiment (since 5.95): normalization of the components, weights and their
// redistribution when components and groups are missing, minimum number, levels, composition of the
// inputs, market breadth and margin.
class Fassung595GesamtstimmungTest {

    // Percentile in both directions, window, minimum number, NaN as well as limits and traffic light
    @Test
    fun normierung() {
        val r = listOf(10.0, 20.0, 30.0, 25.0)
        assertEquals(75.0, Gesamtstimmung.perzentil(r, gier = true, fenster = 4, mindestens = 4)!!, 1e-9)
        assertEquals(50.0, Gesamtstimmung.perzentil(r, gier = false, fenster = 4, mindestens = 4)!!, 1e-9)
        // only the last fenster values count, without cutting off the rank would be 10 of 11
        val alt = listOf(100.0) + (1..10).map { it.toDouble() }
        assertEquals(100.0, Gesamtstimmung.perzentil(alt, gier = true, fenster = 10, mindestens = 5)!!, 1e-9)
        assertNull(Gesamtstimmung.perzentil(listOf(1.0, 2.0, 3.0), gier = true, fenster = 10, mindestens = 5))
        // NaN is dropped at the end too, after that 9 is the last and largest value
        val nan = listOf(Double.NaN) + (1..9).map { it.toDouble() } + listOf(Double.NaN)
        assertEquals(100.0, Gesamtstimmung.perzentil(nan, gier = true, fenster = 10, mindestens = 5)!!, 1e-9)
        assertEquals(25.0, Gesamtstimmung.grenzen(25.0, 0.0, 100.0), 1e-9)
        assertEquals(0.0, Gesamtstimmung.grenzen(-5.0, 0.0, 100.0), 1e-9)
        assertEquals(100.0, Gesamtstimmung.grenzen(150.0, 0.0, 100.0), 1e-9)
        // falling scale like Sahm and the point limit
        assertEquals(50.0, Gesamtstimmung.grenzen(0.2, 0.5, -0.1), 1e-9)
        assertEquals(0.0, Gesamtstimmung.grenzen(0.5, 0.5, -0.1), 1e-9)
        assertEquals(100.0, Gesamtstimmung.grenzen(-0.1, 0.5, -0.1), 1e-9)
        assertEquals(50.0, Gesamtstimmung.grenzen(42.0, 10.0, 10.0), 1e-9)
        assertEquals(70.0, Gesamtstimmung.ampel(Fruehwarnung.Ampel.GRUEN), 1e-9)
        assertEquals(40.0, Gesamtstimmung.ampel(Fruehwarnung.Ampel.GELB), 1e-9)
        assertEquals(20.0, Gesamtstimmung.ampel(Fruehwarnung.Ampel.ROT), 1e-9)
    }

    // Group weights add up to 100, ALLE is complete, all parts together give a value
    @Test
    fun gewichteSummieren() {
        assertEquals(100.0, Gesamtstimmung.GRUPPEN.sumOf { it.gewicht }, 1e-9)
        assertEquals(12, Gesamtstimmung.GRUPPEN.size)
        assertEquals(24, Gesamtstimmung.ALLE.size)
        assertEquals(24, Gesamtstimmung.ALLE.toSet().size)
        // Crypto has one member
        assertEquals(1, Gesamtstimmung.GRUPPEN.first { it.schluessel == "krypto" }.mitglieder.size)
        assertEquals("schwankung", Gesamtstimmung.gruppeVon("vix"))
        assertEquals(Gesamtstimmung.Art.PERZENTIL, Gesamtstimmung.artVon("vix"))
        assertNull(Gesamtstimmung.gruppeVon("gibtsnicht"))
        assertNull(Gesamtstimmung.artVon("gibtsnicht"))
        val e = Gesamtstimmung.rechnen(Gesamtstimmung.ALLE.associateWith { Gesamtstimmung.Wert(50.0) })!!
        assertEquals(50.0, e.wert, 1e-9)
        assertEquals(1.0, e.teile.sumOf { it.anteil }, 1e-9)
        assertEquals(1.0, e.gruppen.sumOf { it.second }, 1e-9)
        assertEquals(24, e.vorhanden)
        assertEquals(24, e.moeglich)
        assertTrue(e.fehlen.isEmpty())
        assertEquals(0L, e.stand)
        assertEquals(Stimmungsbarometer.Stufe.NEUTRAL, e.stufe)
    }

    // Missing members give their weight to the remaining ones of the group
    @Test
    fun neuverteilungInGruppe() {
        val e = Gesamtstimmung.rechnen(mapOf(
            "vix" to Gesamtstimmung.Wert(0.0), "vix_struktur" to Gesamtstimmung.Wert(100.0),
            "cnn" to Gesamtstimmung.Wert(50.0), "aaii" to Gesamtstimmung.Wert(50.0)))!!
        val vix = e.teile.first { it.schluessel == "vix" }
        val struktur = e.teile.first { it.schluessel == "vix_struktur" }
        // vvix and move are missing, their weight goes in the ratio 3 to 2 to vix and vix_struktur
        assertEquals(3.0 / 2.0, vix.anteil / struktur.anteil, 1e-9)
        // the group counts 14 of 14 + 10 + 10
        assertEquals(14.0 / 34.0, e.gruppen.first { it.first == "schwankung" }.second, 1e-9)
        // (14/34) * (2/5 * 100) + (10/34) * 50 + (10/34) * 50
        assertEquals(1560.0 / 34.0, e.wert, 1e-9)
        assertEquals(4, e.vorhanden)
        assertEquals(20, e.fehlen.size)
        assertTrue(e.fehlen.containsAll(listOf("vvix", "move", "margin")))
        // cnn and aaii are tied, cnn first, then the volatility values
        assertEquals(listOf("cnn", "aaii", "vix", "vix_struktur"), e.teile.map { it.schluessel })
    }

    // Missing groups drop out, unknown keys and NaN do not count
    @Test
    fun neuverteilungGruppen() {
        val e = Gesamtstimmung.rechnen(mapOf(
            "cnn" to Gesamtstimmung.Wert(50.0, stand = 100L),
            "aaii" to Gesamtstimmung.Wert(50.0, stand = 300L),
            "margin" to Gesamtstimmung.Wert(50.0, stand = 200L),
            "sicher" to Gesamtstimmung.Wert(50.0),
            "unbekannt" to Gesamtstimmung.Wert(99.0),
            "vix" to Gesamtstimmung.Wert(Double.NaN)))!!
        assertEquals(4, e.vorhanden)
        assertEquals(24, e.moeglich)
        assertEquals(20, e.fehlen.size)
        assertTrue("vix" in e.fehlen)
        assertEquals(Gesamtstimmung.ALLE.filter { it != "cnn" && it != "aaii" && it != "sicher" && it != "margin" }, e.fehlen)
        // 10 + 10 + 8 + 2 are scaled up to 100 %, cnn before umfrage on a tie
        assertEquals(listOf("cnn", "umfrage", "sicher", "hebel"), e.gruppen.map { it.first })
        assertEquals(10.0 / 30.0, e.gruppen[0].second, 1e-9)
        assertEquals(10.0 / 30.0, e.gruppen[1].second, 1e-9)
        assertEquals(8.0 / 30.0, e.gruppen[2].second, 1e-9)
        assertEquals(2.0 / 30.0, e.gruppen[3].second, 1e-9)
        assertEquals(1.0, e.gruppen.sumOf { it.second }, 1e-9)
        assertEquals(50.0, e.wert, 1e-9)
        assertEquals(300L, e.stand)
    }

    // Minimum number of components and groups as well as minimum sum of the group weights
    @Test
    fun mindestens() {
        assertNull(Gesamtstimmung.rechnen(mapOf(
            "cnn" to Gesamtstimmung.Wert(50.0), "aaii" to Gesamtstimmung.Wert(50.0))))
        // three parts, but only the group schwankung
        assertNull(Gesamtstimmung.rechnen(mapOf(
            "vix" to Gesamtstimmung.Wert(50.0), "vvix" to Gesamtstimmung.Wert(50.0),
            "move" to Gesamtstimmung.Wert(50.0))))
        // 14 + 10 = 24 group weight is too little
        assertNull(Gesamtstimmung.rechnen(mapOf(
            "vix" to Gesamtstimmung.Wert(50.0), "vvix" to Gesamtstimmung.Wert(50.0),
            "cnn" to Gesamtstimmung.Wert(50.0))))
        // 6 + 2 = 8 group weight is too little
        assertNull(Gesamtstimmung.rechnen(mapOf(
            "cot_sp500" to Gesamtstimmung.Wert(50.0), "cot_nasdaq" to Gesamtstimmung.Wert(50.0),
            "margin" to Gesamtstimmung.Wert(50.0))))
        // 14 + 10 + 10 = 34 group weight is enough
        assertNotNull(Gesamtstimmung.rechnen(mapOf(
            "vix" to Gesamtstimmung.Wert(50.0), "vvix" to Gesamtstimmung.Wert(50.0),
            "cnn" to Gesamtstimmung.Wert(50.0), "aaii" to Gesamtstimmung.Wert(50.0))))
    }

    // Five parts in three groups (shares 0.3125, 0.3125, 0.1875, 0.09375, 0.09375), whose sum
    // works out without rounding error; therefore they hit the level limits exactly.
    private fun wertStufe(w: Double): Stimmungsbarometer.Stufe =
        Gesamtstimmung.rechnen(mapOf(
            "cnn" to Gesamtstimmung.Wert(w), "aaii" to Gesamtstimmung.Wert(w),
            "momentum" to Gesamtstimmung.Wert(w), "trend_sp500" to Gesamtstimmung.Wert(w),
            "trend_dax" to Gesamtstimmung.Wert(w)))!!.stufe

    // Levels of the total value including limits
    @Test
    fun stufen() {
        assertEquals(Stimmungsbarometer.Stufe.EXTREME_ANGST, wertStufe(10.0))
        assertEquals(Stimmungsbarometer.Stufe.ANGST, wertStufe(30.0))
        assertEquals(Stimmungsbarometer.Stufe.NEUTRAL, wertStufe(50.0))
        assertEquals(Stimmungsbarometer.Stufe.GIER, wertStufe(70.0))
        assertEquals(Stimmungsbarometer.Stufe.EXTREME_GIER, wertStufe(90.0))
        assertEquals(Stimmungsbarometer.Stufe.ANGST, wertStufe(25.0))
        assertEquals(Stimmungsbarometer.Stufe.NEUTRAL, wertStufe(55.0))
        assertEquals(Stimmungsbarometer.Stufe.GIER, wertStufe(75.0))
    }

    // Composition of the inputs including selection of the signs
    @Test
    fun eingabenUndZeichen() {
        fun aufruf(lage: Stimmungsbarometer.WsbLage?): Map<String, Gesamtstimmung.Wert> =
            Gesamtstimmung.eingaben(
                cnn = Stimmungsbarometer.Barometer(55.0, Stimmungsbarometer.Stufe.NEUTRAL, stand = 300L),
                aktien = Stimmungsbarometer.Barometer(60.0, Stimmungsbarometer.Stufe.NEUTRAL, stand = 100L, teile = listOf(
                    Stimmungsbarometer.Teil("momentum", 65.0, Stimmungsbarometer.Stufe.GIER),
                    Stimmungsbarometer.Teil("breite", 55.0, Stimmungsbarometer.Stufe.NEUTRAL))),
                vix = null, sicher = null, aaii = null, krypto = null,
                wsb = Stimmungsbarometer.RedditBarometer(
                    Stimmungsbarometer.Barometer(80.0, Stimmungsbarometer.Stufe.GIER, stand = 200L),
                    emptyList(), lage),
                sorgen = null,
                zeichen = listOf(
                    Fruehwarnung.Zeichen(Fruehwarnung.VIX, Fruehwarnung.Ampel.GRUEN, 15.0),
                    Fruehwarnung.Zeichen(Fruehwarnung.VIX_STRUKTUR, Fruehwarnung.Ampel.GRUEN, 5.0, listOf(1L to 1.0)),
                    Fruehwarnung.Zeichen(Fruehwarnung.ZINSKURVE, Fruehwarnung.Ampel.ROT, 1.0),
                    Fruehwarnung.Zeichen(Fruehwarnung.SAHM, Fruehwarnung.Ampel.GELB, 0.2, listOf(1000L to 0.1, 2000L to 0.2))),
                cot = listOf(
                    Positionierung.Lage("sp500", 42.0, 40.0, 63, emptyList(), 999L),
                    Positionierung.Lage("nasdaq", 30.0, 31.0, 20, emptyList(), 888L)),
                zusatz = emptyMap())
        val unklar = aufruf(Stimmungsbarometer.WsbLage(0.5, true, null))
        // unclear WSB situation, VIX sign and too short series stay out
        assertTrue("wsb" !in unklar)
        assertTrue("vix" !in unklar)
        assertTrue("vix_struktur" !in unklar)
        assertEquals(20.0, unklar["zinskurve"]!!.wert, 1e-9)
        assertEquals(1.0, unklar["zinskurve"]!!.roh!!, 1e-9)
        assertEquals(50.0, unklar["sahm"]!!.wert, 1e-9)
        assertEquals(0.2, unklar["sahm"]!!.roh!!, 1e-9)
        assertEquals(2000L, unklar["sahm"]!!.stand)
        assertEquals(63.0, unklar["cot_sp500"]!!.wert, 1e-9)
        assertEquals(42.0, unklar["cot_sp500"]!!.roh!!, 1e-9)
        assertEquals(999L, unklar["cot_sp500"]!!.stand)
        assertEquals(20.0, unklar["cot_nasdaq"]!!.wert, 1e-9)
        assertEquals(65.0, unklar["momentum"]!!.wert, 1e-9)
        assertEquals(100L, unklar["momentum"]!!.stand)
        assertEquals(55.0, unklar["rsp"]!!.wert, 1e-9)
        assertEquals(100L, unklar["rsp"]!!.stand)
        assertEquals(55.0, unklar["cnn"]!!.wert, 1e-9)
        assertEquals(55.0, unklar["cnn"]!!.roh!!, 1e-9)
        assertEquals(300L, unklar["cnn"]!!.stand)
        val klar = aufruf(Stimmungsbarometer.WsbLage(0.9, false, null))
        assertEquals(80.0, klar["wsb"]!!.wert, 1e-9)
        assertEquals(80.0, klar["wsb"]!!.roh!!, 1e-9)
        assertEquals(200L, klar["wsb"]!!.stand)
    }

    // Market breadth and margin
    @Test
    fun breite() {
        // two above the line of three with a line, one high, one low, four with range
        val b = Gesamtstimmung.breite(listOf(
            Gesamtstimmung.Kurslage(120.0, 100.0, 130.0, 90.0),
            Gesamtstimmung.Kurslage(130.0, 100.0, 132.0, 100.0),
            Gesamtstimmung.Kurslage(90.0, 100.0, 110.0, 95.0),
            Gesamtstimmung.Kurslage(95.0, null, 100.0, null),
            Gesamtstimmung.Kurslage(0.0, 100.0, 100.0, 50.0),
            Gesamtstimmung.Kurslage(50.0, 0.0, 60.0, 40.0)))
        assertEquals(Gesamtstimmung.Breite(2, 3, 1, 1, 4), b)
        assertNull(Gesamtstimmung.breite200(b, 1L))
        assertNull(Gesamtstimmung.hochTief(b, 1L))
        // Share 60 % is at (60 - 20) / (80 - 20); at least applies before the calculation
        val voll = Gesamtstimmung.Breite(180, 300, 60, 20, 400)
        assertNull(Gesamtstimmung.breite200(voll, 1L, mindestens = 400))
        assertNull(Gesamtstimmung.hochTief(voll, 1L, mindestens = 500))
        val b200 = Gesamtstimmung.breite200(voll, 5L, mindestens = 300)!!
        assertEquals(100.0 * (60.0 - 20.0) / (80.0 - 20.0), b200.wert, 1e-9)
        assertEquals(60.0, b200.roh!!, 1e-9)
        assertEquals(5L, b200.stand)
        assertEquals(100.0, Gesamtstimmung.breite200(Gesamtstimmung.Breite(90, 100, 0, 0, 0), 1L)!!.wert, 1e-9)
        // 60 highs minus 20 lows of 400 securities are 10 %, fixed between -30 and +30
        val ht = Gesamtstimmung.hochTief(voll, 5L, mindestens = 400)!!
        assertEquals(100.0 * (10.0 + 30.0) / 60.0, ht.wert, 1e-9)
        assertEquals(60.0, ht.roh!!, 1e-9)
        assertEquals(20.0, ht.roh2!!, 1e-9)
        assertEquals(5L, ht.stand)
        // only lows give the fixed fear limit, only highs the greed limit
        assertEquals(0.0, Gesamtstimmung.hochTief(Gesamtstimmung.Breite(0, 0, 0, 200, 400), 1L, mindestens = 400)!!.wert, 1e-9)
        assertEquals(100.0, Gesamtstimmung.hochTief(Gesamtstimmung.Breite(0, 0, 200, 0, 400), 1L, mindestens = 400)!!.wert, 1e-9)
        // 5 % growth is in the middle of -20 and +30, days become milliseconds
        val m = Gesamtstimmung.margin(Ersatzquellen.Margin(20_000L, 900.0, 5.0))
        assertEquals(50.0, m.wert, 1e-9)
        assertEquals(5.0, m.roh!!, 1e-9)
        assertEquals(20_000L * 86_400_000L, m.stand)
    }
}
