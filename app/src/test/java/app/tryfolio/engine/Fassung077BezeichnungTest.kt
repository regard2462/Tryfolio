package app.tryfolio.engine

import app.tryfolio.data.Lang
import app.tryfolio.data.WidgetKartenBau
import app.tryfolio.i18n.I18n
import app.tryfolio.widgetStockLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Numeric tickers (Korea, Japan, Hong Kong, Taiwan, China) are never shown as a label, the name is used there.
class Fassung077BezeichnungTest {
    @Before fun inGerman() { I18n.lang = Lang.DE }

    @Test fun detectNumericTickers() {
        for (s in listOf("000660.KS", "005930.KS", "7203.T", "0700.HK", "2330.TW", "600519.SS", "300750.SZ", "9988", "285A.T")) {
            assertTrue(s, HeatmapBeschriftung.isDigitsOnly(s))
        }
        for (s in listOf("NVDA", "SAP.DE", "BRK-B", "BTC-EUR", "^GDAXI", "3IN.L", "HY9H.F", "D05.SI", "", "SKHY")) {
            assertFalse(s, HeatmapBeschriftung.isDigitsOnly(s))
        }
    }

    @Test fun nameInsteadOfNumber() {
        assertEquals("SK Hynix", HeatmapBeschriftung.displayLabel("000660.KS", "SK Hynix"))
        assertEquals("Samsung Electronics", HeatmapBeschriftung.displayLabel("005930.KS", " Samsung Electronics "))
        assertEquals("Toyota Motor", HeatmapBeschriftung.displayLabel("7203.T", "Toyota Motor"))
        assertEquals("Tencent Holdings", HeatmapBeschriftung.displayLabel("0700.HK", "Tencent Holdings"))
    }

    @Test fun nameIsNeverShortened() {
        val lang = "Taiwan Semiconductor Manufacturing Company Limited"
        assertEquals(lang, HeatmapBeschriftung.displayLabel("2330.TW", lang))
    }

    @Test fun numberWithoutNameGivesNull() {
        assertNull(HeatmapBeschriftung.displayLabel("000660.KS", null))
        assertNull(HeatmapBeschriftung.displayLabel("000660.KS", "  "))
    }

    @Test fun letterTickersStayTickers() {
        assertEquals("NVDA", HeatmapBeschriftung.displayLabel("NVDA", "NVIDIA"))
        assertEquals("SAP", HeatmapBeschriftung.displayLabel("SAP.DE", "SAP SE"))
        assertEquals("BRK", HeatmapBeschriftung.displayLabel("BRK-B", "Berkshire"))
        assertEquals("SAP.DE", HeatmapBeschriftung.displayLabel("SAP.DE", "SAP SE", ohneEndung = false))
        assertEquals("SK Hynix", HeatmapBeschriftung.displayLabel("000660.KS", "SK Hynix", ohneEndung = false))
    }

    @Test fun widgetLabelUsesFullNameForNumber() {
        assertEquals("SK Hynix", widgetStockLabel("SK Hynix", "000660"))
        assertEquals("Samsung Electronics Co", widgetStockLabel("Samsung Electronics Co", "005930"))
        // as before: short name in one word, otherwise the ticker
        assertEquals("Apple", widgetStockLabel("Apple", "AAPL"))
        assertEquals("ABBV", widgetStockLabel("AbbVie Inc Holdings Corporation", "ABBV"))
    }

    @Test fun widgetTitleWithNameInsteadOfNumber() {
        val karte = WidgetKartenBau.volatilityCard("000660.KS", 0.5, 0.4, 1.25, null, "", 0L, "SK Hynix")
        assertTrue(karte.titel, karte.titel.endsWith("SK Hynix"))
        assertFalse(karte.titel.contains("000660"))
        val ohneName = WidgetKartenBau.signalsOf("000660.KS", emptyList(), "", 0L)
        assertFalse(ohneName.titel.contains("000660"))
        val us = WidgetKartenBau.signalsOf("NVDA", emptyList(), "", 0L, "NVIDIA")
        assertTrue(us.titel, us.titel.endsWith("NVDA"))
    }

    @Test fun candidatesForNumericTicker() {
        assertEquals(listOf("NVDA"), app.tryfolio.engine.HeatmapBeschriftung.candidatesFor("NVDA", "NVIDIA"))
        assertEquals(listOf("Samsung Electronics", "Samsung"), app.tryfolio.engine.HeatmapBeschriftung.candidatesFor("005930.KS", "Samsung Electronics"))
        // A first word of two characters says nothing, the name stays whole
        assertEquals(listOf("SK Hynix"), app.tryfolio.engine.HeatmapBeschriftung.candidatesFor("000660.KS", "SK Hynix"))
        assertEquals(listOf("Toyota"), app.tryfolio.engine.HeatmapBeschriftung.candidatesFor("7203.T", "Toyota"))
        assertEquals(emptyList<String>(), app.tryfolio.engine.HeatmapBeschriftung.candidatesFor("7203.T", ""))
    }
}
