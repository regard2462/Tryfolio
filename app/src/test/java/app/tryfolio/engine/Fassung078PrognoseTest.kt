package app.tryfolio.engine

import app.tryfolio.engine.PrognoseAuswahl.Grund
import app.tryfolio.engine.PrognoseAuswahl.Merkmale
import app.tryfolio.market.Prognose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 0.78: „Wichtigste“ (most important) selection of the prediction markets and the large bets. Titles after the pattern of the exchanges,
// numbers invented; plus the shortened real responses from prognose/.
class Fassung078PrognoseTest {
    private val jetzt = 1_800_000_000_000L
    private val stunde = 3_600_000L

    private fun text(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("prognose/$name")!!.readBytes().toString(Charsets.UTF_8)

    private fun groundFor(titel: String, vararg worte: String, chance: Double = 0.4, volumen: Double? = 1_000_000.0, rest: Double? = 500.0) =
        PrognoseAuswahl.groundFor(Merkmale(titel, worte.toSet(), listOf(chance), volumen, rest))

    private fun marketOf(id: String, chance: Double) = Prognose.Markt(
        Prognose.Quelle.POLYMARKET, id, id, id, listOf(Prognose.Seite("Yes", chance, chance, chance), Prognose.Seite("No", 1 - chance, 1 - chance, 1 - chance)),
        null, 0.0, 0L, true,
    )

    private fun eventOf(
        id: String, titel: String, worte: List<String>, volumen: Double = 1_000_000.0, volumen24h: Double = 10_000.0,
        chancen: List<Double> = listOf(0.4), endeInStunden: Int = 500, quelle: Prognose.Quelle = Prognose.Quelle.POLYMARKET,
    ) = Prognose.Ereignis(
        quelle, id, titel, "", worte.firstOrNull().orEmpty(), "", "", volumen, volumen24h, jetzt + endeInStunden * stunde,
        chancen.mapIndexed { i, c -> marketOf("$id-$i", c) }, "", schlagworte = worte,
    )

    private fun betOf(titel: String, thema: String, preis: Double = 0.4, betrag: Double = 20_000.0, slug: String = "ereignis") =
        Prognose.GrosseWette(titel, "Yes", true, betrag, preis, jetzt, slug, "", thema)

    @Test fun sportsAreDropped() {
        assertEquals(Grund.SPORT, groundFor("Fed decision in December?", "sports"))
        assertEquals(Grund.SPORT, groundFor("Team Liquid wins?", "esports"))
        // Sports bets under another tag or without one: league, tournament, match-up, match result
        assertEquals(Grund.SPORT, groundFor("NBA Champion 2027"))
        assertEquals(Grund.SPORT, groundFor("Will Arsenal win the Premier League?", "world"))
        assertEquals(Grund.SPORT, groundFor("Lakers vs. Celtics"))
        assertEquals(Grund.SPORT, groundFor("Sabalenka vs Li"))
        assertEquals(Grund.SPORT, groundFor("Chiefs @ Bills"))
        assertEquals(Grund.SPORT, groundFor("Spread: Lakers (-3.5)"))
        assertEquals(Grund.SPORT, groundFor("Bayern Munich: Both Teams to Score", "other"))
        assertEquals(Grund.SPORT, groundFor("T1 to win Map 2?"))
        assertEquals(Grund.SPORT, groundFor("LoL: T1 - Gen.G", "other"))
        assertEquals(Grund.SPORT, groundFor("Who wins? nba lal bos 2026 11 12"))
        // „vs.“ in an investor topic is not a match-up
        assertNull(groundFor("Trump vs. Newsom: who wins the 2028 election?", "politics"))
        assertNull(groundFor("US opens embassy in Damascus?", "geopolitics"))
        assertNull(groundFor("10Y-2Y yield spread above 1% in 2027?", "economy"))
    }

    @Test fun irrelevantItemsAreDropped() {
        assertEquals(Grund.UNTERHALTUNG, groundFor("Best Picture winner", "culture"))
        assertEquals(Grund.UNTERHALTUNG, groundFor("Top grossing movie 2026", "entertainment"))
        assertEquals(Grund.UNTERHALTUNG, groundFor("Who will win Album of the Year at the Grammys?"))
        assertEquals(Grund.UNTERHALTUNG, groundFor("Will the two stars get engaged in 2026?", "other"))
        assertEquals(Grund.WETTER, groundFor("Highest temperature in NYC on November 12?", "weather"))
        assertEquals(Grund.WETTER, groundFor("Will it rain in Seattle tomorrow?", "climate and weather"))
        assertEquals(Grund.ZAEHLER, groundFor("# of posts by the president this week?", "politics"))
        assertEquals(Grund.ZAEHLER, groundFor("How many tweets from November 7 to 14?", "tech"))
        assertEquals(Grund.ZAEHLER, groundFor("What will Powell say during the press conference?", "mentions"))
        assertEquals(Grund.ZAEHLER, groundFor("Will the CEO mention tariffs on the earnings call?", "earnings"))
        assertEquals(Grund.KURZFRIST, groundFor("Bitcoin Up or Down - November 12, 3:00PM-3:15PM ET", "crypto"))
        assertEquals(Grund.KURZFRIST, groundFor("Ethereum above 4,000 on November 12, 5PM ET?", "crypto"))
        assertEquals(Grund.KURZFRIST, groundFor("Bitcoin above 110,000 on November 13?", "crypto", rest = 20.0))
        assertEquals(Grund.KURZFRIST, groundFor("S&P 500 Up or Down on November 12?", "finance"))
        assertEquals(Grund.KURZFRIST, groundFor("Price check btc updown 15m 1762960500"))
    }

    @Test fun reportingThresholds() {
        assertEquals(50_000.0, PrognoseAuswahl.MIN_VOLUMEN, 0.0)
        assertEquals(0.02, PrognoseAuswahl.ENTSCHIEDEN_RAND, 0.0)
        assertEquals(48.0, PrognoseAuswahl.KRYPTO_MINDESTFRIST_STUNDEN, 0.0)
        assertEquals(Grund.VOLUMEN, groundFor("Fed decision in December?", "economy", volumen = 49_999.0))
        assertNull(groundFor("Fed decision in December?", "economy", volumen = 50_000.0))
        // Without the source stating it (large bets) volume does not decide
        assertNull(groundFor("Fed decision in December?", "economy", volumen = null))
        assertEquals(Grund.ENTSCHIEDEN, groundFor("US recession in 2026?", "economy", chance = 0.02))
        assertEquals(Grund.ENTSCHIEDEN, groundFor("US recession in 2026?", "economy", chance = 0.985))
        assertNull(groundFor("US recession in 2026?", "economy", chance = 0.03))
        assertNull(groundFor("US recession in 2026?", "economy", chance = 0.97))
        // Several outcomes: decided only when none is open any more
        assertEquals(Grund.ENTSCHIEDEN, PrognoseAuswahl.groundFor(Merkmale("Fed decision", setOf("fed"), listOf(0.99, 0.005, 0.005), 1e6, 500.0)))
        assertNull(PrognoseAuswahl.groundFor(Merkmale("Fed decision", setOf("fed"), listOf(0.99, 0.6, 0.01), 1e6, 500.0)))
        // Crypto: from 48 hours of remaining time the market stays
        assertEquals(Grund.KURZFRIST, groundFor("Bitcoin above 150,000?", "crypto", rest = 47.9))
        assertNull(groundFor("Bitcoin above 150,000?", "crypto", rest = 48.0))
        assertNull(groundFor("Fed decision in December?", "economy", rest = 5.0))
    }

    @Test fun whatMattersToInvestorsStays() {
        listOf(
            "Fed decision in December?" to "fed", "ECB rate cut in January?" to "economy", "CPI core in October" to "economics",
            "US recession in 2026?" to "economy", "Presidential Election Winner 2028" to "elections", "Who will be the next Fed chair?" to "politics",
            "Russia x Ukraine ceasefire in 2026?" to "geopolitics", "Will China invade Taiwan in 2026?" to "geopolitics",
            "Nvidia quarterly earnings beat?" to "earnings", "Largest company by market cap on December 31?" to "finance",
            "OpenAI IPO in 2026?" to "tech", "Which company has the best AI model at the end of the year?" to "ai",
            "Will the merger close before July?" to "companies", "Crude oil above \$90 at the end of 2026?" to "finance",
            "Gold above \$5,000 in 2026?" to "finance", "Bitcoin above 150,000 by December 31?" to "crypto",
            "Spot Solana ETF approved in 2026?" to "crypto", "New tariffs on the EU before March?" to "tariffs",
            "Atlantic hurricane season: major hurricanes" to "climate and weather", "Will the stablecoin bill become law?" to "politics",
        ).forEach { (titel, wort) -> assertNull(titel, groundFor(titel, wort)) }
    }

    @Test fun eventsFilteredAndByVolume() {
        val alle = listOf(
            eventOf("fed", "Fed decision in December?", listOf("economy", "fed"), volumen24h = 500.0),
            eventOf("wahl", "Presidential Election Winner 2028", listOf("politics"), volumen24h = 9_000.0),
            // the same event from a second category
            eventOf("wahl", "Presidential Election Winner 2028", listOf("elections"), volumen24h = 9_000.0),
            eventOf("ki", "Best AI model at the end of the year?", listOf("tech"), volumen = 80_000.0, volumen24h = 500.0),
            eventOf("nba-lal-bos-2026-11-12", "Lakers at Celtics", listOf("world")),
            eventOf("klein", "Will the merger close before July?", listOf("finance"), volumen = 12_000.0, volumen24h = 99_000.0),
            eventOf("durch", "Fed decision in October?", listOf("fed"), chancen = listOf(0.995, 0.003, 0.002)),
            eventOf("btc-heute", "Bitcoin above 110,000 on November 13?", listOf("crypto"), endeInStunden = 12),
            eventOf("btc-jahr", "Bitcoin above 150,000 by December 31?", listOf("crypto"), volumen24h = 20_000.0, endeInStunden = 900),
        )
        assertEquals(listOf("btc-jahr", "wahl", "fed", "ki"), PrognoseAuswahl.eventList(alle, jetzt).map { it.id })
        // same daily volume: the larger total volume first
        assertEquals(1_000_000.0, PrognoseAuswahl.eventList(alle, jetzt)[2].volumen, 0.0)
        // Kalshi: the identifier does not count as part of the text
        assertTrue(PrognoseAuswahl.isImportant(eventOf("KXFED-T20", "Fed funds rate", listOf("economics"), quelle = Prognose.Quelle.KALSHI), jetzt))
        assertFalse(PrognoseAuswahl.isImportant(eventOf("KXGAME", "Pro football champion", listOf("sports"), quelle = Prognose.Quelle.KALSHI), jetzt))
        assertFalse(PrognoseAuswahl.isImportant(eventOf("KXTOP", "Top song on November 20", listOf("entertainment"), quelle = Prognose.Quelle.KALSHI), jetzt))
    }

    @Test fun realResponses() {
        val poly = Prognose.parsePolyList(text("poly_liste.json"))
        val fed = poly.first { it.titel.startsWith("Fed Decision") }
        assertTrue(fed.schlagworte.containsAll(listOf("fed", "economy", "fed rates")))
        assertTrue(PrognoseAuswahl.groundFor(PrognoseAuswahl.eventFeatures(fed, jetzt)).let { it == null || it == Grund.ENTSCHIEDEN })
        val tennis = poly.first { it.titel.contains("Tennis") }
        assertTrue("sports" in tennis.schlagworte)
        assertEquals(Grund.SPORT, PrognoseAuswahl.groundFor(PrognoseAuswahl.eventFeatures(tennis, jetzt)))
        val kalshi = Prognose.parseKalshiList(text("kalshi_trends.json")).ereignisse
        assertTrue(kalshi.isNotEmpty())
        kalshi.forEach { assertEquals(listOfNotNull(it.kategorie.lowercase().takeIf { k -> k.isNotBlank() }), it.schlagworte) }
        assertTrue(kalshi.filter { it.kategorie == "Economics" }.none { PrognoseAuswahl.groundFor(PrognoseAuswahl.eventFeatures(it, jetzt)) in setOf(Grund.SPORT, Grund.UNTERHALTUNG, Grund.WETTER, Grund.ZAEHLER) })
    }

    @Test fun largeBets() {
        val alle = listOf(
            betOf("Fed decision in December?", "fed", betrag = 90_000.0),
            betOf("Lakers vs. Celtics", "sports", betrag = 80_000.0),
            betOf("Spread: Chiefs (-2.5)", "", betrag = 70_000.0),
            betOf("Who wins?", "", betrag = 65_000.0, slug = "epl-ars-che-2026-11-12"),
            betOf("Presidential Election Winner 2028", "elections", betrag = 60_000.0),
            betOf("Best Picture winner", "culture", betrag = 50_000.0),
            betOf("Russia x Ukraine ceasefire in 2026?", "ukraine", preis = 0.995, betrag = 40_000.0),
            betOf("Bitcoin Up or Down - November 12, 3PM ET", "crypto", betrag = 30_000.0),
            betOf("What will the president say on Friday?", "mentions", betrag = 25_000.0),
            betOf("Highest temperature in NYC today?", "weather", betrag = 22_000.0),
            betOf("Bitcoin above 150,000 by December 31?", "crypto", betrag = 20_000.0),
            betOf("OpenAI IPO in 2026?", "", betrag = 15_000.0),
        )
        // the same rule, order by stake remains
        assertEquals(
            listOf("Fed decision in December?", "Presidential Election Winner 2028", "Bitcoin above 150,000 by December 31?", "OpenAI IPO in 2026?"),
            PrognoseAuswahl.largestOfferings(alle).map { it.titel },
        )
        assertEquals(Grund.ENTSCHIEDEN, PrognoseAuswahl.groundFor(PrognoseAuswahl.eventFeatures(alle[6])))
    }

    @Test fun umbrellaCategories() {
        assertEquals(listOf("economy", "finance", "geopolitics", "politics", "world", "elections", "tech", "crypto"), PrognoseAuswahl.umbrellaCategories(Prognose.POLY_KATEGORIEN))
        assertEquals(
            listOf("Economics", "Financials", "Politics", "Elections", "Science and Technology", "Crypto", "Companies", "Climate and Weather", "Health"),
            PrognoseAuswahl.umbrellaCategories(Prognose.KALSHI_KATEGORIEN),
        )
        // The categories of the exchanges stay as they were
        assertEquals(10, Prognose.POLY_KATEGORIEN.size)
        assertEquals(12, Prognose.KALSHI_KATEGORIEN.size)
        assertEquals("economy", Prognose.POLY_KATEGORIEN.first().schluessel)
    }
}
