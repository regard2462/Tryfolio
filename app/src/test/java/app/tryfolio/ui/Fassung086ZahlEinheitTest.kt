package app.tryfolio.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class Fassung086ZahlEinheitTest {
    private val n = " "

    @Test
    fun percentStaysWithNumber() {
        assertEquals("Zins von 3 bis 9${n}%", ZahlEinheit.asFixed("Zins von 3 bis 9 %"))
        assertEquals("Wert −44${n}% und +25${n}%", ZahlEinheit.asFixed("Wert −44 % und +25 %"))
        assertEquals("Rate 2 to 8%", ZahlEinheit.asFixed("Rate 2 to 8%"))
    }

    @Test
    fun currenciesAndMagnitudes() {
        assertEquals("12${n}€ 7${n}\$ 5${n}£ 3${n}¥ 9${n}Fr.", ZahlEinheit.asFixed("12 € 7 \$ 5 £ 3 ¥ 9 Fr."))
        assertEquals("4${n}Mio. und 2,5${n}Mrd.", ZahlEinheit.asFixed("4 Mio. und 2,5 Mrd."))
        assertEquals("Faktor 3${n}x und 2${n}×", ZahlEinheit.asFixed("Faktor 3 x und 2 ×"))
        assertEquals("30${n}bp", ZahlEinheit.asFixed("30 bp"))
    }

    @Test
    fun timeUnits() {
        assertEquals("5${n}Jahre, 1${n}Jahr, 10${n}Tage", ZahlEinheit.asFixed("5 Jahre, 1 Jahr, 10 Tage"))
        assertEquals("5${n}years and 2${n}days", ZahlEinheit.asFixed("5 years and 2 days"))
    }

    @Test
    fun otherWordsStayUnchanged() {
        val s = "Ab 3 bis 7 Prozent, 2 Jahrzehnte, 4 xyz, Seite 5 von 9"
        assertEquals(s, ZahlEinheit.asFixed(s))
        assertEquals("Kein Wert hier", ZahlEinheit.asFixed("Kein Wert hier"))
    }

    @Test
    fun lengthStaysSame() {
        val s = "Abgezinst wird mit 7 bis 14 % und 5 Jahre"
        assertEquals(s.length, ZahlEinheit.asFixed(s).length)
        assertEquals("Abgezinst wird mit 7 bis 14${n}% und 5${n}Jahre", ZahlEinheit.asFixed(s))
    }
}
