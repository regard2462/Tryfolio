package app.tryfolio.engine

import app.tryfolio.i18n.Runde19Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// round 19: one number per metric (P/E of the range, 3700), names of identical companies (3714), texts of both languages (3703, 3810).
class Fassung081R19Test {

    @Test fun kgvDerSeiteGiltInnerhalbDerRundung() {
        assertEquals(39.25, Historie078.kgvDerSeite(39.5, 39.25)!!, 1e-9)
        // far off: own calculation stays
        assertEquals(20.0, Historie078.kgvDerSeite(20.0, 39.25)!!, 1e-9)
        // without value of the page
        assertEquals(39.5, Historie078.kgvDerSeite(39.5, null)!!, 1e-9)
        assertEquals(39.5, Historie078.kgvDerSeite(39.5, -3.0)!!, 1e-9)
    }

    @Test fun gleicheNamenBekommenKuerzel() {
        val l = listOf(
            Komponenten.Komponente("GOOGL", "Alphabet", 0.0233, 1.0),
            Komponenten.Komponente("GOOG", "Alphabet", 0.0210, 1.0),
            Komponenten.Komponente("AAPL", "Apple", 0.06, 1.0),
        )
        val e = Komponenten.eindeutig(l)
        assertEquals(listOf("Alphabet (GOOGL)", "Alphabet (GOOG)", "Apple"), e.map { it.name })
        // without duplicates the list stays the same
        assertEquals(l.take(1) + l.drop(2), Komponenten.eindeutig(l.take(1) + l.drop(2)))
    }

    @Test fun texteInBeidenSprachen() {
        assertEquals(Runde19Texte.schluessel(true), Runde19Texte.schluessel(false))
        for (k in Runde19Texte.schluessel(true)) {
            assertTrue(k, Runde19Texte.text(true, k, listOf("EUR")).isNotBlank())
            assertTrue(k, Runde19Texte.text(false, k, listOf("EUR")).isNotBlank())
            assertTrue(k, "—" !in Runde19Texte.text(true, k) && "—" !in Runde19Texte.text(false, k))
        }
        assertTrue("EUR" in Runde19Texte.text(true, "sb.waehrung", listOf("EUR")))
    }
}
