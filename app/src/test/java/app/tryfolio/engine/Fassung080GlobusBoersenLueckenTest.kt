package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// [Boersenluecken 0.80] Gaps in the exchange system per country from further open sources: access by Chinn-Ito, EU rules for
// short selling and settlement, time zone from IANA, trading hours with evidence. Every field carries a source key of the list.
class Fassung080GlobusBoersenLueckenTest {
    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private val d by lazy { LaenderBoersen.readFrom(asset("globus/boersen.json").readText(Charsets.UTF_8))!! }

    private fun exchangeOf(a3: String) = d.laender.getValue(a3).boerse!!

    @Test
    fun accessForEveryCountryWithExchangeIfIndexExists() {
        val mit = d.laender.values.mapNotNull { it.boerse }
        val ohneZugang = d.laender.filterValues { it.boerse != null && it.boerse!!.zugang == null }.keys
        // Chinn-Ito covers 182 countries, only a few territories remain without a value
        assertTrue(ohneZugang.toString(), ohneZugang.size <= 15)
        assertTrue(mit.count { it.zugang != null } >= 150)
        val ken = exchangeOf("KEN")
        assertEquals('b', ken.zugang)
        assertTrue(ken.zugangText!!.je(true).contains("Chinn-Ito"))
        assertTrue(ken.zugangText!!.je(false).contains("0.70"))
        // Values set by hand stay
        assertEquals('k', exchangeOf("RUS").zugang)
        assertEquals('o', exchangeOf("DEU").zugang)
        assertEquals("Offen für Ausländer", exchangeOf("DEU").zugangText!!.je(true))
    }

    @Test
    fun euStatesHaveShortSellingAndSettlement() {
        val eu = listOf(
            "AUT", "BEL", "BGR", "HRV", "CYP", "CZE", "DNK", "EST", "FIN", "FRA", "DEU", "GRC", "HUN", "IRL", "ITA", "LVA", "LTU", "LUX",
            "MLT", "NLD", "POL", "PRT", "ROU", "SVK", "SVN", "ESP", "SWE",
        )
        for (a3 in eu) {
            val b = exchangeOf(a3)
            assertNotNull(a3, b.leerverkauf)
            assertEquals(a3, 2, b.abwicklung)
            assertTrue(a3, "eu" in b.quellen || "h" in b.quellen)
        }
        assertEquals("esma", d.quellen.first { it.schluessel == "esma" }.schluessel)
    }

    @Test
    fun timeZoneForTerritoriesWithoutCapitalAndDocumentedHours() {
        assertEquals("UTC+8", exchangeOf("HKG").zeitzone)
        assertEquals("UTC+8", exchangeOf("MAC").zeitzone)
        assertEquals("UTC+2", exchangeOf("PSE").zeitzone)
        assertEquals("09:00 bis 17:00", exchangeOf("HUN").zeiten)
        assertEquals("10:00 bis 17:45", exchangeOf("ROU").zeiten)
        assertEquals("09:00 bis 17:35", exchangeOf("LUX").zeiten)
        assertEquals("10:00 bis 14:00", exchangeOf("ZMB").zeiten)
        assertEquals(3, exchangeOf("MUS").abwicklung)
        assertEquals("Nasdaq Baltic", exchangeOf("EST").betreiber)
        assertEquals("Euronext", exchangeOf("PRT").betreiber)
    }

    @Test
    fun everySourceKeyOfTheFieldsIsListed() {
        val schluessel = d.quellen.mapNotNull { it.schluessel }.toSet()
        for ((a3, l) in d.laender) for (q in l.boerse?.quellen.orEmpty()) assertTrue("$a3 $q", q in schluessel)
        for (k in listOf("ci", "mic", "iana", "eu", "esma", "bsehu", "bvb", "wpa")) assertTrue(k, k in schluessel)
        // Sources with an address only via https
        for (q in d.quellen) assertTrue(q.name, q.url == null || q.url.startsWith("https://"))
    }
}
