package app.tryfolio.engine

import app.tryfolio.i18n.DiagrammTexte
import app.tryfolio.ui.hochTiefIndizes
import app.tryfolio.ui.markenAuswahl
import app.tryfolio.ui.markenLinks
import app.tryfolio.ui.zeitRandTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Beschriftung der Diagramme (Paket F, 0.81): Auswahl der Randmarken ohne Ueberlagerung, Zeitrand, Hoch und Tief,
// Anfangsjahre der Rezessionen, Textschluessel in beiden Sprachen.
class Fassung081DiagrammTest {

    @Test
    fun marken_ueberlagern_sich_nie() {
        // Drei Jahreszahlen, 40 breit; die mittlere liegt 30 neben der ersten und faellt weg
        val a = markenAuswahl(listOf(50f, 80f, 300f), listOf(40f, 40f, 40f), 400f, emptyList(), 6f)
        assertEquals(listOf(0, 2), a)
    }

    @Test
    fun gesperrte_strecken_werden_gemieden() {
        // Randtexte links (0 bis 70) und rechts (330 bis 400) sperren ihre Nachbarschaft
        val a = markenAuswahl(listOf(60f, 200f, 350f), listOf(40f, 40f, 40f), 400f, listOf(0f to 70f, 330f to 400f), 8f)
        assertEquals(listOf(1), a)
    }

    @Test
    fun vorrang_haelt_die_wichtigste_marke() {
        // Die letzte Marke zuerst: sie bleibt, die erste weicht
        val a = markenAuswahl(listOf(20f, 40f), listOf(30f, 30f), 200f, emptyList(), 4f, vorrang = listOf(1, 0))
        assertEquals(listOf(1), a)
    }

    @Test
    fun marke_zu_breit_faellt_weg_und_bleibt_im_bild() {
        assertTrue(markenAuswahl(listOf(10f), listOf(300f), 200f, emptyList(), 4f).isEmpty())
        assertEquals(0f, markenLinks(5f, 40f, 200f), 0f)
        assertEquals(160f, markenLinks(198f, 40f, 200f), 0f)
        assertEquals(80f, markenLinks(100f, 40f, 200f), 0f)
    }

    @Test
    fun zeitrand_tag_zeigt_uhrzeiten_sonst_daten() {
        val datum = { t: Long -> "d$t" }
        val uhr = { t: Long -> "u$t" }
        val h = 3_600_000L
        assertEquals("u0" to "u${8 * h}", zeitRandTexte(0L, 8 * h, true, datum, uhr))
        assertEquals("d0" to "d${48 * h}", zeitRandTexte(0L, 48 * h, true, datum, uhr))
        assertEquals("d0" to "d${8 * h}", zeitRandTexte(0L, 8 * h, false, datum, uhr))
        // Gleicher Text an beiden Raendern: nur rechts
        assertEquals("" to "x", zeitRandTexte(1L, 2L, false, { "x" }, { "x" }))
    }

    @Test
    fun hoch_und_tief_der_reihe() {
        assertEquals(2 to 0, hochTiefIndizes(listOf(1.0, 2.0, 5.0, 3.0)))
        assertEquals(1 to 2, hochTiefIndizes(listOf(3.0, 9.0, 1.0)))
        assertNull(hochTiefIndizes(listOf(4.0, 4.0, 4.0)))
        assertNull(hochTiefIndizes(listOf(4.0)))
    }

    @Test
    fun texte_in_beiden_sprachen_gleich_aufgebaut() {
        assertEquals(DiagrammTexte.schluessel(true), DiagrammTexte.schluessel(false))
        for (k in DiagrammTexte.schluessel(true)) {
            assertTrue(k, DiagrammTexte.text(true, k, "A", "B").isNotBlank())
            assertTrue(k, DiagrammTexte.text(false, k, "A", "B").isNotBlank())
            // Keine Gedankenstriche
            assertTrue(k, !DiagrammTexte.text(true, k).contains('—') && !DiagrammTexte.text(false, k).contains('—'))
        }
    }
}
