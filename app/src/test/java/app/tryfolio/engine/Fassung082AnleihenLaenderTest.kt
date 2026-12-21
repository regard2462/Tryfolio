package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

// more countries for bonds (0.82): parser per source with small samples, monthly value, currency, age of the curve.
class Fassung082AnleihenLaenderTest {

    private fun dayOf(j: Int, m: Int, d: Int) = LocalDate.of(j, m, d).toEpochDay()

    @Test fun bankOfEnglandCsv() {
        val csv = "DATE,IUDSNPY,IUDMNPY,IUDLNPY\n17 Nov 2026,4.9100,5.2500,5.5400\n18 Nov 2026,4.9244,5.268,5.5624\n"
        val k = Marktkurven.boeCurves(csv)
        assertEquals(2, k.size)
        assertEquals(dayOf(2026, 11, 18), k.last().tag)
        assertEquals(listOf(5 * 365, 10 * 365, 20 * 365), k.last().punkte.map { it.tage })
        assertEquals(5.268, k.last().valueFor(3650)!!, 1e-9)
        assertTrue(Marktkurven.boeUrl(LocalDate.of(2026, 1, 5)).contains("Datefrom=05/Jan/2026"))
        assertTrue(Marktkurven.boeCurves("<html>blocked</html>").isEmpty())
    }

    @Test fun bankOfCanadaJsonAnyOrder() {
        val json = """{"observations":[
            {"d":"2026-11-19","BD.CDN.2YR.DQ.YLD":{"v":"3.31"},"BD.CDN.10YR.DQ.YLD":{"v":"3.83"},"BD.CDN.LONG.DQ.YLD":{"v":"4.15"},"BD.CDN.RRB.DQ.YLD":{"v":"2.00"}},
            {"d":"2026-11-17","BD.CDN.2YR.DQ.YLD":{"v":"3.30"},"BD.CDN.3YR.DQ.YLD":{"v":"3.40"},"BD.CDN.5YR.DQ.YLD":{"v":"3.53"},"BD.CDN.7YR.DQ.YLD":{"v":"3.62"},"BD.CDN.10YR.DQ.YLD":{"v":"3.81"}}]}"""
        val k = Marktkurven.bocCurves(json)
        assertEquals(listOf(dayOf(2026, 11, 17), dayOf(2026, 11, 19)), k.map { it.tag })
        assertEquals(5, k.first().punkte.size)
        assertEquals(listOf(2 * 365, 10 * 365), k.last().punkte.map { it.tage })
        assertEquals(3.83, Marktkurven.todayComparison(k)!!.heute.valueFor(3650)!!, 1e-9)
        assertTrue(Marktkurven.bocCurves("kein json").isEmpty())
    }

    @Test fun japanCsvWithDashAndNote() {
        val csv = "Interest Rate (November 2026),,,,,(Unit : %)\nDate,1Y,2Y,5Y,10Y,40Y\n2026/11/2,1.671,1.88,2.243,2.817,-\n2026/11/19,1.659,1.853,2.235,2.87,4.092\n,,,,,\n\"  If you cannot download the latest csv data\",,,,,\n"
        val k = Marktkurven.jpCurves(csv)
        assertEquals(2, k.size)
        assertEquals(4, k.first().punkte.size)
        assertEquals(dayOf(2026, 11, 19), k.last().tag)
        assertEquals(2.87, k.last().valueFor(3650)!!, 1e-9)
        assertEquals(5, k.last().punkte.size)
        // at the start of the month without rows: no curve
        assertTrue(Marktkurven.jpCurves("Interest Rate (December 2026),,,\nDate,1Y,2Y\n").isEmpty())
    }

    @Test fun norgesBankCsv() {
        val csv = "STRUCTURE,STRUCTURE_ID,ACTION,FREQ:Frequency,TENOR:Tenor,INSTRUMENT_TYPE:Instrument Type,TIME_PERIOD:Time Period,OBS_VALUE:Observation Value,DECIMALS:Decimals\n" +
            "dataflow,NB:GOVT_GENERIC_RATES(1.0): Generic interest rates,I,B: Business,10Y: 10 years,GBON: Government bonds,2026-11-19,4.323,3: Three\n" +
            "dataflow,NB:GOVT_GENERIC_RATES(1.0): Generic interest rates,I,B: Business,5Y: 5 years,GBON: Government bonds,2026-11-19,4.446,3: Three\n" +
            "dataflow,NB:GOVT_GENERIC_RATES(1.0): Generic interest rates,I,B: Business,5Y: 5 years,GBON: Government bonds,2026-11-18,4.466,3: Three\n"
        val k = Marktkurven.norgesBankCurves(csv)
        assertEquals(2, k.size)
        assertEquals(listOf(5 * 365, 10 * 365), k.last().punkte.map { it.tage })
        assertEquals(1, k.first().punkte.size)
        assertEquals(dayOf(2026, 11, 19), Marktkurven.todayComparison(k)!!.heute.tag)
    }

    @Test fun ecbMonthlyValueAsSinglePointCurve() {
        val csv = "KEY,FREQ,REF_AREA,IR_TYPE,TR_TYPE,MATURITY_CAT,BS_COUNT_SECTOR,CURRENCY_TRANS,IR_BUS_COV,IR_FV_TYPE,TIME_PERIOD,OBS_VALUE\n" +
            "IRS.M.FR.L.L40.CI.0000.EUR.N.Z,M,FR,L,L40,CI,0000,EUR,N,Z,2026-10,4.89\n" +
            "IRS.M.PL.L.L40.CI.0000.PLN.N.Z,M,PL,L,L40,CI,0000,PLN,N,Z,2026-10,6.32\n"
        val l = LaenderMarkt.parseEcbIndex(csv)
        val fr = Marktkurven.monthlyCurve(l["FR"]!!)!!
        assertEquals(dayOf(2026, 10, 1), fr.heute.tag)
        assertEquals(listOf(3650), fr.heute.punkte.map { it.tage })
        assertEquals(6.32, Marktkurven.monthlyCurve(l["PL"]!!)!!.heute.valueFor(3650)!!, 1e-9)
        assertNull(Marktkurven.monthlyCurve(LaenderMarkt.Rendite(null, 3.0)))
        assertNotNull(Marktkurven.monthlyCurve(LaenderMarkt.Rendite(YearMonth.of(2026, 10), 3.0)))
    }

    @Test fun oldFileWithoutCountriesStillParses() {
        val alt = """{"abgerufen":5,"usa":{"heute":{"tag":1,"punkte":[{"tage":365,"wert":3.0},{"tage":3650,"wert":4.0}]}}}"""
        val z = Marktkurven.readFrom(alt)!!
        assertEquals(5L, z.abgerufen)
        assertTrue(z.laender.isEmpty())
        val neu = Marktkurven.Zinskurven(1, laender = mapOf("GB" to Marktkurven.todayComparison(Marktkurven.boeCurves("DATE,IUDSNPY,IUDMNPY\n18 Nov 2026,4.9,5.2"))!!))
        assertEquals(neu, Marktkurven.readFrom(Marktkurven.writeOut(neu)))
    }

    private fun ratesStatement(heute: LocalDate) = Marktkurven.Zinskurven(
        laender = mapOf(
            "GB" to Marktkurven.Vergleich(Marktkurven.Kurve(heute.toEpochDay(), listOf(Marktkurven.Punkt(5 * 365, 4.5), Marktkurven.Punkt(10 * 365, 5.0), Marktkurven.Punkt(20 * 365, 5.5)))),
            "JP" to Marktkurven.Vergleich(Marktkurven.Kurve(heute.toEpochDay() - 30, listOf(Marktkurven.Punkt(2 * 365, 1.8), Marktkurven.Punkt(10 * 365, 2.8)))),
            "FR" to Marktkurven.monthlyCurve(LaenderMarkt.Rendite(YearMonth.from(heute).minusMonths(1), 4.0))!!,
            "JP2" to Marktkurven.Vergleich(Marktkurven.Kurve(0, listOf(Marktkurven.Punkt(365, 1.0)))),
        ),
    )

    @Test fun priceInForeignCurrencyAndCurveAge() {
        val heute = LocalDate.of(2026, 11, 23)
        val z = ratesStatement(heute)
        val fx = mapOf("USD" to 1.1, "GBP" to 0.86)
        val gb = Anleihen.createNew(Anleihen.Aussteller.GB, 10, heute, 5.0)
        val q = Anleihen.quote(gb, heute, z, fx, 0L)!!
        assertEquals("GBP", q.nativeCurrency)
        // coupon equals yield: price 100 of nominal value 1,000 pounds, in euros divided by 0.86
        assertEquals(1000.0 / 0.86, q.price, 0.5)
        // without pound rate no price
        assertNull(Anleihen.quote(gb, heute, z, mapOf("USD" to 1.1), 0L))
        // Japan: daily curve 30 days old, so missing
        assertNull(Anleihen.curveFor(z, Anleihen.Aussteller.JP, heute.toEpochDay()))
        assertNotNull(Anleihen.curveFor(z, Anleihen.Aussteller.JP))
        // monthly value of the previous month applies
        assertNotNull(Anleihen.curveFor(z, Anleihen.Aussteller.FR, heute.toEpochDay()))
        // yen: nominal value one hundred thousand
        assertEquals(100_000.0, Anleihen.Aussteller.JP.nennwert, 0.0)
    }

    @Test fun offeredOnlyWithCurveAndMonthlyValueOnlyTenYears() {
        val heute = LocalDate.of(2026, 11, 23)
        val angebot = Anleihen.offerOf(ratesStatement(heute), heute)
        val codes = angebot.map { it.anleihe.aussteller.code }.toSet()
        assertEquals(setOf("GB", "FR"), codes)
        assertEquals(listOf(5, 10, 20), angebot.filter { it.anleihe.aussteller.code == "GB" }.map { it.anleihe.laufzeit })
        assertEquals(listOf(10), angebot.filter { it.anleihe.aussteller.code == "FR" }.map { it.anleihe.laufzeit })
        // flat curve: yield of the monthly value
        assertEquals(4.0, angebot.single { it.anleihe.aussteller.code == "FR" }.rendite, 1e-9)
    }

    @Test fun nameGroupAndIdOfNewIssuers() {
        val heute = LocalDate.of(2026, 11, 23)
        val fr = Anleihen.createNew(Anleihen.Aussteller.FR, 10, heute, 4.0)
        assertEquals(fr, Anleihen.parse(fr.id))
        assertTrue(Anleihen.displayNameOf(fr, true).startsWith("Staatsanleihe Frankreich 10 Jahre 4,"))
        assertTrue(Anleihen.displayNameOf(fr, false).startsWith("France government bond 10 years 4."))
        assertNull(Anleihen.parse("BOND:FR:5:20261123:4000"))
        assertEquals("BOND_MONAT", Anleihen.Aussteller.FR.gruppe)
        assertEquals("BOND_GB", Anleihen.Aussteller.GB.gruppe)
        assertEquals("Frankreich", app.tryfolio.i18n.AnleihenTexte.groupFor(true, "BOND_FR"))
        assertEquals("Weitere Länder", app.tryfolio.i18n.AnleihenTexte.groupFor(true, Anleihen.GRUPPE_MONAT))
        // every issuer with identifier belongs to a pill and has type and curve text in both languages
        for (a in Anleihen.Aussteller.entries) {
            assertTrue(a.code, a.land.length == 2)
            for (d in listOf(true, false)) {
                assertTrue(a.code, app.tryfolio.i18n.AnleihenTexte.kindFor(d, a).isNotEmpty())
                assertTrue(a.code, app.tryfolio.i18n.AnleihenTexte.curveFor(d, a).isNotEmpty())
                assertTrue(a.code, a.name(d).isNotEmpty() && a.countryNameOf(d).isNotEmpty())
            }
        }
    }

    @Test fun bondQuestionKnowsNewCountries() {
        assertEquals(setOf("CA"), Runde2Logik.bondQuery("Kanada Anleihe")!!.aussteller)
        assertEquals(setOf("GB"), Runde2Logik.bondQuery("gilt 10y")!!.aussteller)
        assertEquals(setOf("FR"), Runde2Logik.bondQuery("france bond")!!.aussteller)
    }
}
