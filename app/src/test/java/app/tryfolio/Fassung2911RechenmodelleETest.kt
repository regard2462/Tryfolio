package app.tryfolio

import app.tryfolio.data.Quote
import app.tryfolio.engine.BullBear
import app.tryfolio.engine.ExportSchluss
import app.tryfolio.ui.ExportBauer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// [29.11. RM-31] The scale sentence in the export states the dividend yield of the dividend chapter (3,10), not that of the provider (3,2).
class Fassung2911RechenmodelleETest {
    @Test fun balanceNamesChapterReturn() {
        val w = BullBear.balanceScale(listOf(BullBear.Punkt(BullBear.Seite.BULL, kennzahl = BullBear.Kennzahl.DIVIDENDE_SOLIDE, werte = listOf(3.2, 40.0, 0.0))))!!
        val reihe = ExportSchluss.Reihe(emptyList(), false)
        val q = Quote(symbol = "TST", price = 100.0, nativePrice = 100.0, nativeCurrency = "USD")
        val alt = ExportBauer.scaleExportData(w, null, q, true, reihe)!!.punkte.single().text
        assertTrue(alt, alt.contains("3,2") || alt.contains("3.2"))
        val neu = ExportBauer.scaleExportData(w, null, q, true, reihe, divRendite = 3.10)!!.punkte.single().text
        assertTrue(neu, neu.contains("3,1") || neu.contains("3.1"))
        assertFalse(neu, neu.contains("3,2") || neu.contains("3.2"))
    }
}
