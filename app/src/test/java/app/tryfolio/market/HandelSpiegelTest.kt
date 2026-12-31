package app.tryfolio.market

import app.tryfolio.engine.LaenderZusatz
import app.tryfolio.engine.LaenderZusatz.Warengruppe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Trade of a country without its own report: mirrored from the imports of the reporting countries.
class HandelSpiegelTest {
    private val kennungen = HandelAbruf.Kennungen(
        emptyMap(),
        mapOf(364 to "IRN", 156 to "CHN", 792 to "TUR", 368 to "IRQ", 699 to "IND"),
    )

    private fun zeile(feld: String, wert: String, w: Double) = """{"$feld":$wert,"primaryValue":$w}"""
    private fun answerFor(vararg z: String) = """{"data":[${z.joinToString(",")}],"error":""}"""

    private val gesamt = answerFor(
        zeile("reporterCode", "156", 600.0), zeile("reporterCode", "792", 300.0), zeile("reporterCode", "368", 100.0),
        zeile("reporterCode", "364", 5.0), zeile("reporterCode", "999", 50.0),
    )

    @Test
    fun urlsAskWithCountryAsPartner() {
        val a = HandelAbruf.mirrorPartnersUrl(364, 2024)
        assertTrue(a.contains("reporterCode=&") && a.contains("partnerCode=364") && a.contains("flowCode=M") && a.contains("cmdCode=TOTAL"))
        val g = HandelAbruf.mirrorGoodsUrl(364, 2024, listOf(156, 792))
        assertTrue(g.contains("reporterCode=156,792&") && g.contains("cmdCode=AG2") && g.contains("partnerCode=364"))
    }

    @Test
    fun buyersWithoutCountryItselfAndUnknowns() {
        assertEquals(listOf(156, 792, 368), HandelAbruf.mirrorBuyers(gesamt, "IRN", kennungen))
    }

    @Test
    fun mirroringWeightedByImportsAndMarksTrade() {
        val gueter = answerFor(zeile("cmdCode", "\"27\"", 70.0), zeile("cmdCode", "\"39\"", 20.0), zeile("cmdCode", "\"84\"", 10.0))
        val h = HandelAbruf.mirrorTradeData(gesamt, listOf(gueter), 2024, "IRN", kennungen)!!
        assertTrue(h.spiegel)
        assertEquals(0.0, h.wert, 0.0)
        assertEquals(listOf("CHN" to 600, "TUR" to 300, "IRQ" to 100), h.partner)
        assertEquals(listOf(Warengruppe.BRENNSTOFF to 700, Warengruppe.KUNSTSTOFF to 200, Warengruppe.MASCHINEN to 100), h.gueter)
        assertNull(HandelAbruf.mirrorTradeData(answerFor(), emptyList(), 2024, "IRN", kennungen))
    }

    @Test
    fun mirroredTradeSurvivesSaveAndRead() {
        val h = LaenderZusatz.Handel(2024, 0.0, listOf(Warengruppe.BRENNSTOFF to 700), listOf("CHN" to 600), spiegel = true)
        val aus = HandelAbruf.parseTradeStats(HandelAbruf.writeOut("IRN", h, 1L), "IRN")!!.handel!!
        assertTrue(aus.spiegel)
        assertEquals("CHN" to 600, aus.partner[0])
        val eigen = HandelAbruf.parseTradeStats(HandelAbruf.writeOut("IRN", LaenderZusatz.Handel(2024, 5.0, h.gueter, h.partner), 1L), "IRN")!!.handel!!
        assertTrue(!eigen.spiegel)
    }

    @Test
    fun noteTextInBothLanguages() {
        assertTrue(app.tryfolio.i18n.HandelSpiegelTexte.text(true).startsWith("Gespiegelt aus Partnerdaten"))
        assertTrue(app.tryfolio.i18n.HandelSpiegelTexte.text(false).startsWith("Mirrored from partner data"))
    }
}
