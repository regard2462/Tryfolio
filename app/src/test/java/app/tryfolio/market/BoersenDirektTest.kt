package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// [Globus Boersen 0.73] Direct parsers against shortened real responses of the exchanges of 09.11.2026 (test resources boerse/)
class BoersenDirektTest {
    private fun res(name: String) = javaClass.classLoader!!.getResource("boerse/$name")!!.readText()

    private fun checkIt(s: BoersenDirekt.Stand?, prozent: Double, wert: Double?, datum: LocalDate?, genau: Double = 0.01) {
        assertNotNull(s)
        assertEquals(prozent, s!!.prozent, genau)
        if (wert != null) assertEquals(wert, s.wert!!, 0.01)
        assertEquals(datum, s.datum)
    }

    private fun d(j: Int, m: Int, t: Int) = LocalDate.of(j, m, t)

    @Test(timeout = 20_000)
    fun moexDailyChange() {
        val text = """
            {"securities":{"columns":["SECID"],"data":[["IMOEX"]]},
            "marketdata":{"columns":["SECID","BOARDID","TRADEDATE","LASTVALUE","OPENVALUE","CURRENTVALUE","LASTCHANGE","LASTCHANGEPRC"],
            "data":[["IMOEX","SNDX","2026-11-09",2463.82,2480.33,2483.24,19.42,0.79]]}}
        """.trimIndent()
        checkIt(BoersenDirekt.moex(text), 0.79, 2463.82, d(2026, 11, 9))
    }

    // Real response of 09.11.2026 (evening session, weekend trading included): LASTCHANGEPRC is the change against the last main close
    @Test(timeout = 20_000)
    fun moexRealResponse() = checkIt(BoersenDirekt.moex(res("moex.json")), 0.25, 2463.82, d(2026, 11, 9))

    @Test(timeout = 20_000)
    fun belgradeOverHttps() {
        checkIt(BoersenDirekt.belex15(res("bgdx.html")), -0.07, 1400.44, d(2026, 11, 9))
        assertEquals("https://bgdx.rs/", BoersenDirekt.QUELLEN.first { it.id == "bgdx" }.url)
        assertEquals("bgdx", BoersenDirekt.countriesOf()["RS"]!!.id)
    }

    @Test(timeout = 20_000)
    fun allSourcesHttps() {
        // no source in plain text
        assertTrue(BoersenDirekt.QUELLEN.all { it.url.startsWith("https://") })
    }

    @Test(timeout = 20_000)
    fun moexWithoutColumn() {
        assertNull(BoersenDirekt.moex("{\"marketdata\":{\"columns\":[\"SECID\"],\"data\":[[\"IMOEX\"]]}}"))
        assertNull(BoersenDirekt.moex("kein json"))
    }

    @Test(timeout = 20_000)
    fun pftsFromRealResponse() = checkIt(BoersenDirekt.pfts(res("pfts.json")), 0.0, 428.8237, d(2026, 11, 9))

    @Test(timeout = 20_000)
    fun pftsChangeInPoints() {
        // Value 431.0 after 428.0: +0.70 %
        val text = """[{"rownum":3,"caption":"PFTS Index ","value":431.0,"change":3.0,"tradedate":"06.11.2026"}]"""
        checkIt(BoersenDirekt.pfts(text), 0.7009, 431.0, d(2026, 11, 6), 1e-3)
        assertNull(BoersenDirekt.pfts("""[{"caption":"Trading Value, UAH","value":1.0,"change":0.0}]"""))
    }

    @Test(timeout = 20_000)
    fun brvmApplies_toEightCountries() {
        checkIt(BoersenDirekt.brvm(res("brvm.html")), 0.2189, 521.88, d(2026, 11, 9), 1e-3)
        val q = BoersenDirekt.QUELLEN.first { it.id == "brvm" }
        assertEquals(setOf("BJ", "BF", "CI", "GW", "ML", "NE", "SN", "TG"), q.laender.toSet())
    }

    @Test(timeout = 20_000)
    fun psxKse100() = checkIt(BoersenDirekt.psx(res("psx.html")), -0.85, 173886.68, d(2026, 11, 6))

    @Test(timeout = 20_000)
    fun dsexWithUnicodeMinus() = checkIt(BoersenDirekt.dsex(res("dse_bd.html")), -0.18, 5392.82, null)

    // 0.86: The old web presence of the exchange names the index as „DSE X Index <Stand> <Punkte> <Prozent>%“, with day; the previous day follows it
    @Test(timeout = 20_000)
    fun dsexOldWebsite() {
        checkIt(BoersenDirekt.dsex(res("dse_alt.html")), -0.43, 5590.1, d(2026, 12, 2))
        // Rise without sign
        checkIt(BoersenDirekt.dsex("<p>Last update on Dec 01, 2026 at 2:40 PM</p><td>DSE X Index</td><td>5614.05538</td><td>49.79645</td><td>0.89493%</td>"), 0.89493, 5614.05538, d(2026, 12, 1))
        assertEquals("https://old.dsebd.org/", BoersenDirekt.QUELLEN.first { it.id == "dse-bd" }.url)
    }

    @Test(timeout = 20_000)
    fun colomboPostResponse() {
        val s = BoersenDirekt.aspi(res("cse_aspi.json"))
        checkIt(s, 1.3735, 21531.37, d(2026, 11, 9), 1e-3)
        val q = BoersenDirekt.QUELLEN.first { it.id == "cse-lk" }
        assertNotNull("POST mit Formularrumpf", q.formular)
    }

    @Test(timeout = 20_000)
    fun nairobiFromPoints() = checkIt(BoersenDirekt.nasi(res("nse_ke.html")), -0.2419, 239.14, d(2026, 11, 9), 1e-3)

    @Test(timeout = 20_000)
    fun sofiaSofix() = checkIt(BoersenDirekt.sofix(res("sofia.html")), 0.10, 2105.86, null)

    @Test(timeout = 20_000)
    fun zagrebAndLjubljana() {
        checkIt(BoersenDirekt.crobex(res("zse.json")), 0.43, 4377.21, d(2026, 11, 9))
        checkIt(BoersenDirekt.sbitop(res("ljse.json")), 0.49, 2977.82, d(2026, 11, 9))
        assertNull(BoersenDirekt.sbitop(res("zse.json")))
    }

    @Test(timeout = 20_000)
    fun daresSalaam() = checkIt(BoersenDirekt.dsei(res("dse_tz.html")), -0.03, 4375.13, null)

    @Test(timeout = 20_000)
    fun bratislava() = checkIt(BoersenDirekt.sax(res("bsse.html")), 0.0, 321.08, null)

    @Test(timeout = 20_000)
    fun almaty() = checkIt(BoersenDirekt.kase(res("kase.html")), 0.73, 7872.77, null)

    @Test(timeout = 20_000)
    fun jamaicaFromPoints() = checkIt(BoersenDirekt.jamaika(res("jamstockex.html")), -0.4137, 385479.64, null, 1e-3)

    @Test(timeout = 20_000)
    fun bahamas() = checkIt(BoersenDirekt.bisx(res("bisx.html")), 0.0, 3365.59, null)

    @Test(timeout = 20_000)
    fun bishkek() = checkIt(BoersenDirekt.kseKg(res("kse_kg.html")), 0.0, 8408.35, d(2026, 11, 9))

    // 0.86: Arrow before the change (format of the page since December 2026, invented values)
    @Test(timeout = 20_000)
    fun bishkekWithArrow() {
        checkIt(BoersenDirekt.kseKg(res("kse_kg_pfeil.html")), -0.31, 8301.12, d(2026, 12, 2))
        // Arrow up without sign: positive; arrow down without minus: still negative
        checkIt(BoersenDirekt.kseKg(res("kse_kg_auf.html")), 0.11, 8310.50, d(2026, 12, 3))
        checkIt(BoersenDirekt.kseKg(res("kse_kg_pfeil.html").replace("-0.31", "0.31")), -0.31, 8301.12, d(2026, 12, 2))
    }

    // 0.86: Tashkent loads the UPI as a JSON history (address of the page itself), the order of the points does not matter
    @Test(timeout = 20_000)
    fun tashkentUpiAsHistory() {
        checkIt(BoersenDirekt.upi(res("uzse_upi.json")), (1940.0 / 1980.0 - 1.0) * 100.0, 1940.0, d(2026, 12, 2), 0.001)
        assertEquals("UPI", BoersenDirekt.QUELLEN.first { it.id == "uzse" }.index)
        assertEquals("https://uzse.uz/api/upi/upi/history", BoersenDirekt.QUELLEN.first { it.id == "uzse" }.url)
        // A single point, empty or unreadable response: no state
        assertNull(BoersenDirekt.upi("[{\"tradeDate\":\"2026-12-01\",\"value\":1.0}]"))
        assertNull(BoersenDirekt.upi("[]"))
        assertNull(BoersenDirekt.upi("<html>Fehler</html>"))
        // The old HTML layout stays readable
        checkIt(BoersenDirekt.upi(res("uzse.html")), -0.35, 1940.44, d(2026, 11, 9))
    }

    @Test(timeout = 20_000)
    fun skopje() = checkIt(BoersenDirekt.mbi10(res("mse_mk.html")), -0.14, 8923.49, d(2026, 11, 9))

    @Test(timeout = 20_000)
    fun viennaExchangeBatx() = checkIt(BoersenDirekt.vienna(res("wien_batx.html")), -0.65, 962.70, null)

    @Test(timeout = 20_000)
    fun lagos() = checkIt(BoersenDirekt.ngx(res("ngx.json")), -0.3337, 248877.22, d(2026, 11, 6), 1e-3)

    @Test(timeout = 20_000)
    fun algiers() {
        val s = BoersenDirekt.dzair(res("sgbv.html"))
        assertNotNull(s)
        // last point 08.11.2026 equal to the second to last: no change
        assertEquals(3809.446, s!!.wert!!, 1e-3)
        assertEquals(0.0, s.prozent, 1e-9)
        assertEquals(d(2026, 11, 8), s.datum)
    }

    @Test(timeout = 20_000)
    fun accra() = checkIt(BoersenDirekt.gseGh(res("gse_gh.html")), 0.0689, 14010.02, d(2026, 11, 9), 1e-3)

    @Test(timeout = 20_000)
    fun gaboronePostWithoutBody() {
        val s = BoersenDirekt.dciBw(res("bse_bw.json"))
        assertNotNull(s)
        assertTrue(s!!.wert!! > 11000)
        assertEquals("", BoersenDirekt.QUELLEN.first { it.id == "bse-bw" }.json)
    }

    @Test(timeout = 20_000)
    fun malta() {
        // 4300.644 versus 4301.565
        checkIt(BoersenDirekt.malta(res("malta.json")), -0.0214, 4300.644, d(2026, 11, 9), 1e-3)
    }

    @Test(timeout = 20_000)
    fun panamaParsedTwice() = checkIt(BoersenDirekt.latinex(res("latinex.json")), 0.2143, 729.39, d(2026, 11, 9), 1e-3)

    @Test(timeout = 20_000)
    fun phnomPenhSignFromDirection() = checkIt(BoersenDirekt.csx(res("csx.json")), -0.07, 606.83, d(2026, 11, 6))

    @Test(timeout = 20_000)
    fun tashkentWithDate() = checkIt(BoersenDirekt.uci(res("uzse.html")), -0.35, 1940.44, d(2026, 11, 9))

    @Test(timeout = 20_000)
    fun nepalFromTwoRows() {
        val s = BoersenDirekt.nepse(res("merolagani.html"))
        assertNotNull(s)
        assertEquals(2655.22, s!!.wert!!, 0.01)
        assertEquals(d(2026, 11, 6), s.datum)
    }

    @Test(timeout = 20_000)
    fun yangonWithArrowImage() = checkIt(BoersenDirekt.myanpix(res("ysx.html")), 0.9028, 880.65, d(2026, 11, 9), 1e-3)

    // 0.86: Layout with empty span before the points and a further line with arrow up after it. Previously the search read
    // the line after it (+200 points) and reported +29.85 % instead of -0.79 %.
    @Test(timeout = 20_000)
    fun yangonDownArrowWithEmptySpan() {
        val wert = 812.40
        checkIt(BoersenDirekt.myanpix(res("ysx_down.html")), (wert / (wert + 6.50) - 1.0) * 100.0, wert, d(2026, 12, 2), 1e-3)
        assertTrue(BoersenDirekt.myanpix(res("ysx_down.html"))!!.prozent < 0.0)
    }

    @Test(timeout = 20_000)
    fun guayaquilFromTwoRows() = checkIt(BoersenDirekt.guayaquil(res("bvg.html")), -1.0258, 914.41, null, 1e-3)

    @Test(timeout = 20_000)
    fun variousNumberFormats() {
        assertEquals(1400.44, BoersenDirekt.numberFrom("1.400,44", true)!!, 1e-9)
        assertEquals(1400.44, BoersenDirekt.numberFrom("1,400.44")!!, 1e-9)
        assertEquals(7872.77, BoersenDirekt.numberFrom("7 872,77", true)!!, 1e-9)
        assertEquals(-0.18, BoersenDirekt.numberFrom("−0.18")!!, 1e-9)
    }

    @Test(timeout = 20_000)
    fun emptyResponsesGiveNull() {
        for (q in BoersenDirekt.QUELLEN) assertNull(q.id, runCatching { q.parse("<html><body>Wartung</body></html>") }.getOrNull())
    }

    @Test(timeout = 20_000)
    fun everyCountryHasSourceAndNoGeorgianSeries() {
        val l = BoersenDirekt.countriesOf()
        assertTrue(l.size >= 37)
        assertNull(l["GE"])
        assertEquals("moex", l["RU"]!!.id)
        assertEquals(BoersenDirekt.QUELLEN.size, BoersenDirekt.QUELLEN.map { it.id }.toSet().size)
    }
}
