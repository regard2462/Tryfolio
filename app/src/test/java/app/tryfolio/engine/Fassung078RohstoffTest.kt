package app.tryfolio.engine

import app.tryfolio.engine.RohstoffWaage.Eingaben
import app.tryfolio.engine.RohstoffWaage.Richtung
import app.tryfolio.engine.RohstoffWaage.Treiber
import app.tryfolio.i18n.RohstoffLageTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Commodities: pros and cons from measures, signals from the price, ETF for options trading, futures curve and the file
// on oil worldwide.
class Fassung078RohstoffTest {

    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    // Daily series: tage values, linear from a to b, ends on day ende
    private fun seriesOf(tage: Int, a: Double, b: Double, ende: Long = 20_000L): List<Pair<Long, Double>> =
        (0 until tage).map { i -> ende - (tage - 1 - i) to a + (b - a) * i / (tage - 1) }

    private val alleSchluessel = listOf("GOLD", "SILBER", "PLATIN", "PALLADIUM", "OEL", "GAS", "KUPFER", "WEIZEN", "MAIS", "KAFFEE", "KAKAO", "ZUCKER", "KORB")

    @Test fun everyCommodityOfTheAppHasGroupAndDrivers() {
        alleSchluessel.forEach { k ->
            assertNotNull(k, RohstoffWaage.groupFor(k))
            assertTrue(k, RohstoffWaage.widgetDrivers(k).size >= 2)
            // Dollar and trend apply everywhere
            assertTrue(k, Treiber.DOLLAR in RohstoffWaage.widgetDrivers(k) && Treiber.TREND in RohstoffWaage.widgetDrivers(k))
        }
        // Funds on mining stocks are not a commodity with its own price
        assertNull(RohstoffWaage.groupFor("MINEN"))
        assertTrue(RohstoffWaage.widgetDrivers("MINEN").isEmpty())
        // Every key from Rohstoffe is covered
        listOf("GC=F", "SI=F", "PL=F", "PA=F", "BZ=F", "CL=F", "NG=F", "HG=F", "ZW=F", "ZC=F", "KC=F", "CC=F", "SB=F", "XDBC.DE").forEach {
            assertTrue(it, Rohstoffe.keyOf(it) in alleSchluessel)
        }
        assertEquals(3, RohstoffWaage.weightOf("GOLD", Treiber.REALZINS))
        assertEquals(2, RohstoffWaage.weightOf("SILBER", Treiber.REALZINS))
        assertEquals(3, RohstoffWaage.weightOf("OEL", Treiber.LAGER))
        // Every market of the positioning that the balance scale names is in the CFTC archive
        alleSchluessel.mapNotNull { RohstoffWaage.cotMarket(it) }.forEach { m -> assertTrue(m, Positionierung.MAERKTE.any { it.first == m }) }
    }

    @Test fun goldRealRateDollarSpeculatorsTrend() {
        val e = Eingaben(
            // Real interest rate from 2.10 to 1.80: falls by 0.30 points
            realzins = seriesOf(100, 2.10, 1.80).let { r -> r.dropLast(64) + seriesOf(64, 2.10, 1.80) },
            // Dollar index from 100 to 103: plus 3 %
            dollar = seriesOf(64, 100.0, 103.0),
            positionRang = 95, positionAnteil = 41.0, positionStand = 1_700_000_000_000L,
            kurse = seriesOf(300, 1000.0, 1300.0),
        )
        val p = RohstoffWaage.evaluate("GOLD", e).associateBy { it.treiber }
        assertEquals(Richtung.STUETZT, p.getValue(Treiber.REALZINS).richtung)
        assertEquals(-0.30, p.getValue(Treiber.REALZINS).vergleich, 1e-9)
        assertEquals(1.80, p.getValue(Treiber.REALZINS).wert, 1e-9)
        assertEquals(20_000L * 86_400_000L, p.getValue(Treiber.REALZINS).stand)
        assertEquals(Richtung.BELASTET, p.getValue(Treiber.DOLLAR).richtung)
        assertEquals(3.0, p.getValue(Treiber.DOLLAR).vergleich, 1e-9)
        assertEquals(Richtung.BELASTET, p.getValue(Treiber.POSITIONIERUNG).richtung)
        assertEquals(Richtung.STUETZT, p.getValue(Treiber.TREND).richtung)
        // Without a measurement no point: inflation expectation missing, season needs ten years
        assertFalse(Treiber.INFLATION in p)
        assertFalse(Treiber.SAISON in p)
        // Balance scale: in favour real rate 3 + trend 2, against dollar 2 + speculators 2
        val w = RohstoffWaage.balanceScale(p.values.toList())!!
        assertEquals(5.0, w.dafuer, 1e-9)
        assertEquals(4.0, w.dagegen, 1e-9)
        assertEquals(11, w.wert)
        assertEquals(BullBear.Stufe.AUSGEWOGEN, w.stufe)
    }

    @Test fun thresholdsExact() {
        fun realRate(delta: Double) = RohstoffWaage.evaluate("GOLD", Eingaben(realzins = seriesOf(64, 2.0, 2.0 + delta))).single { it.treiber == Treiber.REALZINS }.richtung
        assertEquals(Richtung.STUETZT, realRate(-0.15))
        assertEquals(Richtung.NEUTRAL, realRate(-0.14))
        assertEquals(Richtung.NEUTRAL, realRate(0.14))
        assertEquals(Richtung.BELASTET, realRate(0.15))
        // Series too short: no point
        assertTrue(RohstoffWaage.evaluate("GOLD", Eingaben(realzins = seriesOf(63, 2.0, 1.0))).isEmpty())
        fun rankOf(r: Int) = RohstoffWaage.evaluate("KUPFER", Eingaben(positionRang = r)).single().richtung
        assertEquals(Richtung.BELASTET, rankOf(90))
        assertEquals(Richtung.NEUTRAL, rankOf(89))
        assertEquals(Richtung.STUETZT, rankOf(10))
        fun storageOf(a: Double) = RohstoffWaage.evaluate("OEL", Eingaben(lagerAbweichung = a, lagerTag = 20_000L)).single().richtung
        assertEquals(Richtung.STUETZT, storageOf(-5.0))
        assertEquals(Richtung.NEUTRAL, storageOf(4.9))
        assertEquals(Richtung.BELASTET, storageOf(5.0))
        fun curveFor(s: Double) = RohstoffWaage.evaluate("OEL", Eingaben(kurvenSpanne = s)).single().richtung
        assertEquals(Richtung.STUETZT, curveFor(2.0))
        assertEquals(Richtung.NEUTRAL, curveFor(-9.9))
        assertEquals(Richtung.BELASTET, curveFor(-10.0))
        fun recession(p: Double) = RohstoffWaage.evaluate("KUPFER", Eingaben(rezession = p)).single().richtung
        assertEquals(Richtung.BELASTET, recession(30.0))
        assertEquals(Richtung.NEUTRAL, recession(20.0))
        assertEquals(Richtung.STUETZT, recession(10.0))
        fun opec(a: Double) = RohstoffWaage.evaluate("OEL", Eingaben(opecPlus = RohstoffWaage.Messung(36.0, a, 0L))).single().richtung
        assertEquals(Richtung.BELASTET, opec(2.0))
        assertEquals(Richtung.STUETZT, opec(-2.0))
        assertEquals(Richtung.NEUTRAL, opec(1.0))
        // Only neutral points: no balance scale
        assertNull(RohstoffWaage.balanceScale(RohstoffWaage.evaluate("OEL", Eingaben(opecPlus = RohstoffWaage.Messung(36.0, 1.0, 0L)))))
    }

    @Test fun ensoAffectsEachCommodityDifferently() {
        // El Nino: coffee rather higher, natural gas rather lower, corn without a known effect
        assertEquals(Richtung.STUETZT, RohstoffWaage.evaluate("KAFFEE", Eingaben(ensoPhase = 1, ensoIndex = 1.2)).single().richtung)
        assertEquals(Richtung.BELASTET, RohstoffWaage.evaluate("GAS", Eingaben(ensoPhase = 1, ensoIndex = 1.2)).single().richtung)
        assertTrue(RohstoffWaage.evaluate("MAIS", Eingaben(ensoPhase = 1, ensoIndex = 1.2)).isEmpty())
        // La Nina: corn rather higher; neutral: no point
        assertEquals(Richtung.STUETZT, RohstoffWaage.evaluate("MAIS", Eingaben(ensoPhase = -1, ensoIndex = -0.9)).single().richtung)
        assertTrue(RohstoffWaage.evaluate("MAIS", Eingaben(ensoPhase = 0)).isEmpty())
        // Gold does not know the driver
        assertTrue(RohstoffWaage.evaluate("GOLD", Eingaben(ensoPhase = 1)).isEmpty())
    }

    @Test fun seasonalityFromOwnHistory() {
        // Twelve years of month ends: every November plus 2 %, every other month minus 0.1 %
        val tage = ArrayList<Pair<Long, Double>>()
        var kurs = 100.0
        var d = LocalDate.of(2013, 12, 31)
        tage += d.toEpochDay() to kurs
        while (d.isBefore(LocalDate.of(2026, 1, 31))) {
            d = d.plusDays(1).withDayOfMonth(1).plusMonths(1).minusDays(1)
            kurs *= if (d.monthValue == 11) 1.02 else 0.999
            // Two prices per month, so that the series is long enough
            tage += d.minusDays(10).toEpochDay() to kurs
            tage += d.toEpochDay() to kurs
        }
        val nov = LocalDate.of(2026, 11, 12).toEpochDay()
        val w = RohstoffWaage.seasonalStats(tage, nov)!!
        assertEquals(12, w.anzahl)
        assertEquals(12, w.positiv)
        assertEquals(2.0, w.mittel, 0.01)
        val p = RohstoffWaage.evaluate("WEIZEN", Eingaben(kurse = tage, heute = nov)).single { it.treiber == Treiber.SAISON }
        assertEquals(Richtung.STUETZT, p.richtung)
        val mai = RohstoffWaage.evaluate("WEIZEN", Eingaben(kurse = tage, heute = LocalDate.of(2026, 5, 12).toEpochDay())).single { it.treiber == Treiber.SAISON }
        assertEquals(Richtung.BELASTET, mai.richtung)
        // Fewer than ten years: no point
        assertNull(RohstoffWaage.seasonalStats(tage.takeLast(150), nov))
    }

    @Test fun signalsFromThePrice() {
        // Steadily rising: at the yearly high, breakout upwards, above the 200-day line
        val s = RohstoffWaage.priceSignals(seriesOf(300, 100.0, 160.0))!!
        assertEquals(1, s.durchbruch)
        assertEquals(0.0, s.hoch, 1e-9)
        assertTrue(s.tief > 0 && s.trend!! > 0)
        assertTrue(RohstoffWaage.isAtHigh(s) && !RohstoffWaage.isAtLow(s))
        assertNotNull(s.vola)
        assertNotNull(s.volaJahr)
        // Falling: breakout downwards, at the low
        val f = RohstoffWaage.priceSignals(seriesOf(300, 160.0, 100.0))!!
        assertEquals(-1, f.durchbruch)
        assertTrue(RohstoffWaage.isAtLow(f) && f.trend!! < 0)
        // Sideways with a pullback at the end: no breakout
        val seit = seriesOf(60, 100.0, 100.0).mapIndexed { i, (t, v) -> t to v + (i % 5) }
        assertEquals(0, RohstoffWaage.priceSignals(seit)!!.durchbruch)
        // Short series: trend missing, too short for everything: null
        assertNull(RohstoffWaage.priceSignals(seriesOf(50, 1.0, 2.0))!!.trend)
        assertNull(RohstoffWaage.priceSignals(seriesOf(10, 1.0, 2.0)))
        // Volatility lately much higher than over the year
        val ruhig = seriesOf(280, 100.0, 100.5)
        val wild = (0 until 21).map { i -> 20_001L + i to if (i % 2 == 0) 100.0 else 110.0 }
        assertEquals(1, RohstoffWaage.volatilityLevel(RohstoffWaage.priceSignals(ruhig + wild)!!))
    }

    @Test fun etfAndFuturesPerCommodity() {
        assertEquals("GLD", RohstoffHandel.etf("GC=F")!!.kuerzel)
        assertEquals(RohstoffHandel.Art.PHYSISCH, RohstoffHandel.etf("GC=F")!!.art)
        assertEquals("GLD", RohstoffHandel.etf("4GLD.DE")!!.kuerzel)
        assertEquals("SLV", RohstoffHandel.etf("SI=F")!!.kuerzel)
        assertEquals("USO", RohstoffHandel.etf("CL=F")!!.kuerzel)
        assertEquals("BNO", RohstoffHandel.etf("BZ=F")!!.kuerzel)
        assertEquals("UNG", RohstoffHandel.etf("NG=F")!!.kuerzel)
        assertEquals("CPER", RohstoffHandel.etf("HG=F")!!.kuerzel)
        assertEquals(RohstoffHandel.Art.TERMIN, RohstoffHandel.etf("CL=F")!!.art)
        // Without an ETF with options: no section
        assertNull(RohstoffHandel.etf("KC=F"))
        assertNull(RohstoffHandel.etf("CC=F"))
        assertNull(RohstoffHandel.etf("IS0E.DE"))
        assertNull(RohstoffHandel.etf("AAPL"))
        // Every ETF symbol is one the options source takes directly (letters without exchange suffix)
        listOf("GC=F", "SI=F", "PL=F", "PA=F", "CL=F", "BZ=F", "NG=F", "HG=F", "ZW=F", "ZC=F", "SB=F", "XDBC.DE").forEach {
            assertTrue(it, Regex("^[A-Z]{1,5}$").matches(RohstoffHandel.etf(it)!!.kuerzel))
        }
        // Futures only for prices that are themselves futures
        assertEquals("GCZ26.CMX", RohstoffHandel.dateOfEvent("GC=F")!!.let { Eingepreist.futuresContracts(it.wurzel, it.boerse, 2026, 12, 1).single().symbol })
        assertEquals("KCH27.NYB", RohstoffHandel.dateOfEvent("KC=F")!!.let { Eingepreist.futuresContracts(it.wurzel, it.boerse, 2027, 3, 1).single().symbol })
        assertNull(RohstoffHandel.dateOfEvent("4GLD.DE"))
        listOf("GC=F", "SI=F", "PL=F", "PA=F", "CL=F", "BZ=F", "NG=F", "HG=F", "ZW=F", "ZC=F", "KC=F", "CC=F", "SB=F").forEach { assertNotNull(it, RohstoffHandel.dateOfEvent(it)) }
        assertEquals("CL", RohstoffHandel.futureFor("OEL")!!.wurzel)
        assertNull(RohstoffHandel.futureFor("GOLD"))
    }

    @Test fun futuresCurveWithDistanceToPrice() {
        fun k(j: Int, m: Int) = Eingepreist.Kontrakt(j, m, "X")
        // Contango: later delivery more expensive
        val kurve = listOf(k(2026, 12) to 4000.0, k(2027, 2) to 4040.0, k(2027, 6) to 4120.0)
        val z = RohstoffHandel.linesFor(kurve, 4000.0)
        assertEquals(3, z.size)
        assertEquals(0.0, z[0].abstand, 1e-9)
        assertNull(z[0].aufsJahr)
        assertEquals(1.0, z[1].abstand, 1e-9)
        assertEquals(3.0, z[2].abstand, 1e-9)
        // Six months, 3 %: about 5.9 % annualised (logarithmic), positive for contango
        assertEquals(Math.log(1.03) * 200, z[2].aufsJahr!!, 1e-9)
        // For the balance scale backwardation counts positive
        assertTrue(RohstoffHandel.spreadOf(kurve)!! < 0)
        assertTrue(RohstoffHandel.spreadOf(listOf(k(2026, 12) to 70.0, k(2027, 3) to 68.0))!! > 0)
        assertNull(RohstoffHandel.spreadOf(kurve.take(1)))
        assertTrue(RohstoffHandel.linesFor(kurve, 0.0).isEmpty())
    }

    @Test fun worldOilFileParsingAndCalculation() {
        val d = OelWelt.readFrom(asset(OelWelt.DATEI).readText(Charsets.UTF_8))!!
        assertEquals(d.istMonat - d.abMonat + 1, d.monate)
        assertTrue(d.monate >= 36)
        assertEquals(7, d.foerderung.gruppen.size)
        // The regions add up to the world in every month
        for (i in 0 until d.monate) {
            val summe = d.foerderung.gruppen.sumOf { it.w[i]!! }
            assertEquals("Monat $i", d.foerderung.welt[i]!!, summe, 0.02)
        }
        // Every region carries at least its listed countries
        d.foerderung.gruppen.forEach { g -> assertTrue(g.id, OelWelt.rest(g, d.monate - 1)!! >= 0.0) }
        val laender = d.foerderung.gruppen.flatMap { it.laender }
        assertTrue(laender.size >= 35)
        assertEquals(laender.size, laender.map { it.a2 }.distinct().size)
        listOf("US", "SA", "RU", "CN", "BR", "NO", "NG", "IR").forEach { a2 -> assertTrue(a2, laender.any { it.a2 == a2 }) }
        laender.forEach { assertTrue(it.a2, it.de.isNotBlank() && it.en.isNotBlank() && it.a2.length == 2) }
        // World of plausible size (million barrels per day), USA the largest producer in the file
        val welt = OelWelt.valueFor(d.foerderung.welt)!!
        assertTrue(welt.jetzt in 90.0..120.0)
        assertNotNull(welt.aenderung)
        assertEquals("US", laender.maxByOrNull { OelWelt.valueFor(it.w)!!.jetzt }!!.a2)
        // OPEC+: crude oil per country, the sum of the countries gives the sum of the file
        val plus = d.rohoel.laender.filter { it.opecplus }
        assertTrue(plus.size >= 15)
        assertEquals(d.rohoel.opecplus.last()!!, plus.sumOf { it.w.last()!! }, 0.05)
        assertTrue(d.rohoel.laender.any { it.a2 == "IR" && !it.opecplus && it.opec })
        // Consumption and stocks
        assertTrue(OelWelt.valueFor(d.verbrauch.welt)!!.jetzt in 90.0..120.0)
        assertTrue(OelWelt.valueFor(d.lager.oecd)!!.jetzt in 2_000.0..3_500.0)
        // Forecast: one full calendar year
        assertTrue(OelWelt.annualMeans(d.prognose!!.foerderung, d.istMonat + 1).isNotEmpty())
        assertEquals(1, Datenbuendel.SCHEMA[OelWelt.DATEI])
        assertTrue(OelWelt.DATEI in Alter.listedFiles())
        assertEquals(Alter.MONATLICH, Alter.ageProfileFor(OelWelt.DATEI))
    }

    @Test fun worldOilSmallCalculations() {
        val w = OelWelt.valueFor(listOf(10.0, 11.0, 12.0, 13.0, 14.0, 15.0, 16.0, 17.0, 18.0, 19.0, 20.0, 21.0, 11.0, null))!!
        assertEquals(11.0, w.jetzt, 1e-9)
        assertEquals(12, w.platz)
        assertEquals(10.0, w.aenderung!!, 1e-9)
        assertNull(OelWelt.valueFor(listOf(null, null)))
        assertNull(OelWelt.valueFor(listOf(1.0, 2.0))!!.aenderung)
        assertEquals(25.0, OelWelt.shareOf(2.5, 10.0)!!, 1e-9)
        assertNull(OelWelt.shareOf(1.0, 0.0))
        assertEquals(OelWelt.monthOf("2026-10"), 2026 * 12 + 9)
        assertNull(OelWelt.monthOf("2026-13"))
        assertEquals(LocalDate.of(2026, 10, 1).toEpochDay() * 86_400_000L, OelWelt.ms(2026 * 12 + 9))
        // Annual averages only from full years: series from November 2026, 14 months
        val j = OelWelt.annualMeans(listOf(1.0, 1.0) + List(12) { 3.0 }, 2026 * 12 + 10)
        assertEquals(listOf(2027 to 3.0), j)
        // OPEC+ targets: deviation in thousand barrels per day
        val text = """{"stand":"2026-11-05","ab":"2025-10","ist":"2026-10",
            "foerderung":{"welt":[1,1,1,1,1,1,1,1,1,1,1,1,1],"gruppen":[{"id":"NAHOST","w":[1,1,1,1,1,1,1,1,1,1,1,1,1]}]},
            "rohoel":{"welt":[1,1,1,1,1,1,1,1,1,1,1,1,1],"opecplus":[1,1,1,1,1,1,1,1,1,1,1,1,1],"laender":[
              {"a2":"SA","de":"Saudi-Arabien","en":"Saudi Arabia","opec":true,"opecplus":true,"w":[9,9,9,9,9,9,9,9,9,9,9,9,10.57]},
              {"a2":"IR","de":"Iran","en":"Iran","opec":true,"w":[3,3,3,3,3,3,3,3,3,3,3,3,3]}]},
            "verbrauch":{"welt":[1,1,1,1,1,1,1,1,1,1,1,1,1],"gruppen":[]},
            "lager":{"oecd":[1,1,1,1,1,1,1,1,1,1,1,1,1]},
            "quoten":{"monat":"2026-11","laender":{"SA":10478}}}"""
        val d = OelWelt.readFrom(text)!!
        val e = OelWelt.quotaCompliance(d).single()
        assertEquals("SA", e.land.a2)
        assertEquals(92.0, e.abweichung, 1e-6)
        // Broken or unsuitable files
        assertNull(OelWelt.readFrom("kaputt"))
        assertNull(OelWelt.readFrom(text.replace("\"ist\":\"2026-10\"", "\"ist\":\"2026-09\"")))
        // Exchange stocks against the previous month: comparison day 25 to 45 days back
        assertEquals(-20.0, OelWelt.versusPreviousMonth(listOf(100L to 500.0, 130L to 400.0))!!, 1e-9)
        assertNull(OelWelt.versusPreviousMonth(listOf(100L to 500.0, 110L to 400.0)))
        assertNull(OelWelt.versusPreviousMonth(emptyList()))
    }

    @Test fun textsCompleteInBothLanguages() {
        assertEquals(RohstoffLageTexte.keyOf(true), RohstoffLageTexte.keyOf(false))
        val k = RohstoffLageTexte.keyOf(true)
        Treiber.entries.forEach { t ->
            Richtung.entries.forEach { r ->
                // ENSO has no neutral statement: without an effect there is no point
                if (!(t == Treiber.ENSO && r == Richtung.NEUTRAL)) assertTrue("p.${t.name}.${r.ordinal}", "p.${t.name}.${r.ordinal}" in k)
            }
            assertTrue("m.${t.name}", "m.${t.name}" in k)
            assertTrue("w.${t.name}", "w.${t.name}" in k)
        }
        listOf("NORDAMERIKA", "SUEDAMERIKA", "EUROPA", "EURASIEN", "NAHOST", "AFRIKA", "ASIEN").forEach { assertTrue(it, "ow.r.$it" in k) }
        // Name for every commodity with an ETF
        listOf("GC=F", "SI=F", "PL=F", "PA=F", "CL=F", "BZ=F", "NG=F", "HG=F", "ZW=F", "ZC=F", "SB=F", "XDBC.DE").forEach { s ->
            assertTrue(s, "n." + Rohstoffe.keyOf(s) in k)
        }
        listOf("PHYSISCH", "TERMIN").forEach { assertTrue(it, "o.auf.$it" in k) }
        // Placeholders are replaced, no dashes in the texts
        assertEquals("3 dafür", RohstoffLageTexte.text(true, "k.dafuer", listOf("3")))
        assertEquals("Index 99,1  −2,3 % in 3 Monaten", RohstoffLageTexte.text(true, "m.DOLLAR", listOf("99,1", "−2,3 %")))
        assertEquals("", RohstoffLageTexte.text(true, "gibt.es.nicht", emptyList()))
        listOf(true, false).forEach { de -> k.forEach { key -> assertFalse(key, RohstoffLageTexte.text(de, key, emptyList()).contains(" – ") || RohstoffLageTexte.text(de, key, emptyList()).contains("—")) } }
    }
}
