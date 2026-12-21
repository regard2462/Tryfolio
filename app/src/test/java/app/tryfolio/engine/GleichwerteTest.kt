package app.tryfolio.engine

import app.tryfolio.market.Gleichwerte
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// The same stock on different venues: same name and matching euro price, otherwise not.
class GleichwerteTest {

    @After fun cleanUp() = Gleichwerte.clearAll()

    @Test fun abbreviatedGermanVenueNamesCountAsEqual() {
        assertTrue(Gleichwerte.namesMatch("Grizzly Discoveries Inc.", "GRIZZLY DISCOVER.INC."))
        assertTrue(Gleichwerte.namesMatch("Alphamin Resources Corp.", "ALPHAMIN RES.CORP."))
        assertTrue(Gleichwerte.namesMatch("Novo Nordisk A/S", "NOVO-NORDISK AS B DK 0,1"))
        assertFalse(Gleichwerte.namesMatch("Castellum", "Castellum Bio"))
        assertFalse(Gleichwerte.namesMatch("Apple Inc.", "Applied Materials Inc."))
    }

    @Test fun equalListingsFormOneGroup() {
        val treffer = listOf(
            "GZD.V" to "Grizzly Discoveries Inc.",
            "GZDIF" to "Grizzly Discoveries Inc",
            "G6H.F" to "GRIZZLY DISCOVER.INC.",
            "G6H.SG" to "Grizzly Discoveries Inc.",
        )
        val kurse = mapOf("GZD.V" to 0.031, "GZDIF" to 0.029, "G6H.F" to 0.03, "G6H.SG" to 0.034)
        val g = Gleichwerte.groupsOf(treffer) { kurse[it] }
        assertEquals(listOf(setOf("GZD.V", "GZDIF", "G6H.F", "G6H.SG")), g)
    }

    @Test fun sameNamedCompaniesWithOtherPriceStaySeparate() {
        // Castellum Inc. (cyber defense, New York) and Castellum AB (real estate, Stockholm).
        val treffer = listOf("CTM" to "Castellum, Inc.", "CAST.ST" to "Castellum AB (publ)", "CWQ.F" to "CASTELLUM AB")
        val kurse = mapOf("CTM" to 0.95, "CAST.ST" to 10.8, "CWQ.F" to 10.7)
        assertEquals(listOf(setOf("CAST.ST", "CWQ.F")), Gleichwerte.groupsOf(treffer) { kurse[it] })
    }

    @Test fun noGroupWithoutPrice() {
        val treffer = listOf("AAA" to "Beispiel Werke AG", "AAA.F" to "BEISPIEL WERKE AG")
        assertTrue(Gleichwerte.groupsOf(treffer) { null }.isEmpty())
    }

    @Test fun delayedListingTakesNewerPrice() {
        val t = 1_790_000_000_000L
        val xetra = app.tryfolio.data.Quote("NOV.DE", price = 34.75, prevClose = 34.0, nativeCurrency = "EUR", nativePrice = 34.75, marketTime = t - 15 * 60_000L)
        val heimat = app.tryfolio.data.Quote("NOVO-B.CO", price = 35.0, prevClose = 34.2, nativeCurrency = "DKK", nativePrice = 261.2, exchange = "CPH", marketState = "REGULAR", marketTime = t)
        val q = app.tryfolio.market.Zweitnotiz.freshestQuote(xetra, listOf(heimat))
        assertEquals(35.0, q.price, 1e-9)
        assertEquals(34.0, q.prevClose, 1e-9)
        assertEquals("CPH", q.secondaryExchange)
        // Hardly more recent or a wrong price: the own price stays.
        val knapp = heimat.copy(marketTime = xetra.marketTime + 60_000L)
        assertEquals(34.75, app.tryfolio.market.Zweitnotiz.freshestQuote(xetra, listOf(knapp)).price, 1e-9)
        val falsch = heimat.copy(price = 60.0)
        assertEquals(34.75, app.tryfolio.market.Zweitnotiz.freshestQuote(xetra, listOf(falsch)).price, 1e-9)
        assertTrue(app.tryfolio.market.Zweitnotiz.isDelayedSymbol("NOV.DE"))
        assertFalse(app.tryfolio.market.Zweitnotiz.isDelayedSymbol("NOVO-B.CO"))
    }

    @Test fun familiesGrowTogether() {
        val abgelegt = ArrayList<Set<String>>()
        Gleichwerte.ablage = { abgelegt += it }
        Gleichwerte.connectStream(setOf("NOVO-B.CO", "NOV.F"), merken = false)
        Gleichwerte.connectStream(setOf("NOV.F", "NVO"))
        assertEquals(setOf("NOVO-B.CO", "NOV.F", "NVO"), Gleichwerte.familien.value["NOVO-B.CO"])
        assertEquals(1, abgelegt.size)
        Gleichwerte.connectStream(setOf("NVO", "NOVO-B.CO"))
        assertEquals(1, abgelegt.size)
        Gleichwerte.ablage = null
    }
}
