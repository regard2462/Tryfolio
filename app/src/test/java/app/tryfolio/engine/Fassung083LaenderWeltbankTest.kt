package app.tryfolio.engine

import app.tryfolio.engine.Laender083.Gruppe
import app.tryfolio.engine.Laender083.Kennzahl
import app.tryfolio.i18n.Laender083Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// World Bank rows in the country sheet (0.83): parser and selection against real, shortened responses of the World Bank API
// (fetch of 24.11.2026 with the same parameters as the app, mrnev=1; src/test/resources/laender083). The numbers of the
// sample come from the API and match the WDI download of 23.11.2026.
class Fassung083LaenderWeltbankTest {

    private val jetzt = 1_795_000_000_000L
    private val jetztJahr = 2026

    private fun fixtureData(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/laender083/$name.json")) { "Fixture fehlt: $name" }.readBytes().toString(Charsets.UTF_8)

    private fun seriesOf(kennung: String): Weltbank.Reihe = checkNotNull(Weltbank.readFrom(kennung, fixtureData(kennung), jetzt)) { kennung }

    private val alle: Map<String, Weltbank.Reihe?> by lazy { Kennzahl.entries.associate { it.kennung to seriesOf(it.kennung) } }

    private fun valueFor(kennung: String, a3: String): Weltbank.Wert = checkNotNull(seriesOf(kennung).werte[a3]) { "$kennung $a3" }

    private fun checkOutput(kennung: String, a3: String, jahr: Int, erwartet: Double) {
        val w = valueFor(kennung, a3)
        assertEquals("$kennung $a3 Jahr", jahr, w.jahr)
        assertEquals("$kennung $a3 Wert", erwartet, w.wert, Math.abs(erwartet) * 1e-9)
    }

    @Test
    fun marketCapInDollarsForFiveCountries() {
        val k = "CM.MKT.LCAP.CD"
        checkOutput(k, "USA", 2025, 68937866210000.0)
        checkOutput(k, "DEU", 2025, 2898631590000.0)
        checkOutput(k, "CHN", 2025, 15508858500000.0)
        checkOutput(k, "BRA", 2025, 871436530000.0)
        checkOutput(k, "ZAF", 2025, 1397929390000.0)
    }

    @Test
    fun badLoansWithDifferentYears() {
        val k = "FB.AST.NPER.ZS"
        checkOutput(k, "USA", 2025, 0.960307384017485)
        checkOutput(k, "DEU", 2025, 1.89057945686605)
        // China and South Africa deliver 2024, the World Bank keeps the latest year per country
        checkOutput(k, "CHN", 2024, 1.50455245481593)
        checkOutput(k, "BRA", 2025, 3.87755027454783)
        checkOutput(k, "ZAF", 2024, 4.53555112448807)
    }

    @Test
    fun savingsRateForFiveCountries() {
        val k = "NY.GNS.ICTR.ZS"
        checkOutput(k, "USA", 2024, 16.5919955049511)
        checkOutput(k, "DEU", 2025, 26.3281394613557)
        checkOutput(k, "CHN", 2024, 42.7150109198495)
        checkOutput(k, "BRA", 2025, 14.4155934935691)
        checkOutput(k, "ZAF", 2025, 12.9070529373513)
    }

    @Test
    fun negativeValueStaysNegative() {
        checkOutput("BX.PEF.TOTL.CD.WD", "DEU", 2025, -18321548527.2421)
        checkOutput("BX.PEF.TOTL.CD.WD", "BRA", 2025, -4950741337.67)
        checkOutput("BX.PEF.TOTL.CD.WD", "USA", 2025, 748760000000.0)
    }

    @Test
    fun countryWithoutValueGetsNoRow() {
        // USA and Germany report no external debt (the World Bank keeps the series only for low and middle income countries)
        for (a3 in listOf("USA", "DEU")) {
            val z = Laender083.linesFor(Gruppe.SCHULDEN, a3, alle, jetztJahr).map { it.kennzahl }
            assertEquals(listOf(Kennzahl.FAULE_KREDITE, Kennzahl.BANKEIGENKAPITAL, Kennzahl.PRIVATKREDITE), z)
        }
        val za = Laender083.linesFor(Gruppe.SCHULDEN, "ZAF", alle, jetztJahr).map { it.kennzahl }
        assertEquals(Kennzahl.entries.filter { it.gruppe == Gruppe.SCHULDEN }, za)
        // country that appears in no series
        assertTrue(Laender083.linesFor(Gruppe.STRUKTUR, "XXX", alle, jetztJahr).isEmpty())
        // series missing entirely (fetch failed)
        assertTrue(Laender083.linesFor(Gruppe.STRUKTUR, "USA", mapOf("CM.MKT.LCAP.CD" to null), jetztJahr).isEmpty())
        assertTrue(Laender083.linesFor(Gruppe.STRUKTUR, "USA", emptyMap(), jetztJahr).isEmpty())
    }

    @Test
    fun aggregatesLikeEuroAreaNeverAppear() {
        val lcap = seriesOf("CM.MKT.LCAP.CD")
        // the parser keeps the aggregate (euro area with year 2018, world), the rows leave it out
        assertNotNull(lcap.werte["EMU"])
        assertEquals(2018, lcap.werte.getValue("EMU").jahr)
        assertNotNull(lcap.werte["WLD"])
        for (a3 in listOf("EMU", "WLD", "EUU", "OED", "HIC")) {
            assertTrue(a3, Laender083.linesFor(Gruppe.STRUKTUR, a3, alle, 2019).isEmpty())
            assertTrue(a3, Laender083.linesFor(Gruppe.SCHULDEN, a3, alle, 2019).isEmpty())
        }
        // real countries are not in the list of aggregates
        for (a3 in listOf("USA", "DEU", "CHN", "BRA", "ZAF", "HKG", "XKX", "TWN", "PSE", "ERI", "CAF", "CHI")) assertFalse(a3, a3 in Laender083.AGGREGATE)
    }

    @Test
    fun oldYearsAreDropped() {
        // real responses: Central African Republic savings rate 1994, Eritrea debt service 2000, Afghanistan equity inflow 1989
        assertEquals(1994, valueFor("NY.GNS.ICTR.ZS", "CAF").jahr)
        assertEquals(2000, valueFor("DT.TDS.DECT.EX.ZS", "ERI").jahr)
        assertEquals(1989, valueFor("BX.PEF.TOTL.CD.WD", "AFG").jahr)
        assertTrue(Laender083.linesFor(Gruppe.STRUKTUR, "CAF", alle, jetztJahr).none { it.kennzahl == Kennzahl.SPARQUOTE })
        assertTrue(Laender083.linesFor(Gruppe.SCHULDEN, "ERI", alle, jetztJahr).none { it.kennzahl == Kennzahl.AUSLANDSSCHULDENDIENST })
        assertTrue(Laender083.linesFor(Gruppe.STRUKTUR, "AFG", alle, jetztJahr).none { it.kennzahl == Kennzahl.AKTIENZUFLUSS })
        // limit: ten years old stays, eleven years are dropped
        fun mit(jahr: Int) = mapOf("NE.TRD.GNFS.ZS" to Weltbank.Reihe("NE.TRD.GNFS.ZS", jetzt, mapOf("AAA" to Weltbank.Wert(jahr, 55.0))))
        assertEquals(1, Laender083.linesFor(Gruppe.STRUKTUR, "AAA", mit(2016), jetztJahr).size)
        assertEquals(0, Laender083.linesFor(Gruppe.STRUKTUR, "AAA", mit(2015), jetztJahr).size)
    }

    @Test
    fun nullAndNonNumericValuesAreSkipped() {
        // real response without mrnev (three years per country): Germany and the USA deliver null, South Africa values
        val r = checkNotNull(Weltbank.readFrom("DT.DOD.DECT.CD", fixtureData("DT.DOD.DECT.CD.mehrjahre"), jetzt))
        assertNull(r.werte["DEU"])
        assertNull(r.werte["USA"])
        assertEquals(2025, r.werte.getValue("ZAF").jahr)
        assertEquals(206342569071.8, r.werte.getValue("ZAF").wert, 1.0)
        // non-finite values reach no row
        val nan = mapOf("NE.GDI.TOTL.ZS" to Weltbank.Reihe("NE.GDI.TOTL.ZS", jetzt, mapOf("AAA" to Weltbank.Wert(2025, Double.NaN))))
        assertTrue(Laender083.linesFor(Gruppe.STRUKTUR, "AAA", nan, jetztJahr).isEmpty())
        // zero as a number is a value (trade volume 0 exists, null as missing value does not)
        val nullWert = mapOf("NE.GDI.TOTL.ZS" to Weltbank.Reihe("NE.GDI.TOTL.ZS", jetzt, mapOf("AAA" to Weltbank.Wert(2025, 0.0))))
        assertEquals(1, Laender083.linesFor(Gruppe.STRUKTUR, "AAA", nullWert, jetztJahr).size)
    }

    @Test
    fun rowsInFixedOrderWithYear() {
        val z = Laender083.linesFor(Gruppe.STRUKTUR, "DEU", alle, jetztJahr)
        assertEquals(Kennzahl.entries.filter { it.gruppe == Gruppe.STRUKTUR }, z.map { it.kennzahl })
        assertTrue(z.all { it.jahr in 2020..2025 })
        assertEquals(78.5128112199127, z.first { it.kennzahl == Kennzahl.HANDELSOFFENHEIT }.wert, 1e-9)
    }

    @Test
    fun noDuplicationWithExistingMetricsAndFetchCount() {
        // market cap to GDP and direct investment exist already and do not appear again
        val vorhanden = LaenderMarkt.Kennzahl.entries.mapNotNull { it.weltbank }.toSet()
        for (k in Kennzahl.entries) assertFalse(k.kennung, k.kennung in vorhanden)
        assertEquals(11, Kennzahl.entries.size)
        // at most six fetches per section, loaded only when the section appears in the sheet
        assertEquals(6, Laender083.countryIds(Gruppe.STRUKTUR).size)
        assertEquals(5, Laender083.countryIds(Gruppe.SCHULDEN).size)
        assertEquals(Laender083.countryIds(Gruppe.STRUKTUR).size + Laender083.countryIds(Gruppe.SCHULDEN).size, Kennzahl.entries.map { it.kennung }.toSet().size)
    }

    @Test
    fun dollarAmountsStayInDollars() {
        fun compacted(v: Double) = if (v >= 1e12) String.format(java.util.Locale.US, "%.2f tn", v / 1e12) else String.format(java.util.Locale.US, "%.2f bn", v / 1e9)
        assertEquals("68.94 tn \$", Laender083.dollarText(68937866210000.0, true, ::compacted))
        assertEquals("\$68.94 tn", Laender083.dollarText(68937866210000.0, false, ::compacted))
        assertEquals("−18.32 bn \$", Laender083.dollarText(-18321548527.2421, true, ::compacted))
        assertEquals("−\$18.32 bn", Laender083.dollarText(-18321548527.2421, false, ::compacted))
        assertEquals("0.00 bn \$", Laender083.dollarText(-1.0, true, ::compacted))
    }

    @Test
    fun everyMetricHasTextInBothLanguages() {
        for (k in Kennzahl.entries) {
            for (deutsch in listOf(true, false)) {
                assertTrue("${k.name} lb $deutsch", Laender083Texte.text(deutsch, "lb." + k.name).isNotBlank())
                assertTrue("${k.name} info $deutsch", Laender083Texte.text(deutsch, "info." + k.name).isNotBlank())
            }
        }
        assertEquals(Laender083Texte.keyOf(true), Laender083Texte.keyOf(false))
        assertTrue(Laender083Texte.text(true, "sipri.hinweis").contains("SIPRI Military Expenditure Database"))
        assertTrue(Laender083Texte.text(false, "sipri.hinweis").contains("SIPRI Military Expenditure Database"))
        assertEquals("SIPRI Military Expenditure Database", Laender083Texte.text(true, "sipri.quelle"))
    }
}
