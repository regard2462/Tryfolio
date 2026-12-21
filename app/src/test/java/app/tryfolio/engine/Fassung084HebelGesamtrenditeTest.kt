package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.HebelGrenzeTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

// leverage simulator with total return (dividends), trading currency against display currency and interest per trading currency.
// reference: the reviewer's calculation (sim.py): per day factor 1 + leverage x return - financing - costs, then times exchange rate.
class Fassung084HebelGesamtrenditeTest {
    private val h = HebelSimulator
    private val tag = 86_400_000L
    private val tagNr = 19_000L
    private val start = tagNr * tag
    // candles carry the opening time of the day
    private val oeffnung = 14 * 3_600_000L + 30 * 60_000L

    private fun candlesFor(kurse: List<Double>) = kurse.mapIndexed { i, k -> Candle(start + i * tag + oeffnung, k, k, k, k) }
    private fun pairsOf(k: List<Candle>) = k.map { it.t to it.close }
    private fun withoutAnyInput(zins: Double = 0.0, fx: List<Pair<Long, Double>> = emptyList()) =
        HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsFest = zins, umrechnung = fx)

    // exchange rate per calendar day of the series
    private fun fxDays(werte: List<Double>) = werte.mapIndexed { i, w -> (tagNr + i) to w }

    // reference per sim.py (lauf): final value from 1 in the display currency
    private fun referenceCalculation(px: List<Double>, fx: List<Double>, hebel: Double, zins: Double, aufschlag: Double, kosten: Double): Double {
        var v = 1.0
        for (i in 1 until px.size) {
            val r = px[i] / px[i - 1] - 1.0
            val f = ((hebel - 1.0) * zins + max(hebel - 1.0, 0.0) * aufschlag) / 100.0 / 360.0
            val c = kosten / 100.0 / 365.0
            val fa = 1.0 + hebel * r - f - c
            if (v > 0.0 && fa <= 0.0) v = 0.0 else if (v > 0.0) v *= fa
        }
        return v * fx.last() / fx.first()
    }

    // ---- total return

    @Test
    fun dividendIsReinvestedOnExDay() {
        val k = candlesFor(List(10) { 100.0 })
        // ex-date on the sixth day, 2 per share at price 100
        val tr = h.totalReturnSeries(k, listOf(k[5].t to 2.0))
        assertEquals(10, tr.size)
        assertEquals(100.0, tr[4].close, 1e-12)
        assertEquals(102.0, tr[5].close, 1e-12)
        assertEquals(102.0, tr[9].close, 1e-12)
        assertEquals(k[7].t, tr[7].t)
    }

    @Test
    fun twoDividendsCompoundTogether() {
        val k = candlesFor(listOf(100.0, 100.0, 50.0, 50.0, 50.0))
        val tr = h.totalReturnSeries(k, listOf(k[1].t to 1.0, k[3].t to 1.0))
        // day 1: (100 + 1) / 100; day 2: price halved; day 3: (50 + 1) / 50
        assertEquals(100.0 * 1.01 * 0.5 * 1.02, tr[3].close * 1.0, 1e-9)
        assertEquals(tr[3].close, tr[4].close, 1e-12)
    }

    @Test
    fun missingFaultyOrLateDividendsAreIgnored() {
        val k = candlesFor(List(6) { 100.0 })
        // without dividends the candles stay
        assertEquals(k, h.totalReturnSeries(k, emptyList()))
        // on the first day there is no previous day, after the last candle nothing counts, above half the price is an error of the source
        val tr = h.totalReturnSeries(k, listOf(k[0].t to 3.0, k[5].t + 5 * tag to 3.0, k[3].t to 60.0, k[2].t to Double.NaN, k[2].t to -1.0))
        assertTrue(tr.all { it.close == 100.0 })
        // the ex-date may deviate from the candle by a few hours
        val versetzt = h.totalReturnSeries(k, listOf(k[2].t - 3_600_000L to 1.0))
        assertEquals(101.0, versetzt[2].close, 1e-12)
        // prices without value are dropped
        assertEquals(6, h.totalReturnSeries(k + Candle(start + 20 * tag, 0.0, 0.0, 0.0, 0.0), emptyList()).size)
    }

    @Test
    fun leverageOnTotalReturn() {
        // price unchanged, on the tenth day 1 % dividend: without leverage +1 %, with leverage 2 +2 %
        val k = candlesFor(List(31) { 100.0 })
        val tr = pairsOf(h.totalReturnSeries(k, listOf(k[10].t to 1.0)))
        val e = h.calculateIt(tr, 2.0, withoutAnyInput())!!
        assertEquals(1.01, e.endOhne, 1e-12)
        assertEquals(1.02, e.endMit, 1e-12)
        // without dividend it would stay at 1
        val kurs = h.calculateIt(pairsOf(k), 2.0, withoutAnyInput())!!
        assertEquals(1.0, kurs.endOhne, 1e-12)
        assertEquals(1.0, kurs.endMit, 1e-12)
    }

    // ---- exchange rate

    @Test
    fun nothingChangesWithoutConversion() {
        val k = pairsOf(candlesFor((0 until 200).map { 100.0 * (1 + 0.004 * sin(it * 0.5) + 0.001 * it) }))
        val a = h.calculateIt(k, 2.0, withoutAnyInput(2.0))!!
        val b = h.calculateIt(k, 2.0, withoutAnyInput(2.0, fx = emptyList()))!!
        assertEquals(a.endMit, b.endMit, 0.0)
        // likewise a constant conversion rate
        val konstant = h.calculateIt(k, 2.0, withoutAnyInput(2.0, fx = fxDays(List(200) { 1.08 })))!!
        assertEquals(a.endMit, konstant.endMit, 1e-12)
        assertEquals(a.endOhne, konstant.endOhne, 1e-12)
        assertEquals(a.rueckgangMit, konstant.rueckgangMit, 1e-12)
    }

    @Test
    fun valueHistoryWithDailyRate() {
        // price 100, on the first day 110, then unchanged; the conversion rises to 1.2 at the end
        val kurse = listOf(100.0, 110.0) + List(29) { 110.0 }
        val fx = fxDays(List(21) { 1.0 } + List(10) { 1.2 })
        val e = h.calculateIt(pairsOf(candlesFor(kurse)), 2.0, withoutAnyInput(fx = fx))!!
        // product in the trading currency: 1 + 2 x 10 % = 1.2; then times 1.2. Without leverage 1.1 times 1.2.
        assertEquals(1.2 * 1.2, e.endMit, 1e-12)
        assertEquals(1.1 * 1.2, e.endOhne, 1e-12)
        // the history knows the daily rate: the day before 1.0 still applied
        assertEquals(1.2, e.mit[20], 1e-12)
        assertEquals(1.0, e.mit[0], 0.0)
        // same treatment: leverage 1 without costs is the history without leverage
        val eins = h.calculateIt(pairsOf(candlesFor(kurse)), 1.0, withoutAnyInput(fx = fx))!!
        assertEquals(eins.endOhne, eins.endMit, 1e-12)
    }

    @Test
    fun fallingExchangeRateCountsInDrawdown() {
        // price unchanged, the conversion falls by 20 % from the eleventh day: both histories lose 20 % from the high
        val fx = fxDays(List(11) { 1.0 } + List(20) { 0.8 })
        val e = h.calculateIt(pairsOf(candlesFor(List(31) { 100.0 })), 2.0, withoutAnyInput(fx = fx))!!
        assertEquals(0.8, e.endMit, 1e-12)
        assertEquals(0.8, e.endOhne, 1e-12)
        assertEquals(0.2, e.rueckgangMit, 1e-12)
        assertEquals(0.2, e.rueckgangOhne, 1e-12)
        assertTrue(e.renditeMit < 0 && e.endMit < 1.0)
        // total loss of the product stays zero, whatever the exchange rate
        val tot = h.calculateIt(pairsOf(candlesFor(List(15) { 100.0 } + listOf(50.0) + List(15) { 60.0 })), 2.0, withoutAnyInput(fx = fxDays(List(31) { 1.0 + it * 0.1 })))!!
        assertEquals(0.0, tot.endMit, 0.0)
        assertEquals(start + 15 * tag + oeffnung, tot.totalverlustAm)
        // the worst day applies in the trading currency of the product
        assertEquals(0.5, tot.schlimmsterTag, 1e-12)
    }

    @Test
    fun conversionSeriesFromEuroRates() {
        // trading dollar (1.25 per euro, then 1.00), display euro: a dollar is 0.8 euros, then 1 euro
        val usd = listOf(100L to 1.25, 110L to 1.0)
        val reihe = h.conversionSeries(usd, null)
        assertEquals(listOf(100L to 0.8, 110L to 1.0), reihe)
        // trading euro, display dollar: a euro is 1.25 dollars
        assertEquals(listOf(100L to 1.25, 110L to 1.0), h.conversionSeries(null, usd))
        // trading dollar, display francs (0.5 per euro, later 0.4): cross rate from both series, pre-filled
        val chf = listOf(105L to 0.5)
        val kreuz = h.conversionSeries(usd, chf).toMap()
        assertEquals(setOf(100L, 105L, 110L), kreuz.keys)
        assertEquals(0.5 / 1.25, kreuz[105L]!!, 1e-12)
        assertEquals(0.5 / 1.0, kreuz[110L]!!, 1e-12)
        // before the start of the series its first value applies
        assertEquals(0.5 / 1.25, kreuz[100L]!!, 1e-12)
        assertTrue(h.conversionSeries(null, null).isEmpty())
        // Annahmen.fxRateOn: last value up to the day, before that the first
        val a = HebelSimulator.Annahmen(umrechnung = reihe)
        assertEquals(0.8, a.fxRateOn(50), 0.0)
        assertEquals(0.8, a.fxRateOn(109), 0.0)
        assertEquals(1.0, a.fxRateOn(5_000), 0.0)
        assertEquals(1.0, HebelSimulator.Annahmen().fxRateOn(7), 0.0)
    }

    // ---- interest of the trading currency

    @Test
    fun ratePerTradingCurrencyEntersFinancing() {
        val flach = pairsOf(candlesFor(List(31) { 50.0 }))
        // dollar product with 3.6 % against franc product with 0.36 %: per day 3.6 % / 360 on the borrowed amount
        val dollar = h.calculateIt(flach, 2.0, HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsreihe = listOf(0L to 3.6)))!!
        val franken = h.calculateIt(flach, 2.0, HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsreihe = listOf(0L to 0.36)))!!
        assertEquals((1 - 0.0001).pow(30), dollar.endMit, 1e-12)
        assertEquals((1 - 0.00001).pow(30), franken.endMit, 1e-12)
        assertEquals(3.6, dollar.zinsMittel, 1e-12)
        // crises: where the index steps in, its interest applies (dollar), otherwise that of the stock
        val index = (0 until 40).map { i -> Candle(PortfolioTools.CRASHES.first { it.key == "COVID" }.from - 5 * tag + i * tag, 100.0, 100.0, 100.0, 100.0) }
        val a = HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsreihe = listOf(0L to 0.0))
        val aIndex = HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsreihe = listOf(0L to 3.6))
        val covid = HebelSimulator.crisisPeriods(emptyList(), index, 2.0, a, aIndex).first { it.schluessel == "COVID" }
        assertTrue(covid.aus)
        assertTrue(covid.ergebnis.endMit < 1.0)
        assertEquals(3.6, covid.ergebnis.zinsMittel, 1e-12)
        // without own interest rate for the index that of the stock applies as before
        val gleich = HebelSimulator.crisisPeriods(emptyList(), index, 2.0, aIndex).first { it.schluessel == "COVID" }
        assertEquals(covid.ergebnis.endMit, gleich.ergebnis.endMit, 1e-12)
    }

    @Test
    fun crisesInStockWithOwnRate() {
        val covid = PortfolioTools.CRASHES.first { it.key == "COVID" }
        val tage = (0 until 60).map { i -> Candle(covid.from - 10 * tag + i * tag, 100.0, 100.0, 100.0, 100.0) }
        val a = HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsreihe = listOf(0L to 0.0))
        val aIndex = HebelSimulator.Annahmen(aufschlag = 0.0, kosten = 0.0, zinsreihe = listOf(0L to 3.6))
        // the stock covers the window: own series, interest of the stock, no fallback to the index
        val k = HebelSimulator.crisisPeriods(tage, tage, 2.0, a, aIndex).first { it.schluessel == "COVID" }
        assertFalse(k.aus)
        assertEquals(0.0, k.ergebnis.zinsMittel, 1e-12)
        assertEquals(1.0, k.ergebnis.endMit, 1e-12)
    }

    // ---- together against the reference

    @Test
    fun totalCalculationAgainstReference() {
        val n = 400
        val px = ArrayList<Double>()
        var kurs = 50.0
        for (i in 0 until n) { px += kurs; kurs *= 1.0 + 0.012 * sin(i * 0.7) + 0.0015 }
        val k = candlesFor(px)
        // dividend every 60 days
        val div = (60 until n step 60).map { k[it].t to 0.4 }
        val tr = h.totalReturnSeries(k, div)
        // recalculated independently: (price + dividend) / previous day
        val erwartet = ArrayList<Double>()
        erwartet += px[0]
        for (i in 1 until n) erwartet += erwartet.last() * (px[i] + (if (i % 60 == 0) 0.4 else 0.0)) / px[i - 1]
        for (i in 0 until n) assertEquals("Tag $i", erwartet[i], tr[i].close, 1e-9 * erwartet[i])
        val fx = (0 until n).map { 1.0 / (1.05 + 0.1 * sin(it / 40.0)) }
        val zins = 2.4
        for (hebel in listOf(0.5, 1.0, 2.0, 3.0, 4.0)) {
            val e = h.calculateIt(pairsOf(tr), hebel, HebelSimulator.Annahmen(0.5, 0.75, listOf(0L to zins), umrechnung = fxDays(fx)))!!
            val soll = referenceCalculation(erwartet, fx, hebel, zins, 0.5, 0.75)
            assertEquals("Hebel $hebel", soll, e.endMit, 1e-9)
            assertEquals("ohne, Hebel $hebel", erwartet.last() / erwartet.first() * fx.last() / fx.first(), e.endOhne, 1e-9)
        }
        // the curve is the same calculation, also with conversion
        val a = HebelSimulator.Annahmen(0.5, 0.75, listOf(0L to zins), umrechnung = fxDays(fx))
        h.curveFor(pairsOf(tr), a).forEach { (hebel, r) -> assertEquals("Kurve $hebel", h.calculateIt(pairsOf(tr), hebel, a)!!.renditeMit, r, 1e-12) }
    }

    @Test
    fun decompositionAddsUpWithConversion() {
        val px = (0 until 500).map { 100.0 * (1 + 0.004 * sin(it * 0.3) + 0.0012 * it) }
        val fx = fxDays((0 until 500).map { 0.9 + 0.1 * sin(it / 90.0) })
        val a = HebelSimulator.Annahmen(0.5, 0.75, listOf(0L to 3.0), umrechnung = fx)
        for (hebel in h.HEBEL) {
            val e = h.calculateIt(pairsOf(candlesFor(px)), hebel, a)!!
            val z = e.zerlegung
            assertEquals(hebel * e.renditeOhne, z.naiv, 1e-12)
            assertEquals(z.tatsaechlich, z.naiv - z.pfad - z.finanzierung - z.kosten, 1e-9)
            assertEquals(e.renditeMit, z.tatsaechlich, 0.0)
        }
        // leverage 1 without surcharge and costs: nothing is deducted, not even via the exchange rate
        val eins = h.calculateIt(pairsOf(candlesFor(px)), 1.0, HebelSimulator.Annahmen(0.0, 0.0, listOf(0L to 3.0), umrechnung = fx))!!.zerlegung
        assertEquals(0.0, eins.pfad, 1e-12)
        assertEquals(0.0, eins.finanzierung, 1e-12)
        assertEquals(0.0, eins.kosten, 1e-12)
    }

    // ---- Texts

    @Test
    fun constructionTextInBothLanguages() {
        assertEquals("Täglich neu gehebelt, mit Dividenden, Zins der Handelswährung, in € umgerechnet", HebelGrenzeTexte.text(true, "h.konstruktion.fx", listOf("€")))
        assertEquals("Reset daily, with dividends, interest of the trading currency, converted to €", HebelGrenzeTexte.text(false, "h.konstruktion.fx", listOf("€")))
        assertTrue(HebelGrenzeTexte.text(true, "h.konstruktion").endsWith("Handelswährung"))
        assertTrue(HebelGrenzeTexte.text(true, "h.konstruktion.ohneFx").contains("ohne Wechselkurs"))
        assertTrue(HebelGrenzeTexte.text(true, "h.hinweis").contains("Gesamtrendite"))
        assertTrue(HebelGrenzeTexte.text(false, "h.hinweis").contains("total return"))
        assertTrue(HebelGrenzeTexte.text(true, "h.hinweis").contains("Wechselkurs des jeweiligen Tages"))
        assertEquals("Hebel × Rendite (geometrisch)", HebelGrenzeTexte.text(true, "h.z.naiv"))
        assertEquals("Leverage × return (geometric)", HebelGrenzeTexte.text(false, "h.z.naiv"))
        assertTrue(HebelGrenzeTexte.text(true, "h.quelle.ezbkurs").startsWith("EZB") && HebelGrenzeTexte.text(false, "h.quelle.ezbkurs").startsWith("ECB"))
        assertTrue(HebelGrenzeTexte.keyOf(true).none { it == "h.annahmen.unter" })
        // footnote of the crises: the sentence on the index appears only when it is needed
        val ohne = HebelGrenzeTexte.text(true, "h.krisen.note", listOf("1.000 €", ""))
        val mit = HebelGrenzeTexte.text(true, "h.krisen.note", listOf("1.000 €", HebelGrenzeTexte.text(true, "h.krisen.noteIndex")))
        assertFalse(ohne.contains("noch nicht notiert"))
        assertTrue(mit.contains("noch nicht notiert"))
        assertTrue(ohne.contains("für alle Werte dieselben Zeiträume"))
        assertFalse(ohne.contains("Fed"))
        assertNull(Regex("\\{\\d}").find(ohne))
        val enOhne = HebelGrenzeTexte.text(false, "h.krisen.note", listOf("€1,000", ""))
        assertFalse(enOhne.contains("not yet listed"))
        assertTrue(enOhne.contains("the same periods for every holding"))
    }

    @Test
    fun sourceOfEcbRate() {
        val q = h.ecbRateSource("USD")
        assertEquals("ezb-kurs-USD", q.schluessel)
        assertTrue(q.adresse(1999).startsWith("https://data-api.ecb.europa.eu/") && q.adresse(1999).contains("D.USD.EUR.SP00.A") && q.adresse(1999).contains("startPeriod=1999-01-01"))
        assertTrue(HebelGrenzeTexte.text(true, q.text).isNotBlank() && HebelGrenzeTexte.text(false, q.text).isNotBlank())
        assertTrue(q.seite.startsWith("https://"))
        // the ECB response (header with TIME_PERIOD and OBS_VALUE) can be shortened and read like the interest series
        val csv = "KEY,FREQ,CURRENCY,CURRENCY_DENOM,EXR_TYPE,EXR_SUFFIX,TIME_PERIOD,OBS_VALUE\nEXR.D.USD.EUR.SP00.A,D,USD,EUR,SP00,A,1999-01-04,1.1789\nEXR.D.USD.EUR.SP00.A,D,USD,EUR,SP00,A,1999-01-05,1.179\n"
        val r = h.parseRates(q.trimDown(csv)!!)
        assertEquals(listOf(java.time.LocalDate.of(1999, 1, 4).toEpochDay() to 1.1789, java.time.LocalDate.of(1999, 1, 5).toEpochDay() to 1.179), r)
    }
}
