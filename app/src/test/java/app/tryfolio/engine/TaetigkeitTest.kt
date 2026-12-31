package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [Globus Depot 0.70] Country of activity from the company description, exchange, ETF distribution and balance of diversification.
class TaetigkeitTest {
    private val namen = Taetigkeit.Namen(
        mapOf(
            "Mauritius" to "MU", "Democratic Republic of the Congo" to "CD", "Republic of the Congo" to "CG", "United States of America" to "US",
            "China" to "CN", "Canada" to "CA", "Chile" to "CL", "Peru" to "PE", "Cayman Islands" to "KY", "United Kingdom" to "GB",
            "Australia" to "AU", "Brazil" to "BR", "Luxembourg" to "LU", "Mexico" to "MX", "Germany" to "DE", "Bermuda" to "BM", "Japan" to "JP",
        ),
    )

    @Test
    fun alphaminMauritiusActiveInCongo() {
        val t = "Alphamin Resources Corp. explores for and produces tin in Africa. It operates the Bisie tin mine in the Democratic Republic of the Congo. " +
            "The company was incorporated in Canada and is headquartered in Ebene, Mauritius."
        assertEquals("CD", Taetigkeit.operatingCountry("MU", t, true, namen))
        val h = Taetigkeit.originOf("MU", "AFM.V", t, true, namen)
        assertEquals("CD", h.land)
        assertTrue(h.abweichend)
        assertEquals("CA", h.boerse)
    }

    @Test
    fun congoRepublicAndShortForms() {
        assertEquals("CD", Taetigkeit.operatingCountry("MU", "Its mine is located in the DRC.", true, namen))
        assertEquals("CD", Taetigkeit.operatingCountry("MU", "Projects in Congo.", true, namen))
        assertEquals("CG", Taetigkeit.operatingCountry("MU", "A license in the Republic of the Congo.", true, namen))
    }

    @Test
    fun caymanHoldingWithChinaBusiness() {
        val t = "The company operates e-commerce platforms in China and sells goods to customers in China, the United States of America and Canada."
        assertEquals("CN", Taetigkeit.operatingCountry("KY", t, false, namen))
    }

    @Test
    fun holdingWithoutClearCountryStaysAtSeat() {
        val t = "The company has operations in Brazil, Germany, Mexico and Japan."
        assertNull(Taetigkeit.operatingCountry("LU", t, false, namen))
        assertNull(Taetigkeit.operatingCountry("KY", "A holding company.", false, namen))
        assertNull(Taetigkeit.operatingCountry("KY", "", false, namen))
    }

    @Test
    fun normalSeatStays() {
        val t = "The company sells software to customers in China and Germany."
        assertNull(Taetigkeit.operatingCountry("US", t, false, namen))
        // Commodity company that also extracts at home or names several countries stays at its headquarters
        assertNull(Taetigkeit.operatingCountry("GB", "It operates mines in Australia, Canada, Chile and Peru.", true, namen))
        assertNull(Taetigkeit.operatingCountry("CA", "It operates mines in Canada and Chile.", true, namen))
    }

    @Test
    fun commodityFirmWithOneForeignProject() {
        val t = "The company is listed on the Toronto Stock Exchange in Canada. Its sole project is the Tia mine located in Peru."
        assertEquals("PE", Taetigkeit.operatingCountry("CA", t, true, namen))
        // Not a commodity company: headquarters stays
        assertNull(Taetigkeit.operatingCountry("CA", t, false, namen))
    }

    @Test
    fun spuriousMentionsDoNotCount() {
        assertNull(Taetigkeit.operatingCountry("KY", "It drills in the Gulf of Mexico and New Mexico.", false, namen))
        assertEquals(listOf("MX"), namen.countryMentions("Sales in Mexico.").map { it.first })
    }

    @Test
    fun exchangeSuffix() {
        assertEquals("US", Taetigkeit.exchangeOf("AAPL"))
        assertEquals("CA", Taetigkeit.exchangeOf("AFM.V"))
        assertEquals("DE", Taetigkeit.exchangeOf("SAP.DE"))
        assertNull(Taetigkeit.exchangeOf("BTC-USD"))
        assertNull(Taetigkeit.exchangeOf("^GSPC"))
    }

    @Test
    fun etfKeysAndDistribution() {
        val d = EtfLaender.readFrom("""{"w":{"MSCIWORLD":{"US":70,"JP":30},"SP500":{"US":100},"DAX":{"DE":100},"MSCIEM":{"CN":100}},"welt":{"US":60,"CN":40}}""")
        assertEquals("MSCIWORLD", EtfLaender.keyOf("MSCI World", "MSCIWORLD", "GLOBAL", "SEKTORUEBERGREIFEND", d))
        assertEquals("MSCIEM", EtfLaender.keyOf("MSCI EM IMI", null, "SCHWELLENLAENDER", "SEKTORUEBERGREIFEND", d))
        assertEquals("SP500", EtfLaender.keyOf("S&P 500 Health Care", null, "NORDAMERIKA", "GESUNDHEIT", d))
        assertNull(EtfLaender.keyOf("Semiconductor", null, "GLOBAL", "HALBLEITER", d))
        assertNull(EtfLaender.keyOf("Physical Gold", null, "GLOBAL", "ROHSTOFFE", d))
        assertEquals(0.7, d.distributionOf("MSCIWORLD")!!["US"]!!, 1e-9)
        assertNull(d.distributionOf("X"))
    }

    @Test
    fun sharesWithAndWithoutEtf() {
        val land = mapOf("AAPL" to "US", "SAP.DE" to "DE")
        val posten = listOf(Triple("AAPL", 100.0, false), Triple("SAP.DE", 100.0, false), Triple("EUNL.DE", 200.0, true), Triple("GLD", 100.0, true))
        val etf = mapOf("EUNL.DE" to mapOf("US" to 0.7, "JP" to 0.3))
        val mit = DepotStreuung.sharesOf(posten, { land[it] }) { etf[it] }
        assertEquals(0.48, mit.nachLand["US"]!!, 1e-9)
        assertEquals(0.12, mit.nachLand["JP"]!!, 1e-9)
        assertEquals(0.2, mit.nachLand["DE"]!!, 1e-9)
        assertEquals(0.2, mit.unzuordenbar, 1e-9)
        val ohne = DepotStreuung.sharesOf(posten, { land[it] }, null)
        assertEquals(0.6, ohne.unzuordenbar, 1e-9)
    }

    @Test
    fun balanceSheetFigures() {
        val a = GlobusEbenen.Anteile(mapOf("US" to 0.5, "DE" to 0.25, "BR" to 0.15, "JP" to 0.1), 0.0, 1000.0)
        val b = DepotStreuung.balanceOf(a, mapOf("US" to 0.6, "DE" to 0.05, "BR" to 0.05, "JP" to 0.3), "DE")!!
        assertEquals(4, b.laender)
        assertEquals("US", b.groesstes.first)
        assertEquals(0.25, b.heimAnteil, 1e-9)
        assertEquals(0.85, b.industrie, 1e-9)
        assertEquals(0.5, b.regionen[DepotStreuung.Region.NORDAMERIKA]!!, 1e-9)
        assertEquals(0.15, b.regionen[DepotStreuung.Region.LATEINAMERIKA]!!, 1e-9)
        assertEquals(0.95, b.weltIndustrie, 1e-9)
        assertEquals(DepotStreuung.Konzentration.MAESSIG, b.konzentration)
        // Only one country: very high concentration; empty portfolio: no balance
        assertEquals(DepotStreuung.Konzentration.SEHR_HOCH, DepotStreuung.balanceOf(GlobusEbenen.Anteile(mapOf("US" to 1.0), 0.0, 1.0), emptyMap(), "DE")!!.konzentration)
        assertNull(DepotStreuung.balanceOf(GlobusEbenen.Anteile(emptyMap(), 0.0, 0.0), emptyMap(), "DE"))
        assertTrue(DepotStreuung.isDevelopedCountry("CH") && !DepotStreuung.isDevelopedCountry("CN"))
    }

    @Test
    fun holdingSeatWithoutDescriptionTakesHomeExchangeCountry() {
        // Bermuda insurer on the US exchange: the USA is counted
        val h = Taetigkeit.extendedOrigin("BM", "ACGL", "", false, namen)
        assertEquals("US", h.land)
        assertTrue(h.abweichend)
        // Headquarters in the holding country and exchange in the same country: no change
        assertEquals("BM", Taetigkeit.extendedOrigin("BM", "XYZ.BM", "", false, namen).land)
        // Normal headquarters stays
        assertEquals("DE", Taetigkeit.extendedOrigin("DE", "SAP.DE", "", false, namen).land)
        assertEquals("CY", Taetigkeit.extendedOrigin("CY", "FRO.XX", "", false, namen).land)
    }

    @Test
    fun sourcedCountryAndOwnChoiceTakePrecedence() {
        val datei = Taetigkeit.parseOriginFile("""{"stand":"2026-11","w":{"CRH":"US","AD.AS":"US","KAPUTT":"USA"}}""")
        assertEquals(mapOf("CRH" to "US", "AD.AS" to "US"), datei)
        assertEquals("US", Taetigkeit.extendedOrigin("IE", "CRH", "", false, namen, datei).land)
        // The person wins over file and description
        val h = Taetigkeit.extendedOrigin("IE", "CRH", "", false, namen, datei, "CA")
        assertEquals("CA", h.land)
        assertEquals("IE", h.sitz)
        assertTrue(Taetigkeit.parseOriginFile("kein json").isEmpty())
    }

    @Test
    fun descriptionBeatsExchangeForHoldingSeat() {
        val t = "Alphamin Resources Corp. operates the Bisie tin mine in the Democratic Republic of the Congo. Headquartered in Ebene, Mauritius."
        assertEquals("CD", Taetigkeit.extendedOrigin("MU", "AFM.V", t, true, namen).land)
    }

    @Test
    fun fundsWithoutCountryAndCanadaGetNoWrongIndex() {
        val d = EtfLaender.readFrom("""{"w":{"MSCIWORLD":{"US":70,"JP":30},"MSCIACWI":{"US":60,"JP":40},"SP500":{"US":100},"PACXJP":{"AU":100}},"welt":{"US":60}}""")
        assertNull(EtfLaender.keyOf("iShares MSCI World ex USA", null, "GLOBAL", "SEKTORUEBERGREIFEND", d))
        assertNull(EtfLaender.keyOf("Vanguard FTSE All-World ex-US", null, "GLOBAL", "SEKTORUEBERGREIFEND", d))
        assertNull(EtfLaender.keyOf("MSCI ACWI ex Japan", null, "GLOBAL", "SEKTORUEBERGREIFEND", d))
        assertNull(EtfLaender.keyOf("iShares MSCI Canada", null, "NORDAMERIKA", "SEKTORUEBERGREIFEND", d))
        assertNull(EtfLaender.keyOf("Xtrackers MSCI Mexico", null, "NORDAMERIKA", "SEKTORUEBERGREIFEND", d))
        assertEquals("SP500", EtfLaender.keyOf("iShares Core S&P 500", null, "NORDAMERIKA", "SEKTORUEBERGREIFEND", d))
        assertEquals("MSCIWORLD", EtfLaender.keyOf("Xtrackers MSCI World", null, "GLOBAL", "SEKTORUEBERGREIFEND", d))
    }

    @Test
    fun globalFirmsCountAtHeadquartersAndAreMarked() {
        val text = """{"stand":"2026-11","w":{"CRH":"US"},"z":{"ACN":"IE","KAPUTT":"IRL"}}"""
        assertEquals(mapOf("ACN" to "IE"), Taetigkeit.parseHeadquarters(text))
        assertEquals(mapOf("CRH" to "US"), Taetigkeit.parseOriginFile(text))
        val z = Taetigkeit.parseHeadquarters(text)
        val h = Taetigkeit.refineOrigin(Taetigkeit.Herkunft("IE", null, "US"), "ACN", emptyMap(), null, z)
        assertEquals("IE", h.land)
        assertTrue(h.weltweit)
        // The own choice and an evidenced country take precedence
        assertEquals("CA", Taetigkeit.refineOrigin(Taetigkeit.Herkunft("IE", null, "US"), "ACN", emptyMap(), "CA", z).land)
        assertTrue(!Taetigkeit.refineOrigin(Taetigkeit.Herkunft("IE", null, "US"), "ACN", emptyMap(), "CA", z).weltweit)
        assertTrue(Taetigkeit.parseHeadquarters("kein json").isEmpty())
    }
}
