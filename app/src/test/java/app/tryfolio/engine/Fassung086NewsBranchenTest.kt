package app.tryfolio.engine

import app.tryfolio.engine.NewsBranchen.Wert
import app.tryfolio.i18n.NewsBranchenTexte
import app.tryfolio.market.BrancheNachrichten
import app.tryfolio.market.Rss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 0.86: news by industry or topic. All names and headlines are invented.
class Fassung086NewsBranchenTest {

    private val werte = NewsBranchen.Werte(
        listOf(
            Wert("NRDL", "Nordlichtwerke", "OEL_GAS"),
            Wert("SEEB", "Seewind Kreditbank", "BANKEN"),
            Wert("KPFR", "Kupferberg Metalle", "BERGBAU"),
            Wert("FSLR", "Lichtstrom Systems", ""),
            Wert("TALF", "Talfahrt Reisen", "GASTGEWERBE"),
            Wert("TGT", "Target", "EINZELHANDEL"),
            Wert("TKX", "thyssenkrupp", "MASCHINEN"),
            Wert("NWR", "Nordwind-Reederei", "VERKEHR"),
            Wert("SHP", "Seehafen.com", "VERKEHR"),
            Wert("BKT", "Brand'sche Kreditbank", "BANKEN"),
            Wert("ELM", "Lindner & Söhne's Metall", "BERGBAU"),
        ),
    )

    private fun topicsOf(titel: String, text: String = "") = NewsBranchen.topicsOf(titel, text, werte)

    private fun entryFor(titel: String, link: String, zeit: Long = 1_000_000L, text: String = "") =
        Rss.Eintrag(titel = titel, link = link, zeit = zeit, zusammenfassung = text, quelle = "Test", kategorien = setOf(Rss.Kategorie.UNTERNEHMEN))

    // ---- structure of the list

    @Test fun idsAreUniqueAndMatchTrends() {
        val ids = NewsBranchen.THEMEN.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        // every row of the trends has a topic, every topic with a row points to it
        for (e in TrendListe.EINTRAEGE) assertNotNull("Thema fuer Zeile ${e.id}", NewsBranchen.topicOf(e.id))
        for (t in NewsBranchen.THEMEN) if (t.trend != null) assertNotNull(t.id, TrendListe.entryFor(t.trend))
        for (t in NewsBranchen.THEMEN) if (t.trend == null) assertTrue("Name ${t.id}", t.de.isNotBlank() && t.en.isNotBlank())
        // baskets and search terms are there
        val koerbe = Themenkoerbe.KOERBE.map { it.schluessel }.toSet()
        for (t in NewsBranchen.THEMEN) {
            if (t.korb != null) assertTrue("Korb ${t.korb}", t.korb in koerbe)
            assertTrue(t.id, t.sucheDe.isNotBlank() && t.sucheEn.isNotBlank())
        }
    }

    @Test fun everyBasketHasATopic() {
        for (k in Themenkoerbe.KOERBE) assertTrue("Korb ${k.schluessel}", NewsBranchen.THEMEN.any { it.korb == k.schluessel })
    }

    // ---- assignment via stocks

    @Test fun assignmentViaIndustryStocks() {
        assertTrue("oel" in topicsOf("Nordlichtwerke hebt die Prognose an"))
        assertTrue("banken" in topicsOf("Seewind Kreditbank streicht Stellen"))
        assertTrue("metalle" in topicsOf("Kupferberg Metalle erweitert die Mine"))
        assertTrue("reisen" in topicsOf("Talfahrt Reisen meldet volle Buchungen"))
    }

    @Test fun assignmentViaStockBasket() {
        assertTrue("solar" in topicsOf("Lichtstrom Systems meldet Rekordauftrag"))
    }

    @Test fun stockWithoutTopicGivesNothing() {
        assertTrue(topicsOf("Eine Meldung ohne bekannten Namen und ohne Stichwort").isEmpty())
    }

    @Test fun stocksComeFromBasketOrIndustry() {
        assertEquals(listOf("oel"), NewsBranchen.topicsFrom(Wert("NRDL", "Nordlichtwerke", "OEL_GAS")))
        assertTrue("solar" in NewsBranchen.topicsFrom(Wert("FSLR", "Lichtstrom Systems")))
        assertTrue(NewsBranchen.topicsFrom(Wert("XXXX", "Unbekannt", "")).isEmpty())
    }

    // ---- assignment via keywords

    private fun hasEntry(titel: String, id: String) = assertTrue("$id in: $titel", id in topicsOf(titel))

    @Test fun keywordsGerman() {
        hasEntry("Ölpreis steigt nach Entscheidung der Opec", "oel")
        hasEntry("Rohöl und Erdgas werden teurer", "oel")
        hasEntry("Ölkonzerne melden Rekordgewinne", "oel")
        hasEntry("Banken zahlen höhere Dividenden", "banken")
        hasEntry("Rüstungskonzerne profitieren vom neuen Etat", "ruestung")
        hasEntry("Neue Halbleiter-Fabrik geplant", "halbleiter")
        hasEntry("Solarmodule werden billiger", "solar")
        hasEntry("Goldpreis erreicht neues Hoch", "goldminen")
        hasEntry("Bitcoin fällt unter eine wichtige Marke", "krypto")
        hasEntry("KI-Firmen bauen neue Rechenzentren", "ki")
        hasEntry("Kupferpreis legt kräftig zu", "metalle")
        hasEntry("Versicherer erwarten hohe Schäden", "versicherungen")
        hasEntry("Immobilienmarkt bleibt schwach", "immobilien")
        hasEntry("Neuer Impfstoff erhält die Zulassung", "pharma")
        hasEntry("Wasserstoff soll die Industrie dekarbonisieren", "wasserstoff")
        hasEntry("Autobauer senken die Preise für Elektroautos", "autos")
        hasEntry("Fluggesellschaften stocken das Angebot auf", "reisen")
        hasEntry("Reedereien melden volle Containerschiffe", "verkehr")
        hasEntry("Hackerangriff legt den Konzern lahm", "cyber")
        hasEntry("Raumfahrt: Neue Satelliten gestartet", "raumfahrt")
        hasEntry("Quantencomputer erreicht neuen Rekord", "quanten")
        hasEntry("Abnehmspritze treibt den Absatz", "abnehmen")
        hasEntry("Windkraft wächst schneller als geplant", "energie")
        hasEntry("Uran wird knapp, Kernkraftwerke werden gebaut", "kernenergie")
        hasEntry("Neue Batteriezellen senken die Kosten", "batterie")
    }

    @Test fun keywordsEnglish() {
        hasEntry("Oil prices jump as OPEC cuts output", "oel")
        hasEntry("Crude slides on demand worries", "oel")
        hasEntry("Banks report higher lending profits", "banken")
        hasEntry("Defense stocks rally on new budget", "ruestung")
        hasEntry("Chipmakers warn of weaker demand", "halbleiter")
        hasEntry("Solar installations hit a record", "solar")
        hasEntry("Gold hits a record as the dollar slips", "goldminen")
        hasEntry("Ethereum upgrade lifts crypto markets", "krypto")
        hasEntry("AI spending lifts cloud providers", "ki")
        hasEntry("Copper climbs as mines cut output", "metalle")
        hasEntry("Insurers brace for storm claims", "versicherungen")
        hasEntry("Housing market cools as mortgage rates rise", "immobilien")
        hasEntry("FDA approves new cancer drug", "pharma")
        hasEntry("Hydrogen projects get new funding", "wasserstoff")
        hasEntry("Carmakers cut prices on electric vehicles", "autos")
        hasEntry("Airlines add flights for the summer", "reisen")
        hasEntry("Container rates jump as shipping routes change", "verkehr")
        hasEntry("Ransomware attack hits a hospital group", "cyber")
        hasEntry("Rocket launch puts new satellites in orbit", "raumfahrt")
        hasEntry("Quantum computing start-up raises funds", "quanten")
        hasEntry("Retailers report weak holiday sales", "einzelhandel")
        hasEntry("Nuclear power plants get new reactors", "kernenergie")
    }

    // ---- false hits

    private fun lacksKeyword(titel: String, vararg ids: String) {
        val t = topicsOf(titel)
        for (id in ids) assertFalse("$id nicht in: $titel (war $t)", id in t)
    }

    @Test fun noFalseHits() {
        lacksKeyword("Ölgemälde des Malers erzielt hohen Preis bei der Versteigerung", "oel")
        lacksKeyword("Oil painting of the harbor sells for a record sum", "oel")
        lacksKeyword("Olive oil prices drop after a good harvest", "oel")
        lacksKeyword("Cooking oil recall in three states", "oel")
        lacksKeyword("Coconut oil sales soar", "oel")
        lacksKeyword("Parkbank wird saniert", "banken")
        lacksKeyword("The river bank collapsed after heavy rain", "banken")
        lacksKeyword("Potato chips maker raises prices", "halbleiter")
        lacksKeyword("Solaris liefert neue Busse aus", "solar")
        lacksKeyword("The solar system gets a new probe name", "solar")
        lacksKeyword("Olympic gold for the relay team", "goldminen")
        lacksKeyword("Goldman Sachs raises its forecast", "goldminen")
        lacksKeyword("Der Hafenmeister wird ausgezeichnet, die Mieten steigen weiter im Umland", "immobilien")
        lacksKeyword("Said sagt zu, Dubai kommt am Samstag", "ki")
        lacksKeyword("Retail investors buy the dip", "einzelhandel")
        lacksKeyword("Bitcoin mining rigs sold out", "metalle")
        lacksKeyword("Kryptographie in der Schule", "krypto")
        lacksKeyword("Ein Roman über Pharaonen und Pharmakologie-Studenten", "banken")
    }

    @Test fun wordBoundaries() {
        // "oil" in "boil", "AI" in "RAIN", "bank" in "embankment" do not count
        lacksKeyword("Boil water notice for the whole town", "oel")
        lacksKeyword("Heavy RAIN expected on Friday", "ki")
        lacksKeyword("Embankment repairs finish early", "banken")
        lacksKeyword("Said Ali traveled to Paris", "ki")
    }

    // ---- upper and lower case, ordinary words as company names

    @Test fun tickersStayUppercase() {
        lacksKeyword("Ban Ki-moon besucht die Hauptstadt", "ki")
        lacksKeyword("Der ev. Kirchenkreis lädt ein", "autos")
        lacksKeyword("Ai Weiwei zeigt neue Arbeiten", "ki")
        hasEntry("Neue KI-Chips für Rechenzentren", "ki")
        hasEntry("Why AI stocks keep rising", "ki")
        hasEntry("EVs gain share in Europe", "autos")
        hasEntry("BTC steigt über 100.000 Dollar", "krypto")
    }

    @Test fun ordinaryWordsAsCompanyNames() {
        lacksKeyword("The price target was raised for the whole sector", "einzelhandel")
        hasEntry("Target opens new stores, shares rise", "einzelhandel")
        hasEntry("Target Corp raises guidance for the year", "einzelhandel")
        // without company reference and without topic word the name does not count
        lacksKeyword("Target als Ziel der Gespräche genannt", "einzelhandel")
    }

    @Test fun separatorsInNamesCountAsEqual() {
        hasEntry("Nordwind-Reederei meldet volle Schiffe", "verkehr")
        hasEntry("Nordwind Reederei meldet volle Schiffe", "verkehr")
        hasEntry("Seehafen.com steigert den Umsatz", "verkehr")
        hasEntry("Seehafen com steigert den Umsatz", "verkehr")
        hasEntry("Brand'sche Kreditbank zahlt Dividende", "banken")
        hasEntry("Brand’sche Kreditbank zahlt Dividende", "banken")
        // word boundaries: a part of the name inside another word does not count
        lacksKeyword("Die Nordwindreederei-Fans feiern", "verkehr")
        lacksKeyword("Seehafenmeister com", "verkehr")
    }

    @Test fun industryPhaseRefersToATopic() {
        for (r in Branchenphase.REGIONEN) for (e in r.liste) {
            val id = NewsBranchen.topicForSector(e.symbol)
            if (id != null) assertNotNull(e.symbol, NewsBranchen.topicOf(id))
        }
        // all US industries have a topic, the oil ETFs of all regions point to oil
        for (e in Branchenphase.USA) assertNotNull(e.symbol, NewsBranchen.topicForSector(e.symbol))
        for (s in listOf("XLE", "EXH1.DE", "IXC", "XEG.TO", "1618.T")) assertEquals(s, "oel", NewsBranchen.topicForSector(s))
        assertNull(NewsBranchen.topicForSector("GIBTESNICHT"))
    }

    @Test fun lowercaseCatalogNames() {
        hasEntry("Thyssenkrupp baut Stellen ab", "industrie")
        hasEntry("thyssenkrupp meldet Auftragseingang", "industrie")
    }

    @Test fun minerIsNotAutomaticallyWrong() {
        hasEntry("Bitcoin miners expand their farms", "krypto")
        lacksKeyword("Bitcoin miners expand their farms", "metalle")
        lacksKeyword("Kryptographie und Zahlentheorie für Anfänger", "krypto")
        lacksKeyword("Olive oil prices drop after a good harvest", "oel")
        hasEntry("Gold miners rally as copper climbs", "metalle")
    }

    @Test fun sharedNamePrefixMakesNoTopic() {
        // Nordlichtwerke belongs to oil, a title with "Nordlicht" alone (different word stem) does not
        lacksKeyword("Das Nordlicht ist in dieser Nacht gut zu sehen", "oel")
    }

    // ---- teaser

    @Test fun teaserCountsOnlyFromTwoDifferentWords() {
        assertFalse("oel" in topicsOf("Markt aktuell", "Ein Händler sprach über den Ölpreis."))
        assertTrue("oel" in topicsOf("Markt aktuell", "Der Ölpreis und das Erdgas bestimmen die Stimmung."))
        // the same word twice is one word
        assertFalse("oel" in topicsOf("Markt aktuell", "Ölpreis hier, Ölpreis dort."))
    }

    // ---- list, counting, duplicates

    @Test fun countingWithDuplicates() {
        val jetzt = 10_000_000_000L
        val liste = listOf(
            entryFor("Ölpreis steigt kräftig nach Opec-Beschluss", "https://a.example/1", jetzt),
            // same news from a second feed
            entryFor("Ölpreis steigt kräftig nach Opec-Beschluss", "https://b.example/9", jetzt - 1000).copy(quelle = "Zweiter Feed"),
            entryFor("Banken streichen die Dividende nicht", "https://a.example/2", jetzt),
            entryFor("Wetter am Wochenende wechselhaft", "https://a.example/3", jetzt),
        )
        val z = NewsBranchenListe.countThem(liste, werte)
        assertEquals(1, z["oel"])
        assertEquals(1, z["banken"])
        assertNull(z["quanten"])
    }

    @Test fun lettersAndBlogsDoNotCountLikeUnderAll() {
        val brief = Rss.Eintrag(titel = "Ölpreis im Rückblick", link = "https://c.example/1", zeit = 5L, kategorien = setOf(Rss.Kategorie.BRIEFE))
        assertEquals(0, NewsBranchenListe.countThem(listOf(brief), werte)["oel"] ?: 0)
    }

    @Test fun emptyTopicGivesNoNews() {
        val liste = listOf(entryFor("Ölpreis steigt", "https://a.example/1"), entryFor("Banken im Plus", "https://a.example/2"))
        assertTrue(NewsBranchenListe.listEntries(liste, "quanten", werte).isEmpty())
        assertEquals(1, NewsBranchenListe.listEntries(liste, "oel", werte).size)
        assertEquals("Keine Nachrichten zu Quanten", NewsBranchenTexte.t(true, "bn.leer", "Quanten"))
        assertEquals("No news about Quantum", NewsBranchenTexte.t(false, "bn.leer", "Quantum"))
    }

    @Test fun germanAndEnglishTextsHaveSameKeys() {
        for (k in listOf("bn.pille", "bn.titel", "bn.alle", "bn.zeile", "bn.leer")) {
            assertTrue(k, NewsBranchenTexte.t(true, k, "x") != k)
            assertTrue(k, NewsBranchenTexte.t(false, k, "x") != k)
        }
    }

    // ---- fetch

    @Test fun fetchRules() {
        val jetzt = 100_000_000L
        assertTrue(BrancheNachrichten.mayFetch(jetzt, null, 0L))
        assertFalse("nach Fehler Pause", BrancheNachrichten.mayFetch(jetzt, jetzt - 1_000L, 0L))
        assertTrue(BrancheNachrichten.mayFetch(jetzt, jetzt - BrancheNachrichten.FEHLER_PAUSE_MS - 1, 0L))
        assertFalse("nach 403 oder 429 gesperrt", BrancheNachrichten.mayFetch(jetzt, null, jetzt + BrancheNachrichten.SPERRE_MS))
    }

    @Test fun fetchUrlCarriesOnlySearchTerms() {
        val a = BrancheNachrichten.addressFrom("oel", true)!!
        assertTrue(a.startsWith("https://news.google.com/rss/search?q="))
        assertTrue(a.contains("when%3A30d") || a.contains("when:30d"))
        assertFalse(a.contains("@"))
        assertNull(BrancheNachrichten.addressFrom("gibtesnicht", true))
    }
}
