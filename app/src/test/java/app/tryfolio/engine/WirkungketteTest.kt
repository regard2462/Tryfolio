package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Wirkungskette.Art
import app.tryfolio.engine.Wirkungskette.Bezug
import app.tryfolio.engine.Wirkungskette.Fall
import app.tryfolio.engine.Wirkungskette.Lage
import app.tryfolio.engine.Wirkungskette.Region
import app.tryfolio.engine.Wirkungskette.Sektor
import app.tryfolio.engine.Wirkungskette.Urteil
import app.tryfolio.engine.Wirkungskette.ZinsFolge
import app.tryfolio.market.NasdaqKalender
import app.tryfolio.market.NasdaqKalender.Wirtschaftstermin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Chain of effects: classification of the Nasdaq event names, surprise with sign, chain choice and counter-check.
class WirkungketteTest {

    // shortened response from Nasdaq (economicevents, events of 6.11.2026, jobs report)
    private val antwort = """{"data":{"rows":[{"gmt":"08:30","country":"United States","eventName":"Average Hourly Earnings","actual":"0.4%","consensus":"0.3%","previous":"0.3%","description":""},{"gmt":"08:30","country":"United States","eventName":"Average Hourly Earnings (YoY)","actual":"3.1%","consensus":"2.9%","previous":"3.2%","description":""},{"gmt":"08:30","country":"United States","eventName":"Nonfarm Payrolls","actual":"165K","consensus":"65K","previous":"60K","description":""},{"gmt":"08:30","country":"United States","eventName":"Unemployment Rate","actual":"4.1%","consensus":"4.2%","previous":"4.2%","description":""}]},"status":{"rCode":200}}"""

    private val tag = LocalDate.of(2026, 11, 6)

    private fun t(land: String, name: String, ist: String?, erw: String?, vor: String? = null, tg: LocalDate = tag) =
        Wirtschaftstermin(tg.toEpochDay(), 8 * 60 + 30, land, name, ist, erw, vor)

    private val us = "United States"

    @Test
    fun namesAreClassified() {
        assertEquals(Art.STELLEN, Wirkungskette.kindFor("Nonfarm Payrolls"))
        assertEquals(Art.ARBEITSLOSENQUOTE, Wirkungskette.kindFor("Unemployment Rate"))
        assertEquals(Art.ARBEITSLOSENQUOTE, Wirkungskette.kindFor("German Unemployment Rate"))
        assertEquals(Art.ERSTANTRAEGE, Wirkungskette.kindFor("Initial Jobless Claims"))
        assertEquals(Art.VERBRAUCHERPREISE, Wirkungskette.kindFor("Core CPI"))
        assertEquals(Art.VERBRAUCHERPREISE, Wirkungskette.kindFor("Core PCE Price Index"))
        assertEquals(Art.VERBRAUCHERPREISE_TOKIO, Wirkungskette.kindFor("Tokyo Core CPI"))
        assertEquals(Art.ERZEUGERPREISE, Wirkungskette.kindFor("PPI"))
        assertEquals(Art.BIP, Wirkungskette.kindFor("GDP"))
        assertEquals(Art.BIP, Wirkungskette.kindFor("French GDP"))
        assertEquals(Art.EINZELHANDEL, Wirkungskette.kindFor("Retail Sales"))
        assertEquals(Art.EINKAUFSMANAGER_ISM, Wirkungskette.kindFor("ISM Manufacturing PMI"))
        assertEquals(Art.EINKAUFSMANAGER, Wirkungskette.kindFor("HCOB Eurozone Services PMI"))
        assertEquals(Art.EINKAUFSMANAGER, Wirkungskette.kindFor("Manufacturing PMI"))
        assertEquals(Art.VERTRAUEN, Wirkungskette.kindFor("CB Consumer Confidence"))
        assertEquals(Art.VERTRAUEN, Wirkungskette.kindFor("GfK German Consumer Climate"))
        assertEquals(Art.ZEW, Wirkungskette.kindFor("ZEW Expectations"))
        assertEquals(Art.OFFENE_STELLEN, Wirkungskette.kindFor("JOLTS Job Openings"))
        assertEquals(Art.LOEHNE, Wirkungskette.kindFor("Average Hourly Earnings (YoY)"))
        assertEquals(Art.AUFTRAEGE, Wirkungskette.kindFor("Durable Goods Orders"))
        assertEquals(Art.IMMOBILIEN, Wirkungskette.kindFor("Building Permits"))
        assertEquals(Art.ZINSENTSCHEID, Wirkungskette.kindFor("Fed Interest Rate Decision"))
        assertEquals(Art.ZINSENTSCHEID, Wirkungskette.kindFor("ECB Interest Rate Decision"))
        assertEquals(Art.ZINSENTSCHEID, Wirkungskette.kindFor("BoJ Interest Rate Decision"))
        // do not count
        assertNull(Wirkungskette.kindFor("Bavaria CPI"))
        assertNull(Wirkungskette.kindFor("CPI Index, n.s.a."))
        assertNull(Wirkungskette.kindFor("Unemployment Rate n.s.a."))
        assertNull(Wirkungskette.kindFor("HCOB Germany Construction PMI"))
        assertNull(Wirkungskette.kindFor("BoE MPC vote hike"))
        assertNull(Wirkungskette.kindFor("CFTC Gold speculative net positions"))
        assertNull(Wirkungskette.kindFor("FOMC Press Conference"))
        assertNull(Wirkungskette.kindFor("10-Year Note Auction"))
    }

    @Test
    fun valuesAreRead() {
        assertEquals(165_000.0, Wirkungskette.numberFrom("165K")!!, 1e-6)
        assertEquals(1_701_000.0, Wirkungskette.numberFrom("1,701K")!!, 1e-6)
        assertEquals(7_523_000.0, Wirkungskette.numberFrom("7.523M")!!, 1e-6)
        assertEquals(4.1, Wirkungskette.numberFrom("4.1%")!!, 1e-9)
        assertEquals(-132.6e9, Wirkungskette.numberFrom("-132.60B")!!, 1.0)
        assertNull(Wirkungskette.numberFrom("&nbsp;"))
        assertNull(Wirkungskette.numberFrom(null))
    }

    @Test
    fun signedSurprise() {
        val liste = NasdaqKalender.parseEconomicEvents(antwort, tag)!!
        val p = liste.mapNotNull { Wirkungskette.surpriseOf(it) }.associateBy { it.name }
        assertEquals(Lage.STAERKER, p.getValue("Nonfarm Payrolls").lage)
        assertEquals(Bezug.ERWARTUNG, p.getValue("Nonfarm Payrolls").bezug)
        // lower unemployment rate means stronger
        assertEquals(Lage.STAERKER, p.getValue("Unemployment Rate").lage)
        // wages higher: stronger in the sense of higher prices
        assertEquals(Lage.STAERKER, p.getValue("Average Hourly Earnings").lage)
        // higher rate would be weaker
        val schwach = Wirkungskette.surpriseOf(t(us, "Unemployment Rate", "4.5%", "4.2%"))!!
        assertEquals(Lage.SCHWAECHER, schwach.lage)
    }

    @Test
    fun withinExpectations() {
        // Initial claims 194K versus 198K: in line
        assertEquals(Lage.ERWARTET, Wirkungskette.surpriseOf(t(us, "Initial Jobless Claims", "194K", "198K", "195K"))!!.lage)
        assertEquals(Lage.ERWARTET, Wirkungskette.surpriseOf(t(us, "CPI", "0.6%", "0.6%", "0.4%"))!!.lage)
        assertEquals(Lage.ERWARTET, Wirkungskette.surpriseOf(t("Euro Zone", "ECB Interest Rate Decision", "2.65%", "2.65%", "2.65%"))!!.lage)
        // Core CPI 0.3 versus 0.2: higher
        assertEquals(Lage.STAERKER, Wirkungskette.surpriseOf(t(us, "Core CPI", "0.3%", "0.2%", "0.3%"))!!.lage)
        // Chinese purchasing managers' index 49.3 versus 49.9: weaker
        assertEquals(Lage.SCHWAECHER, Wirkungskette.surpriseOf(t("China", "Manufacturing PMI", "49.3", "49.9", "50.1"))!!.lage)
    }

    @Test
    fun againstPreviousValueWithoutExpectation() {
        val p = Wirkungskette.surpriseOf(t("Euro Zone", "Business Climate", "0.09", null, "-0.05"))!!
        assertEquals(Bezug.VORWERT, p.bezug)
        assertEquals("-0.05", p.referenz)
        val z = Wirkungskette.surpriseOf(t("Japan", "BoJ Interest Rate Decision", "1.50%", null, "1.25%"))!!
        assertEquals(Bezug.VORWERT, z.bezug)
        assertEquals(Lage.STAERKER, z.lage)
        // without actual value or without any comparison no surprise
        assertNull(Wirkungskette.surpriseOf(t(us, "Nonfarm Payrolls", null, "65K", "60K")))
        assertNull(Wirkungskette.surpriseOf(t(us, "Nonfarm Payrolls", "165K", null, null)))
        assertNull(Wirkungskette.surpriseOf(t("Brazil", "GDP", "1.0%", "0.9%")))
    }

    @Test
    fun jobsReportIsHot() {
        val liste = NasdaqKalender.parseEconomicEvents(antwort, tag)!!
        val a = Wirkungskette.statementOf(tag.toEpochDay(), Region.US, liste)!!
        // Labour market strong and wages higher
        assertEquals(Fall.HEISS, a.fall)
        assertEquals("Nonfarm Payrolls", a.kopf!!.name)
        val k = a.kette!!
        assertEquals(ZinsFolge.ERHOEHUNG_MEHR, k.zins)
        assertTrue(Sektor.TECH in k.belastet && Sektor.IMMOBILIEN in k.belastet)
        assertTrue(Sektor.BANKEN in k.gestuetzt)
        // stronger currency: exporters burdened
        assertTrue(Sektor.EXPORTEURE in k.belastet)
    }

    @Test
    fun strongWeakGoldilocksStagflationExpected() {
        fun caseOf(vararg x: Wirtschaftstermin) = Wirkungskette.statementOf(tag.toEpochDay(), Region.US, x.toList())!!.fall
        val stark = t(us, "Nonfarm Payrolls", "165K", "65K", "60K")
        val schwach = t(us, "Nonfarm Payrolls", "20K", "65K", "60K")
        val cpiNiedrig = t(us, "Core CPI", "0.1%", "0.3%", "0.3%")
        val cpiHoch = t(us, "Core CPI", "0.5%", "0.3%", "0.3%")
        assertEquals(Fall.STARK, caseOf(stark))
        assertEquals(Fall.SCHWACH, caseOf(schwach))
        assertEquals(Fall.GOLDILOCKS, caseOf(stark, cpiNiedrig))
        assertEquals(Fall.STAGFLATION, caseOf(schwach, cpiHoch))
        assertEquals(Fall.SCHWACH_ENTSPANNT, caseOf(schwach, cpiNiedrig))
        assertEquals(Fall.INFLATION_HOCH, caseOf(cpiHoch))
        assertEquals(Fall.INFLATION_NIEDRIG, caseOf(cpiNiedrig))
        assertEquals(Fall.ERWARTET, caseOf(t(us, "Initial Jobless Claims", "194K", "198K", "195K"), t(us, "CPI", "0.6%", "0.6%", "0.4%")))
        // opposing without majority: employment strong (2), rate worse (2)
        assertEquals(Fall.GEMISCHT, caseOf(stark, t(us, "Unemployment Rate", "4.6%", "4.2%")))
        // Rate decisions
        assertEquals(Fall.ZINS_ERWARTET, caseOf(t(us, "Fed Interest Rate Decision", "4.00%", "4.00%", "4.00%")))
        assertEquals(Fall.ZINS_LOCKERER, caseOf(t(us, "Fed Interest Rate Decision", "3.75%", "4.00%", "4.00%")))
        assertEquals(Fall.ZINS_STRAFFER, caseOf(t(us, "Fed Interest Rate Decision", "4.25%", "4.00%", "4.00%")))
    }

    @Test
    fun chainPerRegion() {
        val schwach = Wirkungskette.chainOf(Fall.SCHWACH, Region.US)!!
        assertEquals(ZinsFolge.SENKUNG_MEHR, schwach.zins)
        assertTrue(Sektor.TECH in schwach.gestuetzt && Sektor.IMMOBILIEN in schwach.gestuetzt && Sektor.VERSORGER in schwach.gestuetzt)
        assertTrue(Sektor.BANKEN in schwach.belastet && Sektor.ZYKLIKER in schwach.belastet)
        // Japan: stronger yen burdens exporters
        val jp = Wirkungskette.chainOf(Fall.STARK, Region.JP)!!
        assertTrue(Sektor.EXPORTEURE in jp.belastet)
        // China: commodities, luxury
        val cn = Wirkungskette.chainOf(Fall.STARK, Region.CN)!!
        assertTrue(Sektor.ROHSTOFFE in cn.gestuetzt && Sektor.LUXUS in cn.gestuetzt)
        assertEquals(ZinsFolge.LOCKERUNG_WENIGER, cn.zins)
        val cnSchwach = Wirkungskette.chainOf(Fall.SCHWACH, Region.CN)!!
        assertTrue(Sektor.ROHSTOFFE in cnSchwach.belastet)
        // Rate surprise: no banks
        assertTrue(Sektor.BANKEN !in Wirkungskette.chainOf(Fall.ZINS_STRAFFER, Region.EURO)!!.gestuetzt)
        assertNull(Wirkungskette.chainOf(Fall.ERWARTET, Region.US))
        assertNull(Wirkungskette.chainOf(Fall.GEMISCHT, Region.US))
    }

    @Test
    fun marginalFiguresGetNoCard() {
        val nur = mapOf(tag.toEpochDay() to listOf(t(us, "ISM Manufacturing Prices", "75.2", "77.2", "77.9")))
        assertTrue(Wirkungskette.statementsOf(nur).isEmpty())
        val voll = mapOf(tag.toEpochDay() to NasdaqKalender.parseEconomicEvents(antwort, tag)!!)
        assertEquals(listOf(Region.US), Wirkungskette.statementsOf(voll).map { it.region })
    }

    @Test
    fun shortReferenceOnlyOnDeviation() {
        assertNotNull(Wirkungskette.singleSymbol(t(us, "Nonfarm Payrolls", "165K", "65K", "60K")))
        assertNull(Wirkungskette.singleSymbol(t(us, "Initial Jobless Claims", "194K", "198K", "195K")))
        assertNull(Wirkungskette.singleSymbol(t(us, "Nonfarm Payrolls", null, "65K", "60K")))
    }

    // ------------------------------------------------------------ Counter-check

    private fun candlesFor(tg: LocalDate, davor: Double, danach: Double): List<Candle> {
        val ms = tg.toEpochDay() * 86_400_000L + 14 * 3_600_000L
        return listOf(
            Candle(ms - 2 * 86_400_000L, davor, davor, davor, davor),
            Candle(ms - 86_400_000L, davor, davor, davor, davor),
            Candle(ms, danach, danach, danach, danach),
        )
    }

    private fun pricesOf(tg: LocalDate, v: Map<String, Pair<Double, Double>>) = v.mapValues { (_, p) -> candlesFor(tg, p.first, p.second) }

    @Test
    fun reactionFitsTheChain() {
        val a = Wirkungskette.statementOf(tag.toEpochDay(), Region.US, NasdaqKalender.parseEconomicEvents(antwort, tag)!!)!!
        val k = pricesOf(tag, mapOf(
            "^TNX" to (4.80 to 4.86), "DX-Y.NYB" to (101.0 to 101.4), "^GSPC" to (7000.0 to 6965.0), "^NDX" to (26000.0 to 25600.0),
            "^RUT" to (2800.0 to 2760.0), "XLK" to (170.0 to 167.45), "XLRE" to (45.0 to 44.6), "XLU" to (43.0 to 42.7),
            "XLF" to (50.0 to 50.15), "XLY" to (200.0 to 200.0), "XLI" to (150.0 to 150.3), "XLE" to (90.0 to 90.5),
            "XLB" to (80.0 to 80.0), "XLP" to (75.0 to 75.1), "XLV" to (140.0 to 140.0),
        ))
        val r = Wirkungskette.marketReaction(a, k)
        assertEquals(Urteil.PASST, r.urteil)
        val rendite = r.zeilen.first { it.art == Wirkungskette.ZeilenArt.RENDITE }
        assertEquals(6.0, rendite.aenderung, 1e-6)
        assertEquals(true, rendite.passt)
        // Tech falls 1.5 % with index at minus 0.5 %: burdened, fits
        val tech = r.sektoren.first { it.schluessel == "TECH" }
        assertEquals(-1.5, tech.aenderung, 0.01)
        assertEquals(true, tech.passt)
    }

    @Test
    fun reactionDiffersFromUsual() {
        val a = Wirkungskette.statementOf(tag.toEpochDay(), Region.US, NasdaqKalender.parseEconomicEvents(antwort, tag)!!)!!
        val k = pricesOf(tag, mapOf(
            "^TNX" to (4.86 to 4.78), "DX-Y.NYB" to (101.4 to 101.0), "^GSPC" to (7000.0 to 7035.0), "^NDX" to (26000.0 to 26400.0),
            "^RUT" to (2800.0 to 2840.0), "XLK" to (170.0 to 173.4), "XLRE" to (45.0 to 45.5), "XLU" to (43.0 to 43.4),
            "XLF" to (50.0 to 49.7), "XLY" to (200.0 to 199.0), "XLI" to (150.0 to 149.5),
        ))
        assertEquals(Urteil.ANDERS, Wirkungskette.marketReaction(a, k).urteil)
    }

    @Test
    fun reactionOpenWithoutPrice() {
        val a = Wirkungskette.statementOf(tag.toEpochDay(), Region.US, NasdaqKalender.parseEconomicEvents(antwort, tag)!!)!!
        assertEquals(Urteil.OFFEN, Wirkungskette.marketReaction(a, emptyMap()).urteil)
    }

    @Test
    fun yenInvertedAndRatePath() {
        val a = Wirkungskette.statementOf(tag.toEpochDay(), Region.JP, listOf(t("Japan", "Unemployment Rate", "2.4%", "2.5%", "2.5%"), t("Japan", "Retail Sales", "4.0%", "3.3%", "2.9%")))!!
        assertEquals(Fall.STARK, a.fall)
        // Dollar per yen falls: the yen gets stronger, as the chain says
        // The event is after the close in Tokyo on Friday: the reaction counts on Monday
        assertEquals(LocalDate.of(2026, 11, 9).toEpochDay(), a.handelstag)
        val r = Wirkungskette.marketReaction(a, pricesOf(LocalDate.ofEpochDay(a.handelstag), mapOf("JPY=X" to (158.0 to 157.0), "^N225" to (60000.0 to 60300.0))))
        val yen = r.zeilen.first { it.art == Wirkungskette.ZeilenArt.WAEHRUNG }
        assertTrue(yen.aenderung > 0)
        assertEquals(true, yen.passt)
        val zp = Wirkungskette.ratePath(pricesOf(tag, mapOf("ZQZ27.CBT" to (96.40 to 96.46))), listOf("ZQZ27.CBT"), tag.toEpochDay())!!
        assertEquals(3.60, zp.vorher, 1e-6)
        assertEquals(3.54, zp.nachher, 1e-6)
    }
}
