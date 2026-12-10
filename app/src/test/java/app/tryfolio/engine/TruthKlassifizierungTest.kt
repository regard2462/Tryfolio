package app.tryfolio.engine

import app.tryfolio.market.Rss
import app.tryfolio.market.TruthNews
import app.tryfolio.market.Wichtig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Beitraege des Praesidenten auf Truth Social: wichtig und mit Themen nur bei Marktbezug. Erfundene, aber realistische Beispiele.
class TruthKlassifizierungTest {

    private fun themen(text: String, firmen: List<String> = emptyList()) = TruthNews.themen(text, firmen)

    private fun beitrag(text: String, firmen: List<String> = emptyList()) = Rss.Eintrag(
        titel = TruthNews.ueberschrift(text), link = "https://www.trumpstruth.org/statuses/" + text.hashCode(), zeit = 1_700_000_000_000L,
        zusammenfassung = text, herausgeber = "Donald J. Trump", quelle = "Truth Social",
        kategorien = setOf(Rss.Kategorie.TRUMP), quellen = setOf("truth"), themen = themen(text, firmen),
    )

    private fun wichtig(text: String, firmen: List<String> = emptyList()) = Wichtig.bewerten(beitrag(text, firmen)).punkte >= Wichtig.SCHWELLE

    @Test
    fun namensstreitUndLokalpolitikSindNieWichtig() {
        val flughafen = "By a vote of 4 to 1, Harbor County, Ohio, has unfairly decided to strip the name of the Great Frank Mills from its airport. " +
            "The Federal Government is 100% against this move, and will act accordingly. Thank you for your attention to this matter!"
        assertEquals(emptyList<String>(), themen(flughafen))
        assertFalse(wichtig(flughafen))
        assertEquals(0, Wichtig.bewerten(beitrag(flughafen)).punkte)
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
        ).forEach { assertEquals(it, emptyList<String>(), themen(it)); assertFalse(it, wichtig(it)) }
    }

    @Test
    fun berichterstattungAndererMachtKeinenMarktbezug() {
        val flughafen = "By a vote of 4 to 1, Harbor County, Ohio, has unfairly decided to strip the name of the Great Frank Mills from its airport. " +
            "The Federal Government is 100% against this move, and will act accordingly."
        val t = beitrag(flughafen)
        fun meldung(her: String, titel: String) = Rss.Eintrag(titel = titel, link = "https://$her/a", zeit = t.zeit - 600_000L, herausgeber = her, quelle = her)
        val liste = listOf(
            t,
            meldung("ap.org", "Harbor County board votes to strip Frank Mills name from airport"),
            meldung("reuters.com", "Harbor County votes 4-1 to strip Frank Mills name from airport"),
            meldung("cnn.com", "Frank Mills name stripped from Harbor County airport in 4-1 vote"),
            meldung("nbcnews.com", "Harbor County airport to drop Frank Mills name after 4-1 vote"),
        )
        assertEquals(0, Wichtig.punkte(liste)[0].punkte)
    }

    @Test
    fun marktbezugIstWichtigMitRichtigemThema() {
        assertEquals(listOf("zoelle"), themen("Because of Tariffs, more money is flowing into the U.S.A. than at any time in history."))
        assertTrue("notenbank" in themen("The Federal Reserve must cut Interest Rates NOW. Prices are coming down fast!"))
        assertTrue("energie" in themen("Oil prices are dropping because we have the most abundant Energy in the World."))
        assertTrue("boerse" in themen("The Stock Market just hit another Record High. Your 401(k)s are through the roof!"))
        assertTrue("krypto" in themen("I will sign the new Stablecoin law this week. America will be the Crypto Capital of the World!"))
        assertTrue("geopolitik" in themen("Sanctions on Russia will stay until the war with Ukraine ends."))
        assertTrue("gesetze" in themen("I am signing an Executive Order today to cut Regulations."))
        assertTrue("branche" in themen("Drug prices will come down by 50% or more, starting now."))
        val china = themen("The neighbor country is spending over 4 Trillion Dollars on their Military. The Senate must approve the budget!")
        assertTrue("geopolitik" in china)
        assertTrue("konjunktur" in china)
        listOf(
            "Because of Tariffs, more money is flowing into the U.S.A. than at any time in history.",
            "The Federal Reserve must cut Interest Rates NOW.",
            "Oil prices are dropping because we have the most abundant Energy in the World.",
            "Sanctions on Russia will stay until the war with Ukraine ends.",
        ).forEach { assertTrue(it, wichtig(it)) }
    }

    @Test
    fun genannteUnternehmenSindMarktbezug() {
        val firmen = listOf("Acme")
        assertEquals(listOf("firma:Acme"), themen("Congratulations to ACME on a GREAT decision!", firmen))
        assertTrue(wichtig("Congratulations to ACME on a GREAT decision!", firmen))
        assertTrue("firma:Acme" in themen("Acme will build a new plant in Ohio, no tariffs for them!", firmen))
        assertTrue("firma:ABC" in themen("I am buying \$ABC and you should too!"))
        // Familienname oder Partei-Kuerzel ist kein Unternehmen
        assertEquals(emptyList<String>(), themen("Harold Acme was a great man and a good friend.", firmen))
        assertEquals(emptyList<String>(), themen("A 1974 poll (Acme R) shows nothing special.", firmen))
    }

    @Test
    fun schimpfWerbungUndGruesseBrauchenKonkretenMarktgegenstand() {
        listOf(
            // Medienschimpf mit Steuern, Blockade und Boerse als Eigenlob
            "The failing Daily Bugle reporter is a lowlife. He never mentioned the Tax and Regulation Cuts, the most successful naval blockade in history, or the best Market ever!",
            // Sendungswerbung mit Betrag und Steuern
            "I will be doing the Great Morning Hour show tonight at 9 PM ET. 25 Trillion Dollars of Growth and Tax savings are being created!",
            // Gruss mit Wirtschaftswort
            "HAPPY THANKSGIVING TO ALL! Even to those who issued fake Economic Numbers before the Election.",
        ).forEach { assertEquals(it, emptyList<String>(), themen(it)); assertFalse(it, wichtig(it)) }
        // Echte Marktposts mit Beleidigung bleiben wichtig
        assertTrue("zoelle" in themen("Mexico must stop them or the Tariffs on Mexico will be DOUBLED! The failing Governor is a disgrace."))
        listOf(
            "Mexico must stop them or the Tariffs on Mexico will be DOUBLED! The failing Governor is a disgrace.",
            "The Stock Market crashed today because the Dumocrats had a big Tuesday.",
            "The naval blockade of Iran stays until they sign. The failing media never reports it.",
            "Congratulations to ACME on a GREAT decision!",
        ).forEach { assertTrue(it, wichtig(it, listOf("Acme"))) }
    }

    @Test
    fun firmaAuchInAndererSchreibweise() {
        assertEquals(listOf("firma:NVIDIA"), themen("I hope the Board of Nvidia rehires its CEO.", listOf("NVIDIA")))
        assertEquals(listOf("firma:NVIDIA"), themen("Great news for NVIDIA today!", listOf("NVIDIA")))
    }

    @Test
    fun kategorieNachHauptthema() {
        val k = WichtigThemen.Kat.values().associateBy { it.name }
        assertEquals(k["ROHSTOFFE"], WichtigThemen.trumpKategorie(listOf("energie", "geopolitik")))
        assertEquals(k["ZENTRALBANKEN"], WichtigThemen.trumpKategorie(listOf("notenbank", "konjunktur")))
        assertEquals(k["KRYPTO"], WichtigThemen.trumpKategorie(listOf("krypto", "gesetze")))
        assertEquals(k["UNTERNEHMEN"], WichtigThemen.trumpKategorie(listOf("firma:Acme")))
        assertEquals(k["MAERKTE"], WichtigThemen.trumpKategorie(listOf("boerse", "konjunktur")))
        assertEquals(k["KONJUNKTUR"], WichtigThemen.trumpKategorie(listOf("konjunktur")))
        assertEquals(k["POLITIK"], WichtigThemen.trumpKategorie(listOf("konjunktur", "geopolitik")))
        assertEquals(k["POLITIK"], WichtigThemen.trumpKategorie(listOf("zoelle")))
    }

    @Test
    fun einzelneSchwacheStichworteZaehlenNicht() {
        assertEquals(emptyList<String>(), themen("Our Economy is booming and everybody loves it!"))
        assertEquals(emptyList<String>(), themen("The Military parade was great."))
        // zwei verschiedene schwache Themen ohne Schimpf: wichtig
        assertEquals(listOf("konjunktur", "steuern"), themen("The Economy needs lower Taxes to keep growing."))
    }

    @Test
    fun markenOhneFalscheRegulierung() {
        val zoll = "Because of Tariffs, more money is flowing into the U.S.A. than at any time in history."
        assertTrue(NewsThemen.Thema.REGULIERUNG in NewsThemen.themen(zoll))
        assertFalse(NewsThemen.Thema.REGULIERUNG in NewsThemen.themen(zoll, zoll, trump = true))
        assertTrue(NewsThemen.Thema.REGULIERUNG in NewsThemen.themen("New regulation on banks, says the Senate.", "", trump = true))
    }
}
