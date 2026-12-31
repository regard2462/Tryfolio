package app.tryfolio.engine

import app.tryfolio.i18n.AbstandTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Gap of US index funds to their index (SEC Form N-CEN): reader, core figures and distribution on an excerpt
// of the bundle file, plus maintenance of the whole file.
class Fassung078AbstandTest {
    private fun asset(name: String): File =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private val ausschnitt by lazy {
        IndexAbstand.readFrom(javaClass.classLoader!!.getResourceAsStream("abstand/etf-abstand-ausschnitt.json")!!.readBytes().decodeToString())!!
    }

    @Test fun readsFundsAndYears() {
        val d = ausschnitt
        assertEquals("2026-11-12", d.stand)
        val spy = IndexAbstand.forItem(d, "spy")!!
        assertEquals(12, spy.monat)
        assertEquals(2018, spy.jahre.first().jahr)
        assertEquals(-0.09, spy.jahre.first().nach, 1e-9)
        assertEquals(0.0, spy.jahre.first().vor!!, 1e-9)
        assertEquals(2025, spy.jahre.last().jahr)
        // Fiscal year ends in March: the year is the calendar year of the end
        val ivv = IndexAbstand.forItem(d, "IVV")!!
        assertEquals(3, ivv.monat)
        assertEquals(2019, ivv.jahre.first().jahr)
        assertEquals(2026, ivv.jahre.last().jahr)
    }

    @Test fun onlyTickersWithoutExchangeSuffix() {
        val d = ausschnitt
        assertNotNull(IndexAbstand.forItem(d, "VOO"))
        assertNull(IndexAbstand.forItem(d, "VOO.L"))
        assertNull(IndexAbstand.forItem(d, "^SPY"))
        assertNull(IndexAbstand.forItem(d, "XXXX"))
        assertNull(IndexAbstand.forItem(d, ""))
    }

    @Test fun coreFigureValues() {
        val voo = IndexAbstand.forItem(ausschnitt, "VOO")!!
        val k = IndexAbstand.coreOf(voo)
        assertEquals(8, k.jahre)
        assertEquals(2018, k.von)
        assertEquals(2025, k.bis)
        // Mean after costs: (-14 -3 -15 -17 -12 -18 -18 -17) / 8 hundredths
        assertEquals(-0.1425, k.mittel, 1e-9)
        assertEquals(0.0025, k.mittelVor!!, 1e-9)
        assertEquals(0.145, k.kosten!!, 1e-9)
    }

    @Test fun gap_and_missingValues() {
        val text = """{"stand":"2026-11-12","grenzen":[-50,0,50],"verteilung":[{"j":2025,"n":4,"m":-10,"mv":null,"k":[1,2,1,0]}],
            "fonds":[{"t":["AAA"],"n":"Fonds A","m":6,"ab":2020,"v":[null,null,5],"a":[-20,null,-10]}]}"""
        val d = IndexAbstand.readFrom(text)!!
        val f = IndexAbstand.forItem(d, "AAA")!!
        assertEquals(listOf(2020, 2022), f.jahre.map { it.jahr })
        assertNull(f.jahre[0].vor)
        val k = IndexAbstand.coreOf(f)
        assertEquals(-0.15, k.mittel, 1e-9)
        assertEquals(0.05, k.mittelVor!!, 1e-9)
        assertEquals(0.15, k.kosten!!, 1e-9)
        assertNull(d.verteilung[0].medianVor)
        assertEquals(0.75, IndexAbstand.shareBehind(d, d.verteilung[0]), 1e-9)
    }

    @Test fun unreadableIsRejected() {
        assertNull(IndexAbstand.readFrom(""))
        assertNull(IndexAbstand.readFrom("{}"))
        // Number of classes does not match the bounds: no distribution, hence no file
        assertNull(IndexAbstand.readFrom("""{"stand":"2026-11-12","grenzen":[-50,0],"verteilung":[{"j":2025,"n":4,"m":0,"k":[2,2]}],"fonds":[{"t":["A"],"n":"A","ab":2020,"v":[1],"a":[1]}]}"""))
        // Bounds not ascending
        assertNull(IndexAbstand.readFrom("""{"stand":"2026-11-12","grenzen":[0,-50],"verteilung":[{"j":2025,"n":4,"m":0,"k":[2,1,1]}],"fonds":[{"t":["A"],"n":"A","ab":2020,"v":[1],"a":[1]}]}"""))
    }

    @Test fun distributionOf() {
        val d = ausschnitt
        // 2026 is incomplete (757 funds), the full year is 2025
        val v = IndexAbstand.fullYearDistribution(d)
        assertEquals(2025, v.jahr)
        assertEquals(2144, v.anzahl)
        assertEquals(-0.18, v.median, 1e-9)
        // Classes up to bound 0: 47 + 92 + 375 + 403 + 394 + 402 of 2144
        assertEquals(1713.0 / 2144.0, IndexAbstand.shareBehind(d, v), 1e-9)
        assertEquals(0, IndexAbstand.classFor(d, -3.0))
        assertEquals(5, IndexAbstand.classFor(d, -0.05))
        assertEquals(6, IndexAbstand.classFor(d, 0.0))
        assertEquals(10, IndexAbstand.classFor(d, 4.0))
    }

    @Test fun wholeFileIsMaintained() {
        val n = IndexAbstand.DATEI
        val text = asset(n).readText(Charsets.UTF_8)
        val d = IndexAbstand.readFrom(text)!!
        assertTrue(n in Alter.listedFiles())
        assertEquals(1, Datenbuendel.SCHEMA[n])
        assertTrue(asset(n).length() < 400_000)
        assertTrue(d.fonds.size > 2000)
        assertTrue(d.verteilung.size >= 8)
        // Before costs the median of the index funds is near zero, after costs below it
        val v = IndexAbstand.fullYearDistribution(d)
        assertTrue(kotlin.math.abs(v.medianVor!!) < 0.05)
        assertTrue(v.median < 0 && v.median > -0.5)
        assertTrue(IndexAbstand.shareBehind(d, v) in 0.6..0.95)
        val im = listOf(File("../daten/$n"), File("daten/$n")).first { it.exists() }
        assertEquals(text, im.readText(Charsets.UTF_8))
        assertTrue(app.tryfolio.market.Daten.isValidDataFile(n, text))
    }

    @Test fun textsInBothLanguages() {
        assertEquals(AbstandTexte.keyOf(true), AbstandTexte.keyOf(false))
        for (de in listOf(true, false)) for (k in AbstandTexte.keyOf(de)) {
            val t = AbstandTexte.text(de, k, listOf("a", "b", "c", "d"))
            assertTrue(k, t.isNotBlank() && !t.contains("{") && !t.contains("–") && !t.contains("—"))
        }
    }

    @Test fun mentionInSourceList() {
        val notice = listOf("NOTICE", "../NOTICE").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8).replace(Regex("\\s+"), " ")
        assertTrue(notice.contains("etf-abstand.json: U.S. Securities and Exchange Commission, Form N-CEN Data Sets"))
    }
}
