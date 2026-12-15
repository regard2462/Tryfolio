package app.tryfolio.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class Fassung086ZahlEinheitTest {
    private val n = " "

    @Test
    fun prozentBleibtBeiDerZahl() {
        assertEquals("Zins von 3 bis 9${n}%", ZahlEinheit.fest("Zins von 3 bis 9 %"))
        assertEquals("Wert −44${n}% und +25${n}%", ZahlEinheit.fest("Wert −44 % und +25 %"))
        assertEquals("Rate 2 to 8%", ZahlEinheit.fest("Rate 2 to 8%"))
    }

    @Test
    fun waehrungenUndGroessen() {
        assertEquals("12${n}€ 7${n}\$ 5${n}£ 3${n}¥ 9${n}Fr.", ZahlEinheit.fest("12 € 7 \$ 5 £ 3 ¥ 9 Fr."))
        assertEquals("4${n}Mio. und 2,5${n}Mrd.", ZahlEinheit.fest("4 Mio. und 2,5 Mrd."))
        assertEquals("Faktor 3${n}x und 2${n}×", ZahlEinheit.fest("Faktor 3 x und 2 ×"))
        assertEquals("30${n}bp", ZahlEinheit.fest("30 bp"))
    }

    @Test
    fun zeitEinheiten() {
        assertEquals("5${n}Jahre, 1${n}Jahr, 10${n}Tage", ZahlEinheit.fest("5 Jahre, 1 Jahr, 10 Tage"))
        assertEquals("5${n}years and 2${n}days", ZahlEinheit.fest("5 years and 2 days"))
    }

    @Test
    fun andereWoerterBleibenUnveraendert() {
        val s = "Ab 3 bis 7 Prozent, 2 Jahrzehnte, 4 xyz, Seite 5 von 9"
        assertEquals(s, ZahlEinheit.fest(s))
        assertEquals("Kein Wert hier", ZahlEinheit.fest("Kein Wert hier"))
    }

    @Test
    fun laengeBleibtGleich() {
        val s = "Abgezinst wird mit 7 bis 14 % und 5 Jahre"
        assertEquals(s.length, ZahlEinheit.fest(s).length)
        assertEquals("Abgezinst wird mit 7 bis 14${n}% und 5${n}Jahre", ZahlEinheit.fest(s))
    }
}
