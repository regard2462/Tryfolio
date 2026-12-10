package app.tryfolio.engine

import app.tryfolio.engine.NewsThemen.Thema
import org.junit.Assert.assertEquals
import org.junit.Test

// Konjunktur- und Handelsmeldungen tragen keine Themenmarke nur wegen ihres Anrisses (08.12.2026).
class Fassung0812ThemenMakroTest {
    @Test fun handelsdefizitOhneChipsMarke() {
        assertEquals(
            emptyList<Thema>(),
            NewsThemen.themen(
                "U.S. Trade Deficit Spikes in October, Defying Trump’s Goals",
                "The trade deficit continued its recent climb, as the country imports expensive A.I. chips to feed a data center boom",
            ),
        )
    }

    @Test fun aehnlicheMakroMeldungenOhneMarkeAusDemAnriss() {
        assertEquals(emptyList<Thema>(), NewsThemen.themen("Retail Sales Rise in November", "Shoppers spent more on AI gadgets and chips-powered devices as data centers boomed."))
        assertEquals(emptyList<Thema>(), NewsThemen.themen("Handelsdefizit der USA steigt", "Die USA importieren teure KI-Chips für den Bau von Rechenzentren."))
        assertEquals(emptyList<Thema>(), NewsThemen.themen("Arbeitsmarkt in den USA kühlt ab", "Die Notenbank Fed beobachtet die Lage, die Zinsen bleiben Thema."))
    }

    @Test fun titelTrefferBleibenBeiMakroMeldungen() {
        assertEquals(listOf(Thema.CHIPS_KI), NewsThemen.themen("KI-Boom treibt Chinas Handelsüberschuss"))
        assertEquals(listOf(Thema.ZINSEN), NewsThemen.themen("Inflation cools as Fed weighs rate cut"))
    }

    @Test fun anrissMitDreiPunktenBleibtBeiMakroMeldungenMoeglich() {
        assertEquals(
            listOf(Thema.CHIPS_KI),
            NewsThemen.themen("Trade deficit widens", "Imports of AI servers and chipmakers' output rose, and Nvidia shipments to new data centers grew."),
        )
    }
}
