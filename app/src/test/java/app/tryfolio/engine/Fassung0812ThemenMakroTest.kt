package app.tryfolio.engine

import app.tryfolio.engine.NewsThemen.Thema
import org.junit.Assert.assertEquals
import org.junit.Test

// economic and trade news carry no topic tag merely because of their teaser (08.12.2026).
class Fassung0812ThemenMakroTest {
    @Test fun tradeDeficitWithoutChipsTag() {
        assertEquals(
            emptyList<Thema>(),
            NewsThemen.topicsOf(
                "U.S. Trade Deficit Spikes in October, Defying Trump’s Goals",
                "The trade deficit continued its recent climb, as the country imports expensive A.I. chips to feed a data center boom",
            ),
        )
    }

    @Test fun similarMacroNewsWithoutTagFromTheTeaser() {
        assertEquals(emptyList<Thema>(), NewsThemen.topicsOf("Retail Sales Rise in November", "Shoppers spent more on AI gadgets and chips-powered devices as data centers boomed."))
        assertEquals(emptyList<Thema>(), NewsThemen.topicsOf("Handelsdefizit der USA steigt", "Die USA importieren teure KI-Chips für den Bau von Rechenzentren."))
        assertEquals(emptyList<Thema>(), NewsThemen.topicsOf("Arbeitsmarkt in den USA kühlt ab", "Die Notenbank Fed beobachtet die Lage, die Zinsen bleiben Thema."))
    }

    @Test fun titleHitsStayForMacroNews() {
        assertEquals(listOf(Thema.CHIPS_KI), NewsThemen.topicsOf("KI-Boom treibt Chinas Handelsüberschuss"))
        assertEquals(listOf(Thema.ZINSEN), NewsThemen.topicsOf("Inflation cools as Fed weighs rate cut"))
    }

    @Test fun teaserWithEllipsisStillPossibleForMacroNews() {
        assertEquals(
            listOf(Thema.CHIPS_KI),
            NewsThemen.topicsOf("Trade deficit widens", "Imports of AI servers and chipmakers' output rose, and Nvidia shipments to new data centers grew."),
        )
    }
}
