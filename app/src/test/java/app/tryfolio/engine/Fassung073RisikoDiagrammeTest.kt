package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

// Underwater, return distribution, rolling metrics, return-risk points and label placement,
// against series recalculated by hand.
class Fassung073RisikoDiagrammeTest {

    private val tag = 86_400_000L
    private val t0 = 1_700_000_000_000L

    private fun reihe(vararg werte: Double) = werte.mapIndexed { i, v -> (t0 + i * tag) to v }

    // Underwater

    @Test
    fun unterwasserZeigtAbstandZumBisherigenHoch() {
        // High 100, 110; then 99 = -10 % below 110; new high 121; 60.5 = -50 %. The value 0 is dropped.
        val r = reihe(100.0, 110.0, 99.0, 121.0, 121.0, 60.5, 0.0)
        val dd = RisikoDiagramme.unterwasser(r).map { it.second }
        assertEquals(6, dd.size)
        val soll = listOf(0.0, 0.0, -10.0, 0.0, 0.0, -50.0)
        soll.forEachIndexed { i, v -> assertEquals(v, dd[i], 1e-9) }
    }

    @Test
    fun unterwasserSortiertUndLaesstLeereReiheLeer() {
        val r = reihe(100.0, 90.0, 95.0).reversed()
        assertEquals(listOf(0.0, -10.0, -5.0), RisikoDiagramme.unterwasser(r).map { Math.round(it.second * 1e6) / 1e6 })
        assertTrue(RisikoDiagramme.unterwasser(emptyList()).isEmpty())
    }

    @Test
    fun unterwasserEndetImTiefstenPunktWieDerGroessteRueckgang() {
        val r = reihe(100.0, 120.0, 84.0, 90.0)
        // 84 / 120 - 1 = -30 %
        assertEquals(-30.0, RisikoDiagramme.unterwasser(r).minOf { it.second }, 1e-9)
    }

    // Class width and histogram

    @Test
    fun schoeneBreiteRundetAufEineStufe() {
        // 0.06 / 24 = 0.0025 already lies on a step
        assertEquals(0.0025, RisikoDiagramme.schoeneBreite(0.06), 1e-12)
        // 0,5 / 24 = 0,0208 -> 0,025
        assertEquals(0.025, RisikoDiagramme.schoeneBreite(0.5), 1e-12)
        // 1,2 / 24 = 0,05
        assertEquals(0.05, RisikoDiagramme.schoeneBreite(1.2), 1e-12)
        // 0,3 / 24 = 0,0125 -> 0,02
        assertEquals(0.02, RisikoDiagramme.schoeneBreite(0.3), 1e-12)
        assertEquals(0.0, RisikoDiagramme.schoeneBreite(0.0), 0.0)
    }

    @Test
    fun histogrammZaehltKlassenUndRaender() {
        val werte = listOf(-0.025, -0.01, 0.0, 0.005, 0.0099, 0.01, 0.02, 0.06)
        val h = RisikoDiagramme.histogramm(werte, breite = 0.01, minimum = 1)!!
        // 1st percentile -0.02395 -> edge -0.03; 99th percentile 0.0572 -> edge 0.06; nine classes
        assertEquals(-0.03, h.untergrenze, 1e-12)
        assertEquals(0.06, h.obergrenze, 1e-12)
        assertEquals(9, h.anzahl.size)
        // [-3,-2) [-2,-1) [-1,0) [0,1) [1,2) [2,3) [3,4) [4,5) [5,6) in percent; 0.06 lies on the upper edge
        // and counts as overflow in the last class, -0.01 on the edge belongs to the upper class [-1, 0)
        assertEquals(listOf(1, 0, 1, 3, 1, 1, 0, 0, 1), h.anzahl)
        assertEquals(8, h.n)
        assertEquals(0, h.unterlauf)
        assertEquals(1, h.ueberlauf)
    }

    @Test
    fun histogrammSchliesstVarUndEsEin() {
        val werte = listOf(-0.025, -0.01, 0.0, 0.005, 0.0099, 0.01, 0.02, 0.06)
        val h = RisikoDiagramme.histogramm(werte, breite = 0.01, minimum = 1, einschliessen = listOf(-0.045))!!
        assertEquals(-0.05, h.untergrenze, 1e-12)
        assertEquals(11, h.anzahl.size)
        assertEquals(8, h.n)
    }

    @Test
    fun histogrammAusreisserLandenInDenAeusserenKlassen() {
        // 98 values around zero, one outlier downwards and one upwards: the range follows the 1st and 99th percentile
        val mitte = (0 until 98).map { (it - 49) * 0.0002 }
        val h = RisikoDiagramme.histogramm(mitte + listOf(-0.30, 0.30))!!
        assertEquals(100, h.n)
        assertTrue(h.unterlauf >= 1)
        assertTrue(h.ueberlauf >= 1)
        assertTrue(h.untergrenze > -0.30)
        assertTrue(h.obergrenze < 0.30)
        // the zero lies on a class edge
        val k = h.untergrenze / h.breite
        assertEquals(Math.rint(k), k, 1e-6)
    }

    @Test
    fun histogrammBrauchtGenugRenditen() {
        assertNull(RisikoDiagramme.histogramm(List(99) { it * 0.001 }))
        assertNotNull(RisikoDiagramme.histogramm(List(100) { it * 0.001 }))
        assertNull(RisikoDiagramme.histogramm(List(120) { 0.0 }))
    }

    // Rolling return

    @Test
    fun rollierendeRenditeRechnetGegenDenTagVorEinemJahr() {
        val r = (0 until 400).map { (t0 + it * tag) to 100.0 * 1.001.pow(it) }
        val roll = RisikoDiagramme.rollierendeRendite(r)
        // only from the 366th point (day 365) on is there a value 365 days before
        assertEquals(35, roll.size)
        assertEquals(t0 + 365 * tag, roll.first().first)
        assertEquals(1.001.pow(365) - 1.0, roll.first().second, 1e-9)
        assertEquals(1.001.pow(365) - 1.0, roll.last().second, 1e-9)
    }

    @Test
    fun rollierendeRenditeBeiZuKurzerReiheLeer() {
        val r = (0 until 365).map { (t0 + it * tag) to 100.0 + it }
        assertTrue(RisikoDiagramme.rollierendeRendite(r).isEmpty())
        assertTrue(RisikoDiagramme.rollierendeRendite(emptyList()).isEmpty())
    }

    @Test
    fun rollierendeRenditeUeberbrueckteLueckenNurBisZurToleranz() {
        // Days 0 to 99 and 200 to 599: for day i the reference day is at i - 365
        val tage = (0..99) + (200..599)
        val roll = RisikoDiagramme.rollierendeRendite(tage.map { (t0 + it * tag) to 100.0 + it })
        val tageMitWert = roll.map { ((it.first - t0) / tag).toInt() }
        // up to day 471 the last point before the reference day (day 99) is still within 7 days, after that the value is missing
        assertEquals((365..471).toList() + (565..599).toList(), tageMitWert)
        // Day 470: reference day 105, nearest point before it day 99
        val p470 = roll.first { (it.first - t0) / tag == 470L }.second
        assertEquals((100.0 + 470) / (100.0 + 99) - 1.0, p470, 1e-12)
    }

    // Rolling volatility

    @Test
    fun rollierendeSchwankungEntsprichtDerHandrechnung() {
        // Returns +10 %, -10 %, +10 %: ln 1.1 = a, ln 0.9 = b. Mean (2a + b) / 3, deviations (a - b) / 3 and
        // -2 (a - b) / 3, variance with n - 1 = (a - b)^2 / 3, so volatility |a - b| / root 3 = ln(11 / 9) / root 3
        val r = reihe(100.0, 110.0, 99.0, 108.9)
        val soll = ln(11.0 / 9.0) / sqrt(3.0)
        val roll = RisikoDiagramme.rollierendeSchwankung(r, fenster = 3, proJahr = 1.0)
        assertEquals(1, roll.size)
        assertEquals(soll, roll[0].second, 1e-12)
        assertEquals(t0 + 3 * tag, roll[0].first)
        // annualized to a year with 252 days
        assertEquals(soll * sqrt(252.0), RisikoDiagramme.rollierendeSchwankung(r, fenster = 3).first().second, 1e-12)
    }

    @Test
    fun rollierendeSchwankungGleitetDasFensterWeiter() {
        val r = reihe(100.0, 110.0, 99.0, 108.9, 98.01)
        val roll = RisikoDiagramme.rollierendeSchwankung(r, fenster = 3, proJahr = 1.0)
        // second window: -10 %, +10 %, -10 % has the same spread
        assertEquals(2, roll.size)
        assertEquals(roll[0].second, roll[1].second, 1e-12)
    }

    @Test
    fun rollierendeSchwankungMitLueckeOderZuKurzerReiheLeer() {
        // Days 0, 1, 2, then a 20-day break: no window with three returns without a gap
        val mitLuecke = listOf(0, 1, 2, 22, 23, 24).map { (t0 + it * tag) to 100.0 + it }
        assertTrue(RisikoDiagramme.rollierendeSchwankung(mitLuecke, fenster = 3).isEmpty())
        // a gap of ten days is still allowed
        val zehn = listOf(0, 1, 2, 12, 13).map { (t0 + it * tag) to 100.0 + it }
        assertEquals(2, RisikoDiagramme.rollierendeSchwankung(zehn, fenster = 3).size)
        // too short: three points give only two returns
        assertTrue(RisikoDiagramme.rollierendeSchwankung(reihe(100.0, 101.0, 102.0), fenster = 3).isEmpty())
        // 60-day window, 60 points: only 59 returns
        assertTrue(RisikoDiagramme.rollierendeSchwankung((0 until 60).map { (t0 + it * tag) to 100.0 + it }).isEmpty())
        assertEquals(1, RisikoDiagramme.rollierendeSchwankung((0 until 61).map { (t0 + it * tag) to 100.0 + it }).size)
    }

    @Test
    fun rollierendeSchwankungUeberspringtUngueltigeWerte() {
        // A value of 0 interrupts the returns: after that three valid ones are needed again
        val r = reihe(100.0, 110.0, 99.0, 0.0, 100.0, 110.0, 99.0, 108.9)
        val roll = RisikoDiagramme.rollierendeSchwankung(r, fenster = 3, proJahr = 1.0)
        // valid returns: k = 1, 2 | 3 and 4 invalid | 5, 6, 7 valid -> one window at point 7
        assertEquals(1, roll.size)
        assertEquals(t0 + 7 * tag, roll[0].first)
    }

    // Annual return and return-risk

    @Test
    fun jahresrenditeRechnetAufEinJahrHoch() {
        val zweiJahre = listOf(t0 to 100.0, t0 + (2 * 365.25 * tag).toLong() to 200.0)
        assertEquals(sqrt(2.0) - 1.0, RisikoDiagramme.jahresrendite(zweiJahre)!!, 1e-9)
        assertNull(RisikoDiagramme.jahresrendite(zweiJahre, mindestJahre = 3.0))
        val halbesJahr = listOf(t0 to 100.0, t0 + (0.5 * 365.25 * tag).toLong() to 110.0)
        assertNull(RisikoDiagramme.jahresrendite(halbesJahr))
        assertEquals(1.1.pow(2) - 1.0, RisikoDiagramme.jahresrendite(halbesJahr, 0.5)!!, 1e-9)
        assertNull(RisikoDiagramme.jahresrendite(emptyList()))
    }

    private fun zickzack(tage: Int, a: Double, wachstum: Double) =
        (0..tage).map { (t0 + it * tag) to 100.0 * wachstum.pow(it) * exp(a * (it % 2)) }

    @Test
    fun renditeRisikoAnnualisiertSchwankungUndRendite() {
        // 730 returns, alternating +a and -a (plus 0.02 % trend): mean of the deviation 0, variance with n - 1 = a^2 * 730 / 729,
        // returns per year 730 / (730 / 365.25) = 365.25. Return: even end points, so 1.0002 to the power of 365.25 minus 1.
        val r = zickzack(730, 0.01, 1.0002)
        val rr = RisikoDiagramme.renditeRisiko(r, t0)!!
        assertEquals(0.01 * sqrt(730.0 / 729.0 * 365.25), rr.schwankung, 1e-9)
        assertEquals(1.0002.pow(365.25) - 1.0, rr.rendite, 1e-9)
    }

    @Test
    fun renditeRisikoBrauchtDenZeitraumAlsKurse() {
        val r = zickzack(730, 0.01, 1.0002)
        // Start 400 days before the first price: the security does not reach back into the period
        assertNull(RisikoDiagramme.renditeRisiko(r, t0 - 400 * tag))
        // 50 days of slack are below a tenth of the period
        assertNotNull(RisikoDiagramme.renditeRisiko(r, t0 - 50 * tag))
        // too few points or less than half a year
        assertNull(RisikoDiagramme.renditeRisiko(zickzack(50, 0.01, 1.0), t0))
        assertNull(RisikoDiagramme.renditeRisiko(zickzack(150, 0.01, 1.0), t0))
    }

    // Labels

    private val flaeche = RisikoDiagramme.Rechteck(0f, 0f, 300f, 200f)

    @Test
    fun beschriftungenWeichenEinanderAus() {
        val m = listOf(
            RisikoDiagramme.Marke(100f, 100f, 5f, 30f to 10f),
            RisikoDiagramme.Marke(100f, 100f, 5f, 30f to 10f),
        )
        val p = RisikoDiagramme.beschriftungen(m, listOf(0, 1), flaeche)
        // the first on the right, the second on the left
        assertEquals(108f to 95f, p[0])
        assertEquals(62f to 95f, p[1])
        // Order of priority decides who is on the right
        val q = RisikoDiagramme.beschriftungen(m, listOf(1, 0), flaeche)
        assertEquals(108f to 95f, q[1])
        assertEquals(62f to 95f, q[0])
    }

    @Test
    fun beschriftungenBleibenInDerFlaeche() {
        val m = listOf(RisikoDiagramme.Marke(290f, 100f, 5f, 30f to 10f))
        // on the right would be outside: left
        assertEquals(252f to 95f, RisikoDiagramme.beschriftungen(m, listOf(0), flaeche)[0])
        // no room at all: no label
        val eng = RisikoDiagramme.Rechteck(0f, 0f, 20f, 10f)
        assertTrue(RisikoDiagramme.beschriftungen(listOf(RisikoDiagramme.Marke(10f, 5f, 3f, 30f to 10f)), listOf(0), eng).isEmpty())
    }

    @Test
    fun beschriftungenMeidenAuchPunkteOhneText() {
        val m = listOf(
            RisikoDiagramme.Marke(100f, 100f, 5f, 30f to 10f),
            // a point without a label is where the label would be on the right
            RisikoDiagramme.Marke(125f, 100f, 6f, null),
        )
        val p = RisikoDiagramme.beschriftungen(m, listOf(0, 1), flaeche)
        assertEquals(62f to 95f, p[0])
        assertTrue(1 !in p)
    }

    @Test
    fun beschriftungenBeachtenHoechstzahlUndGesperrteFlaechen() {
        val m = listOf(
            RisikoDiagramme.Marke(50f, 50f, 5f, 30f to 10f),
            RisikoDiagramme.Marke(150f, 150f, 5f, 30f to 10f),
        )
        val eins = RisikoDiagramme.beschriftungen(m, listOf(1, 0), flaeche, maxAnzahl = 1)
        assertEquals(setOf(1), eins.keys)
        // blocked: to the right of the first point
        val gesperrt = RisikoDiagramme.beschriftungen(m, listOf(0), flaeche, gesperrt = listOf(RisikoDiagramme.Rechteck(55f, 40f, 100f, 60f)))
        assertEquals((50f - 5f - 3f - 30f) to 45f, gesperrt[0])
    }

    @Test
    fun beschriftungenUeberdeckenSichNie() {
        // Many densely spaced points: what gets labeled overlaps neither other labels nor points
        val m = (0 until 30).map { i -> RisikoDiagramme.Marke(40f + (i % 6) * 9f, 40f + (i / 6) * 9f, 4f + (i % 3), 28f to 9f) }
        val p = RisikoDiagramme.beschriftungen(m, m.indices.toList(), flaeche, maxAnzahl = 8)
        assertTrue(p.size <= 8)
        val rechtecke = p.map { (i, o) -> RisikoDiagramme.Rechteck(o.first, o.second, o.first + 28f, o.second + 9f) }
        for (a in rechtecke.indices) {
            for (b in a + 1 until rechtecke.size) assertTrue(!rechtecke[a].schneidet(rechtecke[b]))
            for (mk in m) assertTrue(!rechtecke[a].schneidetKreis(mk.x, mk.y, mk.radius))
        }
    }

    @Test
    fun naechsterPunktInReichweite() {
        val m = listOf(RisikoDiagramme.Marke(10f, 10f, 4f, null), RisikoDiagramme.Marke(30f, 10f, 12f, null))
        assertEquals(0, RisikoDiagramme.naechster(m, 12f, 12f, 8f))
        // 40 lies within the radius of the second point, even if the reach is smaller
        assertEquals(1, RisikoDiagramme.naechster(m, 40f, 10f, 5f))
        assertNull(RisikoDiagramme.naechster(m, 100f, 100f, 20f))
    }
}
