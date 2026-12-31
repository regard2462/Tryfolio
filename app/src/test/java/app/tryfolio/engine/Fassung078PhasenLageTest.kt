package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.MarktLaenderTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class Fassung078PhasenLageTest {
    private val tagMs = 86_400_000L

    // Daily series from steps: from each named day the value applies until the next step, end on the last day.
    private fun levelsOf(bis: Long, vararg s: Pair<Long, Double>): List<Pair<Long, Double>> {
        val aus = ArrayList<Pair<Long, Double>>()
        for (t in s.first().first..bis) aus += t to s.last { it.first <= t }.second
        return aus
    }

    // ------------------------------------------------------------ Phase counter

    @Test fun phaseSituationByShares() {
        assertEquals(listOf(Phasenzaehler.Lage.NICHT, Phasenzaehler.Lage.NICHT, Phasenzaehler.Lage.NICHT, Phasenzaehler.Lage.ABWARTEND, Phasenzaehler.Lage.TEILWEISE, Phasenzaehler.Lage.VOLL, Phasenzaehler.Lage.VOLL, Phasenzaehler.Lage.VOLL), (0..7).map { Phasenzaehler.situationOf(it, 7) })
        assertEquals(listOf(Phasenzaehler.Lage.NICHT, Phasenzaehler.Lage.NICHT, Phasenzaehler.Lage.ABWARTEND, Phasenzaehler.Lage.TEILWEISE, Phasenzaehler.Lage.TEILWEISE, Phasenzaehler.Lage.VOLL, Phasenzaehler.Lage.VOLL), (0..6).map { Phasenzaehler.situationOf(it, 6) })
        assertEquals(listOf(Phasenzaehler.Lage.NICHT, Phasenzaehler.Lage.NICHT, Phasenzaehler.Lage.ABWARTEND, Phasenzaehler.Lage.TEILWEISE, Phasenzaehler.Lage.VOLL, Phasenzaehler.Lage.VOLL), (0..5).map { Phasenzaehler.situationOf(it, 5) })
    }

    @Test fun phasesSeasonAndMeasurementPoint() {
        assertEquals(listOf(11, 12, 1, 2, 3, 4), (1..12).filter { Phasenzaehler.isSeasonPositive(it) }.sortedBy { (it + 1) % 12 })
        val r = listOf(100L to 1.0, 103L to 2.0, 120L to 3.0)
        assertEquals(103L to 2.0, Phasenzaehler.priceAtDay(r, 110))
        assertEquals(120L to 3.0, Phasenzaehler.priceAtDay(r, 115))
        assertEquals(100L to 1.0, Phasenzaehler.priceAtDay(r, 95))
        assertNull(Phasenzaehler.priceAtDay(r, 80))
        assertNull(Phasenzaehler.priceAtDay(r, 131))
        assertNull(Phasenzaehler.lastValueOf(r, 120 + Phasenzaehler.FRISCH + 1))
        assertEquals(103L to 2.0, Phasenzaehler.lastValueOf(r, 119))
    }

    @Test fun phasesCountSevenFactors() {
        val heute = LocalDate.of(2026, 11, 10).toEpochDay()
        val vor1 = heute - 365
        val vor2 = heute - 730
        val start = heute - 800
        val rohstoff = levelsOf(heute, start to 100.0, vor1 - 20 to 120.0, heute - 20 to 108.0)
        val e = Phasenzaehler.Eingaben(
            rendite10 = levelsOf(heute - 1, start to 4.5, heute - 20 to 4.0),
            rendite1 = levelsOf(heute - 1, start to 4.0, heute - 20 to 4.2),
            euroDollar = levelsOf(heute, start to 1.10, heute - 20 to 1.05),
            rohstoffe = List(4) { rohstoff },
            oel = levelsOf(heute, start to 80.0, heute - 20 to 88.0),
            heute = heute,
        )
        assertTrue(vor2 > start)
        val r = Phasenzaehler.evaluate(e)!!
        val z = r.zeilen.associateBy { it.groesse }
        assertEquals(Phasenzaehler.Groesse.entries.toSet(), z.keys)
        // Commodities 108 against 120 a year ago; a year ago 120 against 100
        assertEquals(-10.0, z[Phasenzaehler.Groesse.ROHSTOFFE]!!.wert, 1e-9)
        assertTrue(z[Phasenzaehler.Groesse.ROHSTOFFE]!!.positiv)
        assertEquals(14.0, z[Phasenzaehler.Groesse.RELATIVZINS]!!.wert, 1e-9)
        assertEquals(-15.5, z[Phasenzaehler.Groesse.RELATIVZINS]!!.vorjahr!!, 1e-9)
        assertTrue(z[Phasenzaehler.Groesse.RELATIVZINS]!!.positiv)
        assertEquals(-0.2, z[Phasenzaehler.Groesse.ZINSSTRUKTUR]!!.wert, 1e-9)
        assertEquals(0.5, z[Phasenzaehler.Groesse.ZINSSTRUKTUR]!!.vorjahr!!, 1e-9)
        assertFalse(z[Phasenzaehler.Groesse.ZINSSTRUKTUR]!!.positiv)
        assertTrue(z[Phasenzaehler.Groesse.RENDITE]!!.positiv)
        assertEquals(heute - 1, z[Phasenzaehler.Groesse.RENDITE]!!.tag)
        assertEquals((1.10 / 1.05 - 1) * 100, z[Phasenzaehler.Groesse.DOLLAR]!!.wert, 1e-9)
        assertTrue(z[Phasenzaehler.Groesse.DOLLAR]!!.positiv)
        assertEquals(10.0, z[Phasenzaehler.Groesse.OEL]!!.wert, 1e-9)
        assertFalse(z[Phasenzaehler.Groesse.OEL]!!.positiv)
        assertTrue(z[Phasenzaehler.Groesse.SAISON]!!.positiv)
        assertEquals(5, r.positiv)
        assertEquals(Phasenzaehler.Lage.VOLL, r.lage)
    }

    @Test fun phasesWithoutDataOrWithStaleData() {
        val heute = LocalDate.of(2026, 6, 15).toEpochDay()
        val start = heute - 800
        val leer = emptyList<Pair<Long, Double>>()
        // Yields only: yield curve, yield, season, so below the minimum number
        val nurZins = Phasenzaehler.Eingaben(levelsOf(heute, start to 4.0), levelsOf(heute, start to 3.0), leer, emptyList(), leer, heute)
        assertNull(Phasenzaehler.evaluate(nurZins))
        // Three commodities are not enough for the basket; with dollar and oil it is five measures
        val rohstoff = levelsOf(heute, start to 100.0)
        val knapp = Phasenzaehler.Eingaben(
            levelsOf(heute, start to 4.0), levelsOf(heute, start to 3.0), levelsOf(heute, start to 1.1), List(3) { rohstoff }, levelsOf(heute, start to 80.0), heute,
        )
        val r = Phasenzaehler.evaluate(knapp)!!
        assertEquals(5, r.zeilen.size)
        assertTrue(r.zeilen.none { it.groesse == Phasenzaehler.Groesse.ROHSTOFFE || it.groesse == Phasenzaehler.Groesse.RELATIVZINS })
        // June: season negative; unchanged yield, dollar and oil do not count as positive; only the yield curve
        assertEquals(1, r.positiv)
        assertEquals(Phasenzaehler.Lage.NICHT, r.lage)
        // Series that end two months ago no longer count
        val alt = Phasenzaehler.Eingaben(
            levelsOf(heute - 60, start to 4.0), levelsOf(heute - 60, start to 3.0), levelsOf(heute - 60, start to 1.1), List(4) { levelsOf(heute - 60, start to 100.0) },
            levelsOf(heute - 60, start to 80.0), heute,
        )
        assertNull(Phasenzaehler.evaluate(alt))
    }

    // ------------------------------------------------------------ Price and volume

    @Test fun priceVolumeZones() {
        assertEquals(KursUmsatz.Zone.KAUFZONE, KursUmsatz.zone(-8.0, -20.0, 25.0))
        assertEquals(KursUmsatz.Zone.FRUEHER_AUFSCHWUNG, KursUmsatz.zone(6.0, -10.0, -15.0))
        assertEquals(KursUmsatz.Zone.VERKAUFSZONE, KursUmsatz.zone(6.0, 30.0, 15.0))
        assertEquals(KursUmsatz.Zone.FRUEHER_ABSCHWUNG, KursUmsatz.zone(-4.0, 10.0, -12.0))
        // Rise with high volume, but negative over twelve months: no zone
        assertEquals(KursUmsatz.Zone.KEINE, KursUmsatz.zone(6.0, -5.0, 15.0))
        assertEquals(KursUmsatz.Zone.KEINE, KursUmsatz.zone(1.0, 20.0, 30.0))
        assertEquals(KursUmsatz.Zone.KEINE, KursUmsatz.zone(6.0, 20.0, 5.0))
    }

    @Test fun priceVolumeFromCandles() {
        val n = KursUmsatz.KURZ + KursUmsatz.LANG + 1
        // Price 100, up to 110 in the last 63 days; volume before 100, lately 80
        val kerzen = (0 until n).map { i ->
            val jung = i >= n - KursUmsatz.KURZ
            val kurs = if (jung) 110.0 else 100.0
            Candle(i * tagMs, kurs, kurs, kurs, kurs, if (jung) 80.0 else 100.0)
        }
        val heute = n.toLong()
        val e = KursUmsatz.evaluate(kerzen, heute)!!
        assertEquals(10.0, e.kurs, 1e-9)
        assertEquals(10.0, e.kursLang, 1e-9)
        assertEquals(-20.0, e.umsatz, 1e-9)
        assertEquals(KursUmsatz.Zone.FRUEHER_AUFSCHWUNG, e.zone)
        assertEquals((n - 1) * tagMs, e.tag)
        // The current day does not count: with it one day is missing
        assertNull(KursUmsatz.evaluate(kerzen, heute - 1))
        // Without volume no statement
        assertNull(KursUmsatz.evaluate(kerzen.map { it.copy(volume = 0.0) }, heute))
    }

    // ------------------------------------------------------------ 16-week rhythm

    @Test fun rhythmAnchor() {
        fun dayOf(j: Int, m: Int, t: Int) = LocalDate.of(j, m, t).toEpochDay()
        assertEquals(16, Rhythmus16.weekOf(dayOf(1987, 10, 19)))
        assertEquals(16, Rhythmus16.weekOf(dayOf(1987, 10, 25)))
        assertEquals(1, Rhythmus16.weekOf(dayOf(1987, 10, 26)))
        assertEquals(2, Rhythmus16.weekOf(dayOf(1987, 11, 2)))
        // 1,472 weeks after 19.10.1987
        assertEquals(16, Rhythmus16.weekOf(dayOf(2016, 1, 4)))
        assertEquals(1, Rhythmus16.weekOf(dayOf(2016, 1, 11)))
        assertEquals(15, Rhythmus16.weekOf(dayOf(1987, 10, 12)))
        assertEquals(java.time.DayOfWeek.MONDAY, LocalDate.ofEpochDay(Rhythmus16.ANKER).dayOfWeek)
    }

    @Test fun rhythmCountsOnlyInvestedWeeks() {
        val wochen = 640
        // Friday close per week: plus 2 % in weeks 13 to 15, otherwise minus 0.1 %
        val kurse = ArrayList<Pair<Long, Double>>()
        var k = 100.0
        kurse += Rhythmus16.ANKER - 3 to k
        for (w in 0 until wochen) {
            val freitag = Rhythmus16.ANKER + w * 7L + 4
            k *= if (Rhythmus16.weekOf(freitag) in Rhythmus16.INVESTIERT) 1.02 else 0.999
            kurse += freitag to k
        }
        val heute = Rhythmus16.ANKER + wochen * 7L
        val r = Rhythmus16.evaluate(kurse, heute)!!
        assertEquals(wochen, r.wochen)
        val investiert = wochen / 16 * 3
        assertEquals(Math.pow(1.02, investiert.toDouble()), r.strategie, 1e-6)
        assertEquals(k / 100.0, r.halten, 1e-9)
        assertTrue(r.strategie > r.halten)
        assertEquals(3.0 / 16, r.anteilZeit, 1e-9)
        assertEquals(1.0, r.imPlus, 1e-9)
        assertTrue(r.beste in Rhythmus16.INVESTIERT)
        assertFalse(r.schwaechste in Rhythmus16.INVESTIERT)
        assertEquals(Math.pow(0.999, (wochen / 16).toDouble()), r.jeWoche[0], 1e-9)
        assertTrue(r.strategieJahr > r.haltenJahr)
        // The current week stays out
        assertEquals(wochen - 1, Rhythmus16.evaluate(kurse, heute - 1)!!.wochen)
        // Series too short
        assertNull(Rhythmus16.evaluate(kurse.take(Rhythmus16.MINDEST_WOCHEN), heute))
    }

    // ------------------------------------------------------------ Debt sustainability

    // Excerpt of the bundled file (World Bank, state 12.11.2026)
    private val ausschnitt = """{"stand":"2026-11-12","schema":1,"l":{"ARG":{"e":[2024,16.86],"z":[2024,8.462],"k":[2024,164.4],"w":[2024,203.5],"r":[2025,6.002]},"DEU":{"e":[2024,29.37],"z":[2024,2.48],"w":[2024,2.599],"r":[2025,11.33]},"JPN":{"w":[2025,4.656],"r":[2025,30.92]},"TUR":{"e":[2024,31.46],"z":[2024,11.66],"k":[2024,114.5],"w":[2024,64.58],"r":[2025,11.62]},"USA":{"e":[2024,17.78],"z":[2024,20.29],"w":[2024,5.345],"r":[2025,4.503]}}}"""

    @Test fun debtParsingAndCalculation() {
        val d = Schuldenlast.readFrom(ausschnitt)!!
        assertEquals("2026-11-12", d.stand)
        assertEquals(5, d.laender.size)
        assertNull(d.laender["JPN"]!!.einnahmen)
        val usa = Schuldenlast.calculateIt(d.laender["USA"]!!) { 120.0 }.associateBy { it.art }
        assertEquals(120.0 / 17.78 * 100, usa[Schuldenlast.Art.SCHULDEN_EINNAHMEN]!!.wert, 1e-9)
        assertEquals(20.29, usa[Schuldenlast.Art.ZINS_EINNAHMEN]!!.wert, 1e-9)
        // Interest on the debt: 20.29 % of 17.78 % of GDP divided by 120 % of GDP
        val zins = 20.29 * 17.78 / 100 / 120.0 * 100
        assertEquals(zins, usa[Schuldenlast.Art.ZINS_WACHSTUM]!!.a!!, 1e-9)
        assertEquals(zins - 5.345, usa[Schuldenlast.Art.ZINS_WACHSTUM]!!.wert, 1e-9)
        assertEquals(Fruehwarnung.Ampel.GRUEN, usa[Schuldenlast.Art.ZINS_WACHSTUM]!!.ampel)
        assertEquals(4.503 / 120.0 * 100, usa[Schuldenlast.Art.RESERVEN]!!.wert, 1e-9)
        assertNull(usa[Schuldenlast.Art.KURZFRISTIG])
        assertEquals(2024, usa[Schuldenlast.Art.SCHULDEN_EINNAHMEN]!!.jahr)
        // Short-term external debt above the reserves
        val arg = Schuldenlast.calculateIt(d.laender["ARG"]!!) { 85.0 }.associateBy { it.art }
        assertEquals(Fruehwarnung.Ampel.ROT, arg[Schuldenlast.Art.KURZFRISTIG]!!.ampel)
        // Without a debt ratio only the metrics without debt remain
        val ohne = Schuldenlast.calculateIt(d.laender["TUR"]!!) { null }.map { it.art }
        assertEquals(listOf(Schuldenlast.Art.ZINS_EINNAHMEN, Schuldenlast.Art.KURZFRISTIG), ohne)
        // Interest above growth: red
        val teuer = Schuldenlast.Land(Schuldenlast.Wert(2024, 20.0), Schuldenlast.Wert(2024, 30.0), Schuldenlast.Wert(2024, 2.0), null, null)
        assertEquals(Fruehwarnung.Ampel.ROT, Schuldenlast.calculateIt(teuer) { 100.0 }.first { it.art == Schuldenlast.Art.ZINS_WACHSTUM }.ampel)
        assertNull(Schuldenlast.readFrom("{}"))
        assertNull(Schuldenlast.readFrom("""{"stand":"heute","l":{"DEU":{}}}"""))
    }

    @Test fun debtTrafficLightByThirds() {
        val alle = (1..30).map { it.toDouble() }
        assertEquals(Fruehwarnung.Ampel.GRUEN, Schuldenlast.tercileLight(5.0, alle, true))
        assertEquals(Fruehwarnung.Ampel.GELB, Schuldenlast.tercileLight(15.0, alle, true))
        assertEquals(Fruehwarnung.Ampel.ROT, Schuldenlast.tercileLight(28.0, alle, true))
        assertEquals(Fruehwarnung.Ampel.ROT, Schuldenlast.tercileLight(5.0, alle, false))
        assertEquals(Fruehwarnung.Ampel.GRUEN, Schuldenlast.tercileLight(28.0, alle, false))
        assertNull(Schuldenlast.tercileLight(5.0, alle.take(29), true))
        // Table: 30 countries with rising interest expenses, equal revenue and debt
        val l = (1..30).joinToString(",") { i -> "\"L%02d\":{\"e\":[2024,20],\"z\":[2024,$i],\"w\":[2024,50],\"r\":[2024,$i]}".format(i) }
        val t = Schuldenlast.tableOf(Schuldenlast.readFrom("""{"stand":"2026-11-12","l":{$l}}""")!!) { _, _ -> 60.0 }
        fun trafficLightOf(land: String, art: Schuldenlast.Art) = t[land]!!.first { it.art == art }.ampel
        assertEquals(Fruehwarnung.Ampel.GRUEN, trafficLightOf("L01", Schuldenlast.Art.ZINS_EINNAHMEN))
        assertEquals(Fruehwarnung.Ampel.ROT, trafficLightOf("L30", Schuldenlast.Art.ZINS_EINNAHMEN))
        // Many reserves are the smaller burden
        assertEquals(Fruehwarnung.Ampel.ROT, trafficLightOf("L01", Schuldenlast.Art.RESERVEN))
        assertEquals(Fruehwarnung.Ampel.GRUEN, trafficLightOf("L30", Schuldenlast.Art.RESERVEN))
        // Equal values for all: nobody is lighter, so green
        assertEquals(Fruehwarnung.Ampel.GRUEN, trafficLightOf("L15", Schuldenlast.Art.SCHULDEN_EINNAHMEN))
        assertEquals(Fruehwarnung.Ampel.GRUEN, trafficLightOf("L15", Schuldenlast.Art.ZINS_WACHSTUM))
    }

    private fun fileOf(vararg orte: String): File = orte.map { File(it) }.first { it.exists() }

    @Test fun debtFileIsMaintained() {
        val n = Schuldenlast.DATEI
        val asset = fileOf("src/main/assets/$n", "../app/src/main/assets/$n")
        assertTrue(asset.length() < 300_000)
        val text = asset.readText(Charsets.UTF_8)
        val d = Schuldenlast.readFrom(text)!!
        assertTrue(d.laender.size > 150)
        assertNotNull(d.laender["DEU"]!!.einnahmen)
        assertTrue(d.laender.values.count { it.zinsen != null } > 100)
        assertTrue(n in Alter.listedFiles())
        assertEquals(Alter.STANDARD, Alter.ageProfileFor(n))
        assertEquals(1, Datenbuendel.SCHEMA[n])
        assertTrue(app.tryfolio.market.Daten.isValidDataFile(n, text))
        assertFalse(app.tryfolio.market.Daten.isValidDataFile(n, "{}"))
        assertTrue(fileOf("tools/daten/dateien.json", "../tools/daten/dateien.json").readText(Charsets.UTF_8).contains("\"name\": \"$n\""))
        val notice = fileOf("NOTICE", "../NOTICE").readText(Charsets.UTF_8).replace(Regex("\\s+"), " ")
        assertTrue(notice.contains("globus/schulden.json: World Bank, World Development Indicators (CC BY 4.0"))
    }

    // ------------------------------------------------------------ Texts

    @Test fun textsInBothLanguages() {
        val de = MarktLaenderTexte.keyOf(true)
        assertEquals(de, MarktLaenderTexte.keyOf(false))
        val noetig = Phasenzaehler.Lage.entries.map { "pz.lage." + it.name } +
            Phasenzaehler.Groesse.entries.flatMap { listOf("pz.${it.name}.0", "pz.${it.name}.1") } +
            KursUmsatz.Zone.entries.map { "ku.zone." + it.name } +
            Schuldenlast.Art.entries.flatMap { listOf("sl." + it.name, "sl.info." + it.name) }
        for (k in noetig) assertTrue(k, k in de)
        for (sprache in listOf(true, false)) for (k in de) {
            val t = MarktLaenderTexte.text(sprache, k, emptyList())
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains('—') || t.contains('–') || t.contains('?'))
        }
        assertEquals("5 von 7 positiv", MarktLaenderTexte.text(true, "pz.zahl", listOf("5", "7")))
        assertEquals("", MarktLaenderTexte.text(true, "gibt.es.nicht", emptyList()))
    }
}
