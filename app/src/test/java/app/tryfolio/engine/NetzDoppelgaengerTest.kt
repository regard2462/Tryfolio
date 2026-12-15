package app.tryfolio.engine

import app.tryfolio.market.NetzAuto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Dieselbe nicht boersennotierte Firma aus zwei Quellen steht nur einmal im Netz (Vistra: Public Power, LLC).
class NetzDoppelgaengerTest {
    private val stand = "2026-11-26"
    private val vst = Netz.Knoten("VST", Netz.Typ.FIRMA, "Vistra", symbole = listOf("VST"))
    private val andere = Netz.Knoten("XYZ", Netz.Typ.FIRMA, "Andere AG", symbole = listOf("XYZ"))
    private val quelle = Netz.Quelle("GLEIF", "https://search.gleif.org/#/record/123", true)

    private fun kante(id: String, von: String, nach: String) = Netz.Kante(
        id = id, von = von, nach = nach, art = Netz.Art.TOCHTER, umfang = null, seit = null, bis = null, status = Netz.Status.DEFINITIV,
        guete = Netz.Guete.B, quelle = quelle, weitere = emptyList(), stand = stand, ablauf = null, hinweis = null, hinweisEn = null,
        bedingt = false, teil = null, schluessel = false, herkunft = Netz.Herkunft.GEMELDET,
    )

    @Test fun gleicheTochterAusZweiQuellenWirdZusammengefuehrt() {
        val basis = Netz.Graph(mapOf("VST" to vst), emptyList())
        val ex21 = NetzAuto.exhibit21(vst, listOf("Public Power, LLC"), "https://www.sec.gov/Archives/edgar/data/1692819/x/ex21.htm", basis, stand)
        val g1 = basis.mit(ex21.knoten, ex21.kanten)
        val lei = Netz.Knoten("lei:5493001KJTIIGC8Y1R12", Netz.Typ.FIRMA, "Public Power, LLC", lei = "5493001KJTIIGC8Y1R12")
        val g2 = g1.mit(listOf(lei), listOf(kante("lei:VST:1", "VST", lei.id)))
        assertEquals(1, g2.knoten.values.count { it.name == "Public Power, LLC" })
        assertEquals(1, g2.kanten.count { it.von == "VST" && it.art == Netz.Art.TOCHTER })
    }

    @Test fun gleichnamigeTochterEinesAnderenKonzernsBleibtGetrennt() {
        val basis = Netz.Graph(mapOf("VST" to vst, "XYZ" to andere), emptyList())
        val ex21 = NetzAuto.exhibit21(vst, listOf("Public Power, LLC"), "https://www.sec.gov/Archives/edgar/data/1692819/x/ex21.htm", basis, stand)
        val g1 = basis.mit(ex21.knoten, ex21.kanten)
        val lei = Netz.Knoten("lei:ABC", Netz.Typ.FIRMA, "Public Power, LLC", lei = "ABC")
        val g2 = g1.mit(listOf(lei), listOf(kante("lei:XYZ:1", "XYZ", lei.id)))
        assertEquals(2, g2.knoten.values.count { it.name == "Public Power, LLC" })
        assertTrue(g2.kanten.any { it.von == "XYZ" })
    }
}
