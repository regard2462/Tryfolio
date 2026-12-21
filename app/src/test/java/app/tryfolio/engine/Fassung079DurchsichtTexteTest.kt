package app.tryfolio.engine

import app.tryfolio.i18n.DepotTexte
import app.tryfolio.i18n.StrategieTexte
import app.tryfolio.ui.splitNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.79, review of performance, portfolio tools, plan and politics: new text keys in both languages, key line
// and explanation of the sales record and of the phase counter rule.
class Fassung079DurchsichtTexteTest {

    @Test
    fun newPortfolioTextsInBothLanguages() {
        for (k in listOf("st.etfEuro", "wl.prozentStart")) {
            val de = DepotTexte.text(true, k, emptyList())
            val en = DepotTexte.text(false, k, emptyList())
            assertTrue(k, de.isNotBlank() && en.isNotBlank())
            assertNotEquals(k, de, en)
        }
    }

    @Test
    fun saleRecordNoteSplitsIntoHeadlineAndExplanation() {
        val text = StrategieTexte.text(true, "vk.hint", listOf("5", "8")) + "\n" + StrategieTexte.text(true, "vk.steuer", emptyList())
        val teile = splitNote(text, null)!!
        assertEquals("5 von 8 mit Gewinn", teile.first)
        assertEquals("Ergebnisse vor Gebühren und Steuern.", teile.second)
    }

    @Test
    fun shortNoteWithHeadlineSitsBehindInfo() {
        val teile = splitNote("Wechselkurse, Dividenden und Käufe in der Krise sind nicht eingerechnet.", "Modellrechnung")!!
        assertEquals("Modellrechnung", teile.first)
        assertTrue(teile.second.startsWith("Wechselkurse"))
    }
}
