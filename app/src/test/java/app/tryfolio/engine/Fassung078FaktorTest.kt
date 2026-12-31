package app.tryfolio.engine

import app.tryfolio.engine.Faktorzerlegung.Faktor
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.i18n.FaktorTexte
import app.tryfolio.ui.PortfolioTool
import app.tryfolio.ui.WERKZEUG_GRUPPEN
import app.tryfolio.ui.toolShapes
import app.tryfolio.market.FaktorAbruf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.sqrt
import kotlin.random.Random

// Version 0.78: factor decomposition of the portfolio. Reading the factor files, monthly returns, regression with standard errors,
// decomposition over the whole period and rolling.
class Fassung078FaktorTest {

    private fun m(j: Int, mo: Int) = Faktorzerlegung.monthOf(j, mo)
    private fun t(d: String) = LocalDate.parse(d).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    // Structure like the monthly files: preamble, header row with a leading comma, months in percent, then the annual table
    private val fuenf = """
        Diese Datei wurde zu Testzwecken erzeugt.
        Der Zins steht in der letzten Spalte, alle Werte in Prozent.

        ,Mkt-RF,SMB,HML,RMW,CMA,RF
        202001,    1.50,   -0.40,    0.80,    0.20,   -0.10,    0.12
        202002,   -2.25,    0.60,   -1.00,    0.35,    0.05,    0.11
        202003,   -99.99,   0.10,    0.20,   -0.30,    0.15,    0.10

         Annual Factors: January-December
        ,Mkt-RF,SMB,HML,RMW,CMA,RF
          2020,   12.00,    3.00,   -4.00,    1.00,    0.50,    1.30
    """.trimIndent()

    private val mom = """
        Momentum, gebildet aus sechs Portfolios nach Groesse und frueherer Rendite.

        ,Mom
        202001,   0.90
        202002,  -1.10

        Annual Factors:
        January-December
        ,Mom
          2020,   5.00
    """.trimIndent()

    @Test
    fun parsesFrenchFiles() {
        val f = Faktorzerlegung.parseFrenchData(fuenf)
        assertEquals(setOf("Mkt-RF", "SMB", "HML", "RMW", "CMA", "RF"), f.keys)
        assertEquals(0.015, f.getValue("Mkt-RF").getValue(m(2020, 1)), 1e-12)
        assertEquals(-0.0225, f.getValue("Mkt-RF").getValue(m(2020, 2)), 1e-12)
        // Missing value is dropped, the annual table does not count
        assertFalse(m(2020, 3) in f.getValue("Mkt-RF"))
        assertEquals(3, f.getValue("SMB").size)
        assertEquals(0.0011, f.getValue("RF").getValue(m(2020, 2)), 1e-12)
        val d = Faktorzerlegung.factorsFromFrench(fuenf, mom)!!
        assertEquals(0.0035, d.faktoren.getValue(Faktor.QUALITAET).getValue(m(2020, 2)), 1e-12)
        assertEquals(-0.011, d.faktoren.getValue(Faktor.MOMENTUM).getValue(m(2020, 2)), 1e-12)
        assertEquals(m(2020, 2), d.bis)
        assertNull(Faktorzerlegung.factorsFromFrench(fuenf, "ohne Tabelle"))
        assertNull(Faktorzerlegung.factorsFromFrench("", mom))
    }

    @Test
    fun parsesGlobalFiles() {
        val themen = """
            location,name,freq,weighting,n_countries,date,ret
            world,size,monthly,vw_cap,40,2020-01-31,0.004
            world,value,monthly,vw_cap,40,2020-01-31,-0.012
            world,quality,monthly,vw_cap,40,2020-01-31,0.003
            world,momentum,monthly,vw_cap,40,2020-01-31,0.02
            world,low_risk,monthly,vw_cap,40,2020-01-31,0.01
            world,size,monthly,vw_cap,40,2020-02-29,kaputt
        """.trimIndent()
        val markt = """
            location,name,freq,weighting,direction,n_countries,date,ret
            world,mkt,monthly,vw_cap,na,80,2020-02-29,-0.08
            world,mkt,monthly,vw_cap,na,80,2020-01-31,-0.01
        """.trimIndent()
        val t = Faktorzerlegung.parseJkpData(themen)
        assertEquals(0.004, t.getValue("size").getValue(m(2020, 1)), 1e-12)
        assertEquals(1, t.getValue("size").size)
        val d = Faktorzerlegung.factorsFromJkp(markt, themen, mapOf(m(2020, 1) to 0.001))!!
        assertEquals(-0.08, d.faktoren.getValue(Faktor.MARKT).getValue(m(2020, 2)), 1e-12)
        assertEquals(-0.012, d.faktoren.getValue(Faktor.WERT).getValue(m(2020, 1)), 1e-12)
        // The common state ends at the shortest factor
        assertEquals(m(2020, 1), d.bis)
        assertNull(Faktorzerlegung.factorsFromJkp(markt, themen, emptyMap()))
        assertNull(Faktorzerlegung.factorsFromJkp("location,name,date,ret", themen, mapOf(1 to 0.0)))
        assertTrue(Faktorzerlegung.parseJkpData("a,b,c\n1,2,3").isEmpty())
    }

    @Test
    fun urlAndArchive() {
        assertEquals(
            "https://jkpfactors-data.s3.amazonaws.com/public/%5Bworld%5D_%5Bmkt%5D_%5Bmonthly%5D_%5Bvw_cap%5D.zip",
            FaktorAbruf.jkpUrl(FaktorAbruf.WELT, "mkt"),
        )
        val aus = ByteArrayOutputStream()
        ZipOutputStream(aus).use { z ->
            z.putNextEntry(ZipEntry("liesmich.txt")); z.write("nichts".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("daten.CSV")); z.write(mom.toByteArray()); z.closeEntry()
        }
        assertEquals(mom, FaktorAbruf.csvFromZip(aus.toByteArray()))
        assertNull(FaktorAbruf.csvFromZip("kein Archiv".toByteArray()))
    }

    @Test
    fun monthlyReturnsWithExchangeRate() {
        val kurse = listOf(
            t("2024-01-30") to 100.0, t("2024-01-31") to 100.0, t("2024-02-15") to 104.0, t("2024-02-29") to 110.0,
            t("2024-03-28") to 99.0, t("2024-04-10") to 120.0,
        )
        val r = Faktorzerlegung.monthlyReturns(kurse, null, t("2024-04-11"))
        // April is still running and does not count
        assertEquals(setOf(m(2024, 2), m(2024, 3)), r.keys)
        assertEquals(0.10, r.getValue(m(2024, 2)), 1e-12)
        assertEquals(-0.10, r.getValue(m(2024, 3)), 1e-12)
        // Exchange rate rises by 5 % in February
        val fx = listOf(t("2024-01-31") to 1.00, t("2024-02-29") to 1.05, t("2024-03-28") to 1.05)
        val u = Faktorzerlegung.monthlyReturns(kurse, fx, t("2024-04-11"))
        assertEquals(1.10 * 1.05 - 1, u.getValue(m(2024, 2)), 1e-12)
        assertEquals(-0.10, u.getValue(m(2024, 3)), 1e-12)
        // Without an exchange rate up to the day the price does not count
        val spaet = Faktorzerlegung.monthlyReturns(kurse, listOf(t("2024-02-29") to 1.0, t("2024-03-28") to 1.0), t("2024-04-11"))
        assertEquals(setOf(m(2024, 3)), spaet.keys)
        // Gap of one month: no return across the gap
        val luecke = Faktorzerlegung.monthlyReturns(listOf(t("2024-01-31") to 1.0, t("2024-03-28") to 2.0, t("2024-04-30") to 3.0))
        assertEquals(setOf(m(2024, 4)), luecke.keys)
    }

    @Test
    fun portfolioFromHoldings() {
        val a = Faktorzerlegung.Bestand(60.0, mapOf(1 to 0.10, 2 to 0.00, 3 to 0.05))
        val b = Faktorzerlegung.Bestand(30.0, mapOf(2 to 0.03, 3 to -0.01))
        val c = Faktorzerlegung.Bestand(10.0, emptyMap())
        val d = Faktorzerlegung.portfolioMonths(listOf(a, b, c))
        // Month 1: only 60 % covered, dropped
        assertEquals(setOf(2, 3), d.keys)
        assertEquals(0.01, d.getValue(2).first, 1e-12)
        assertEquals(0.9, d.getValue(2).second, 1e-12)
        assertEquals((60 * 0.05 - 30 * 0.01) / 90, d.getValue(3).first, 1e-12)
        assertTrue(Faktorzerlegung.portfolioMonths(emptyList()).isEmpty())
    }

    @Test
    fun regressionMatchesKnownValues() {
        // Without noise: coefficients exact, R2 equals 1
        val r = Random(40)
        val x1 = DoubleArray(30) { r.nextDouble(-0.1, 0.1) }
        val x2 = DoubleArray(30) { r.nextDouble(-0.05, 0.05) }
        val y = DoubleArray(30) { 0.002 + 1.1 * x1[it] - 0.3 * x2[it] }
        val g = Faktorzerlegung.regression(y, listOf(x1, x2))!!
        assertEquals(0.002, g.koeffizienten[0], 1e-10)
        assertEquals(1.1, g.koeffizienten[1], 1e-10)
        assertEquals(-0.3, g.koeffizienten[2], 1e-10)
        assertEquals(1.0, g.r2, 1e-10)
        assertEquals(27, g.freiheitsgrade)
        // One variable: slope, standard error and R2 by the textbook formula
        val x = doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0)
        val z = doubleArrayOf(2.1, 3.9, 6.2, 7.8, 10.1, 11.9)
        val e = Faktorzerlegung.regression(z, listOf(x))!!
        val mx = x.average()
        val mz = z.average()
        val sxx = x.sumOf { (it - mx) * (it - mx) }
        val b = x.indices.sumOf { (x[it] - mx) * (z[it] - mz) } / sxx
        val a = mz - b * mx
        val rest = x.indices.sumOf { val f = z[it] - a - b * x[it]; f * f }
        assertEquals(b, e.koeffizienten[1], 1e-10)
        assertEquals(a, e.koeffizienten[0], 1e-10)
        assertEquals(sqrt(rest / 4 / sxx), e.fehler[1], 1e-10)
        assertEquals(sqrt(rest / 4 * (1.0 / 6 + mx * mx / sxx)), e.fehler[0], 1e-10)
        assertEquals(1 - rest / z.sumOf { (it - mz) * (it - mz) }, e.r2, 1e-10)
        // Dependent columns, too few observations, no variance
        assertNull(Faktorzerlegung.regression(z, listOf(x, DoubleArray(6) { 2 * x[it] })))
        assertNull(Faktorzerlegung.regression(doubleArrayOf(1.0, 2.0), listOf(doubleArrayOf(1.0, 2.0))))
        assertNull(Faktorzerlegung.regression(DoubleArray(6) { 1.0 }, listOf(x)))
    }

    @Test
    fun tStatisticValues() {
        assertEquals(2.571, Faktorzerlegung.tValue95(5), 0.01)
        assertEquals(2.179, Faktorzerlegung.tValue95(12), 0.005)
        assertEquals(2.000, Faktorzerlegung.tValue95(60), 0.002)
        assertEquals(1.960, Faktorzerlegung.tValue95(100_000), 0.001)
    }

    // Artificial factors and a portfolio with known loadings and noise
    private fun syntheticFactorData(monate: Int, alpha: Double, rauschen: Double, seed: Int = 7): Pair<Map<Int, Double>, Faktorzerlegung.Faktordaten> {
        val r = Random(seed)
        fun normal() = (1..12).sumOf { r.nextDouble() } - 6.0
        val start = m(2015, 1)
        val soll = mapOf(Faktor.MARKT to 1.2, Faktor.GROESSE to 0.4, Faktor.WERT to -0.5, Faktor.QUALITAET to 0.0, Faktor.MOMENTUM to 0.3)
        val faktoren = Faktor.entries.associateWith { f -> (0 until monate).associate { start + it to normal() * (if (f == Faktor.MARKT) 0.045 else 0.025) + 0.003 } }
        val zins = (0 until monate).associate { start + it to 0.002 }
        val depot = (0 until monate).associate { i ->
            val k = start + i
            k to zins.getValue(k) + alpha + Faktor.entries.sumOf { soll.getValue(it) * faktoren.getValue(it).getValue(k) } + normal() * rauschen
        }
        return depot to Faktorzerlegung.Faktordaten(faktoren, zins)
    }

    @Test
    fun decompositionFindsLoadings() {
        val (depot, daten) = syntheticFactorData(120, 0.001, 0.004)
        val e = Faktorzerlegung.splitApart(depot, daten)!!
        assertEquals(120, e.monate)
        assertEquals(m(2015, 1), e.von)
        assertEquals(m(2024, 12), e.bis)
        val soll = mapOf(Faktor.MARKT to 1.2, Faktor.GROESSE to 0.4, Faktor.WERT to -0.5, Faktor.QUALITAET to 0.0, Faktor.MOMENTUM to 0.3)
        for (l in e.ladungen) {
            val s = soll.getValue(l.faktor)
            assertTrue("${l.faktor}: $l", s > l.von - 0.03 && s < l.bis + 0.03)
            assertEquals(s, l.wert, 0.06)
            assertTrue(l.fehler > 0 && l.von < l.wert && l.wert < l.bis)
        }
        assertTrue(e.factorLoading(Faktor.MARKT)!!.belegt)
        assertTrue(e.factorLoading(Faktor.WERT)!!.belegt)
        assertEquals(0.0, e.factorLoading(Faktor.QUALITAET)!!.wert, 0.06)
        assertTrue(e.r2 > 0.95)
        // Alpha 1.2 % a year, the range encloses the estimate
        assertEquals(0.012, e.alphaJahr, 0.02)
        assertTrue(e.alphaVon < e.alphaJahr && e.alphaJahr < e.alphaBis)
        // Interest, contributions and residual add up to the mean portfolio return
        assertEquals(e.renditeJahr, e.zinsJahr + e.ladungen.sumOf { it.beitragJahr } + e.alphaJahr, 1e-10)
        assertEquals(0.024, e.zinsJahr, 1e-12)
        // Only the last 36 months
        val kurz = Faktorzerlegung.splitApart(depot, daten, 36)!!
        assertEquals(36, kurz.monate)
        assertEquals(m(2022, 1), kurz.von)
        assertTrue(kurz.factorLoading(Faktor.MARKT)!!.fehler > e.factorLoading(Faktor.MARKT)!!.fehler)
    }

    @Test
    fun tooFewMonthsAndMissingFactors() {
        val (depot, daten) = syntheticFactorData(17, 0.0, 0.004)
        assertNull(Faktorzerlegung.splitApart(depot, daten))
        val (lang, d2) = syntheticFactorData(40, 0.0, 0.004)
        assertNotNull(Faktorzerlegung.splitApart(lang, d2))
        // Months without interest or without a factor do not count
        val ohne = Faktorzerlegung.Faktordaten(d2.faktoren, d2.zins.filterKeys { it < m(2015, 1) + 10 })
        assertEquals(10, Faktorzerlegung.commonMonths(lang, ohne).size)
        assertNull(Faktorzerlegung.splitApart(lang, ohne))
        val luecke = Faktorzerlegung.Faktordaten(d2.faktoren + (Faktor.WERT to emptyMap()), d2.zins)
        assertFalse(luecke.isFactorDataComplete())
        assertTrue(Faktorzerlegung.commonMonths(lang, luecke).isEmpty())
    }

    @Test
    fun rollingLoads() {
        val (depot, daten) = syntheticFactorData(60, 0.0, 0.004)
        val r = Faktorzerlegung.rollingLoadings(depot, daten)
        assertEquals(60 - Faktorzerlegung.FENSTER + 1, r.size)
        assertEquals(m(2015, 1) + Faktorzerlegung.FENSTER - 1, r.first().first)
        assertEquals(m(2019, 12), r.last().first)
        assertTrue(r.all { it.second.monate == Faktorzerlegung.FENSTER })
        assertTrue(r.all { kotlin.math.abs(it.second.factorLoading(Faktor.MARKT)!!.wert - 1.2) < 0.25 })
        // Below 36 months no history
        val (kurz, d2) = syntheticFactorData(30, 0.0, 0.004)
        assertTrue(Faktorzerlegung.rollingLoadings(kurz, d2).isEmpty())
    }

    @Test
    fun monthKeys() {
        assertEquals(2024, Faktorzerlegung.yearOfMonthIndex(m(2024, 12)))
        assertEquals(12, Faktorzerlegung.monthOfMonthIndex(m(2024, 12)))
        assertEquals(1, Faktorzerlegung.monthOfMonthIndex(m(2025, 1)))
        assertEquals(m(2024, 2), Faktorzerlegung.monthOf(t("2024-02-29")))
    }

    @Test
    fun factorToolIsListed() {
        val name = PortfolioTool.FAKTOREN.name
        assertEquals(1, WERKZEUG_GRUPPEN.count { g -> g.second.any { name in it.werkzeuge } })
        assertTrue(toolShapes(name).isNotEmpty())
        assertEquals("Faktoren", De.ptTitle(name))
        assertEquals("Factors", En.ptTitle(name))
        for (s in listOf(De, En)) {
            assertTrue(s.ptSubtitle(name).isNotBlank())
            assertFalse(s.ptSubtitle(name).contains('?'))
        }
    }

    @Test
    fun textsInBothLanguages() {
        assertEquals(FaktorTexte.keyOf(true), FaktorTexte.keyOf(false))
        for (k in FaktorTexte.keyOf(true)) for (d in listOf(true, false)) {
            val text = FaktorTexte.text(d, k, listOf("1", "2", "3"))
            assertTrue(k, text.isNotBlank())
            assertFalse(k, text.contains("{"))
            listOf("—", "–", "…", "bullisch", "bärisch").forEach { assertFalse("$k: $it", text.contains(it)) }
        }
        for (f in Faktor.entries) {
            assertTrue("f.${f.name}" in FaktorTexte.keyOf(true))
            assertTrue("f.${f.name}.links" in FaktorTexte.keyOf(true))
        }
    }
}
