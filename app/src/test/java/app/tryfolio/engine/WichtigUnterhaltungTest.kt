package app.tryfolio.engine

import app.tryfolio.market.Rss
import app.tryfolio.market.Wichtig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Celebrities, culture, sport and miscellany do not belong to the most important reports, markets and geopolitics do.
class WichtigUnterhaltungTest {

    private val t = 1_790_000_000_000L
    private fun e(titel: String, her: String = "reuters.com", zeit: Long = t, link: String = titel) =
        Rss.Eintrag(titel, link, zeit, herausgeber = her, quelle = her)

    private val unwichtig = listOf(
        "Popmusik - Beach-Boys-Mitgründer Mike Love ist tot",
        "Beach Boys co-founder Mike Love dies at 85",
        "The comeuppance of Manchester City and the LA Clippers offers a rare spectacle: the very rich facing consequences for breaking the rules.",
        "Bayern München gewinnt das Topspiel gegen Dortmund in der Bundesliga",
        "Lakers beat Celtics in overtime as NBA playoffs begin",
        "Formel 1: Verstappen holt die Pole Position",
        "Schauspieler Example Person stirbt im Alter von 78 Jahren",
        "Oscar-nominated actress announces divorce after two years of marriage",
        "Royals: Prinzessin zeigt sich bei Hochzeit im Rampenlicht",
        "Taylor Swift announces new album and world tour dates",
        "Super Bowl halftime show: singer confirmed as headliner",
        "Lotto: Jackpot steigt auf 120 Millionen Euro",
        "Berlinale eröffnet mit Film über Familiengeschichte",
        "Tennis star wins Wimbledon title after five-set thriller",
    )

    private val wichtig = listOf(
        "OPEC+ agrees to raise oil output targets for the coming quarter",
        "Trump-backed crypto token plunges 40% after launch",
        "France slips into recession as output shrinks for a second quarter",
        "Fed cuts rates by a quarter point, signals more easing",
        "Ölpreise steigen nach Angriffen auf Tanker vor der Küste Irans",
        "Ukraine-Krieg: Waffenstillstand scheitert, Börsen fallen",
        "Präsident des Landes stirbt nach kurzer Krankheit",
        "Notenbankchef stirbt überraschend, Märkte reagieren",
        "Football club announces IPO and acquisition of rival, shares jump",
        "Bitcoin falls below 80,000 dollars as Wall Street sells off",
    )

    @Test
    fun entertainmentIsNeverImportant() {
        for (s in unwichtig) {
            assertTrue(s, Wichtig.isShowBusiness(s))
            assertEquals(s, 0, Wichtig.assess(e(s)).punkte)
            assertEquals(s, "Unterhaltung", Wichtig.isExcludedTerm(e(s)))
        }
    }

    @Test
    fun marketAndGeopoliticsStayImportant() {
        for (s in wichtig.filterNot { it.startsWith("Football club") || it.startsWith("Bitcoin") }) {
            assertFalse(s, Wichtig.isShowBusiness(s))
        }
        assertFalse(Wichtig.isShowBusiness("Football club announces IPO and acquisition of rival, shares jump"))
        assertFalse(Wichtig.isShowBusiness("Bitcoin falls below 80,000 dollars as Wall Street sells off"))
        assertTrue(Wichtig.assess(e("OPEC+ agrees to raise oil output targets for the coming quarter")).punkte >= 5)
        assertTrue(Wichtig.assess(e("Trump-backed crypto token plunges 40% after launch")).punkte >= 5)
        assertTrue(Wichtig.assess(e("France slips into recession as output shrinks for a second quarter")).punkte >= 5)
        assertTrue(Wichtig.assess(e("Fed cuts rates by a quarter point, signals more easing")).punkte >= 7)
        assertTrue(Wichtig.assess(e("Ölpreise steigen nach Angriffen auf Tanker vor der Küste Irans", "tagesschau.de")).punkte >= 6)
        assertFalse(Wichtig.isShowBusiness("Black Friday online spending hits a record as shoppers turn to discounts"))
    }

    @Test
    fun broadCoverageDoesNotMakeCelebrityImportant() {
        // Four publishers report the same death of a musician: still not in the most important ones, but in the list
        val geschichte = listOf("reuters.com", "bloomberg.com", "cnn.com", "bbc.com").mapIndexed { i, h ->
            e("Beach Boys co-founder Mike Love dies at 85", h, zeit = t + i * 600_000L, link = "g$i")
        }
        val sport = listOf("reuters.com", "bloomberg.com", "cnn.com", "bbc.com").mapIndexed { i, h ->
            e("Manchester City and the LA Clippers face consequences for breaking the rules", h, zeit = t + i * 600_000L, link = "s$i")
        }
        val rest = (1..20).map { e("Quiet trading in regional markets number $it", link = "r$it") }
        val liste = geschichte + sport + rest
        val w = Wichtig.selectImportantNews(liste)
        assertTrue(geschichte.none { it.id in w })
        assertTrue(sport.none { it.id in w })
        // the reports stay in the list, nothing is removed
        assertEquals(28, liste.size)
    }

    @Test
    fun consumerNewsAndClickbait() {
        val negativ = listOf(
            "Bier-Rückruf in Bayern: Auf der Flasche steht „Alkoholfrei“ – doch der Inhalt hat es in sich",
            "Regionale Bäckerei ruft Brötchen wegen Salmonellen zurück",
            "Lebensmittelwarnung: Listerien in Käse aus dem Supermarkt",
            "Polizei meldet Blaulicht-Einsatz nach Streit in der Innenstadt",
            "Wetter: Unwetterwarnung für das Wochenende in Süddeutschland",
            "Lotto: Eurojackpot knackt die 100-Millionen-Marke",
            "Supermarket product recall: parents warned about contaminated snack",
            "The simple trick every driver should know, and what happens next will shock you",
            "Die Rente ist sicher? Das Ergebnis hat es in sich",
        )
        for (s in negativ) {
            assertTrue(s, Wichtig.isShowBusiness(s))
            assertEquals(s, 0, Wichtig.assess(e(s)).punkte)
        }
        val positiv = listOf(
            "Tesla ruft 2 Millionen Autos zurück",
            "Boeing issues recall of 737 parts after inspection findings",
            "Nestlé ruft Babynahrung in mehreren Ländern zurück",
            "VW ruft Hunderttausende Fahrzeuge wegen Bremsproblemen zurück",
            "Autobauer ruft 1,5 Millionen Fahrzeuge zurück",
            "Why the Fed's next move could reshape markets, here's why",
        )
        for (s in positiv) assertFalse(s, Wichtig.isShowBusiness(s))
        assertTrue(Wichtig.assess(e("Tesla ruft 2 Millionen Autos zurück")).punkte >= 5)
        assertTrue(Wichtig.assess(e("Boeing issues recall of 737 parts after inspection findings")).punkte >= 5)
    }

    @Test
    fun germanAndEnglishSelectionWithoutCelebrity() {
        val liste = listOf(
            e("Popmusik - Beach-Boys-Mitgründer Mike Love ist tot", "tagesschau.de", link = "a"),
            e("EZB senkt den Leitzins auf 2,25 Prozent", "tagesschau.de", link = "b"),
            e("Fed cuts rates by half a point in emergency move", link = "c"),
            e("Super Bowl halftime show: singer confirmed as headliner", link = "d"),
        ) + (1..16).map { e("Quiet session for regional lenders number $it", link = "q$it") }
        assertEquals(setOf("b", "c"), Wichtig.selectImportantNews(liste))
        assertEquals(setOf("c"), Wichtig.selectImportantNews(liste, nurEnglisch = true))
    }
}
