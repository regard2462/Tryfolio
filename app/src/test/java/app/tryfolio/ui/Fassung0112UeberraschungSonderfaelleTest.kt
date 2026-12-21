package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.engine.Bewertungsblick.Ampel
import app.tryfolio.engine.Gewinnueberraschung
import app.tryfolio.i18n.I18n
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// 0.86: EPS against expectation without giant percentages. Invented values.
class Fassung0112UeberraschungSonderfaelleTest {

    private val euro = SeitenWaehrung("EUR", emptyMap())

    // Between number and currency symbol is a non-breaking space
    private fun n(t: String?): String? = t?.replace(' ', ' ')

    @Before fun sprache() { I18n.lang = Lang.DE }
    @After fun zurueck() { I18n.lang = Lang.DE }

    @Test fun erwartungNahNullOhneVergleich() {
        // Factor 98 between actual and expectation: different units, no traffic light and no percentage
        assertFalse(Gewinnueberraschung.vergleichbar(-36.29, -0.37))
        assertNull(Bewertungsblick.ueberraschung(-36.29, -0.37))
        assertFalse(Gewinnueberraschung.prozentSinnvoll(-36.29, -0.37))
        assertNull(EreignisAnzeige.unterschiedText(-36.29, -0.37, "EUR", euro))
        val text = EreignisAnzeige.epsText(-36.29, -0.37, "EUR", euro)
        assertTrue(text, text.contains("nicht vergleichbar"))
        assertFalse(text, text.contains("erwartet"))
    }

    @Test fun kleineErwartungZeigtDenUnterschiedStattProzent() {
        // Result 0.80 against expectation 0.01: comparable (less than one unit difference), but +7,900 % says nothing
        val u = Bewertungsblick.ueberraschung(0.80, 0.01)!!
        assertEquals(Ampel.GRUEN, u.ampel)
        assertFalse(u.prozentSinnvoll)
        assertEquals("+0,79 €", n(EreignisAnzeige.unterschiedText(0.80, 0.01, "EUR", euro)))
    }

    @Test fun vorzeichenwechselZeigtDenUnterschied() {
        val besser = Bewertungsblick.ueberraschung(0.50, -0.10)!!
        assertEquals(Ampel.GRUEN, besser.ampel)
        assertFalse(besser.prozentSinnvoll)
        assertEquals("+0,60 €", n(EreignisAnzeige.unterschiedText(0.50, -0.10, "EUR", euro)))
        val schlechter = Bewertungsblick.ueberraschung(-0.20, 0.30)!!
        assertEquals(Ampel.ROT, schlechter.ampel)
        assertFalse(schlechter.prozentSinnvoll)
        assertEquals("−0,50 €", n(EreignisAnzeige.unterschiedText(-0.20, 0.30, "EUR", euro)))
    }

    @Test fun gewoehnlicheFaelleBleibenProzent() {
        assertTrue(Bewertungsblick.ueberraschung(1.85, 1.77)!!.prozentSinnvoll)
        assertTrue(Bewertungsblick.ueberraschung(-0.0846, -0.1210)!!.prozentSinnvoll)
        assertNull(EreignisAnzeige.unterschiedText(1.85, 1.77, "EUR", euro))
        // Result zero against positive expectation: minus 100 percent, says something
        assertTrue(Gewinnueberraschung.prozentSinnvoll(0.0, 0.2))
        // Upper limit 500 percent: +450 still, +600 no longer
        assertTrue(Gewinnueberraschung.prozentSinnvoll(0.55, 0.10))
        assertFalse(Gewinnueberraschung.prozentSinnvoll(0.70, 0.10))
    }

    @Test fun ohneErwartungNichts() {
        assertNull(Bewertungsblick.ueberraschung(1.0, 0.0))
        assertFalse(Gewinnueberraschung.prozentSinnvoll(1.0, 0.0))
        assertFalse(Gewinnueberraschung.prozentSinnvoll(null, 1.0))
        assertNotNull(Bewertungsblick.ueberraschung(1.0, 1.0))
    }

    @Test fun epsTextMitErwartungBleibt() {
        I18n.lang = Lang.DE
        assertEquals("−0,0846 €, erwartet −0,121 €", n(EreignisAnzeige.epsText(-0.0846, -0.1210, "EUR", euro)))
        I18n.lang = Lang.EN
        assertEquals("−€0.0846, expected −€0.121", n(EreignisAnzeige.epsText(-0.0846, -0.1210, "EUR", euro)))
        assertEquals("−€36.29, estimate not comparable", n(EreignisAnzeige.epsText(-36.29, -0.37, "EUR", euro)))
    }
}
