package app.tryfolio.engine

import app.tryfolio.i18n.EtfVola084Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp
import kotlin.math.sqrt

class Fassung084EtfVolaTest {

    @Test
    fun etfOverlapBerechnetGewichteteUeberschneidungUndSortierung() {
        val etfA = listOf(
            EtfOverlap084.Position("Apple Inc.", 0.07, isin = "US0378331005", symbol = "AAPL"),
            EtfOverlap084.Position("Microsoft Corp.", 0.06, isin = "US5949181045", symbol = "MSFT"),
            EtfOverlap084.Position("Nvidia Corp.", 0.05, isin = "US67066G1040", symbol = "NVDA"),
            EtfOverlap084.Position("Exxon Mobil", 0.02, isin = "US30231G1022", symbol = "XOM"),
        )
        val etfB = listOf(
            EtfOverlap084.Position("Apple", 0.11, isin = "US0378331005", symbol = "AAPL"),
            EtfOverlap084.Position("Microsoft", 0.08, isin = "US5949181045", symbol = "MSFT"),
            EtfOverlap084.Position("Meta Platforms", 0.04, isin = "US30303M1027", symbol = "META"),
        )

        val erg = EtfOverlap084.vergleichen(etfA, etfB)
        // min(0.07, 0.11) + min(0.06, 0.08) = 0.07 + 0.06 = 0.13
        assertEquals(0.13, erg.gewichteteUeberlappung, 1e-9)
        assertEquals(2, erg.gemeinsamAnzahl)
        assertEquals(4, erg.gesamtA)
        assertEquals(3, erg.gesamtB)
        assertEquals(0.5, erg.anteilInA, 1e-9)
        assertEquals(2.0 / 3.0, erg.anteilInB, 1e-9)
        assertEquals(listOf("Apple", "Microsoft"), erg.gemeinsam.map { it.name })
        assertEquals(0.07, erg.gemeinsam[0].ueberlappung, 1e-9)
        assertEquals(0.06, erg.gemeinsam[1].ueberlappung, 1e-9)
    }

    @Test
    fun etfOverlapOrdnetUeberCusipSymbolUndNamenZu() {
        val etfA = listOf(
            // only CUSIP of Apple (037833100 -> US0378331005)
            EtfOverlap084.Position("Apple Inc.", 0.08, cusip = "037833100"),
            // symbol with exchange suffix
            EtfOverlap084.Position("SAP SE", 0.04, symbol = "SAP.DE"),
            // only name with legal form
            EtfOverlap084.Position("Eli Lilly and Co", 0.03),
        )
        val etfB = listOf(
            EtfOverlap084.Position("Apple", 0.05, isin = "US0378331005"),
            EtfOverlap084.Position("SAP", 0.06, symbol = "SAP"),
            EtfOverlap084.Position("Eli Lilly & Co.", 0.02),
        )

        val erg = EtfOverlap084.vergleichen(etfA, etfB)
        assertEquals(3, erg.gemeinsamAnzahl)
        assertEquals(0.05 + 0.04 + 0.02, erg.gewichteteUeberlappung, 1e-9)
    }

    @Test
    fun etfOverlapVerarbeitetNportErgebnis() {
        val a = NportBestand.Ergebnis(
            fonds = "Fund A",
            serie = "S1",
            stand = "2026-09-30",
            positionen = listOf(
                NportBestand.Position("Apple Inc.", "Common", "US0378331005", "037833100", 7.5, "EC", 750.0),
                NportBestand.Position("Cash", "Cash", "", "", 1.0, "STIV", 100.0),
            ),
        )
        val b = NportBestand.Ergebnis(
            fonds = "Fund B",
            serie = "S2",
            stand = "2026-09-30",
            positionen = listOf(
                NportBestand.Position("Apple Inc.", "Common", "US0378331005", "037833100", 4.0, "EC", 400.0),
                NportBestand.Position("Nvidia Corp.", "Common", "US67066G1040", "67066G104", 6.0, "EC", 600.0),
            ),
        )

        val erg = EtfOverlap084.vergleichenNport(a, b)
        assertEquals(1, erg.gemeinsamAnzahl)
        assertEquals(0.04, erg.gewichteteUeberlappung, 1e-9)
        assertEquals(1.0, erg.anteilInA, 1e-9)
        assertEquals(0.5, erg.anteilInB, 1e-9)
    }

    @Test
    fun etfOverlapOhneGemeinsamkeitenGibtNullZurueck() {
        val a = EtfOverlap084.ausBestand(
            Durchschau.Bestand(listOf(Durchschau.Position("AAPL", "Apple", 0.10)), emptyList(), 1.0, 0.0, 0.0),
        )
        val b = EtfOverlap084.ausBestand(
            Durchschau.Bestand(listOf(Durchschau.Position("MSFT", "Microsoft", 0.10)), emptyList(), 1.0, 0.0, 0.0),
        )
        val erg = EtfOverlap084.vergleichen(a, b)
        assertEquals(0.0, erg.gewichteteUeberlappung, 1e-9)
        assertEquals(0, erg.gemeinsamAnzahl)
        assertTrue(erg.gemeinsam.isEmpty())
    }

    @Test
    fun volaKegelBerechnetAlleSechsFensterUndBaender() {
        // 260 trading days with changing daily volatility (first half calm, second half more agitated)
        val closes = ArrayList<Double>(260)
        var kurs = 100.0
        closes.add(kurs)
        for (i in 1 until 260) {
            val schritt = if (i < 130) 0.006 else 0.018
            val ret = if (i % 2 == 0) schritt else -schritt
            kurs *= exp(ret)
            closes.add(kurs)
        }

        val kegel = VolaKegel084.berechnen(
            dailyCloses = closes,
            atmIv30 = 0.22,
            ivStruktur = listOf(14 to 0.20, 30 to 0.22, 90 to 0.24, 180 to 0.25),
        )
        assertNotNull(kegel)
        val k = kegel!!
        assertEquals(VolaKegel084.FENSTER, k.baender.map { it.fenster })
        assertEquals(260, k.tageBasis)

        for (b in k.baender) {
            assertTrue("min <= p25 fuer ${b.fenster}", b.min <= b.p25 + 1e-12)
            assertTrue("p25 <= median fuer ${b.fenster}", b.p25 <= b.median + 1e-12)
            assertTrue("median <= p75 fuer ${b.fenster}", b.median <= b.p75 + 1e-12)
            assertTrue("p75 <= max fuer ${b.fenster}", b.p75 <= b.max + 1e-12)
            assertTrue("aktuell in [min, max] fuer ${b.fenster}", b.aktuell in (b.min - 1e-12)..(b.max + 1e-12))
            assertNotNull("IV interpoliert fuer ${b.fenster}", b.iv)
        }

        // in the second half +0.018 and -0.018 alternate:
        // for w=10 the sample standard deviation is sqrt(10/9) * 0.018 * sqrt(252)
        val erwartet10 = sqrt(10.0 / 9.0) * 0.018 * sqrt(252.0)
        assertEquals(erwartet10, k.baender.first { it.fenster == 10 }.aktuell, 1e-6)
    }

    @Test
    fun volaKegelZuWenigeDatenGibtNullUndEinstufungStimmt() {
        assertNull(VolaKegel084.berechnen(List(15) { 100.0 + it }))

        // 45 closing prices are enough for 10, 20 and 30 trading days
        val kurz = ArrayList<Double>(45)
        var p = 100.0
        kurz.add(p)
        for (i in 1 until 45) {
            p *= exp(if (i % 2 == 0) 0.01 else -0.01)
            kurz.add(p)
        }
        val kHoch = VolaKegel084.berechnen(kurz, atmIv30 = 0.60)
        assertNotNull(kHoch)
        assertEquals(listOf(10, 20, 30), kHoch!!.baender.map { it.fenster })
        assertEquals(VolaKegel084.Lage.HOCH, kHoch.einstufung)

        val kNiedrig = VolaKegel084.berechnen(kurz, atmIv30 = 0.05)
        assertEquals(VolaKegel084.Lage.NIEDRIG, kNiedrig!!.einstufung)
    }

    @Test
    fun texteSindVollstaendigUndOhneVerboteneZeichen() {
        val de = EtfVola084Texte.schluessel(true)
        val en = EtfVola084Texte.schluessel(false)
        assertEquals(de, en)
        for (key in de) {
            for (deutsch in listOf(true, false)) {
                val txt = EtfVola084Texte.text(deutsch, key, listOf("A", "B", "C", "D"))
                assertTrue("Leerer Text fuer $key", txt.isNotBlank())
                assertFalse("Gedankenstrich in $key: $txt", txt.contains('—') || txt.contains('–'))
                assertFalse("Semikolon in $key: $txt", txt.contains(';'))
                assertFalse("(i)-Symbol in $key: $txt", txt.contains("(i)"))
            }
        }
    }
}
