package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Versionsstaende.Stand
import app.tryfolio.i18n.Krisen0912Texte
import app.tryfolio.i18n.Versionen0912Texte
import app.tryfolio.market.VersionsSpeicher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

// Agent I (09.12.2026): version states (no. 31) and substitute via the sector in the crash test.
class Fassung0912AgentITest {

    private fun f(wert: Double) = String.format(java.util.Locale.GERMANY, "%.2f", wert)

    // ---------------------------------------------------------------- version states

    @Test fun einStandJeTagUndGrenze() {
        var l = emptyList<Stand>()
        l = Versionsstaende.aufnehmen(l, 100, 1.0)
        l = Versionsstaende.aufnehmen(l, 100, 2.0)
        assertEquals(1, l.size)
        assertEquals(2.0, l[0].wert, 0.0)
        l = Versionsstaende.aufnehmen(l, 100 + 401, 3.0)
        assertEquals(listOf(501L), l.map { it.tag })
        assertEquals(l, Versionsstaende.aufnehmen(l, 501, Double.NaN))
    }

    @Test fun rueckblickNimmtDenNaechstenZuDreissigTagen() {
        val l = listOf(Stand(100, 1.0), Stand(110, 1.5), Stand(128, 1.9), Stand(139, 2.0))
        val r = Versionsstaende.rueckblick(l, 140)
        // 140-110 = 30 days
        assertEquals(110L, r?.tag)
        // too recent and too old states do not count
        assertNull(Versionsstaende.rueckblick(listOf(Stand(139, 2.0), Stand(50, 1.0)), 140))
    }

    @Test fun rueckZeileNenntDenEchtenAbstandUndSchweigtBeiGleichemWert() {
        val l = listOf(Stand(113, 1.92))
        val r = Versionsstaende.rueckZeile(l, 140, 1.98, ::f)
        assertEquals(27L, r?.tage)
        assertEquals("1,92", r?.text)
        assertNull(Versionsstaende.rueckZeile(l, 140, 1.921, ::f))
        assertNull(Versionsstaende.rueckZeile(emptyList(), 140, 1.98, ::f))
    }

    @Test fun revisionZeigtDenVorherigenAbweichendenWert() {
        val l = listOf(Stand(10, 2.1), Stand(20, 2.1), Stand(30, 1.8))
        val r = Versionsstaende.revision(l, 31, ::f)
        assertEquals("2,10", r?.von)
        assertEquals("1,80", r?.auf)
        assertNull(Versionsstaende.revision(listOf(Stand(10, 2.1), Stand(20, 2.1)), 31, ::f))
        // Only a rounding difference: no revision
        assertNull(Versionsstaende.revision(listOf(Stand(10, 2.101), Stand(20, 2.102)), 31, ::f))
    }

    @Test fun makroSchluesselTraegtDenZeitraum() {
        assertTrue(Versionsstaende.makro("fred", "GDPC1", "2026-07") != Versionsstaende.makro("fred", "GDPC1", "2026-10"))
    }

    @Test fun kodierenUndDekodierenHinUndZurueck() {
        val m = mapOf("a:b" to listOf(Stand(1, 1.5), Stand(2, -3.25)), "x" to listOf(Stand(9, 0.0)))
        val z = Versionsstaende.dekodieren(Versionsstaende.kodieren(m))
        assertEquals(m.keys, z.keys)
        assertEquals(listOf(1L, 2L), z.getValue("a:b").map { it.tag })
        assertEquals(-3.25, z.getValue("a:b")[1].wert, 0.0)
        // broken lines are skipped
        assertEquals(1, Versionsstaende.dekodieren("kaputt\nk\t1:2.0,xx,3:\n").size)
    }

    @Test fun begrenzenWirftAlteSchluesselZuerstRaus() {
        val m = (0 until Versionsstaende.MAX_SCHLUESSEL + 50).associate { "k$it" to listOf(Stand(1000L + it, 1.0)) }
        val b = Versionsstaende.begrenzen(m, 1100)
        assertEquals(Versionsstaende.MAX_SCHLUESSEL, b.size)
        assertFalse("k0" in b)
        assertTrue("k${Versionsstaende.MAX_SCHLUESSEL + 49}" in b)
        // too old states drop out individually
        assertTrue(Versionsstaende.begrenzen(mapOf("alt" to listOf(Stand(1, 1.0))), 1000).isEmpty())
    }

    @Test fun speicherUeberlebtNeustartUndSchreibtNurBeiAenderung() {
        val dir = java.nio.file.Files.createTempDirectory("vs0912").toFile()
        try {
            val datei = File(dir, "versionen.bin")
            val s = VersionsSpeicher(datei)
            assertTrue(s.aufnehmen("pm:x", 500, 0.42))
            assertFalse(s.aufnehmen("pm:x", 500, 0.42))
            assertTrue(s.aufnehmen("pm:x", 520, 0.45))
            val neu = VersionsSpeicher(datei)
            assertEquals(listOf(500L, 520L), neu.staende("pm:x").map { it.tag })
            assertEquals(0.42, neu.staende("pm:x")[0].wert, 0.0)
            // without a file it stays in memory
            val mem = VersionsSpeicher(null)
            assertTrue(mem.aufnehmen("k", 1, 1.0))
            assertEquals(1, mem.staende("k").size)
        } finally { dir.deleteRecursively() }
    }

    @Test fun versionenTexteBeideSprachenGleich() {
        assertEquals(Versionen0912Texte.schluessel(true), Versionen0912Texte.schluessel(false))
        assertEquals("vor 1 Tag 5", Versionen0912Texte.text(true, "vor.eins", "5"))
        assertEquals("vor 27 Tagen 5", Versionen0912Texte.text(true, "vor.tage", "27", "5"))
        assertEquals("27 days ago 5", Versionen0912Texte.text(false, "vor.tage", "27", "5"))
        assertEquals("revidiert von 2,1 % auf 1,8 %", Versionen0912Texte.text(true, "revidiert", "2,1 %", "1,8 %"))
    }

    // ---------------------------------------------------------------- crisis substitute

    private fun ms(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).atTime(23, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    // Series with a fixed value at the start (a) and end (b) of the window, daily in between, from start to end
    private fun reihe(start: Long, ende: Long, von: Double, bis: Double): List<Candle> {
        val tag = 86_400_000L
        val n = ((ende - start) / tag).toInt()
        return (0..n).map { i -> val c = von + (bis - von) * i / n; Candle(start + i * tag, c, c, c, c) }
    }

    private val covid = PortfolioTools.CRASHES.first { it.key == "COVID" }
    private val dotcom = PortfolioTools.CRASHES.first { it.key == "DOTCOM" }

    @Test fun sektorZuordnung() {
        assertEquals("XLK", KrisenErsatz.sektorEtf("Technology"))
        assertEquals("XLF", KrisenErsatz.sektorEtf(" Financial Services "))
        assertEquals("XLY", KrisenErsatz.sektorEtf("Consumer Cyclical"))
        assertNull(KrisenErsatz.sektorEtf(""))
        assertNull(KrisenErsatz.sektorEtf(null))
        assertNull(KrisenErsatz.sektorEtf("Unbekannt"))
    }

    @Test fun eigenerKursGehtVorBrancheUndBeta() {
        val eigen = reihe(ms(2020, 1, 1), ms(2020, 6, 1), 100.0, 60.0)
        val etf = reihe(ms(1999, 1, 1), ms(2025, 1, 1), 100.0, 50.0)
        val b = KrisenErsatz.bewegung("AAA", covid, mapOf("AAA" to eigen, "XLK" to etf), emptyMap(), "XLK", -0.3, 1.0)
        assertEquals(KrisenErsatz.Art.EIGEN, b.art)
    }

    @Test fun nichtNotierterWertBekommtDenSektorEtf() {
        val spaet = reihe(ms(2021, 1, 1), ms(2025, 1, 1), 10.0, 20.0)
        val etf = reihe(ms(1999, 1, 1), ms(2025, 1, 1), 100.0, 200.0)
        val b = KrisenErsatz.bewegung("NEU", covid, mapOf("NEU" to spaet, "XLK" to etf), emptyMap(), "XLK", -0.3, 1.0)
        assertEquals(KrisenErsatz.Art.BRANCHE, b.art)
        assertEquals("XLK", b.ersatz)
        assertNotNull(PortfolioTools.windowReturn(etf, covid.from, covid.to))
        assertEquals(PortfolioTools.windowReturn(etf, covid.from, covid.to)!!, b.bewegung, 1e-12)
    }

    @Test fun ohneAbdeckungFaelltDieBrancheAufBetaZurueck() {
        // The sector ETF only starts in 2015: it does not cover the dot-com crisis
        val etf = reihe(ms(2015, 10, 8), ms(2025, 1, 1), 100.0, 200.0)
        val b = KrisenErsatz.bewegung("NEU", dotcom, mapOf("XLRE" to etf), emptyMap(), "XLRE", -0.5, 2.0)
        assertEquals(KrisenErsatz.Art.BETA, b.art)
        // Beta 2 on minus 50 percent: 0.5 to the power of 2 minus 1
        assertEquals(-0.75, b.bewegung, 1e-9)
        // likewise without assignment
        assertEquals(KrisenErsatz.Art.BETA, KrisenErsatz.bewegung("NEU", dotcom, emptyMap(), emptyMap(), null, -0.5, 1.0).art)
    }

    @Test fun ersatzEtfIstNieDerWertSelbst() {
        val etf = reihe(ms(2021, 1, 1), ms(2025, 1, 1), 10.0, 20.0)
        val b = KrisenErsatz.bewegung("XLK", covid, mapOf("XLK" to etf), emptyMap(), "XLK", -0.3, 1.0)
        assertEquals(KrisenErsatz.Art.BETA, b.art)
    }

    @Test fun hatLueckeErkenntLueckenInEinerKrise() {
        val voll = reihe(ms(1999, 1, 1), ms(2026, 1, 1), 1.0, 2.0)
        assertFalse(KrisenErsatz.hatLuecke("A", mapOf("A" to voll), emptyMap()))
        assertTrue(KrisenErsatz.hatLuecke("B", mapOf("B" to reihe(ms(2021, 1, 1), ms(2026, 1, 1), 1.0, 2.0)), emptyMap()))
        // The early series covers the old crises, the daily series the new ones
        assertFalse(KrisenErsatz.hatLuecke("C", mapOf("C" to reihe(ms(2016, 1, 1), ms(2026, 1, 1), 1.0, 2.0)), mapOf("C" to reihe(ms(1999, 1, 1), ms(2017, 1, 1), 1.0, 2.0))))
    }

    @Test fun krisenTexteBeideSprachenGleich() {
        assertEquals(Krisen0912Texte.schluessel(true), Krisen0912Texte.schluessel(false))
        val t = Krisen0912Texte.text(true, "est.kopf", "3", "10")
        assertEquals("3 von 10 Werten gab es damals noch nicht.", t)
    }

    @Test fun ensembleDerSektorEtfsHatKeineDoppelten() {
        assertEquals(11, KrisenErsatz.ETFS.size)
    }
}
