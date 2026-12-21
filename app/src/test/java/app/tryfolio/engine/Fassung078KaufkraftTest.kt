package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Price level and purchasing power parity from the IMF series, currency strength and real effective exchange rate
// (World Bank), Big Mac index (The Economist) and rankings of the country indices (UNDP, World Bank). Calculation logic with fixed
// examples, the bundle files against known properties of the sources.
class Fassung078KaufkraftTest {
    private fun asset(name: String): File =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private val waehrung by lazy { Waehrungsstaerke.readFrom(asset(Waehrungsstaerke.DATEI).readText(Charsets.UTF_8))!! }
    private val bigmac by lazy { BigMac.readFrom(asset(BigMac.DATEI).readText(Charsets.UTF_8))!! }
    private val rang by lazy {
        Ranglisten.readFrom(asset(Ranglisten.DATEI).readText(Charsets.UTF_8), *Ranglisten.ZUSATZ.map { asset(it).readText(Charsets.UTF_8) }.toTypedArray())!!
    }

    // GDP per capita in dollars and purchasing power adjusted: USA 80,000/80,000, Germany 55,000/70,000, Turkey 15,000/45,000
    private val imf = Imf.Datensatz(
        werte = mapOf(
            Imf.BIP_KOPF to mapOf("USA" to mapOf(2024 to 76000.0, 2025 to 80000.0), "DEU" to mapOf(2024 to 52000.0, 2025 to 55000.0), "TUR" to mapOf(2024 to 13000.0, 2025 to 15000.0)),
            Imf.BIP_KOPF_KKP to mapOf("USA" to mapOf(2024 to 76000.0, 2025 to 80000.0), "DEU" to mapOf(2024 to 65000.0, 2025 to 70000.0), "TUR" to mapOf(2024 to 40000.0, 2025 to 45000.0)),
            Imf.INFLATION to mapOf("DEU" to mapOf(2024 to 2.0, 2025 to 2.0), "TUR" to mapOf(2024 to 60.0, 2025 to 35.0)),
        ),
    )

    // ------------------------------------------------------------ Price level

    @Test fun priceLevelAgainstUsAndAgainstBase() {
        assertEquals(1.0, Preisniveau.priceLevelVsUsa(imf, "USA", 2025)!!, 1e-12)
        assertEquals(55000.0 / 70000.0, Preisniveau.priceLevelVsUsa(imf, "DEU", 2025)!!, 1e-12)
        val tur = Preisniveau.priceLevel(imf, "TUR", "DEU", 2025)!!
        assertEquals((15000.0 / 45000.0) / (55000.0 / 70000.0) * 100.0, tur, 1e-9)
        assertEquals(42.4, tur, 0.05)
        assertEquals(100.0, Preisniveau.priceLevel(imf, "DEU", "DEU", 2025)!!, 1e-9)
        assertNull(Preisniveau.priceLevel(imf, "FRA", "DEU", 2025))
        assertNull(Preisniveau.priceLevel(imf, "TUR", "DEU", 2030))
    }

    @Test fun valuationAgainstPurchasingPowerParity() {
        // Turkey: price level a third of the USA, the lira is 66.7 % below purchasing power parity to the dollar
        val n = Preisniveau.priceLevel(imf, "TUR", Preisniveau.USA, 2025)!!
        assertEquals(-66.67, Preisniveau.valuationOf(n), 0.01)
        assertEquals(0.0, Preisniveau.valuationOf(Preisniveau.priceLevel(imf, "USA", Preisniveau.USA, 2025)!!), 1e-9)
    }

    @Test fun basketAndTravelBudget() {
        assertEquals(580.0, Preisniveau.costThere(1000.0, 58.0), 1e-9)
        assertEquals(172.41, Preisniveau.equivalentAmount(100.0, 58.0), 0.01)
        // There and back gives the amount again
        assertEquals(1000.0, Preisniveau.equivalentAmount(Preisniveau.costThere(1000.0, 58.0), 58.0), 1e-9)
    }

    @Test fun incomeInBaseCountryPrices() {
        val e = Preisniveau.incomeScore(imf, "TUR", "DEU", 2025)!!
        assertEquals(15000.0, e.nominal, 1e-9)
        // Purchasing power value times price level of the base against the USA: 45,000 * 55/70
        assertEquals(45000.0 * 55000.0 / 70000.0, e.kaufkraft, 1e-6)
        val d = Preisniveau.incomeScore(imf, "DEU", "DEU", 2025)!!
        assertEquals(d.nominal, d.kaufkraft, 1e-6)
    }

    @Test fun historyAndBaseCountry() {
        val v = Preisniveau.historyOf(imf, "TUR", "DEU", 2000, 2026)
        assertEquals(listOf(2024, 2025), v.map { it.first })
        assertEquals((13000.0 / 40000.0) / (52000.0 / 65000.0) * 100.0, v[0].second, 1e-9)
        assertEquals("TUR", Preisniveau.basisOf(imf, "TUR", 2025))
        assertEquals("DEU", Preisniveau.basisOf(imf, "FRA", 2025))
        assertEquals("DEU", Preisniveau.basisOf(imf, null, 2025))
    }

    @Test fun fallbackValuesFromDifferentYearsDoNotCount() {
        val jahr = java.time.LocalDate.now().year
        val d = Imf.Datensatz(
            werte = mapOf(Imf.WACHSTUM to mapOf("USA" to mapOf(jahr to 2.0))),
            ersatz = mapOf(
                Imf.BIP_KOPF to mapOf("CUB" to Imf.ErsatzWert(jahr - 1, 9000.0, "WB"), "PRK" to Imf.ErsatzWert(jahr - 1, 600.0, "UN")),
                Imf.BIP_KOPF_KKP to mapOf("CUB" to Imf.ErsatzWert(jahr - 1, 18000.0, "WB"), "PRK" to Imf.ErsatzWert(jahr - 3, 1700.0, "CIA")),
            ),
        )
        assertEquals(0.5, Preisniveau.priceLevelVsUsa(d, "CUB", jahr)!!, 1e-12)
        assertNull(Preisniveau.priceLevelVsUsa(d, "PRK", jahr))
    }

    // ------------------------------------------------------------ Currency strength

    private val klein = Waehrungsstaerke.readFrom(
        """{"stand":"2026-11-12","schema":1,"ab":2015,"bis":2025,"l":{
            "USA":{"f":[1,1,1,1,1,1,1,1,1,1,1]},
            "DEU":{"f":[0.9,0.9,0.89,0.85,0.89,0.88,0.85,0.95,0.92,0.92,0.9],"r":[95,96,97,98,97,98,99,96,98,99,104]},
            "TUR":{"f":[2.7,3.0,3.6,4.8,5.7,7.0,8.9,16.5,23.7,32.8,36]},
            "SAU":{"f":[3.75,3.75,3.75,3.75,3.75,3.75,3.75,3.75,3.75,3.75,3.75]},
            "ZWE":{"f":[null,null,null,null,null,51.3,88.6,375,3509,3266,26.6]},
            "FRA":{"f":[0.9,0.9,0.89,0.85,0.89,0.88,0.85,0.95,0.92,0.92,0.9],"r":[100,100,100,null,null,null,null,null,null,null,null]}
        }}""",
    )!!

    @Test fun nominalChange() {
        // Lira in euros: 2025 0.9/36, 2024 0.92/32.8
        val erwartet = ((0.9 / 36) / (0.92 / 32.8) - 1.0) * 100.0
        assertEquals(erwartet, Waehrungsstaerke.nominalPercent(klein, "TUR", "DEU", 2025, 1)!!, 1e-9)
        assertEquals(((0.9 / 36) / (0.9 / 2.7) - 1.0) * 100.0, Waehrungsstaerke.nominalPercent(klein, "TUR", "DEU", 2025, 10)!!, 1e-9)
        // The dollar in euros is what the euro stands at against the dollar
        assertEquals(0.0, Waehrungsstaerke.nominalPercent(klein, "USA", "DEU", 2025, 10)!!, 1e-9)
        // Before the start of the file and for unknown countries nothing
        assertNull(Waehrungsstaerke.nominalPercent(klein, "TUR", "DEU", 2025, 11))
        assertNull(Waehrungsstaerke.nominalPercent(klein, "XXX", "DEU", 2025, 1))
        assertEquals(2025, Waehrungsstaerke.latestCommonYear(klein, "TUR", "DEU"))
    }

    @Test fun realAfterInflationDifferential() {
        // Rate minus 50 %, prices in the country doubled, unchanged in the comparison country: unchanged in real terms
        assertEquals(0.0, Waehrungsstaerke.realValue(-50.0, listOf(100.0), listOf(0.0)), 1e-9)
        // Rate unchanged, two years of 10 % against 2 %: real plus 16.3 %
        assertEquals((1.1 * 1.1) / (1.02 * 1.02) * 100.0 - 100.0, Waehrungsstaerke.realValue(0.0, listOf(10.0, 10.0), listOf(2.0, 2.0)), 1e-9)
        val z = Waehrungsstaerke.linesFor(klein, imf, "TUR", "DEU")
        assertEquals(listOf(1, 5, 10), z.map { it.jahre })
        val nominal = Waehrungsstaerke.nominalPercent(klein, "TUR", "DEU", 2025, 1)!!
        assertEquals((1.0 + nominal / 100.0) * 1.35 / 1.02 * 100.0 - 100.0, z[0].real!!, 1e-9)
        // Inflation values are missing for five years: nominal yes, real no
        assertNull(z[1].real)
        assertEquals(listOf(2.0, 2.0), Waehrungsstaerke.inflation(imf, "DEU", 2023, 2025))
        assertNull(Waehrungsstaerke.inflation(imf, "DEU", 2022, 2025))
    }

    @Test fun breakFromNewCurrencyIsNotBridged() {
        // 2025 has a new currency in the series (3.266 to 26.6): no value across the break, before it yes
        assertNull(Waehrungsstaerke.nominalPercent(klein, "ZWE", "USA", 2025, 1))
        assertNull(Waehrungsstaerke.nominalPercent(klein, "ZWE", "USA", 2025, 5))
        assertNotNull(Waehrungsstaerke.nominalPercent(klein, "ZWE", "USA", 2024, 3))
        // A devaluation, even a steep one, is not a break
        assertNotNull(Waehrungsstaerke.nominalPercent(klein, "TUR", "USA", 2025, 10))
    }

    @Test fun pegFromTheRates() {
        assertEquals("USA", Waehrungsstaerke.labelAnchor(klein, "SAU"))
        assertEquals("DEU", Waehrungsstaerke.labelAnchor(klein, "FRA"))
        assertNull(Waehrungsstaerke.labelAnchor(klein, "TUR"))
        assertNull(Waehrungsstaerke.labelAnchor(klein, "ZWE"))
        assertTrue(Waehrungsstaerke.asFixed(klein, "SAU", "USA", 2025))
        assertFalse(Waehrungsstaerke.asFixed(klein, "DEU", "USA", 2025))
    }

    @Test fun comparisonCountryOfTheStrength() {
        assertEquals("DEU", Waehrungsstaerke.gegen("TUR", "DEU", "TRY", "EUR"))
        // Same currency as the base: against the dollar; dollar countries and the USA against the euro
        assertEquals("USA", Waehrungsstaerke.gegen("FRA", "DEU", "EUR", "EUR"))
        assertEquals("USA", Waehrungsstaerke.gegen("DEU", "DEU", "EUR", "EUR"))
        assertEquals("DEU", Waehrungsstaerke.gegen("ECU", "USA", "USD", "USD"))
        assertEquals("DEU", Waehrungsstaerke.gegen("USA", "USA", "USD", "USD"))
        assertEquals("CHE", Waehrungsstaerke.gegen("USA", "CHE", "USD", "CHF"))
    }

    @Test fun realEffectiveExchangeRate() {
        val r = Waehrungsstaerke.reerStats(klein, "DEU")!!
        assertEquals(2025, r.jahr)
        assertEquals(104.0, r.wert, 1e-9)
        val schnitt = listOf(96, 97, 98, 97, 98, 99, 96, 98, 99, 104).sum() / 10.0
        assertEquals(schnitt, r.schnitt, 1e-9)
        assertEquals((104.0 / schnitt - 1.0) * 100.0, r.abweichung, 1e-9)
        // Too few values in the window
        assertNull(Waehrungsstaerke.reerStats(klein, "FRA"))
        assertNull(Waehrungsstaerke.reerStats(klein, "TUR"))
    }

    @Test fun parsingCurrencyRequiresMatchingLengths() {
        assertNull(Waehrungsstaerke.readFrom("""{"stand":"2026-11-12","ab":2024,"bis":2025,"l":{"DEU":{"f":[1,2,3]}}}"""))
        assertNull(Waehrungsstaerke.readFrom("""{"stand":"heute","ab":2024,"bis":2025,"l":{"DEU":{"f":[1,2]}}}"""))
        assertNull(Waehrungsstaerke.readFrom("""{"stand":"2026-11-12","ab":2024,"bis":2025,"l":{}}"""))
        assertNotNull(Waehrungsstaerke.readFrom("""{"stand":"2026-11-12","ab":2024,"bis":2025,"l":{"DEU":{"f":[1,2]}}}"""))
    }

    // ------------------------------------------------------------ Big Mac

    @Test fun bigMacParsingAndEuroArea() {
        val d = BigMac.readFrom(
            """{"stand":"2026-11-12","tage":["2026-01-01","2026-07-01"],"l":{
                "CHE":{"w":"CHF","t":1,"lp":7.3,"dp":9.042,"ur":[454,454],"er":277,"ua":485,"ea":150},
                "EUZ":{"w":"EUR","t":1,"lp":6.19,"dp":7.079,"ur":[100,138],"er":0,"ua":291,"ea":0},
                "VEN":{"w":"VES","t":0,"lp":10,"dp":2.0,"ur":[-600,null]}
            }}""",
        )!!
        val (che, euroraum) = BigMac.forItem(d, "CHE", "CHF")!!
        assertFalse(euroraum)
        assertEquals(27.7, che.rohEuro!!, 1e-9)
        assertEquals(15.0, che.bereinigtEuro!!, 1e-9)
        assertEquals("2026-07-01", che.tag)
        // Euros per dollar on the reference date from the euro area: 6.19 / 7.079
        assertEquals(9.042 * 6.19 / 7.079, BigMac.euroPrice(d, che)!!, 1e-9)
        // Germany appears in the source as the euro area, Turkey not at all here
        assertTrue(BigMac.forItem(d, "DEU", "EUR")!!.second)
        assertNull(BigMac.forItem(d, "TUR", "TRY"))
        // Different reference date from the euro area: no euro price
        assertNull(BigMac.euroPrice(d, d.laender.getValue("VEN")))
        assertEquals(listOf(2026.0 to -60.0), BigMac.historyOf(d, d.laender.getValue("VEN")))
        assertEquals(2026.5, BigMac.fractionalYear("2026-07-01"), 1e-9)
    }

    // ------------------------------------------------------------ Rankings

    @Test fun rankCountsBetterValues() {
        val d = Ranglisten.readFrom(
            """{"stand":"2026-11-12","i":{
                "hdi":{"AAA":[2023,0.9],"BBB":[2023,0.9],"CCC":[2023,0.8],"DDD":[2023,0.95]},
                "gini":{"AAA":[2023,25.0],"BBB":[2020,40.0],"CCC":[2012,30.0]}
            },"hdiAb":2021,"hdi":{"AAA":[880,null,900]}}""",
        )!!
        // Equal values share the rank
        assertEquals(2, Ranglisten.placeFor(d, Ranglisten.Index.HDI, "AAA")!!.rang)
        assertEquals(2, Ranglisten.placeFor(d, Ranglisten.Index.HDI, "BBB")!!.rang)
        assertEquals(4, Ranglisten.placeFor(d, Ranglisten.Index.HDI, "CCC")!!.rang)
        assertEquals(4, Ranglisten.placeFor(d, Ranglisten.Index.HDI, "CCC")!!.von)
        // Gini: the lowest value has rank 1; the 2012 survey is older than ten years and does not count
        assertEquals(1, Ranglisten.placeFor(d, Ranglisten.Index.GINI, "AAA")!!.rang)
        assertEquals(2, Ranglisten.placeFor(d, Ranglisten.Index.GINI, "BBB")!!.von)
        assertNull(Ranglisten.placeFor(d, Ranglisten.Index.GINI, "CCC"))
        assertNull(Ranglisten.valueFor(d, Ranglisten.Index.GINI, "CCC"))
        assertEquals(listOf(Ranglisten.Index.HDI, Ranglisten.Index.GINI), Ranglisten.indexPlacements(d, "AAA").map { it.index })
        assertEquals(listOf(2021 to 0.88, 2023 to 0.9), Ranglisten.hdiSeries(d, "AAA"))
        assertEquals(1f, Ranglisten.situationOf(Ranglisten.placeFor(d, Ranglisten.Index.HDI, "DDD")!!), 1e-6f)
        assertEquals(0f, Ranglisten.situationOf(Ranglisten.placeFor(d, Ranglisten.Index.HDI, "CCC")!!), 1e-6f)
    }

    // ------------------------------------------------------------ Bundle files

    @Test fun currencyFileCoversTheWorld() {
        assertTrue(waehrung.laender.size >= 200)
        assertTrue(waehrung.bis >= 2025)
        assertEquals(1.0, Waehrungsstaerke.priceQuoteOf(waehrung, "USA", 2020)!!, 1e-9)
        // The franc has gained against the euro over ten years, the lira lost
        val bis = Waehrungsstaerke.latestCommonYear(waehrung, "CHE", "DEU")!!
        assertTrue(Waehrungsstaerke.nominalPercent(waehrung, "CHE", "DEU", bis, 10)!! > 5.0)
        assertTrue(Waehrungsstaerke.nominalPercent(waehrung, "TUR", "DEU", bis, 10)!! < -80.0)
        // Pegs: riyal and Hong Kong dollar to the dollar, krone and CFA franc to the euro
        assertEquals("USA", Waehrungsstaerke.labelAnchor(waehrung, "SAU"))
        assertEquals("USA", Waehrungsstaerke.labelAnchor(waehrung, "HKG"))
        assertEquals("DEU", Waehrungsstaerke.labelAnchor(waehrung, "DNK"))
        assertEquals("DEU", Waehrungsstaerke.labelAnchor(waehrung, "SEN"))
        assertNull(Waehrungsstaerke.labelAnchor(waehrung, "CHE"))
        assertNull(Waehrungsstaerke.labelAnchor(waehrung, "JPN"))
    }

    @Test fun euroAccessionWithoutJump() {
        // Croatia has used the euro since 2023: the years before are converted into euros, the rate to the euro stays near 1
        for (j in 2005..2025) {
            val w = Waehrungsstaerke.valueFor(waehrung, "HRV", "DEU", j)!!
            assertTrue("HRV $j: $w", w in 0.9..1.1)
        }
        assertEquals(1.0, Waehrungsstaerke.valueFor(waehrung, "HRV", "DEU", 2024)!!, 1e-3)
        assertEquals(1.0, Waehrungsstaerke.valueFor(waehrung, "LTU", "DEU", 2010)!!, 0.01)
        // Zimbabwe: new currency 2024, no value across the break
        assertNull(Waehrungsstaerke.nominalPercent(waehrung, "ZWE", "USA", 2025, 5))
    }

    @Test fun realEffectiveRateInTheFile() {
        val r = Waehrungsstaerke.reerStats(waehrung, "CHE")!!
        assertTrue(r.jahr >= 2025)
        assertTrue(r.wert in 50.0..200.0 && r.schnitt in 50.0..200.0)
        assertEquals(100.0, Waehrungsstaerke.reerSeries(waehrung, "DEU").first { it.first == 2010 }.second, 1e-6)
        assertTrue(waehrung.laender.values.count { l -> l.reer.any { it != null } } >= 80)
    }

    @Test fun bigMacFile() {
        assertTrue(bigmac.laender.size >= 50)
        assertTrue(bigmac.tage.first().startsWith("2000") && bigmac.tage.last() >= "2026-07-01")
        val usa = bigmac.laender.getValue("USA")
        assertEquals(0.0, usa.rohDollar.last()!!, 1e-9)
        val euz = bigmac.laender.getValue(BigMac.EURORAUM)
        assertEquals(0.0, euz.rohEuro!!, 1e-9)
        val che = BigMac.forItem(bigmac, "CHE", "CHF")!!.first
        // Raw against the euro: dollar prices in ratio (rounded to per mille in the file)
        assertEquals((che.dollarPreis / euz.dollarPreis - 1.0) * 100.0, che.rohEuro!!, 0.2)
        assertEquals((che.dollarPreis / usa.dollarPreis - 1.0) * 100.0, che.rohDollar.last()!!, 0.2)
        assertTrue(BigMac.euroPrice(bigmac, che)!! > BigMac.euroPrice(bigmac, euz)!!)
        assertEquals(euz.preis, BigMac.euroPrice(bigmac, euz)!!, 1e-9)
        // Only prices and index values from The Economist, no exchange rates and no GDP from third parties
        val roh = asset(BigMac.DATEI).readText(Charsets.UTF_8)
        assertFalse(roh.contains("dollar_ex") || roh.contains("GDP"))
        assertTrue(roh.contains("The Economist") && roh.contains("CC BY 4.0"))
    }

    @Test fun rankingFile() {
        val hdi = Ranglisten.placeFor(rang, Ranglisten.Index.HDI, "DEU")!!
        assertTrue(hdi.von >= 190)
        assertTrue(hdi.rang in 1..15)
        assertTrue(hdi.wert.wert in 0.9..1.0)
        // Rank 1 has the highest value, for the Gini the lowest
        val alleHdi = rang.indizes.getValue(Ranglisten.Index.HDI)
        val bestes = alleHdi.maxByOrNull { it.value.wert }!!.key
        assertEquals(1, Ranglisten.placeFor(rang, Ranglisten.Index.HDI, bestes)!!.rang)
        val gini = rang.indizes.getValue(Ranglisten.Index.GINI).filterKeys { Ranglisten.placeFor(rang, Ranglisten.Index.GINI, it) != null }
        assertEquals(1, Ranglisten.placeFor(rang, Ranglisten.Index.GINI, gini.minByOrNull { it.value.wert }!!.key)!!.rang)
        assertTrue(gini.size >= 140)
        // The WIPO innovation index covers 139 economies, the other indices more than 150 countries
        // The corruption index is loaded at runtime and is not in the file
        val inDatei = Ranglisten.Index.entries.filter { it != Ranglisten.Index.KORRUPTION }
        for (x in inDatei) assertTrue(x.name, (rang.indizes[x]?.size ?: 0) >= if (x == Ranglisten.Index.INNOVATION) 130 else 150)
        val v = Ranglisten.hdiSeries(rang, "DEU")
        assertEquals(1990, v.first().first)
        assertEquals(hdi.wert.wert, v.last().second, 1e-9)
        assertTrue(Ranglisten.indexPlacements(rang, "DEU").size == inDatei.size)
    }

    // ------------------------------------------------------------ Globe

    @Test fun globeLayers() {
        val up = 0xFF00FF00.toInt(); val down = 0xFFFF0000.toInt(); val n = 0xFFCC9900.toInt()
        assertEquals(0f, GlobusFarbe.strengthOf(GlobusModus.PREISNIVEAU, 100.0), 1e-6f)
        assertEquals(-0.5f, GlobusFarbe.strengthOf(GlobusModus.PREISNIVEAU, 70.0), 1e-6f)
        assertEquals(1f, GlobusFarbe.strengthOf(GlobusModus.KKP, 80.0), 1e-6f)
        assertEquals(0f, GlobusFarbe.strengthOf(GlobusModus.HDI, 0.7), 1e-6f)
        // Without a verdict: neutral above, blue below; the HDI in green and red
        assertEquals(n, GlobusFarbe.colorFor(GlobusModus.PREISNIVEAU, 200.0, up, down, n))
        assertEquals(GlobusFarbe.ERHOLUNG, GlobusFarbe.colorFor(GlobusModus.KKP, -90.0, up, down, n))
        assertEquals(n, GlobusFarbe.colorFor(GlobusModus.GINI, 60.0, up, down, n))
        assertEquals(up, GlobusFarbe.colorFor(GlobusModus.HDI, 1.0, up, down, n))
        assertEquals(down, GlobusFarbe.colorFor(GlobusModus.HDI, 0.4, up, down, n))
        assertEquals(GlobusFarbe.OHNE_DATEN, GlobusFarbe.colorFor(GlobusModus.HDI, null, up, down, n))
        assertTrue(GlobusModus.PREISNIVEAU.mitJahr && GlobusModus.KKP.mitJahr && !GlobusModus.HDI.mitJahr)
        // New layers are at the end: stored numbers of the old layers remain valid
        assertEquals(GlobusModus.AKTIEN1950.ordinal + 1, GlobusModus.PREISNIVEAU.ordinal)
    }

    // ------------------------------------------------------------ Maintenance and attribution

    @Test fun filesAreMaintainedAndRecognizedAsValid() {
        for (n in listOf(Waehrungsstaerke.DATEI, BigMac.DATEI, Ranglisten.DATEI)) {
            assertTrue(n in Alter.listedFiles())
            assertEquals(1, Datenbuendel.SCHEMA[n])
            assertTrue(asset(n).length() < 300_000)
            val im = listOf(File("../daten/$n"), File("daten/$n")).first { it.exists() }
            assertEquals(asset(n).readText(Charsets.UTF_8), im.readText(Charsets.UTF_8))
            assertTrue(app.tryfolio.market.Daten.isValidDataFile(n, asset(n).readText(Charsets.UTF_8)))
        }
        assertEquals(Alter.HALBJAHR, Alter.ageProfileFor(BigMac.DATEI))
        assertEquals(Alter.STANDARD, Alter.ageProfileFor(Waehrungsstaerke.DATEI))
    }

    @Test fun mentionInSourceList() {
        val notice = listOf("NOTICE", "../NOTICE").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8).replace(Regex("\\s+"), " ")
        assertTrue(notice.contains("globus/bigmac.json: The Economist, The Big Mac index"))
        assertTrue(notice.contains("Creative Commons Attribution 4.0 International License (https://creativecommons.org/licenses/by/4.0/)"))
        assertTrue(notice.contains("globus/ranglisten.json: UNDP, Human Development Report"))
        assertTrue(notice.contains("Creative Commons Attribution 3.0 IGO license (https://creativecommons.org/licenses/by/3.0/igo/)"))
        assertTrue(notice.contains("globus/waehrung.json: World Bank, World Development Indicators (CC BY 4.0"))
    }
}
