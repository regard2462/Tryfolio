package app.tryfolio.engine

import app.tryfolio.engine.KursScan.Muster
import app.tryfolio.i18n.KursmusterTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// Scan for price patterns in the stock finder (0.78), all series constructed.
class Fassung078ScannerTest {

    private fun flatLeaf(n: Int, v: Double = 100.0) = List(n) { v }

    private fun matchFor(m: Muster, c: List<Double>) = KursScan.matchFor(m, KursScan.Reihe(c), c.size - 1)

    @Test
    fun newHighOnlyAboveAllTwentyCloses() {
        val basis = flatLeaf(40) + List(19) { 100.0 + it % 3 }
        val hoch = basis + 103.0
        assertEquals((103.0 / 102.0 - 1) * 100, matchFor(Muster.HOCH20, hoch)!!, 1e-9)
        // A tie with the old high is not a new high
        assertNull(matchFor(Muster.HOCH20, basis + 102.0))
        // A higher close more than 20 days ago does not matter
        assertNotNull(matchFor(Muster.HOCH20, flatLeaf(20) + 110.0 + flatLeaf(20) + 101.0))
        assertNull(matchFor(Muster.HOCH20, flatLeaf(10) + 110.0 + flatLeaf(19) + 101.0))
        // Series too short
        assertNull(KursScan.matchFor(Muster.HOCH20, KursScan.Reihe(flatLeaf(15) + 120.0), 15))
    }

    @Test
    fun flagNeedsRiseAndTightRange() {
        fun seriesOf(ziel: Double, ruhe: List<Double>) = flatLeaf(45) + List(10) { 100.0 + (ziel - 100.0) * (it + 1) / 10 } + ruhe
        val eng = listOf(112.5, 113.0, 112.0, 113.5, 113.0)
        val c = seriesOf(112.0, eng)
        assertEquals(60, c.size)
        assertEquals(12.0, matchFor(Muster.FLAGGE, c)!!, 1e-9)
        assertEquals((113.5 / 112.0 - 1) * 100, KursScan.quietRange(c, c.size - 1)!!, 1e-9)
        // A 9 % rise is not enough
        assertNull(matchFor(Muster.FLAGGE, seriesOf(109.0, listOf(109.5, 110.0, 109.0, 110.5, 110.0))))
        // Range above 5 %
        assertNull(matchFor(Muster.FLAGGE, seriesOf(112.0, listOf(112.0, 118.0, 112.0, 113.0, 113.0))))
        // The calm may lie below the high of the rise, as long as the range fits
        assertNotNull(matchFor(Muster.FLAGGE, seriesOf(112.0, listOf(100.0, 104.0, 102.0, 103.0, 104.0))))
        // Without a preceding rise
        assertNull(matchFor(Muster.FLAGGE, flatLeaf(60)))
    }

    @Test
    fun backAboveTheAverage() {
        val c = flatLeaf(40) + flatLeaf(19, 95.0) + 105.0
        // Yesterday 95 below the average 95.25, today 105 above 95.5
        assertEquals((105.0 / 95.5 - 1) * 100, matchFor(Muster.UEBER_SCHNITT20, c)!!, 1e-9)
        // Already above yesterday: no change
        assertNull(matchFor(Muster.UEBER_SCHNITT20, c + 106.0))
        // Still below today
        assertNull(matchFor(Muster.UEBER_SCHNITT20, flatLeaf(40) + flatLeaf(20, 95.0)))
    }

    @Test
    fun rsiPattern() {
        val faellt = List(60) { 100.0 * 0.99.pow(it) }
        val rsi = matchFor(Muster.RSI_UEBERVERKAUFT, faellt)!!
        assertTrue(rsi < 30.0)
        // Without a higher close no reversal
        assertNull(matchFor(Muster.RSI_UMKEHR, faellt))
        val dreht = faellt + (faellt.last() * 1.005)
        assertNotNull(matchFor(Muster.RSI_UMKEHR, dreht))
        assertEquals(Indikatoren.rsi(dreht).last()!!, matchFor(Muster.RSI_UMKEHR, dreht)!!, 1e-9)
        // Rising series: neither oversold nor reversal
        val steigt = List(60) { 100.0 * 1.01.pow(it) }
        assertNull(matchFor(Muster.RSI_UEBERVERKAUFT, steigt))
        assertNull(matchFor(Muster.RSI_UMKEHR, steigt))
    }

    @Test
    fun todayAndDailyChange() {
        val c = flatLeaf(40) + List(19) { 100.0 + it % 3 } + 103.0
        assertTrue(KursScan.heute(c).any { it.muster == Muster.HOCH20 })
        // Below 60 closes and with faulty prices no statement
        assertTrue(KursScan.heute(c.takeLast(59)).isEmpty())
        assertTrue(KursScan.heute(c.dropLast(1) + 0.0).isEmpty())
        assertTrue(KursScan.heute(flatLeaf(59) + Double.NaN).isEmpty())
        assertEquals(3.0, KursScan.latestDailyChange(listOf(100.0, 103.0))!!, 1e-9)
        assertNull(KursScan.latestDailyChange(listOf(100.0)))
        val t = KursScan.patternHitsFor("AAA", "Alpha AG", c, 12.5)
        assertEquals("Alpha AG", t.first().name)
        assertEquals(12.5, t.first().kurs!!, 0.0)
        assertEquals(3.0, t.first().tag!!, 1e-9)
    }

    @Test
    fun lookbackCountsFirstDayAgainstAllValues() {
        val tage = List(130) { it * 86_400_000L }
        // A rises by 1 % a day for twenty-five days from day 70, B stays put
        val a = List(130) { i -> 100.0 * 1.01.pow((i - 69).coerceIn(0, 25)) }
        val b = flatLeaf(130)
        val r = KursScan.lookBack(listOf(tage to a, tage to b))
        val hoch = r.getValue(Muster.HOCH20)
        val danach = (1.01.pow(20) - 1) * 100
        // The sequence of new highs counts once, on the first day
        assertEquals(1, hoch.faelle)
        assertEquals(danach, hoch.mittel, 1e-9)
        assertEquals(danach / 2, hoch.markt, 1e-9)
        assertEquals(danach / 2, hoch.mehr, 1e-9)
        // Too few cases: no row
        val stand = KursScan.Stand("X", 0L, 0.0, 0.0, bilanz = r.mapKeys { it.key.name })
        assertNull(stand.patternRecordFor(Muster.HOCH20))
        assertNotNull(stand.copy(bilanz = mapOf("HOCH20" to KursScan.Bilanz(30, 1.0, 0.5))).patternRecordFor(Muster.HOCH20))
        // Series too short
        assertTrue(KursScan.lookBack(listOf(tage.take(70) to a.take(70))).isEmpty())
    }

    @Test
    fun selectionFilterAndFetches() {
        fun k(s: String, kurs: Double?, vol: Double?, wert: Double?) = KursScan.Kandidat(s, kurs, vol, wert)
        val markt = listOf(
            k("KLEIN", 20.0, 900_000.0, 1e9), k("GROSS", 50.0, 2_000_000.0, 9e9), k("BILLIG", 2.0, 5_000_000.0, 5e9),
            k("DUENN", 80.0, 10_000.0, 7e9), k("OHNE", null, null, 8e9), k("MEINS", 1.0, 1.0, 1.0),
        )
        assertEquals(listOf("MEINS", "ETF", "GROSS", "KLEIN"), KursScan.selectionOf(markt, listOf("MEINS", "ETF", "MEINS"), 5.0, 200_000.0))
        // Without limits all come through, the largest first
        assertEquals(listOf("GROSS", "OHNE", "DUENN", "BILLIG", "KLEIN", "MEINS"), KursScan.selectionOf(markt, emptyList(), 0.0, 0.0))
        assertEquals(listOf("GROSS", "OHNE"), KursScan.selectionOf(markt, emptyList(), 0.0, 0.0, hoechstens = 2))
        assertEquals(listOf("A", "GROSS"), KursScan.selectionOf(markt, listOf("A", "B"), 5.0, 200_000.0, hoechstens = 1, eigeneHoechstens = 1))
        // An unknown price only fails if a limit applies
        assertFalse(KursScan.isLiquid(k("X", null, 1e6, null), 5.0, 0.0))
        assertTrue(KursScan.isLiquid(k("X", null, null, null), 0.0, 0.0))
        // 20 securities per fetch, remembered series cost nothing
        assertEquals(20, KursScan.fetchCount(400))
        assertEquals(21, KursScan.fetchCount(401))
        assertEquals(25, KursScan.fetchCount(KursScan.HOECHSTENS + KursScan.EIGENE_HOECHSTENS))
        assertEquals(0, KursScan.fetchCount(400, gemerkt = 400))
        assertEquals(1, KursScan.fetchCount(400, gemerkt = 399))
        assertEquals(5.0, KursScan.MIN_KURS, 0.0)
        assertTrue(KursScan.MIN_KURS in KursScan.KURS_STUFEN && KursScan.MIN_VOLUMEN in KursScan.VOLUMEN_STUFEN)
    }

    @Test
    fun saveAndOrderTheResult() {
        val t = listOf(
            KursScan.Treffer("A", "Alpha", "RSI_UEBERVERKAUFT", 25.0), KursScan.Treffer("B", "Beta", "RSI_UEBERVERKAUFT", 12.0),
            KursScan.Treffer("C", "Gamma", "HOCH20", 0.5, kurs = 10.0, tag = 1.2), KursScan.Treffer("D", "Delta", "HOCH20", 2.5),
        )
        val jetzt = 100L * 86_400_000L
        val stand = KursScan.Stand("DAX", jetzt, 5.0, 200_000.0, geprueft = 40, ohneKurse = 1, treffer = t, bilanz = mapOf("HOCH20" to KursScan.Bilanz(44, 1.5, 0.9)))
        assertEquals(listOf("B", "A"), KursScan.sortiert(Muster.RSI_UEBERVERKAUFT, stand.forItem(Muster.RSI_UEBERVERKAUFT)).map { it.symbol })
        assertEquals(listOf("D", "C"), KursScan.sortiert(Muster.HOCH20, stand.forItem(Muster.HOCH20)).map { it.symbol })
        val alt = stand.copy(universum = "SMI", zeit = jetzt - 8 * 86_400_000L)
        val gelesen = KursScan.readFrom(KursScan.writeOut(mapOf("DAX" to stand, "SMI" to alt), jetzt))
        // Older than seven days is dropped
        assertEquals(setOf("DAX"), gelesen.keys)
        assertEquals(stand, gelesen["DAX"])
        assertTrue(KursScan.readFrom("kaputt").isEmpty())
    }

    @Test
    fun textsInBothLanguages() {
        assertEquals(KursmusterTexte.keyOf(true), KursmusterTexte.keyOf(false))
        for (k in KursmusterTexte.keyOf(true)) for (d in listOf(true, false)) {
            val t = KursmusterTexte.text(d, k, listOf("1", "2", "3"))
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains('{'))
            assertFalse(k, t.contains('–') || t.contains('—') || t.contains('…') || t.contains('?'))
        }
        for (m in Muster.entries) for (art in listOf("muster.", "regel.", "zahl.")) assertTrue(m.name, art + m.name in KursmusterTexte.keyOf(true))
        assertEquals("Lädt 40 von 400", KursmusterTexte.text(true, "laedt", listOf("40", "400")))
        assertEquals("Loading 40 of 400", KursmusterTexte.text(false, "laedt", listOf("40", "400")))
    }
}
