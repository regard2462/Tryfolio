package app.tryfolio.engine

import app.tryfolio.i18n.Krieg0912Texte
import app.tryfolio.engine.NewsThemen.Thema
import app.tryfolio.engine.WichtigThemen.Kat
import app.tryfolio.market.Rss
import app.tryfolio.market.RssQuellenKrieg
import app.tryfolio.market.Wichtig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Category war (Krieg) of the news and current news per topic and conflict in Märkte (0.88)
class Krieg0912Test {

    private val verboten = listOf("—", "–", "·", "…", ";")

    private fun explanationList(): LageErklaerungen.Datei {
        val f = listOf("src/main/assets/welt/erklaerungen.json", "app/src/main/assets/welt/erklaerungen.json", "../app/src/main/assets/welt/erklaerungen.json")
            .map { File(it) }.first { it.exists() }
        return LageErklaerungen.readFrom(f.readText(Charsets.UTF_8))!!
    }

    private fun entryFor(titel: String, vararg k: Rss.Kategorie) =
        Rss.Eintrag(titel, "https://example.org/" + titel.hashCode(), 1L, kategorien = if (k.isEmpty()) setOf(Rss.Kategorie.MAERKTE) else k.toSet())

    private fun categoryOf(titel: String, vararg k: Rss.Kategorie): Kat {
        val e = entryFor(titel, *k)
        return WichtigThemen.categoryOfNews(e, Wichtig.assess(e).gruende)
    }

    // Tab Krieg: feeds with sources, same in both languages, on by default, one subcategory per publisher
    @Test
    fun warCategoryHasSources() {
        for (deutsch in listOf(true, false)) {
            val liste = Rss.builtInSources(deutsch).filter { it.anbieter == Rss.Anbieter.KRIEG }
            assertTrue(liste.size >= 10)
            assertEquals(RssQuellenKrieg.SCHLUESSEL, liste.map { it.schluessel }.toSet())
            assertEquals(liste.size, liste.map { it.schluessel }.toSet().size)
            assertEquals(liste.size, liste.map { it.adresse }.toSet().size)
            for (q in liste) {
                assertEquals(q.schluessel, Rss.Kategorie.KRIEG, q.kategorie)
                assertEquals(q.schluessel, Rss.Art.RSS, q.art)
                assertTrue(q.schluessel, q.adresse.startsWith("https://") && Rss.isValidWalletAddress(q.adresse))
                assertTrue(q.schluessel, q.gruppe.isNotBlank() && q.name.isNotBlank() && q.kurz.isNotBlank())
                assertTrue(q.schluessel, q.sprache == "en" || q.sprache == "de")
                assertFalse(q.schluessel, q.browserKennung)
                assertFalse(q.schluessel, q.google)
                assertFalse(q.schluessel, q.volltext)
                // on by default
                assertFalse(q.schluessel, q.schluessel in Rss.disabledSources(""))
                // tagesschau.de allows at most 60 fetches per hour (the business feeds already run as well)
                if (q.adresse.contains("tagesschau.de")) assertTrue(q.abstandMs >= 5 * 60_000L)
            }
            assertTrue(liste.map { it.gruppe }.toSet().size >= 5)
            // Mixed feeds keep only conflict reports
            assertTrue(liste.first { it.schluessel == "krieg-bbc-welt" }.nurKonflikt)
            assertTrue(Rss.isPublisherFeed(liste.first()))
        }
        // Al Jazeera is already present as its own feed and is not added twice
        assertTrue(RssQuellenKrieg.sourcesOf().none { it.adresse.contains("aljazeera") })
        // The provider names are present in both languages
        assertEquals("Krieg", app.tryfolio.i18n.De.newsProvider(Rss.Anbieter.KRIEG))
        assertEquals("War", app.tryfolio.i18n.En.newsProvider(Rss.Anbieter.KRIEG))
        assertEquals("Krieg", app.tryfolio.i18n.De.newsCategory(Rss.Kategorie.KRIEG))
        assertEquals("War", app.tryfolio.i18n.En.newsCategory(Rss.Kategorie.KRIEG))
    }

    @Test
    fun detectionMatchesWarNews() {
        val ja = listOf(
            "Deadly Ukrainian air strike hits Russian port city of Taganrog, local officials say",
            "Houthis strike iconic Saudi skyscraper, second hit in less than a week",
            "Israel and Hamas agree ceasefire after talks in Cairo",
            "The war in Ukraine enters its fifth year",
            "Sudan war: RSF captures another town",
            "Russland greift Charkiw mit Drohnen an: Raketenangriff auf Wohngebiet",
            "Waffenstillstand im Gazastreifen hält vorerst",
            "Hisbollah legt Verkehr in Beirut lahm",
            "Putin verlangt vollständige Einnahme von Saporischschja im Ukrainekrieg",
            "Bürgerkrieg im Sudan: Hunderttausende auf der Flucht",
            "Troops dig trenches on Estonia's border to counter possible invasion",
        )
        for (t in ja) assertTrue(t, KriegStichwoerter.isWarHeadline(t))
        val nein = listOf(
            "US-China trade war escalates as tariffs hit chipmakers",
            "Price war among airlines drives fares lower",
            "Handelskrieg: Zölle belasten die Autoindustrie",
            "Das Unternehmen war 2019 noch profitabel, heute nicht mehr",
            "Er war in Berlin und sprach über die Wahl",
            "Wer war dabei? Die Gästeliste der Preisverleihung",
            "Workers strike at Boeing plant over pay",
            "Star Wars sequel announced for 2028",
            "Kalter Krieg: Ausstellung eröffnet in Berlin",
            "War on drugs: new policy debated in Congress",
            "Federal Reserve holds rates steady as inflation cools",
            "Porto rally to stun Liverpool in 2-1 Champions League comeback win",
            "Kriegerin im Kampfsport gewinnt Gold",
            "Weltkrieg: Gedenken an die Opfer",
        )
        for (t in nein) assertFalse(t, KriegStichwoerter.isWarHeadline(t))
        // A teaser alone is enough for detection if it is about war
        assertTrue(KriegStichwoerter.isWarHeadline("Lage im Osten", "Russische Truppen setzen die Offensive fort und beschiessen die Stadt."))
    }

    @Test
    fun topicTagWarAndTopCategory() {
        assertTrue(Thema.KRIEG in NewsThemen.topicsOf("Russian missile strike hits Kyiv as Ukraine war grinds on"))
        assertTrue(Thema.KRIEG in NewsThemen.topicsOf("Waffenruhe im Gazastreifen: Hamas und Israel verhandeln"))
        assertFalse(Thema.KRIEG in NewsThemen.topicsOf("Trade war escalates as new tariffs hit chipmakers"))
        assertFalse(Thema.KRIEG in NewsThemen.topicsOf("Das war ein starkes Quartal für den Konzern"))
        assertEquals(Kat.KRIEG, categoryOf("Israel and Hamas agree ceasefire after talks in Cairo"))
        assertEquals(Kat.KRIEG, categoryOf("Ukraine war: Russian drone attack on Kyiv kills five"))
        // Item from a feed of the category war
        assertEquals(Kat.KRIEG, categoryOf("Gender-based violence rises in conflict zones", Rss.Kategorie.KRIEG))
        // Prices and markets stay politics or commodities, as before
        assertEquals(Kat.POLITIK, categoryOf("Oil prices surge 9% after attack on tanker near Hormuz"))
        assertEquals(Kat.POLITIK, categoryOf("US imposes new tariffs on chip imports"))
        assertEquals(Kat.POLITIK, categoryOf("Trump says we don't need a deal with Iran"))
        assertEquals("Krieg", app.tryfolio.i18n.WichtigTexte.categoryOf(true, Kat.KRIEG))
        assertEquals("War", app.tryfolio.i18n.WichtigTexte.categoryOf(false, Kat.KRIEG))
        assertEquals("Krieg", app.tryfolio.i18n.NewsThemenTexte.markOf(true, Thema.KRIEG))
        assertEquals("War", app.tryfolio.i18n.NewsThemenTexte.markOf(false, Thema.KRIEG))
    }

    @Test
    fun searchTermsForEveryTopicOfSituation() {
        for (t in Lagebild.Thema.entries) {
            val s = ThemaNachrichten.situationOf(t)
            if (t == Lagebild.Thema.TECHNIK) { assertEquals(null, s); continue }
            assertTrue(t.name, s != null && s.de.isNotBlank() && s.en.isNotBlank())
            assertNotEquals(t.name, s!!.de, s.en)
            val q = ThemaNachrichten.buildRequest(s.en, ThemaNachrichten.TAGE_THEMA)
            assertTrue(q, q.endsWith(" when:7d"))
            for (z in verboten) assertFalse(t.name + z, s.de.contains(z) || s.en.contains(z))
            // Parentheses and quotes are correct
            for (x in listOf(s.de, s.en)) {
                assertEquals(x, x.count { it == '(' }, x.count { it == ')' })
                assertEquals(x, 0, x.count { it == '"' } % 2)
            }
        }
        assertEquals(5, ThemaNachrichten.LAGE_THEMEN.size)
    }

    @Test
    fun searchTermsForEveryConflict() {
        val k = explanationList().konflikte
        assertTrue(k.size >= 60)
        val abl = HashSet<String>()
        for ((id, t) in k) {
            val de = t.titleOf(true).orEmpty()
            val en = t.titleOf(false).orEmpty()
            assertTrue(id, de.isNotBlank() && en.isNotBlank())
            val qde = ThemaNachrichten.conflictQuery(de, true)
            val qen = ThemaNachrichten.conflictQuery(en, false)
            assertTrue(qde, qde.endsWith(" when:14d") && qde.contains("Krieg OR Angriff"))
            assertTrue(qen, qen.endsWith(" when:14d") && qen.contains("war OR attack"))
            assertTrue(id, ThemaNachrichten.conflictCore(de).length >= 3 && ThemaNachrichten.conflictCore(en).length >= 3)
            // Connecting words stay out, the sides of the conflict are in it
            assertFalse(qde, qde.contains(" gegen ") || qen.contains(" vs"))
            assertTrue(id, abl.add(ThemaNachrichten.widgetPrefs(id)))
            for (z in verboten) assertFalse(id + z, qde.contains(z) || qen.contains(z))
        }
        assertEquals("Russland Ukraine", ThemaNachrichten.conflictCore("Russland gegen Ukraine"))
        assertEquals("Israel Hamas", ThemaNachrichten.conflictCore("Israel vs. Hamas and other groups"))
        assertEquals("DR Congo AFC M23 CRP", ThemaNachrichten.conflictCore("DR Congo vs. AFC/M23 and CRP"))
        // Without a title a general search, with a name from the Wikipedia list a search for the name
        assertTrue(ThemaNachrichten.conflictQuery("", true).startsWith("bewaffneter Konflikt"))
        assertTrue(ThemaNachrichten.conflictQuery("", false).startsWith("armed conflict"))
        assertTrue(ThemaNachrichten.conflictQuery("Kivu conflict", false).startsWith("Kivu conflict (war OR"))
        assertTrue(ThemaNachrichten.widgetPrefs("Government of Israel|Hamas").matches(Regex("n[0-9a-f]{1,8}")))
    }

    @Test
    fun textsCompleteAndClean() {
        val de = Krieg0912Texte.keyOf(true)
        assertEquals(de, Krieg0912Texte.keyOf(false))
        assertTrue(de.containsAll(listOf("nachrichten", "nachrichten.erk", "nachrichten.konflikt.erk", "nachrichten.leer")))
        for (d in listOf(true, false)) for (k in de) {
            val t = Krieg0912Texte.text(d, k, "7")
            assertTrue("$k $d", t.isNotBlank())
            for (z in verboten) assertFalse("$k $d $z", t.contains(z))
            assertFalse(t, t.contains("{0}"))
        }
        assertNotEquals(Krieg0912Texte.text(true, "nachrichten"), Krieg0912Texte.text(false, "nachrichten"))
        assertTrue(Krieg0912Texte.text(true, "nachrichten.erk", "7").contains("7 Tage"))
    }

    @org.junit.Test
    fun broadcastsOnlyByTitle() {
        assertFalse(KriegStichwoerter.isWarHeadline("Sendung vom 9. Dezember 2026", "Krieg in der Ukraine, Haushalt, Wetter"))
        assertFalse(KriegStichwoerter.isWarHeadline("heute journal vom 09.12.2026", "Luftangriffe auf Kiew und weitere Themen"))
        assertTrue(KriegStichwoerter.isWarHeadline("Neue Luftangriffe auf Kiew", ""))
        assertTrue(KriegStichwoerter.isWarHeadline("Lage in Charkiw", "Russland setzt den Beschuss fort"))
    }
}
