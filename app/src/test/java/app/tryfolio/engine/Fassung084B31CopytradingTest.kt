package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.market.Kongress
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.ui.kongressMarken
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

// Aufgabe B31: Copytrading Tony Wied. Beschriftung Teilverkauf gegen Verkauf, Vollverkauf unter dem Bestand (MSFT),
// Zeile ohne Kuerzel (Disney Co).
class Fassung084B31CopytradingTest {

    private var alteSprache = I18n.lang

    @Before fun vorher() { alteSprache = I18n.lang }
    @After fun nachher() { I18n.lang = alteSprache }

    private fun tag(s: String): Long = Portfolioverlauf.iso(s)

    private fun handel(t: String, k: String, kauf: Boolean, betrag: Double, ganz: Boolean = false, teil: Boolean = false) =
        Portfolioverlauf.Handel(tag(t), k, k, kauf, betrag, ganz, option = false, teil = teil)

    private fun verlauf(vararg h: Portfolioverlauf.Handel) =
        Portfolioverlauf.KongressVerlauf(emptyList(), h.toList(), 0, 0, emptyList())

    @Test
    fun teilverkaufUndVerkaufAmSelbenTagHabenGetrennteMarken() {
        val v = verlauf(
            handel("2026-07-14", "CRM", kauf = false, betrag = 32_500.5, teil = true),
            handel("2026-07-14", "HUBS", kauf = false, betrag = 32_500.5, teil = true),
            handel("2026-07-14", "ANET", kauf = false, betrag = 75_000.5, ganz = true),
            handel("2026-07-14", "UPST", kauf = true, betrag = 8_000.5),
        )
        I18n.lang = Lang.DE
        val de = kongressMarken(v)
        assertEquals(3, de.size)
        assertEquals(1, de.count { it.kauf })
        val teil = de.single { it.text.startsWith("Teilverkauf ") }
        val voll = de.single { it.text.startsWith("Verkauf ") }
        assertFalse(teil.kauf)
        assertFalse(voll.kauf)
        assertTrue(teil.text, teil.text.contains("CRM") && teil.text.contains("HUBS") && !teil.text.contains("ANET"))
        assertTrue(voll.text, voll.text.contains("ANET") && !voll.text.contains("CRM"))
        I18n.lang = Lang.EN
        val en = kongressMarken(v)
        assertTrue(en.single { it.text.startsWith("Partial sale ") }.text.contains("CRM"))
        assertTrue(en.single { it.text.startsWith("Sale ") }.text.contains("ANET"))
    }

    @Test
    fun meldungsartPartialSaleWirdAlsTeilverkaufMarkiert() {
        fun g(art: Kongress.Art) = Kongress.Geschaeft(
            inhaber = "JT", wert = "Adobe Inc.", kuerzel = "ADBE", typ = "ST", art = art,
            datum = tag("2026-07-14"), gemeldet = tag("2026-08-18"), von = 1_001, bis = 15_000,
        )
        assertTrue(Portfolioverlauf.handelAus(g(Kongress.Art.TEILVERKAUF))!!.teil)
        assertFalse(Portfolioverlauf.handelAus(g(Kongress.Art.TEILVERKAUF))!!.ganz)
        assertFalse(Portfolioverlauf.handelAus(g(Kongress.Art.VERKAUF))!!.teil)
        assertTrue(Portfolioverlauf.handelAus(g(Kongress.Art.VERKAUF))!!.ganz)
    }

    private fun kurse(k: String, preis: Double, von: String = "2025-02-20", bis: String = "2025-06-30"): Map<String, List<Candle>> {
        val t0 = Portfolioverlauf.tag(tag(von))
        val t1 = Portfolioverlauf.tag(tag(bis))
        return mapOf(k to (t0..t1).map { Candle(Portfolioverlauf.ms(it) + 20 * 3_600_000L, preis, preis, preis, preis) })
    }

    @Test
    fun vollverkaufWeitUnterBestandRechnetAlsTeilverkauf() {
        // MSFT: Kauf 175.000 (Mitte von 100 bis 250 Tsd.), Verkauf 32.500 als Vollverkauf gemeldet
        val h = listOf(
            handel("2025-02-28", "MSFT", kauf = true, betrag = 175_000.5),
            handel("2025-04-04", "MSFT", kauf = false, betrag = 32_500.5, ganz = true),
        )
        val v = Portfolioverlauf.kongress(h, kurse("MSFT", 400.0), tag("2025-06-30"))!!
        assertEquals(1, v.unstimmig)
        assertEquals("Bestand bleibt positiv", listOf("MSFT"), v.bestand.map { it.first })
        val rest = v.werte.single().usd
        assertEquals(175_000.5 - 32_500.5, rest, 1.0)
    }

    @Test
    fun echterVollverkaufSchliesstDiePosition() {
        // Verkauf in der Groessenordnung des Bestands: bleibt Vollverkauf, kein Zaehler
        val h = listOf(
            handel("2025-02-28", "FIVE", kauf = true, betrag = 175_000.5),
            handel("2025-04-04", "FIVE", kauf = false, betrag = 175_000.5, ganz = true),
        )
        val v = Portfolioverlauf.kongress(h, kurse("FIVE", 160.0), tag("2025-06-30"))!!
        assertEquals(0, v.unstimmig)
        assertTrue(v.bestand.isEmpty())
        // Auch bei Kursanstieg: 40 % mehr Wert, Verkauf zum Kaufbetrag liegt noch ueber der Haelfte
        val steigend = (Portfolioverlauf.tag(tag("2025-02-20"))..Portfolioverlauf.tag(tag("2025-06-30"))).map {
            val p = if (it >= Portfolioverlauf.tag(tag("2025-04-01"))) 224.0 else 160.0
            Candle(Portfolioverlauf.ms(it) + 20 * 3_600_000L, p, p, p, p)
        }
        val v2 = Portfolioverlauf.kongress(h, mapOf("FIVE" to steigend), tag("2025-06-30"))!!
        assertEquals(0, v2.unstimmig)
        assertTrue(v2.bestand.isEmpty())
    }

    @Test
    fun teilverkaufRechnetWieBisher() {
        val h = listOf(
            handel("2025-02-28", "CRM", kauf = true, betrag = 100_000.0),
            handel("2025-04-04", "CRM", kauf = false, betrag = 25_000.0, teil = true),
        )
        val v = Portfolioverlauf.kongress(h, kurse("CRM", 250.0), tag("2025-06-30"))!!
        assertEquals(0, v.unstimmig)
        assertEquals(75_000.0, v.werte.single().usd, 1.0)
    }

    private fun asset(name: String): String =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText()

    @Test
    fun disneyCoHatInPapierJsonDasKuerzelDis() {
        val roh = asset("copytrading/papier.json")
        val i = roh.indexOf("\"w\":\"Disney Co\"")
        assertTrue("Zeile Disney Co fehlt", i > 0)
        val zeile = roh.substring(i, roh.indexOf('}', i))
        assertTrue(zeile, zeile.contains("\"k\":\"DIS\""))
        assertNotNull(zeile)
    }

    // Wied: Zeilen am Seitenbild der Scans gelesen (Meldungen 8220698, 8220714, 8220757, 8221177, 8221297).
    private fun meldung(id: String): kotlinx.serialization.json.JsonObject {
        val o = kotlinx.serialization.json.Json.parseToJsonElement(asset("copytrading/papier.json")) as kotlinx.serialization.json.JsonObject
        return ((o["meldungen"] as kotlinx.serialization.json.JsonObject)[id] as kotlinx.serialization.json.JsonObject)
    }

    private fun zeilen(id: String): List<Map<String, String>> =
        (meldung(id)["geschaefte"] as kotlinx.serialization.json.JsonArray).map { z ->
            (z as kotlinx.serialization.json.JsonObject).mapValues { (it.value as kotlinx.serialization.json.JsonPrimitive).content }
        }

    @Test
    fun wiedMeldungenAusDenScansStehenInPapierJson() {
        val a = zeilen("8220698")
        assertEquals(listOf("FTNT", "PAYC"), a.map { it["k"] })
        assertTrue(a.all { it["a"] == "VERKAUF" && it["d"] == "2024-11-19" && it["v"] == "15001" })
        val b = zeilen("8220714")
        assertEquals(listOf("FIVE", "PAYC", null), b.map { it["k"] })
        assertEquals("KAUF", b[2]["a"]); assertEquals("GS", b[2]["t"]); assertEquals("50001", b[2]["v"])
        val c = zeilen("8220757").first { it["t"] == "ST" }
        assertEquals("Smartsheet Inc", c["w"]); assertEquals("SMAR", c["k"]); assertEquals("100001", c["v"])
    }

    @Test
    fun wiedDatenfehlerDerTexterkennungSindBerichtigt() {
        val amzn = zeilen("8221177").single()
        assertEquals("AMZN", amzn["k"]); assertEquals("2025-06-17", amzn["d"]); assertEquals("TEILVERKAUF", amzn["a"])
        val payc = zeilen("8221297").first { it["k"] == "PAYC" }
        assertEquals("2025-12-17", payc["d"])
    }

    @Test
    fun hinweisNenntAnleihenUndVergleichsindizes() {
        for (de in listOf(true, false)) {
            val t = app.tryfolio.i18n.Runde9aTexte.pvNote(de, 100, 80, 0, 5)
            assertTrue(t, if (de) t.contains("Euro-ETFs mit Dividenden") else t.contains("euro ETFs with dividends"))
            assertFalse(t, t.contains(";") || t.contains(Char(0x2013)) || t.contains(Char(0x2014)))
        }
    }
}
