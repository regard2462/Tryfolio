package app.tryfolio.engine

import app.tryfolio.market.Rss
import app.tryfolio.market.TruthNews
import app.tryfolio.market.Wichtig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Posts of the President on Truth Social: important and with topics only if market-related. Invented but realistic examples.
class TruthKlassifizierungTest {

    private fun topicsOf(text: String, firmen: List<String> = emptyList()) = TruthNews.topicsOf(text, firmen)

    private fun contributionOf(text: String, firmen: List<String> = emptyList()) = Rss.Eintrag(
        titel = TruthNews.deriveHeadline(text), link = "https://www.trumpstruth.org/statuses/" + text.hashCode(), zeit = 1_700_000_000_000L,
        zusammenfassung = text, herausgeber = "Donald J. Trump", quelle = "Truth Social",
        kategorien = setOf(Rss.Kategorie.TRUMP), quellen = setOf("truth"), themen = topicsOf(text, firmen),
    )

    private fun isImportant(text: String, firmen: List<String> = emptyList()) = Wichtig.assess(contributionOf(text, firmen)).punkte >= Wichtig.SCHWELLE

    @Test
    fun nameQuarrelsAndLocalPoliticsNeverImportant() {
        val flughafen = "By a vote of 4 to 1, Harbor County, Ohio, has unfairly decided to strip the name of the Great Frank Mills from its airport. " +
            "The Federal Government is 100% against this move, and will act accordingly. Thank you for your attention to this matter!"
        assertEquals(emptyList<String>(), topicsOf(flughafen))
        assertFalse(isImportant(flughafen))
        assertEquals(0, Wichtig.assess(contributionOf(flughafen)).punkte)
        listOf(
            "Congratulations to the Springfield High Volleyball Team on winning the State Championship!",
            "Happy Birthday to a great friend!",
            "I am pleased to nominate Dana Quinn to serve as Judge on the United States District Court for the District of Ohio.",
            "The Radical Left attacks me every day.",
            "TO THE GREAT PEOPLE OF OHIO, GET OUT AND VOTE FOR: Jane Roe for Governor. She has my Complete and Total Endorsement!",
            "He has my Complete and Total Endorsement: Strong Military, Lower Taxes, Growing Economy, Tariffs, Energy!",
            "The INVASION of our Country must stop. Close the Border!",
            "The failing Daily Bugle is a disgrace. It never mentions the Tax Cuts, the Economy or the Border.",
            "Cable hosts and The Wall Street Journal never use the right words. Fake News!",
            "Great job by the Coast Guard in Louisiana!",
        ).forEach { assertEquals(it, emptyList<String>(), topicsOf(it)); assertFalse(it, isImportant(it)) }
    }

    @Test
    fun othersCoverageMakesNoMarketRelevance() {
        val flughafen = "By a vote of 4 to 1, Harbor County, Ohio, has unfairly decided to strip the name of the Great Frank Mills from its airport. " +
            "The Federal Government is 100% against this move, and will act accordingly."
        val t = contributionOf(flughafen)
        fun messageOf(her: String, titel: String) = Rss.Eintrag(titel = titel, link = "https://$her/a", zeit = t.zeit - 600_000L, herausgeber = her, quelle = her)
        val liste = listOf(
            t,
            messageOf("ap.org", "Harbor County board votes to strip Frank Mills name from airport"),
            messageOf("reuters.com", "Harbor County votes 4-1 to strip Frank Mills name from airport"),
            messageOf("cnn.com", "Frank Mills name stripped from Harbor County airport in 4-1 vote"),
            messageOf("nbcnews.com", "Harbor County airport to drop Frank Mills name after 4-1 vote"),
        )
        assertEquals(0, Wichtig.pointsOf(liste)[0].punkte)
    }

    @Test
    fun marketRelevanceImportantWithRightTopic() {
        assertEquals(listOf("zoelle"), topicsOf("Because of Tariffs, more money is flowing into the U.S.A. than at any time in history."))
        assertTrue("notenbank" in topicsOf("The Federal Reserve must cut Interest Rates NOW. Prices are coming down fast!"))
        assertTrue("energie" in topicsOf("Oil prices are dropping because we have the most abundant Energy in the World."))
        assertTrue("boerse" in topicsOf("The Stock Market just hit another Record High. Your 401(k)s are through the roof!"))
        assertTrue("krypto" in topicsOf("I will sign the new Stablecoin law this week. America will be the Crypto Capital of the World!"))
        assertTrue("geopolitik" in topicsOf("Sanctions on Russia will stay until the war with Ukraine ends."))
        assertTrue("gesetze" in topicsOf("I am signing an Executive Order today to cut Regulations."))
        assertTrue("branche" in topicsOf("Drug prices will come down by 50% or more, starting now."))
        val china = topicsOf("The neighbor country is spending over 4 Trillion Dollars on their Military. The Senate must approve the budget!")
        assertTrue("geopolitik" in china)
        assertTrue("konjunktur" in china)
        listOf(
            "Because of Tariffs, more money is flowing into the U.S.A. than at any time in history.",
            "The Federal Reserve must cut Interest Rates NOW.",
            "Oil prices are dropping because we have the most abundant Energy in the World.",
            "Sanctions on Russia will stay until the war with Ukraine ends.",
        ).forEach { assertTrue(it, isImportant(it)) }
    }

    @Test
    fun namedCompaniesAreMarketRelevant() {
        val firmen = listOf("Acme")
        assertEquals(listOf("firma:Acme"), topicsOf("Congratulations to ACME on a GREAT decision!", firmen))
        assertTrue(isImportant("Congratulations to ACME on a GREAT decision!", firmen))
        assertTrue("firma:Acme" in topicsOf("Acme will build a new plant in Ohio, no tariffs for them!", firmen))
        assertTrue("firma:ABC" in topicsOf("I am buying \$ABC and you should too!"))
        // Family name or party abbreviation is not a company
        assertEquals(emptyList<String>(), topicsOf("Harold Acme was a great man and a good friend.", firmen))
        assertEquals(emptyList<String>(), topicsOf("A 1974 poll (Acme R) shows nothing special.", firmen))
    }

    @Test
    fun rantsAdsAndGreetingsNeedConcreteMarketSubject() {
        listOf(
            // Media rant with taxes, blockade and stock market as self-praise
            "The failing Daily Bugle reporter is a lowlife. He never mentioned the Tax and Regulation Cuts, the most successful naval blockade in history, or the best Market ever!",
            // Broadcast promo with amount and taxes
            "I will be doing the Great Morning Hour show tonight at 9 PM ET. 25 Trillion Dollars of Growth and Tax savings are being created!",
            // Greeting with economic word
            "HAPPY THANKSGIVING TO ALL! Even to those who issued fake Economic Numbers before the Election.",
        ).forEach { assertEquals(it, emptyList<String>(), topicsOf(it)); assertFalse(it, isImportant(it)) }
        // Real market posts with insult stay important
        assertTrue("zoelle" in topicsOf("Mexico must stop them or the Tariffs on Mexico will be DOUBLED! The failing Governor is a disgrace."))
        listOf(
            "Mexico must stop them or the Tariffs on Mexico will be DOUBLED! The failing Governor is a disgrace.",
            "The Stock Market crashed today because the Dumocrats had a big Tuesday.",
            "The naval blockade of Iran stays until they sign. The failing media never reports it.",
            "Congratulations to ACME on a GREAT decision!",
        ).forEach { assertTrue(it, isImportant(it, listOf("Acme"))) }
    }

    @Test
    fun companyAlsoInOtherSpelling() {
        assertEquals(listOf("firma:NVIDIA"), topicsOf("I hope the Board of Nvidia rehires its CEO.", listOf("NVIDIA")))
        assertEquals(listOf("firma:NVIDIA"), topicsOf("Great news for NVIDIA today!", listOf("NVIDIA")))
    }

    @Test
    fun categoryByMainTopic() {
        val k = WichtigThemen.Kat.values().associateBy { it.name }
        assertEquals(k["ROHSTOFFE"], WichtigThemen.trumpCategory(listOf("energie", "geopolitik")))
        assertEquals(k["ZENTRALBANKEN"], WichtigThemen.trumpCategory(listOf("notenbank", "konjunktur")))
        assertEquals(k["KRYPTO"], WichtigThemen.trumpCategory(listOf("krypto", "gesetze")))
        assertEquals(k["UNTERNEHMEN"], WichtigThemen.trumpCategory(listOf("firma:Acme")))
        assertEquals(k["MAERKTE"], WichtigThemen.trumpCategory(listOf("boerse", "konjunktur")))
        assertEquals(k["KONJUNKTUR"], WichtigThemen.trumpCategory(listOf("konjunktur")))
        assertEquals(k["POLITIK"], WichtigThemen.trumpCategory(listOf("konjunktur", "geopolitik")))
        assertEquals(k["POLITIK"], WichtigThemen.trumpCategory(listOf("zoelle")))
    }

    @Test
    fun singleWeakKeywordsDoNotCount() {
        assertEquals(emptyList<String>(), topicsOf("Our Economy is booming and everybody loves it!"))
        assertEquals(emptyList<String>(), topicsOf("The Military parade was great."))
        // two different weak topics without rant: important
        assertEquals(listOf("konjunktur", "steuern"), topicsOf("The Economy needs lower Taxes to keep growing."))
    }

    @Test
    fun brandsWithoutFalseRegulation() {
        val zoll = "Because of Tariffs, more money is flowing into the U.S.A. than at any time in history."
        assertTrue(NewsThemen.Thema.REGULIERUNG in NewsThemen.topicsOf(zoll))
        assertFalse(NewsThemen.Thema.REGULIERUNG in NewsThemen.topicsOf(zoll, zoll, trump = true))
        assertTrue(NewsThemen.Thema.REGULIERUNG in NewsThemen.topicsOf("New regulation on banks, says the Senate.", "", trump = true))
    }
}
