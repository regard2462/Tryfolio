package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.i18n.HebelGrenzeTexte
import app.tryfolio.ui.PortfolioTool
import app.tryfolio.ui.StockTool
import app.tryfolio.ui.WERKZEUG_GRUPPEN
import app.tryfolio.ui.toolsFor
import app.tryfolio.ui.toolShapes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// Leverage simulator: calculation per day, decomposition, total loss, curve per leverage, interest series, texts and place in the lists.
class Fassung078HebelTest {
    private val h = HebelSimulator
    private val tag = 86_400_000L
    private val start = 19_000L * tag

    // Prices on consecutive calendar days
    private fun seriesOf(kurse: List<Double>) = kurse.mapIndexed { i, k -> (start + i * tag) to k }

    private fun withoutAnyInput(zins: Double = 0.0) = HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsFest = zins)

    // 400 days with a fixed alternation of rise and fall, rising overall
    private val wechsel = seriesOf((0 until 400).runningFold(100.0) { k, i -> k * if (i % 2 == 0) 1.03 else 0.975 })

    @Test
    fun leverageOneWithoutCostIsThePrice() {
        val e = h.calculateIt(wechsel, 1.0, withoutAnyInput(5.0))!!
        assertEquals(e.endOhne, e.endMit, 1e-9)
        assertEquals(e.renditeOhne, e.renditeMit, 1e-12)
        assertEquals(e.rueckgangOhne, e.rueckgangMit, 1e-12)
        assertNull(e.totalverlustAm)
        assertEquals(wechsel.size, e.mit.size)
        assertEquals(1.0, e.mit[0], 0.0)
    }

    @Test
    fun steadyRiseWithLeverage() {
        val r = 0.01
        val e = h.calculateIt(seriesOf((0..30).map { 100.0 * (1 + r).pow(it) }), 3.0, withoutAnyInput())!!
        assertEquals((1 + 3 * r).pow(30), e.endMit, 1e-9)
        // Under a year: return of the period, not extrapolated
        assertFalse(e.proJahr)
        assertEquals(e.endMit - 1, e.renditeMit, 1e-12)
        // Steady trend: more than leverage times return, the path brings a gain
        assertTrue(e.zerlegung.pfad < 0)
    }

    @Test
    fun decompositionAddsUp() {
        val a = HebelSimulator.Annahmen(aufschlag = 0.5, kosten = 0.75, zinsFest = 3.0)
        for (hebel in h.HEBEL) {
            val e = h.calculateIt(wechsel, hebel, a)!!
            val z = e.zerlegung
            assertTrue(e.proJahr)
            assertEquals(hebel * e.renditeOhne, z.naiv, 1e-12)
            assertEquals(e.renditeMit, z.tatsaechlich, 0.0)
            assertEquals("Hebel $hebel", z.tatsaechlich, z.naiv - z.pfad - z.finanzierung - z.kosten, 1e-9)
            assertTrue("Hebel $hebel", z.kosten > 0)
        }
        // Volatile price: the path costs at leverage 3, the financing too
        val drei = h.calculateIt(wechsel, 3.0, a)!!.zerlegung
        assertTrue(drei.pfad > 0)
        assertTrue(drei.finanzierung > 0)
        // Short: the cash earns more interest than the surcharge on the borrowed shares costs
        assertTrue(h.calculateIt(wechsel, -1.0, a)!!.zerlegung.finanzierung < 0)
    }

    @Test
    fun financingAndCostsPerCalendarDay() {
        // Price unchanged, leverage 2, interest 3.6 %: per day 3.6 % / 360 on the borrowed amount
        val flach = seriesOf(List(31) { 50.0 })
        val e = h.calculateIt(flach, 2.0, withoutAnyInput(3.6))!!
        assertEquals((1 - 0.0001).pow(30), e.endMit, 1e-12)
        // Surcharge only on the borrowed amount: leverage 3 borrows twice as much
        val mitAufschlag = h.calculateIt(flach, 3.0, HebelSimulator.Annahmen(aufschlag = 1.8, kosten = 0.0, zinsFest = 0.0))!!
        assertEquals((1 - 2 * 0.018 / 360).pow(30), mitAufschlag.endMit, 1e-12)
        // Costs on the whole value, days divided by 365
        val mitKosten = h.calculateIt(flach, 2.0, HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.73, zinsFest = 0.0))!!
        assertEquals((1 - 0.0073 / 365).pow(30), mitKosten.endMit, 1e-12)
        // Weekend: three calendar days between two prices count threefold
        val luecke = (0..30).map { (start + it * 3 * tag) to 50.0 }
        assertEquals((1 - 0.0003).pow(30), h.calculateIt(luecke, 2.0, withoutAnyInput(3.6))!!.endMit, 1e-12)
        // Below leverage 1 the cash earns interest
        assertTrue(h.calculateIt(flach, 0.0, withoutAnyInput(3.6))!!.endMit > 1.0)
    }

    @Test
    fun totalLoss() {
        val kurse = List(15) { 100.0 } + listOf(50.0) + List(15) { 60.0 }
        val e = h.calculateIt(seriesOf(kurse), 2.0, withoutAnyInput())!!
        assertEquals(start + 15 * tag, e.totalverlustAm)
        assertEquals(0.0, e.endMit, 0.0)
        assertEquals(-1.0, e.renditeMit, 0.0)
        assertEquals(1.0, e.rueckgangMit, 0.0)
        assertEquals(0.5, e.schlimmsterTag, 1e-12)
        // Without leverage the value is preserved
        assertEquals(0.6, e.endOhne, 1e-12)
        // Short: a rise by half wipes out leverage -2
        val hoch = h.calculateIt(seriesOf(List(15) { 100.0 } + listOf(150.0) + List(15) { 150.0 }), -2.0, withoutAnyInput())!!
        assertNotNull(hoch.totalverlustAm)
        assertEquals(0.5, hoch.schlimmsterTag, 1e-12)

        assertEquals(0.5, h.totalLossThreshold(2.0)!!, 0.0)
        assertEquals(0.2, h.totalLossThreshold(5.0)!!, 0.0)
        assertEquals(1.0 / 3, h.totalLossThreshold(-3.0)!!, 1e-15)
        assertEquals(1.0, h.totalLossThreshold(-1.0)!!, 0.0)
        assertNull(h.totalLossThreshold(1.0))
        assertNull(h.totalLossThreshold(0.5))
    }

    @Test
    fun shortAgainstThePrice() {
        val e = h.calculateIt(seriesOf((0..30).map { 100.0 * 1.01.pow(it) }), -1.0, withoutAnyInput())!!
        assertEquals(0.99.pow(30), e.endMit, 1e-12)
        assertTrue(e.renditeMit < 0 && e.renditeOhne > 0)
    }

    @Test
    fun curvePerLeverage() {
        val a = withoutAnyInput()
        val k = h.curveFor(wechsel, a)
        // -3 to 5 without gaps in steps of 0.25, also between -1 and 1
        assertEquals(33, k.size)
        assertEquals(-3.0, k.first().first, 0.0)
        assertEquals(5.0, k.last().first, 0.0)
        assertTrue(listOf(-0.5, 0.0, 0.5).all { x -> k.any { it.first == x } })
        assertEquals(k.size, k.map { it.first }.toSet().size)
        assertTrue(h.HEBEL.all { x -> k.any { it.first == x } })
        k.zipWithNext().forEach { (p, q) -> assertEquals(0.25, q.first - p.first, 1e-12) }
        // Leverage 1: the price itself
        val eins = h.calculateIt(wechsel, 1.0, a)!!
        assertEquals(eins.renditeOhne, k.first { it.first == 1.0 }.second, 1e-12)
        // Negative leverage on a price that rises overall loses
        assertTrue(k.first { it.first == -3.0 }.second < 0 && k.first { it.first == -1.0 }.second < 0)
        // Every point of the curve is the calculation with that leverage
        k.forEach { (hebel, r) -> assertEquals(h.calculateIt(wechsel, hebel, a)!!.renditeMit, r, 1e-12) }
        val b = h.bestOf(k)!!
        assertTrue(k.all { it.second <= b.second })
        // The path loss grows with the square of the leverage: the maximum here lies inside
        assertTrue(b.first > 0.0 && b.first < 5.0)
        assertTrue(h.curveFor(wechsel.take(5), a).isEmpty())
        assertNull(h.bestOf(emptyList()))
    }

    @Test
    fun tooShortOrUnusable() {
        assertNull(h.calculateIt(wechsel.take(h.MIN_PUNKTE - 1), 2.0))
        assertNotNull(h.calculateIt(wechsel.take(h.MIN_PUNKTE), 2.0))
        assertNull(h.calculateIt(emptyList(), 2.0))
        assertNull(h.calculateIt(wechsel, Double.NaN))
        // Prices without a value are dropped, several prices of one day count once
        val mitLuecken = wechsel + listOf((start + 500 * tag) to 0.0, (start + 501 * tag) to Double.NaN)
        assertEquals(h.calculateIt(wechsel, 2.0)!!.endMit, h.calculateIt(mitLuecken, 2.0)!!.endMit, 0.0)
        assertEquals(wechsel.size, h.pricesOf(wechsel + wechsel.map { it.first + 1000 to it.second }).size)
    }

    @Test
    fun rateSeries() {
        val a = HebelSimulator.Annahmen(zinsreihe = listOf(100L to 1.0, 200L to 2.5, 300L to 0.5), zinsFest = 9.0)
        assertEquals(1.0, a.interestRateOn(50), 0.0)
        assertEquals(1.0, a.interestRateOn(100), 0.0)
        assertEquals(1.0, a.interestRateOn(199), 0.0)
        assertEquals(2.5, a.interestRateOn(200), 0.0)
        assertEquals(0.5, a.interestRateOn(10_000), 0.0)
        assertEquals(9.0, HebelSimulator.Annahmen(zinsFest = 9.0).interestRateOn(150), 0.0)
        // The series enters the calculation: the mean interest rate is that of the price days
        val reiheZins = listOf(0L to 2.0, 19_010L to 4.0)
        val e = h.calculateIt(seriesOf(List(21) { 10.0 }), 2.0, HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsreihe = reiheZins))!!
        assertEquals(3.0, e.zinsMittel, 1e-12)
        assertEquals((1 - 0.02 / 360).pow(10) * (1 - 0.04 / 360).pow(10), e.endMit, 1e-12)
        assertEquals(0.5, h.AUFSCHLAG_STANDARD, 0.0)
        assertEquals(0.75, h.KOSTEN_STANDARD, 0.0)
        assertEquals(3.0, h.ZINS_ANNAHME, 0.0)
    }

    @Test
    fun rateFile() {
        val csv = "FREQ,REF_AREA,TIME_PERIOD,OBS_VALUE\nD,US,2026-11-05,3.875\nD,US,2026-11-06,3.875\nD,US,2026-11-07,3.625\nD,US,2026-11-08,\nD,US,x,1\n"
        val kurz = h.shortenRateCsv(csv)!!
        val r = h.parseRates(kurz)
        assertEquals(2, r.size)
        assertEquals(java.time.LocalDate.of(2026, 11, 5).toEpochDay(), r[0].first)
        assertEquals(3.875, r[0].second, 0.0)
        assertEquals(java.time.LocalDate.of(2026, 11, 7).toEpochDay(), r[1].first)
        assertEquals(3.625, r[1].second, 0.0)
        assertNull(h.shortenRateCsv(""))
        assertNull(h.shortenRateCsv("FREQ,REF_AREA,TIME_PERIOD,OBS_VALUE\n"))
        assertNull(h.shortenRateCsv("<html>Fehler</html>\nzwei"))
        assertTrue(h.parseRates("").isEmpty())
        assertEquals("US", h.interestRateArea("USD"))
        assertEquals("XM", h.interestRateArea("EUR"))
        assertEquals("GB", h.interestRateArea("GBp"))
        assertEquals("CH", h.interestRateArea("CHF"))
        assertNull(h.interestRateArea("XXX"))
        val adresse = h.bisUrl("US", 2015)
        assertTrue(adresse.startsWith("https://stats.bis.org/") && adresse.contains("/D.US?") && adresse.contains("startPeriod=2015-01-01"))
    }

    @Test
    fun overnightRateAndChaining() {
        assertEquals(listOf(h.DFF), h.overnightRateSources("USD"))
        assertEquals(listOf(h.EONIA, h.ESTR), h.overnightRateSources("EUR"))
        assertTrue(h.overnightRateSources("CHF").isEmpty())
        assertTrue(h.DFF.adresse(2015).endsWith("id=DFF&cosd=2015-01-01"))
        assertTrue(h.ESTR.adresse(2015).startsWith("https://data-api.ecb.europa.eu/") && h.ESTR.adresse(2015).contains("startPeriod=2015-01-01"))
        val leit = h.policyRateSource("CHF")!!
        assertEquals("bis-verlauf-CH", leit.schluessel)
        assertEquals(h.bisUrl("CH", 2015), leit.adresse(2015))
        assertNull(h.policyRateSource("XXX"))
        // Every source has an attribution in both languages and a page
        listOf(h.DFF, h.EONIA, h.ESTR, leit).forEach { q ->
            assertTrue(q.schluessel, HebelGrenzeTexte.text(true, q.text).isNotBlank() && HebelGrenzeTexte.text(false, q.text).isNotBlank())
            assertTrue(q.schluessel, q.seite.startsWith("https://"))
        }
        // FRED: missing values appear as a dot
        val fred = h.DFF.trimDown("observation_date,DFF\n2026-11-05,3.87\n2026-11-06,.\n2026-11-07,3.87\n2026-11-08,3.62\n")!!
        assertEquals(listOf(java.time.LocalDate.of(2026, 11, 5).toEpochDay() to 3.87, java.time.LocalDate.of(2026, 11, 8).toEpochDay() to 3.62), h.parseRates(fred))
        assertNull(h.shortenFredCsv("<html></html>"))
        val ezb = h.ESTR.trimDown("KEY,FREQ,BENCHMARK_ITEM,DATA_TYPE_EST,TIME_PERIOD,OBS_VALUE\nEST.B.X.WT,B,X,WT,2019-10-01,-0.549\nEST.B.X.WT,B,X,WT,2019-10-02,-0.551\n")!!
        assertEquals(-0.551, h.parseRates(ezb).last().second, 0.0)
        // The later series replaces the earlier one from its first day on
        val kette = h.chainSeries(listOf(listOf(10L to 1.0, 20L to 2.0, 30L to 3.0), emptyList(), listOf(20L to 9.0, 40L to 8.0)))
        assertEquals(listOf(10L to 1.0, 20L to 9.0, 40L to 8.0), kette)
        assertTrue(h.chainSeries(emptyList()).isEmpty())
    }

    @Test
    fun textsInBothLanguages() {
        val de = HebelGrenzeTexte.keyOf(true)
        assertEquals(de, HebelGrenzeTexte.keyOf(false))
        val platz = Regex("\\{\\d}")
        de.forEach { k ->
            val d = HebelGrenzeTexte.text(true, k)
            val e = HebelGrenzeTexte.text(false, k)
            assertTrue(k, d.isNotBlank() && e.isNotBlank())
            assertEquals(k, platz.findAll(d).map { it.value }.toSet(), platz.findAll(e).map { it.value }.toSet())
            // No dashes, no questions
            listOf(d, e).forEach { t -> assertFalse(k, t.contains('–') || t.contains('—') || t.contains('?') || t.contains(" - ")) }
        }
        assertEquals("Aus 1.000 € mit Hebel 2", HebelGrenzeTexte.text(true, "h.kern.titel", listOf("1.000 €", "2")))
        assertEquals("", HebelGrenzeTexte.text(true, "gibt.es.nicht"))
        // Labelling as a model and a look back
        assertTrue(HebelGrenzeTexte.text(true, "h.hinweis").contains("historisch und hypothetisch"))
        assertTrue(HebelGrenzeTexte.text(false, "h.hinweis").contains("historical and hypothetical"))
        assertTrue(HebelGrenzeTexte.text(true, "h.kurve.satz").contains("Rückblick"))
        assertTrue(HebelGrenzeTexte.text(true, "h.aufschlag").contains("Annahme") && HebelGrenzeTexte.text(true, "h.kosten").contains("Annahme"))
    }

    @Test
    fun placeInTheLists() {
        val name = PortfolioTool.HEBEL.name
        assertEquals(1, WERKZEUG_GRUPPEN.count { g -> g.second.any { name in it.werkzeuge } })
        assertTrue(toolShapes(name).isNotEmpty())
        listOf(De, En).forEach { s ->
            assertTrue(s.ptTitle(name) != name && s.ptSubtitle(name).isNotBlank())
            assertFalse(s.ptSubtitle(name).contains('?'))
            assertTrue(s.toolTitle(StockTool.HEBEL.name) != StockTool.HEBEL.name && s.toolSubtitle(StockTool.HEBEL.name).isNotBlank())
        }
        // On the security page for every security, after the tools for one's own position
        AssetType.entries.forEach { assertEquals(StockTool.HEBEL, toolsFor(it, false, null).last()) }
        assertEquals(StockTool.SELL_TAX, toolsFor(AssetType.STOCK, true, null).first())
    }
}
