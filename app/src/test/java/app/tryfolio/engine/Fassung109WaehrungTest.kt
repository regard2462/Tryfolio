package app.tryfolio.engine

import app.tryfolio.engine.LangeReihen.Reihe
import app.tryfolio.engine.WaehrungReihen.Waehrung
import app.tryfolio.i18n.WaehrungTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Exchange rates of the long series: file against values of the source, euro from D-Mark and euro, range, texts.
class Fassung109WaehrungTest {
    private fun asset(name: String): File =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private val datei by lazy { LangeReihen.readFrom(asset(LangeReihen.DATEI).readText(Charsets.UTF_8))!! }
    private fun m(jahr: Int, monat: Int) = LangeReihen.monthOf(jahr, monat)

    private val kopf = """"stand":"2026-11-12","quellen":{"kurse":{"name":"N","url":"https://x","reihe":"R","lizenz":"L"}}"""
    private fun smallForm(r: String) = LangeReihen.readFrom("""{$kopf,"r":{$r}}""")!!

    @Test fun fileCarriesTheSourceRates() {
        fun valueFor(r: Reihe, jahr: Int, monat: Int) = datei.reihen.getValue(r).valueFor(m(jahr, monat))
        // H.10 of the Federal Reserve, monthly averages
        assertEquals(358.02, valueFor(Reihe.KURS_JPY, 1971, 1)!!, 0.0)
        assertEquals(2.4058, valueFor(Reihe.KURS_GBP, 1971, 1)!!, 0.0)
        assertEquals(1.1591, valueFor(Reihe.KURS_EUR, 1999, 1)!!, 0.0)
        assertEquals(3.637, valueFor(Reihe.KURS_DEM, 1971, 1)!!, 0.0)
        assertEquals(1.6698, valueFor(Reihe.KURS_DEM, 1998, 12)!!, 0.0)
        assertNull(valueFor(Reihe.KURS_DEM, 1999, 1))
        assertNull(valueFor(Reihe.KURS_EUR, 1998, 12))
        for (r in listOf(Reihe.KURS_JPY, Reihe.KURS_CHF, Reihe.KURS_CAD, Reihe.KURS_GBP)) {
            assertTrue(r.name, datei.reihen.getValue(r).werte.none { it == null })
            assertEquals(m(1971, 1), datei.reihen.getValue(r).ab)
            assertTrue(r.name, datei.reihen.getValue(r).bis >= m(2026, 9))
        }
        assertEquals("public domain", datei.quelle(Reihe.KURS_JPY)!!.lizenz)
        assertTrue(datei.quelle(Reihe.KURS_EUR)!!.url.startsWith("https://www.federalreserve.gov/"))
    }

    @Test fun dollarInACurrency() {
        // Quotation per US dollar stays, dollars per pound is inverted
        assertEquals(358.02, WaehrungReihen.dollarInCurrency(datei, Waehrung.JPY)!!.valueFor(m(1971, 1))!!, 0.0)
        assertEquals(1.0 / 2.4058, WaehrungReihen.dollarInCurrency(datei, Waehrung.GBP)!!.valueFor(m(1971, 1))!!, 1e-12)
        assertEquals(Waehrung.entries, WaehrungReihen.availableCurrencies(datei))
    }

    @Test fun euroFromMarkAndEuro() {
        val e = WaehrungReihen.dollarInCurrency(datei, Waehrung.EUR)!!
        assertEquals(m(1971, 1), e.ab)
        assertEquals(3.637 / WaehrungReihen.MARK_JE_EURO, e.valueFor(m(1971, 1))!!, 1e-12)
        assertEquals(1.6698 / WaehrungReihen.MARK_JE_EURO, e.valueFor(m(1998, 12))!!, 1e-12)
        assertEquals(1.0 / 1.1591, e.valueFor(m(1999, 1))!!, 1e-12)
        assertTrue(e.werte.none { it == null })
        // The jump at the transition stays small (no break between mark and euro)
        val a = e.valueFor(m(1998, 12))!!; val b = e.valueFor(m(1999, 1))!!
        assertTrue(kotlin.math.abs(b / a - 1.0) < 0.06)
    }

    @Test fun euroOnlyPartAndGaps() {
        val nurEuro = smallForm(""""fx_eur":{"ab":"1999-01","w":[1.25,null,0.5]}""")
        val e = WaehrungReihen.dollarInCurrency(nurEuro, Waehrung.EUR)!!
        assertEquals(listOf(0.8, null, 2.0), e.werte)
        val nurMark = smallForm(""""fx_dem":{"ab":"1998-11","w":[2.0,1.95583]}""")
        val d = WaehrungReihen.dollarInCurrency(nurMark, Waehrung.EUR)!!
        assertEquals(2.0 / 1.95583, d.werte[0]!!, 1e-12)
        assertEquals(1.0, d.werte[1]!!, 1e-12)
        assertNull(WaehrungReihen.dollarInCurrency(nurMark, Waehrung.JPY))
        assertEquals(listOf(Waehrung.EUR), WaehrungReihen.availableCurrencies(nurMark))
        assertTrue(WaehrungReihen.availableCurrencies(smallForm(""""fx_jpy":{"ab":"1999-01","w":[null,null]}""")).isEmpty())
        // Zero and negative values give gaps instead of infinity
        assertEquals(listOf(null, 0.5), WaehrungReihen.dollarInCurrency(smallForm(""""fx_gbp":{"ab":"1999-01","w":[0,2]}"""), Waehrung.GBP)!!.werte)
    }

    @Test fun rangeWithHighLowAndChange() {
        val r = LangeReihen.Monatsreihe(m(2000, 1), listOf(100.0, 120.0, null, 60.0, 90.0))
        val s = WaehrungReihen.spreadOf(r)!!
        assertEquals(m(2000, 1), s.erster.monat)
        assertEquals(m(2000, 5), s.letzter.monat)
        assertEquals(120.0, s.hoch.wert, 0.0)
        assertEquals(m(2000, 2), s.hoch.monat)
        assertEquals(60.0, s.tief.wert, 0.0)
        assertEquals(m(2000, 4), s.tief.monat)
        assertEquals(-10.0, s.aenderung, 1e-12)
        assertNull(WaehrungReihen.spreadOf(LangeReihen.Monatsreihe(m(2000, 1), listOf(null, 1.0))))
        assertEquals(2000, WaehrungReihen.yearFor(m(2000, 12)))
        assertEquals(12, WaehrungReihen.monthOfYear(m(2000, 12)))
        assertEquals(1, WaehrungReihen.monthOfYear(m(2001, 1)))
    }

    @Test fun oldFileWithoutRatesStaysReadable() {
        val alt = LangeReihen.readFrom("""{"stand":"2026-11-12","quellen":{"gold":{"name":"N","url":"https://x","reihe":"R","lizenz":"L"}},"r":{"gold":{"ab":"1960-01","w":[35,36]}}}""")
        assertNotNull(alt)
        assertTrue(WaehrungReihen.availableCurrencies(alt!!).isEmpty())
        assertNull(WaehrungReihen.dollarInCurrency(alt, Waehrung.EUR))
    }

    @Test fun textsInBothLanguages() {
        assertEquals(WaehrungTexte.keyOf(true), WaehrungTexte.keyOf(false))
        for (k in WaehrungTexte.keyOf(true)) for (d in listOf(true, false)) {
            val t = WaehrungTexte.text(d, k, listOf("1", "2", "3", "4"))
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains('{') || t.contains('—') || t.contains('…') || t.contains('?'))
        }
        for (w in Waehrung.entries) assertTrue(w.name in WaehrungTexte.keyOf(true))
        assertEquals("US-Dollar in Euro: 0,89, seit 1971 -22 %", WaehrungTexte.text(true, "kurz", listOf("Euro", "0,89", "1971", "-22 %")))
    }
}
