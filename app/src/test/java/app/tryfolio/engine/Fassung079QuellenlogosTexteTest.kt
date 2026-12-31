package app.tryfolio.engine

import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.i18n.RohstoffLageTexte
import app.tryfolio.ui.sourceLogoUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Rule check 0.79, part 4: source logos of the news and new texts
class Fassung079QuellenlogosTexteTest {

    @Test
    fun sourceLogoFromOwnDomain() {
        assertEquals(
            listOf("https://example.com/apple-touch-icon.png", "https://example.com/favicon.ico"),
            sourceLogoUrls("www.example.com"),
        )
        val sub = sourceLogoUrls("feeds.example.com")
        assertEquals("https://feeds.example.com/apple-touch-icon.png", sub.first())
        assertTrue(sub.contains("https://example.com/apple-touch-icon.png"))
        assertTrue(sourceLogoUrls("").isEmpty())
        assertTrue(sourceLogoUrls("Reuters Staff").isEmpty())
    }

    @Test
    fun optionExplanationsInBothLanguages() {
        for (k in listOf("wand", "gex", "nullpunkt", "ivrv", "skew", "ivrang", "ivperz")) {
            val de = De.opExplanation(k)
            val en = En.opExplanation(k)
            assertTrue(k, de.isNotBlank() && en.isNotBlank() && de != En.opExplanation("unbekannt"))
            assertFalse(k, de.contains('—') || en.contains('—'))
            assertTrue(k, de != en)
        }
        assertEquals("Offene Kontrakte je Basispreis", De.opEbenen)
        assertEquals("Open interest by strike", En.opEbenen)
    }

    @Test
    fun oilDefaultStatesUnitAndDirection() {
        assertEquals("40 Tsd. darüber", RohstoffLageTexte.text(true, "ow.ueber", listOf("40")))
        assertEquals("Vorgabe 2,15 Mio. Barrel/Tag, Förderung 40 Tsd. darüber", RohstoffLageTexte.text(true, "ow.vorgabe", listOf("2,15", "40 Tsd. darüber")))
        assertEquals("Target 2.15 mb/d, output on target", RohstoffLageTexte.text(false, "ow.vorgabe", listOf("2.15", RohstoffLageTexte.text(false, "ow.gleichVorgabe", emptyList()))))
    }

    @Test
    fun releasesAndLevermannNameTheContent() {
        assertEquals("Weltereignisse im Depot", De.mtWelt)
        assertEquals("World events in your portfolio", En.mtWelt)
        assertEquals("Kursänderung 6 Monate", De.levName("KURS6"))
        assertEquals("Price change 12 months", En.levName("KURS12"))
        assertFalse(De.ersSenatIntro("01.01.2026").contains("Congress Trading Monitor"))
    }
}
