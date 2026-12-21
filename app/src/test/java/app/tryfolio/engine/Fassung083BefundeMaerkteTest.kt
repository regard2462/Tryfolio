package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.GlobusGesamt.Art
import app.tryfolio.engine.GlobusGesamt.Bereich
import app.tryfolio.engine.Wirkungskette.Region
import app.tryfolio.engine.Wirkungskette.Urteil
import app.tryfolio.engine.Wirkungskette.ZeilenArt
import app.tryfolio.market.MarketApi
import app.tryfolio.market.NasdaqKalender.Wirtschaftstermin
import app.tryfolio.market.YahooBranche
import app.tryfolio.ui.worldRegionColorIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// [0.83] targeted checks for the B3 findings 6 to 12 (markets, industries, countries).
class Fassung083BefundeMaerkteTest {

    private val tag = LocalDate.of(2026, 11, 6)

    private fun dateOfEvent(land: String, name: String, ist: String, erw: String, vor: String? = null) =
        Wirtschaftstermin(tag.toEpochDay(), 8 * 60 + 30, land, name, ist, erw, vor)

    private fun candlesFor(tg: LocalDate, davor: Double, danach: Double): List<Candle> {
        val ms = tg.toEpochDay() * 86_400_000L + 14 * 3_600_000L
        return listOf(
            Candle(ms - 2 * 86_400_000L, davor, davor, davor, davor),
            Candle(ms - 86_400_000L, davor, davor, davor, davor),
            Candle(ms, danach, danach, danach, danach),
        )
    }

    private fun pricesOf(v: Map<String, Pair<Double, Double>>) = v.mapValues { (_, p) -> candlesFor(tag, p.first, p.second) }

    // finding 6a: mixed euro news (e.g. France + Germany) show "Euro Zone" instead of "France"
    @Test
    fun impactChainDisplayCountryForMixedEuroArea() {
        val gemischt = Wirkungskette.statementOf(
            tag.toEpochDay(), Region.EURO,
            listOf(
                dateOfEvent("France", "French GDP", "0.5%", "0.2%"),
                dateOfEvent("Germany", "HCOB Germany Composite PMI", "52.0", "50.5"),
            ),
        )!!
        assertEquals("France", gemischt.kopf!!.land)
        assertEquals("Euro Zone", Wirkungskette.statementCountry(gemischt))

        val nurDe = Wirkungskette.statementOf(
            tag.toEpochDay(), Region.EURO,
            listOf(dateOfEvent("Germany", "HCOB Germany Composite PMI", "52.0", "50.5")),
        )!!
        assertEquals("Germany", Wirkungskette.statementCountry(nurDe))
    }

    // finding 6b: no Urteil.PASST on clear absolute counter-movement of the sectors or broad indices
    @Test
    fun impactChainNoFitOnAbsoluteCounterMove() {
        val stark = Wirkungskette.statementOf(
            tag.toEpochDay(), Region.US,
            listOf(dateOfEvent("United States", "Nonfarm Payrolls", "165K", "65K", "60K")),
        )!!
        // S&P 500 falls -2.5 %, supported sectors also fall clearly (-1.5 % / -1.6 %), but are better relative to the S&P 500
        val k = pricesOf(
            mapOf(
                "^TNX" to (4.80 to 4.86),
                "DX-Y.NYB" to (101.0 to 101.4),
                "^GSPC" to (100.0 to 97.5),
                "^NDX" to (100.0 to 96.5),
                "^RUT" to (100.0 to 96.5),
                "XLK" to (100.0 to 96.5),
                "XLRE" to (100.0 to 96.8),
                "XLU" to (100.0 to 96.9),
                "XLF" to (100.0 to 98.5),
                "XLY" to (100.0 to 98.4),
                "XLI" to (100.0 to 98.4),
            ),
        )
        val r = Wirkungskette.marketReaction(stark, k)
        assertEquals(Urteil.GEMISCHT, r.urteil)

        // purely positive chain (low inflation): broad indices fall clearly -> no PASST
        val inflationNiedrig = Wirkungskette.statementOf(
            tag.toEpochDay(), Region.US,
            listOf(dateOfEvent("United States", "Core CPI", "0.1%", "0.3%", "0.3%")),
        )!!
        val kFall = pricesOf(
            mapOf(
                "^TNX" to (4.80 to 4.72),
                "DX-Y.NYB" to (101.0 to 100.5),
                "^GSPC" to (100.0 to 98.5),
                "^NDX" to (100.0 to 98.6),
                "^RUT" to (100.0 to 98.8),
            ),
        )
        assertEquals(Urteil.GEMISCHT, Wirkungskette.marketReaction(inflationNiedrig, kFall).urteil)
    }

    // finding 6c: ^RUT does not appear twice as index "Russell 2000" and sector "Small Caps"
    @Test
    fun impactChainNoRutDuplication() {
        val stark = Wirkungskette.statementOf(
            tag.toEpochDay(), Region.US,
            listOf(dateOfEvent("United States", "Nonfarm Payrolls", "165K", "65K", "60K")),
        )!!
        val k = pricesOf(
            mapOf(
                "^GSPC" to (100.0 to 100.5),
                "^NDX" to (100.0 to 100.2),
                "^RUT" to (100.0 to 99.5),
            ),
        )
        val r = Wirkungskette.marketReaction(stark, k)
        assertTrue(r.zeilen.any { it.art == ZeilenArt.SEKTOR && it.schluessel == "KLEINWERTE" })
        assertFalse(r.zeilen.any { it.art == ZeilenArt.INDEX && it.schluessel == "^RUT" })

        // in a chain without KLEINWERTE (e.g. SCHWACH) ^RUT stays visible as an index
        val schwach = Wirkungskette.statementOf(
            tag.toEpochDay(), Region.US,
            listOf(dateOfEvent("United States", "Nonfarm Payrolls", "20K", "65K", "60K")),
        )!!
        val rSchwach = Wirkungskette.marketReaction(schwach, k)
        assertFalse(rSchwach.zeilen.any { it.art == ZeilenArt.SEKTOR && it.schluessel == "KLEINWERTE" })
        assertTrue(rSchwach.zeilen.any { it.art == ZeilenArt.INDEX && it.schluessel == "^RUT" })
    }

    // finding 8: Reddit exclusion list contains DTE and AM
    @Test
    fun noApeStockContainsDteAndAm() {
        val liste = MarketApi().APE_KEIN_WERT
        assertTrue("DTE" in liste)
        assertTrue("AM" in liste)
    }

    // finding 10: stable color assignment by economic area code instead of list index
    @Test
    fun worldRegionColorIndexIsStable() {
        val usa = worldRegionColorIndex("USA", fallback = 0)
        val ind = worldRegionColorIndex("IND", fallback = 0)
        assertNotEquals(usa, ind)
        assertEquals(usa, worldRegionColorIndex("USA", fallback = 4))
        assertEquals(ind, worldRegionColorIndex("IND", fallback = 4))
        assertEquals(worldRegionColorIndex("CHN", fallback = 9), worldRegionColorIndex("CHN", fallback = 1))
    }

    // finding 11: duplicate fund classes with truncated or spelled-out share class suffix are deduplicated
    @Test
    fun yahooIndustryDeduplicatesFundClasses() {
        assertEquals("Fidelity Advisor OTC Fund", YahooBranche.fundBaseName("Fidelity Advisor OTC Fund - Cla"))
        assertEquals("Fidelity Advisor OTC Fund", YahooBranche.fundBaseName("Fidelity Advisor OTC Fund - Class I"))
        assertEquals("Vanguard Tech Index Fund", YahooBranche.fundBaseName("Vanguard Tech Index Fund Admiral Shares"))

        val body = """{"data":{"name":"Technology","topCompanies":[{"symbol":"AAPL","name":"Apple Inc.","marketWeight":{"raw":0.20}}],
            "industries":[],"topETFs":[],"topMutualFunds":[
                {"symbol":"FOCPX","name":"Fidelity Advisor OTC Fund - Cla"},
                {"symbol":"FOCTX","name":"Fidelity Advisor OTC Fund - Cla"},
                {"symbol":"FOCIX","name":"Fidelity Advisor OTC Fund - Class I"},
                {"symbol":"FSPTX","name":"Fidelity Select Technology Portfolio"}
            ]}}"""
        val blatt = YahooBranche.readFrom(body)!!
        assertEquals(listOf("Fidelity Advisor OTC Fund", "Fidelity Select Technology Portfolio"), blatt.fonds.map { it.name })
        assertEquals(listOf("FOCPX", "FSPTX"), blatt.fonds.map { it.symbol })
    }

    // finding 12: low political stability (WGI PV < 50, e.g. USA = 34) lowers safety below 100, unless it
    // is already in the governance (PV counts there, from three WGI values on)
    @Test
    fun globeOverallSafetyIncludesPoliticalStability() {
        val d = Imf.Datensatz(0L, mapOf(Imf.BIP_KOPF_KKP to mapOf("USA" to mapOf(2026 to 85000.0))), 3)
        val zusatzUsa = GlobusGesamt.Zusatz(
            wgi = mapOf("PV" to 34.0),
            sicherheit = GlobusGesamt.Sicherheit(0, 0, 0, 0),
        )
        val siUsa = GlobusGesamt.countryCategories(d, "USA", 2026, zusatzUsa).first { it.bereich == Bereich.SICHERHEIT }
        assertEquals(92.0, siUsa.punkte, 1e-9)
        assertTrue(siUsa.zutaten.any { it.art == Art.WGI && it.kennung == "PV" })
        assertEquals(8, GlobusGesamt.deductionOf(siUsa.zutaten.first { it.art == Art.WGI }))

        // above the median (e.g. PV = 60) safety stays at 100 without deductions
        val zusatzStabil = GlobusGesamt.Zusatz(
            wgi = mapOf("PV" to 60.0, "GE" to 80.0, "RL" to 85.0),
            sicherheit = GlobusGesamt.Sicherheit(0, 0, 0, 0),
        )
        val siStabil = GlobusGesamt.countryCategories(d, "USA", 2026, zusatzStabil).first { it.bereich == Bereich.SICHERHEIT }
        assertEquals(100.0, siStabil.punkte, 1e-9)
        assertEquals(listOf(Art.KEINE_ABZUEGE), siStabil.zutaten.map { it.art })
    }
}
