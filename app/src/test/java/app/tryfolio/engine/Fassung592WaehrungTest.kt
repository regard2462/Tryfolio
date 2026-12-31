package app.tryfolio.engine

import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.Geldanzeige
import app.tryfolio.ui.Heimatwaehrung
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Currencies on tap (5.92): own sequence with original currency at any position, multiple selection and
// order; portfolio value, home currency of a stock and foreign amounts follow it.
class Fassung592WaehrungTest {
    private val kurse = mapOf("EUR" to 1.0, "USD" to 1.10, "JPY" to 160.0, "GBP" to 0.85, "INR" to 95.0, "CNY" to 8.0)
    private val O = Waehrungsfolge.ORIGINAL

    @After
    fun navigateBack() {
        Fmt.stufe = 0
        Fmt.usdJeEuro = 0.0
        Fmt.basis = "EUR"
        Fmt.basisJeEuro = 0.0
        Fmt.folge = emptyList()
        Fmt.kurse = emptyMap()
        I18n.lang = Lang.DE
    }

    @Test fun defaultAsBefore() {
        assertEquals(listOf("EUR", "USD", O), Waehrungsfolge.effectiveDisabled(emptyList(), "EUR"))
        assertEquals(listOf("CNY", "USD", "EUR"), Waehrungsfolge.levelsOf(emptyList(), "CNY"))
        assertEquals(3, Waehrungsfolge.originalPosition(emptyList(), "CNY"))
        assertEquals(listOf("EUR", "USD"), Fmt.stufen)
        assertTrue(Fmt.mitOriginal)
        assertEquals(2, Fmt.originalNach)
    }

    @Test fun readAndWrite() {
        assertEquals(listOf(O, "JPY", "GBP"), Waehrungsfolge.readFrom("ORIG, jpy,GBP,GBP,XYZ"))
        assertEquals("ORIG,JPY,GBP", Waehrungsfolge.writeOut(listOf(O, "JPY", "GBP")))
        assertTrue(Waehrungsfolge.readFrom("").isEmpty())
        // Only original without a real currency counts as default
        assertEquals(Waehrungsfolge.defaultOrder("EUR"), Waehrungsfolge.effectiveDisabled(listOf(O), "EUR"))
        assertEquals(Waehrungsfolge.MAX, Waehrungsfolge.readFrom("EUR,USD,JPY,GBP,CHF,CNY,INR,ORIG").size)
    }

    @Test fun selectAndOrder() {
        var f = listOf("EUR", "USD", O)
        f = Waehrungsfolge.toggleIt(f, "USD")
        assertEquals(listOf("EUR", O), f)
        // The last real currency stays
        assertEquals(f, Waehrungsfolge.toggleIt(f, "EUR"))
        f = Waehrungsfolge.toggleIt(f, "JPY")
        assertEquals(listOf("EUR", O, "JPY"), f)
        f = Waehrungsfolge.shiftSignals(f, 1, -1)
        assertEquals(listOf(O, "EUR", "JPY"), f)
        assertEquals(f, Waehrungsfolge.shiftSignals(f, 0, -1))
        assertEquals(listOf(O, "JPY", "EUR"), Waehrungsfolge.shiftSignals(f, 2, -1))
        // Newly chosen currency comes to the front, the default stays empty
        assertEquals(listOf("GBP", O, "EUR", "JPY"), Waehrungsfolge.withBaseCurrency(f, "GBP"))
        assertEquals(f, Waehrungsfolge.withBaseCurrency(f, "JPY"))
        assertTrue(Waehrungsfolge.withBaseCurrency(emptyList(), "GBP").isEmpty())
    }

    @Test fun portfolioValueInYenAndPounds() {
        I18n.lang = Lang.DE
        Fmt.kurse = kurse
        Fmt.folge = listOf(O, "JPY", "GBP")
        assertEquals(listOf("JPY", "GBP"), Fmt.stufen)
        assertEquals(Fmt.textWithSymbol("1.600,00", "¥"), Fmt.money(10.0))
        Fmt.stufe = 1
        assertEquals(Fmt.textWithSymbol("8,50", "£"), Fmt.money(10.0))
        // Without a rate for yen it stays at euro
        Fmt.stufe = 0
        Fmt.kurse = emptyMap()
        assertEquals(Fmt.textWithSymbol("10,00", "€"), Fmt.money(10.0))
    }

    @Test fun homeCurrencyInItsPlace() {
        // Sequence original, euro, dollar: original is before the first level, i.e. after the last
        Fmt.folge = listOf(O, "EUR", "USD")
        assertEquals(0, Fmt.originalNach)
        var a = 0 to false
        val folge = (1..4).map { a = Heimatwaehrung.nextAfter(a.first, 2, heimatMoeglich = true, inHeimat = a.second); a }
        assertEquals(listOf(1 to false, 1 to true, 0 to false, 1 to false), folge)
        // Sequence euro, original, dollar: the home currency comes between euro and dollar
        Fmt.folge = listOf("EUR", O, "USD")
        assertEquals(1, Fmt.originalNach)
        assertEquals(0 to true, Heimatwaehrung.nextAfter(0, 2, heimatMoeglich = true, inHeimat = false))
        assertEquals(1 to false, Heimatwaehrung.nextAfter(0, 2, heimatMoeglich = true, inHeimat = true))
        assertEquals(0 to false, Heimatwaehrung.nextAfter(1, 2, heimatMoeglich = true, inHeimat = false))
        // Only one level: euro and home currency alternate
        assertEquals(0 to true, Heimatwaehrung.nextAfter(0, 1, heimatMoeglich = true, inHeimat = false, nach = 1))
        assertEquals(0 to false, Heimatwaehrung.nextAfter(0, 1, heimatMoeglich = true, inHeimat = true, nach = 1))
    }

    @Test fun noHomeCurrencyWithoutOriginal() {
        assertEquals("CNY", Heimatwaehrung.currencyOf("CNY", kurse))
        Fmt.folge = listOf("EUR", "USD")
        assertFalse(Fmt.mitOriginal)
        assertNull(Heimatwaehrung.currencyOf("CNY", kurse))
        // Foreign amounts then start in the displayed currency
        assertEquals("EUR", Geldanzeige.startCurrencyEntry(0))
    }

    @Test fun foreignAmountsFollowSetting() {
        I18n.lang = Lang.DE
        var wahl = O
        fun displayOf() = Geldanzeige(kurse, wahl, { wahl = it }, listOf(O, "JPY", "USD"))
        assertEquals("INR", displayOf().targetOf("INR"))
        displayOf().advance("INR")
        assertEquals("JPY", wahl)
        assertEquals(950.0 / 95.0 * 160.0, displayOf().convertAmount(950.0, "INR").first, 1e-9)
        displayOf().advance("INR")
        assertEquals("USD", wahl)
        displayOf().advance("INR")
        assertEquals(O, wahl)
        // An amount in dollars: original and dollar show the same, the next tap skips over it
        wahl = "JPY"
        displayOf().advance("USD")
        assertEquals("USD", wahl)
        displayOf().advance("USD")
        assertEquals("JPY", wahl)
        // Without a rate the amount stays in the original currency
        assertEquals("ZAR", Geldanzeige(kurse, "JPY", {}, listOf(O, "JPY")).targetOf("ZAR"))
    }
}
