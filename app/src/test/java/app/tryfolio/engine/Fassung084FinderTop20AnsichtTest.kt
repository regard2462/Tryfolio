package app.tryfolio.engine

import app.tryfolio.engine.FinderTop20.Datei
import app.tryfolio.engine.FinderTop20.Ende
import app.tryfolio.engine.FinderTop20.Kopf
import app.tryfolio.engine.FinderTop20.Stichtag
import app.tryfolio.i18n.FinderTop20Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Version 0.84: calculation and texts behind the tab Rueckblick Top 20 (FinderTop20Ansicht and FinderTop20Texte).
class Fassung084FinderTop20AnsichtTest {

    private fun dayOf(d: String) = LocalDate.parse(d).toEpochDay()

    private fun referenceDay(t: String, kauf: String, k: List<String> = listOf("AAA", "BBB")) = Stichtag(
        t = t, kauf = kauf, ph = "C", soll = 500, gem = 450, bew = 440, ana = 95, dat = listOf(90, 80, 95, 100),
        k = k, p = k.map { 700 }, b = k.flatMap { listOf(70, 80, 50, 65) },
        ik = listOf(100.0, 50.0), ks = 1000.0, km = 100.0, qp = listOf(1100, 1250), qs = listOf(1050, 1200),
    )

    private fun fileOf(st: List<Stichtag>): Datei = Datei(
        Kopf(
            stand = "2026-11-24", bis = "2026-11-23", mitgliederStand = "2026-08-18",
            gewichte = mapOf("BEWERTUNG" to 25.0), bereiche = listOf("BEWERTUNG"),
            vergleich = mapOf("spx" to "^SP500TR", "msci" to "URTH"),
            vergleichEnde = mapOf("spx" to Ende(1200.0, 600.0, "2026-11-23"), "msci" to Ende(110.0, 110.0, "2026-11-23")),
            kostenKauf = 10.0, phasen = mapOf("B" to 0.7, "C" to 0.85),
            werte = mapOf("AAA" to Ende(150.0, 120.0, "2026-11-23"), "BBB" to Ende(50.0, 40.0, "2026-11-23")),
        ),
        st,
    )

    @Test
    fun todayOnlyLiveWhenSpxPriceExists() {
        val s = referenceDay("2020-01-31", "2020-02-03")
        val d = fileOf(listOf(s))
        // without SPX price everything stays at the status of the file, even if individual prices are there
        val ohneSpx = FinderTop20Ansicht.heute(d, mapOf("AAA" to 240.0))
        assertEquals(1.25 * 0.999, ohneSpx[s.t]!!.depot!!, 1e-9)
        assertEquals(1.2, ohneSpx[s.t]!!.spx!!, 1e-9)
        // with SPX price the portfolio and indices keep running
        val mitSpx = FinderTop20Ansicht.heute(d, mapOf("AAA" to 132.0, "BBB" to 40.0, "^SP500TR" to 660.0))
        assertEquals(((1.5 * 1.1) + 1.0) / 2.0 * 0.999, mitSpx[s.t]!!.depot!!, 1e-9)
        assertEquals(1.2 * 1.1, mitSpx[s.t]!!.spx!!, 1e-9)
    }

    @Test
    fun gridAndCoreAndColorScale() {
        val alt = referenceDay("2018-01-31", "2018-02-01")
        val jung = referenceDay("2026-09-30", "2026-10-01")
        val d = fileOf(listOf(alt, jung))
        val r = FinderTop20Ansicht.returnGrid(d.stichtage)
        assertEquals((2018..2026).toList(), r.jahre)
        assertEquals(alt, r.cellOf(2018, 1))
        assertNull(r.cellOf(2019, 6))

        val heute = FinderTop20Ansicht.heute(d, emptyMap())
        val kern = FinderTop20Ansicht.coreOf(d.stichtage, heute, d.kopf.bis)
        assertEquals(2, kern.anzahl)
        assertEquals(2, kern.schlagen)
        // jung is below one year of holding period and does not count for per year
        assertEquals(1, kern.anzahlProJahr)
        assertNotNull(kern.mittelProJahr)
        assertNull(FinderTop20Ansicht.differencePerYear(jung, heute[jung.t]!!, d.kopf.bis))

        assertEquals(0.0, FinderTop20Ansicht.colorStepSincePurchase(null), 1e-9)
        assertEquals(0.0, FinderTop20Ansicht.colorStepPerYear(Double.NaN), 1e-9)
        assertEquals(1.0, FinderTop20Ansicht.colorStepSincePurchase(5.0), 1e-9)
        assertEquals(-1.0, FinderTop20Ansicht.colorStepPerYear(-0.2), 1e-9)
        assertTrue(FinderTop20Ansicht.colorStepSincePurchase(0.5) > 0.0)
    }

    @Test
    fun lineAndValueRows() {
        val s = referenceDay("2026-05-31", "2026-06-01")
        val bis = "2026-11-23"
        val spaeter = FinderTop20Ansicht.ms(dayOf("2026-11-24"))
        val l = FinderTop20Ansicht.lineFor(s, bis, s.qp, 1.3, spaeter)
        assertEquals(100.0, l.first().second, 1e-9)
        assertEquals(130.0, l.last().second, 1e-9)

        val werte = mapOf("AAA" to Ende(150.0, 120.0, bis), "BBB" to Ende(50.0, 40.0, "2024-01-01"))
        val zeilen = FinderTop20Ansicht.holdingRows(s, werte, bis, mapOf("AAA" to 120.0, "BBB" to 999.0), 1.2)
        assertEquals(2, zeilen.size)
        // AAA 1.5 and BBB delisted 1.0 -> weights 0.6 and 0.4
        assertEquals(0.6, zeilen[0].gewicht!!, 1e-9)
        assertEquals(0.4, zeilen[1].gewicht!!, 1e-9)
        assertEquals(0.5, zeilen[0].rendite!!, 1e-9)
        assertEquals(0.3, zeilen[0].differenz!!, 1e-9)
    }

    @Test
    fun currencyAndNormalization() {
        assertNull(FinderTop20Ansicht.usdPairFor("USD"))
        assertEquals("GBPUSD=X", FinderTop20Ansicht.usdPairFor("GBp"))
        assertEquals("GBPUSD=X", FinderTop20Ansicht.usdPairFor("GBX"))
        assertEquals("EURUSD=X", FinderTop20Ansicht.usdPairFor("eur"))

        val t0 = FinderTop20Ansicht.ms(dayOf("2020-02-03"))
        val t1 = FinderTop20Ansicht.ms(dayOf("2020-02-10"))
        val usd = FinderTop20Ansicht.toUsdSeries(listOf(t0 to 10.0, t1 to 20.0), listOf(t0 to 1.1, t1 to 1.2))
        assertEquals(11.0, usd[0].second, 1e-9)
        assertEquals(24.0, usd[1].second, 1e-9)

        val norm = FinderTop20Ansicht.normalizeSeries(usd, dayOf("2020-02-03"))
        assertNotNull(norm)
        assertEquals(100.0, norm!!.first().second, 1e-9)
        assertEquals(24.0 / 11.0 - 1.0, FinderTop20Ansicht.finalReturn(norm)!!, 1e-9)
        // series starts too late
        assertNull(FinderTop20Ansicht.normalizeSeries(usd, dayOf("2019-01-01")))
    }

    @Test
    fun germanAndEnglishTextsComplete() {
        val de = FinderTop20Texte.keyOf(true)
        val en = FinderTop20Texte.keyOf(false)
        assertEquals(de, en)
        assertTrue(de.contains("mehr"))
        assertTrue(de.contains("hinweis"))
        de.forEach { k ->
            assertTrue("DE leer: $k", FinderTop20Texte.text(true, k).isNotBlank())
            assertTrue("EN leer: $k", FinderTop20Texte.text(false, k).isNotBlank())
        }
        assertTrue(FinderTop20Texte.text(true, "hinweis").contains("Keine Anlageberatung"))
        assertTrue(FinderTop20Texte.text(false, "hinweis").contains("Not investment advice"))
        assertEquals("Top 20 vom 01.02.2020", FinderTop20Texte.text(true, "blattTitel", listOf("01.02.2020")))
    }
}
