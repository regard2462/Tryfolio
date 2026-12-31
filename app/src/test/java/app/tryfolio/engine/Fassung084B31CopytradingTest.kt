package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.market.Kongress
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.ui.congressMarkers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

// task B31: copy trading Tony Wied. Labeling partial sale versus sale, full sale below the holding (MSFT),
// row without ticker (Disney Co).
class Fassung084B31CopytradingTest {

    private var alteSprache = I18n.lang

    @Before fun beforeState() { alteSprache = I18n.lang }
    @After fun afterState() { I18n.lang = alteSprache }

    private fun dayOf(s: String): Long = Portfolioverlauf.iso(s)

    private fun tradeOf(t: String, k: String, kauf: Boolean, betrag: Double, ganz: Boolean = false, teil: Boolean = false) =
        Portfolioverlauf.Handel(dayOf(t), k, k, kauf, betrag, ganz, option = false, teil = teil)

    private fun historyOf(vararg h: Portfolioverlauf.Handel) =
        Portfolioverlauf.KongressVerlauf(emptyList(), h.toList(), 0, 0, emptyList())

    @Test
    fun partialAndFullSaleOnSameDayHaveSeparateMarks() {
        val v = historyOf(
            tradeOf("2026-07-14", "CRM", kauf = false, betrag = 32_500.5, teil = true),
            tradeOf("2026-07-14", "HUBS", kauf = false, betrag = 32_500.5, teil = true),
            tradeOf("2026-07-14", "ANET", kauf = false, betrag = 75_000.5, ganz = true),
            tradeOf("2026-07-14", "UPST", kauf = true, betrag = 8_000.5),
        )
        I18n.lang = Lang.DE
        val de = congressMarkers(v)
        assertEquals(3, de.size)
        assertEquals(1, de.count { it.kauf })
        val teil = de.single { it.text.startsWith("Teilverkauf ") }
        val voll = de.single { it.text.startsWith("Verkauf ") }
        assertFalse(teil.kauf)
        assertFalse(voll.kauf)
        assertTrue(teil.text, teil.text.contains("CRM") && teil.text.contains("HUBS") && !teil.text.contains("ANET"))
        assertTrue(voll.text, voll.text.contains("ANET") && !voll.text.contains("CRM"))
        I18n.lang = Lang.EN
        val en = congressMarkers(v)
        assertTrue(en.single { it.text.startsWith("Partial sale ") }.text.contains("CRM"))
        assertTrue(en.single { it.text.startsWith("Sale ") }.text.contains("ANET"))
    }

    @Test
    fun partialSaleFilingTypeIsMarkedPartial() {
        fun g(art: Kongress.Art) = Kongress.Geschaeft(
            inhaber = "JT", wert = "Adobe Inc.", kuerzel = "ADBE", typ = "ST", art = art,
            datum = dayOf("2026-07-14"), gemeldet = dayOf("2026-08-18"), von = 1_001, bis = 15_000,
        )
        assertTrue(Portfolioverlauf.toPortfolioTrade(g(Kongress.Art.TEILVERKAUF))!!.teil)
        assertFalse(Portfolioverlauf.toPortfolioTrade(g(Kongress.Art.TEILVERKAUF))!!.ganz)
        assertFalse(Portfolioverlauf.toPortfolioTrade(g(Kongress.Art.VERKAUF))!!.teil)
        assertTrue(Portfolioverlauf.toPortfolioTrade(g(Kongress.Art.VERKAUF))!!.ganz)
    }

    private fun pricesOf(k: String, preis: Double, von: String = "2025-02-20", bis: String = "2025-06-30"): Map<String, List<Candle>> {
        val t0 = Portfolioverlauf.dayOf(dayOf(von))
        val t1 = Portfolioverlauf.dayOf(dayOf(bis))
        return mapOf(k to (t0..t1).map { Candle(Portfolioverlauf.ms(it) + 20 * 3_600_000L, preis, preis, preis, preis) })
    }

    @Test
    fun fullSaleFarBelowHoldingCountsAsPartial() {
        // MSFT: purchase 175,000 (midpoint of 100 to 250 thousand), sale 32,500 reported as full sale
        val h = listOf(
            tradeOf("2025-02-28", "MSFT", kauf = true, betrag = 175_000.5),
            tradeOf("2025-04-04", "MSFT", kauf = false, betrag = 32_500.5, ganz = true),
        )
        val v = Portfolioverlauf.congressOf(h, pricesOf("MSFT", 400.0), dayOf("2025-06-30"))!!
        assertEquals(1, v.unstimmig)
        assertEquals("Bestand bleibt positiv", listOf("MSFT"), v.bestand.map { it.first })
        val rest = v.werte.single().usd
        assertEquals(175_000.5 - 32_500.5, rest, 1.0)
    }

    @Test
    fun realFullSaleClosesThePosition() {
        // sale of the order of magnitude of the holding: stays a full sale, no counter
        val h = listOf(
            tradeOf("2025-02-28", "FIVE", kauf = true, betrag = 175_000.5),
            tradeOf("2025-04-04", "FIVE", kauf = false, betrag = 175_000.5, ganz = true),
        )
        val v = Portfolioverlauf.congressOf(h, pricesOf("FIVE", 160.0), dayOf("2025-06-30"))!!
        assertEquals(0, v.unstimmig)
        assertTrue(v.bestand.isEmpty())
        // even with a price rise: 40 % more value, sale at the purchase amount is still above half
        val steigend = (Portfolioverlauf.dayOf(dayOf("2025-02-20"))..Portfolioverlauf.dayOf(dayOf("2025-06-30"))).map {
            val p = if (it >= Portfolioverlauf.dayOf(dayOf("2025-04-01"))) 224.0 else 160.0
            Candle(Portfolioverlauf.ms(it) + 20 * 3_600_000L, p, p, p, p)
        }
        val v2 = Portfolioverlauf.congressOf(h, mapOf("FIVE" to steigend), dayOf("2025-06-30"))!!
        assertEquals(0, v2.unstimmig)
        assertTrue(v2.bestand.isEmpty())
    }

    @Test
    fun partialSaleComputesAsBefore() {
        val h = listOf(
            tradeOf("2025-02-28", "CRM", kauf = true, betrag = 100_000.0),
            tradeOf("2025-04-04", "CRM", kauf = false, betrag = 25_000.0, teil = true),
        )
        val v = Portfolioverlauf.congressOf(h, pricesOf("CRM", 250.0), dayOf("2025-06-30"))!!
        assertEquals(0, v.unstimmig)
        assertEquals(75_000.0, v.werte.single().usd, 1.0)
    }

    private fun asset(name: String): String =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText()

    @Test
    fun disneyCoHasTickerDisInPapierJson() {
        val roh = asset("copytrading/papier.json")
        val i = roh.indexOf("\"w\":\"Disney Co\"")
        assertTrue("Zeile Disney Co fehlt", i > 0)
        val zeile = roh.substring(i, roh.indexOf('}', i))
        assertTrue(zeile, zeile.contains("\"k\":\"DIS\""))
        assertNotNull(zeile)
    }

    // Wied: rows read from the page image of the scans (filings 8220698, 8220714, 8220757, 8221177, 8221297).
    private fun messageOf(id: String): kotlinx.serialization.json.JsonObject {
        val o = kotlinx.serialization.json.Json.parseToJsonElement(asset("copytrading/papier.json")) as kotlinx.serialization.json.JsonObject
        return ((o["meldungen"] as kotlinx.serialization.json.JsonObject)[id] as kotlinx.serialization.json.JsonObject)
    }

    private fun linesFor(id: String): List<Map<String, String>> =
        (messageOf(id)["geschaefte"] as kotlinx.serialization.json.JsonArray).map { z ->
            (z as kotlinx.serialization.json.JsonObject).mapValues { (it.value as kotlinx.serialization.json.JsonPrimitive).content }
        }

    @Test
    fun wiedFilingsFromScansAreInPapierJson() {
        val a = linesFor("8220698")
        assertEquals(listOf("FTNT", "PAYC"), a.map { it["k"] })
        assertTrue(a.all { it["a"] == "VERKAUF" && it["d"] == "2024-11-19" && it["v"] == "15001" })
        val b = linesFor("8220714")
        assertEquals(listOf("FIVE", "PAYC", null), b.map { it["k"] })
        assertEquals("KAUF", b[2]["a"]); assertEquals("GS", b[2]["t"]); assertEquals("50001", b[2]["v"])
        val c = linesFor("8220757").first { it["t"] == "ST" }
        assertEquals("Smartsheet Inc", c["w"]); assertEquals("SMAR", c["k"]); assertEquals("100001", c["v"])
    }

    @Test
    fun wiedOcrDataErrorsAreCorrected() {
        val amzn = linesFor("8221177").single()
        assertEquals("AMZN", amzn["k"]); assertEquals("2025-06-17", amzn["d"]); assertEquals("TEILVERKAUF", amzn["a"])
        val payc = linesFor("8221297").first { it["k"] == "PAYC" }
        assertEquals("2025-12-17", payc["d"])
    }

    @Test
    fun noteNamesBondsAndBenchmarkIndices() {
        for (de in listOf(true, false)) {
            val t = app.tryfolio.i18n.Runde9aTexte.pvNote(de, 100, 80, 0, 5)
            assertTrue(t, if (de) t.contains("Euro-ETFs mit Dividenden") else t.contains("euro ETFs with dividends"))
            assertFalse(t, t.contains(";") || t.contains(Char(0x2013)) || t.contains(Char(0x2014)))
        }
    }
}
