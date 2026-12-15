package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Ereignis0112Texte
import app.tryfolio.market.MarketApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

// Ereignisse-Blatt: Die Ueberschrift der vergangenen Termine ist kurz, "je Aktie" steht an den Betraegen der Ex-Dividende.
class Fassung0212DividendeJeAktieTest {
    @Before fun sprache() { I18n.lang = Lang.DE }
    @After fun zurueck() { I18n.lang = Lang.DE }

    private val euro = SeitenWaehrung("EUR", emptyMap())
    private fun fest(t: String) = t.replace(Char(160), ' ')

    @Test fun ueberschriftIstKurzUndEinzeilig() {
        assertEquals("Vergangene Termine", Ereignis0112Texte.t("past.termine"))
        I18n.lang = Lang.EN
        assertEquals("Past events", Ereignis0112Texte.t("past.termine"))
    }

    @Test fun jeAktieStehtAnDemBetragDerExDividende() {
        val z = EreignisAnzeige.vergangeneDividenden(listOf(MarketApi.DividendEvent(1_000L, 0.5013), MarketApi.DividendEvent(9_999_999_999_999L, 1.0)), 2_000L, euro)
        assertEquals(1, z.size)
        assertEquals("0,5013 € je Aktie", fest(z[0].text))
        I18n.lang = Lang.EN
        val en = EreignisAnzeige.vergangeneDividenden(listOf(MarketApi.DividendEvent(1_000L, 0.5013)), 2_000L, euro)
        assertEquals("€0.5013 per share", en[0].text)
    }

    @Test fun ueberschriftNenntKeineDividenden() {
        for (l in listOf(Lang.DE, Lang.EN)) {
            I18n.lang = l
            assertFalse(Ereignis0112Texte.t("past.termine").contains("ividend", ignoreCase = true))
            assertFalse(Ereignis0112Texte.t("past.termine").contains(","))
        }
    }
}
