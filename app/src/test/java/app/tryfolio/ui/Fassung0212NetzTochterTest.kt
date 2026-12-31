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

    @Test fun subsidiaryLineHasNoLabelSupplyDoes() {
        val t = h.edgeOf("MUT", Netz.Art.TOCHTER, "KIND")
        val l = h.edgeOf("MUT", Netz.Art.LIEFERT, "ZUL", umfang = Netz.Umfang(2.0e9, Netz.Einheit.USD, Netz.Bezug.UMSATZ))
        assertFalse(NetzAnzeige.isLabeled(t))
        assertTrue(NetzAnzeige.isLabeled(l))
        assertTrue(NetzAnzeige.edgeText(l).isNotEmpty())
        for (art in Netz.Art.entries) assertEquals(art != Netz.Art.TOCHTER, NetzAnzeige.isLabeled(h.edgeOf("A", art, "B")))
    }

    @Test fun subsidiaryWithoutTickerInheritsParentLogo() {
        val g = Netz.Graph(
            mapOf(
                "MUT" to h.nodeOf("MUT", symbole = listOf("MUT")), "KIND" to h.nodeOf("KIND"), "ENKEL" to h.nodeOf("ENKEL"),
                "EIGEN" to h.nodeOf("EIGEN", symbole = listOf("EIG")), "FREMD" to h.nodeOf("FREMD"), "ZUL" to h.nodeOf("ZUL"),
            ),
            listOf(
                h.edgeOf("MUT", Netz.Art.TOCHTER, "KIND"), h.edgeOf("KIND", Netz.Art.TOCHTER, "ENKEL"), h.edgeOf("MUT", Netz.Art.TOCHTER, "EIGEN"),
                h.edgeOf("ZUL", Netz.Art.LIEFERT, "FREMD"),
            ),
        )
        val ids = g.knoten.keys.toList()
        val e = inheritLogos(g, ids, g.kanten, "MUT")
        assertEquals("MUT", e["KIND"]?.id)
        assertEquals("MUT", e["ENKEL"]?.id)
        assertNull(e["EIGEN"])
        assertNull(e["MUT"])
        assertNull(e["FREMD"])
    }

    @Test fun parentOutsideNetworkPassesNothingOn() {
        val g = h.networkOf(h.edgeOf("MUT", Netz.Art.TOCHTER, "KIND"))
        val ohne = g.knoten.keys.filter { it != "MUT" }
        assertTrue(inheritLogos(g, ohne, g.kanten, "KIND").isEmpty())
        // A parent without ticker has no logo to pass on
        val g2 = Netz.Graph(mapOf("MUT" to h.nodeOf("MUT"), "KIND" to h.nodeOf("KIND")), listOf(h.edgeOf("MUT", Netz.Art.TOCHTER, "KIND")))
        assertTrue(inheritLogos(g2, listOf("MUT", "KIND"), g2.kanten, "MUT").isEmpty())
    }

    @Test fun ownLogoBeforeParentLogo() {
        // Without ticker and without domain: parent's logo
        assertTrue(netInheritsLogo(null, null, "MUT", false))
        // Own domain (for example Beats or Siemens Healthineers): own logo as long as it loads
        assertFalse(netInheritsLogo(null, "kind.example", "MUT", false))
        // Own logo does not load: parent's logo
        assertTrue(netInheritsLogo(null, "kind.example", "MUT", true))
        // Own ticker: never the parent's logo
        assertFalse(netInheritsLogo("EIG", null, "MUT", false))
        assertFalse(netInheritsLogo("EIG", "kind.example", "MUT", true))
        // No parent with logo in the network
        assertFalse(netInheritsLogo(null, null, null, true))
    }

    @Test fun svgRemembersWhichLogosComeFromParent() {
        val sp = NetzLogoSpeicher()
        sp.setTo("A", "data:x", false)
        sp.setTo("B", "data:y", true)
        assertEquals(setOf("B"), sp.inheritedKeys())
        assertEquals(setOf("A", "B"), sp.allOf().keys)
    }

    @Test fun otherEdgeTypesDoNotInherit() {
        val g = h.networkOf(h.edgeOf("MUT", Netz.Art.HAELT_ANTEIL, "KIND"))
        assertTrue(inheritLogos(g, g.knoten.keys.toList(), g.kanten, "MUT").isEmpty())
    }

    @Test fun svgWritesOpacityOnlyForDimmedLogo() {
        val rest = "data:image/png;base64,AAAA"
        fun svg(a: Float) = writeSvg(SvgNetz(0f, 0f, 100f, 100f, 1f, Color.White, listOf(SvgBild(50f, 50f, 20f, rest, a))))
        assertTrue(svg(NETZ_ERBE_ALPHA).contains("opacity=\"0.7\""))
        assertFalse(svg(1f).contains("opacity"))
    }
}
