package app.tryfolio.ui

import androidx.compose.ui.graphics.Color
import app.tryfolio.engine.Netz
import app.tryfolio.engine.NetzTestHilfe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.86: subsidiary lines without label, subsidiaries without ticker inherit the parent's logo (slightly toned down).
class Fassung0212NetzTochterTest {
    private val h = NetzTestHilfe

    @Test fun tochterLinieHatKeineBeschriftungLieferungSchon() {
        val t = h.kante("MUT", Netz.Art.TOCHTER, "KIND")
        val l = h.kante("MUT", Netz.Art.LIEFERT, "ZUL", umfang = Netz.Umfang(2.0e9, Netz.Einheit.USD, Netz.Bezug.UMSATZ))
        assertFalse(NetzAnzeige.beschriftet(t))
        assertTrue(NetzAnzeige.beschriftet(l))
        assertTrue(NetzAnzeige.kantenText(l).isNotEmpty())
        for (art in Netz.Art.entries) assertEquals(art != Netz.Art.TOCHTER, NetzAnzeige.beschriftet(h.kante("A", art, "B")))
    }

    @Test fun tochterOhneKuerzelErbtLogoDerMutter() {
        val g = Netz.Graph(
            mapOf(
                "MUT" to h.knoten("MUT", symbole = listOf("MUT")), "KIND" to h.knoten("KIND"), "ENKEL" to h.knoten("ENKEL"),
                "EIGEN" to h.knoten("EIGEN", symbole = listOf("EIG")), "FREMD" to h.knoten("FREMD"), "ZUL" to h.knoten("ZUL"),
            ),
            listOf(
                h.kante("MUT", Netz.Art.TOCHTER, "KIND"), h.kante("KIND", Netz.Art.TOCHTER, "ENKEL"), h.kante("MUT", Netz.Art.TOCHTER, "EIGEN"),
                h.kante("ZUL", Netz.Art.LIEFERT, "FREMD"),
            ),
        )
        val ids = g.knoten.keys.toList()
        val e = logoErben(g, ids, g.kanten, "MUT")
        assertEquals("MUT", e["KIND"]?.id)
        assertEquals("MUT", e["ENKEL"]?.id)
        assertNull(e["EIGEN"])
        assertNull(e["MUT"])
        assertNull(e["FREMD"])
    }

    @Test fun mutterAusserhalbDesNetzesVererbtNichts() {
        val g = h.netz(h.kante("MUT", Netz.Art.TOCHTER, "KIND"))
        val ohne = g.knoten.keys.filter { it != "MUT" }
        assertTrue(logoErben(g, ohne, g.kanten, "KIND").isEmpty())
        // A parent without ticker has no logo to pass on
        val g2 = Netz.Graph(mapOf("MUT" to h.knoten("MUT"), "KIND" to h.knoten("KIND")), listOf(h.kante("MUT", Netz.Art.TOCHTER, "KIND")))
        assertTrue(logoErben(g2, listOf("MUT", "KIND"), g2.kanten, "MUT").isEmpty())
    }

    @Test fun eigenesLogoGehtVorMutterLogo() {
        // Without ticker and without domain: parent's logo
        assertTrue(netzErbtLogo(null, null, "MUT", false))
        // Own domain (for example Beats or Siemens Healthineers): own logo as long as it loads
        assertFalse(netzErbtLogo(null, "kind.example", "MUT", false))
        // Own logo does not load: parent's logo
        assertTrue(netzErbtLogo(null, "kind.example", "MUT", true))
        // Own ticker: never the parent's logo
        assertFalse(netzErbtLogo("EIG", null, "MUT", false))
        assertFalse(netzErbtLogo("EIG", "kind.example", "MUT", true))
        // No parent with logo in the network
        assertFalse(netzErbtLogo(null, null, null, true))
    }

    @Test fun svgMerktSichWelcheLogosVomMutterStammen() {
        val sp = NetzLogoSpeicher()
        sp.setzen("A", "data:x", false)
        sp.setzen("B", "data:y", true)
        assertEquals(setOf("B"), sp.geerbte())
        assertEquals(setOf("A", "B"), sp.alle().keys)
    }

    @Test fun andereKantenArtenVererbenNicht() {
        val g = h.netz(h.kante("MUT", Netz.Art.HAELT_ANTEIL, "KIND"))
        assertTrue(logoErben(g, g.knoten.keys.toList(), g.kanten, "MUT").isEmpty())
    }

    @Test fun svgSchreibtDeckkraftNurBeiZuruckgenommenemLogo() {
        val rest = "data:image/png;base64,AAAA"
        fun svg(a: Float) = svgSchreiben(SvgNetz(0f, 0f, 100f, 100f, 1f, Color.White, listOf(SvgBild(50f, 50f, 20f, rest, a))))
        assertTrue(svg(NETZ_ERBE_ALPHA).contains("opacity=\"0.7\""))
        assertFalse(svg(1f).contains("opacity"))
    }
}
