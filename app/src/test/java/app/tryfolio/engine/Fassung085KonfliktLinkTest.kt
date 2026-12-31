package app.tryfolio.engine

import app.tryfolio.engine.KonfliktArtikel.Stand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// [0.85] pure offline test (no network!) for the mapping of conflicts to Wikipedia articles: evaluating the API responses
// (fixed JSON examples after the structure of the MediaWiki API, formatversion=2), language choice, mapping of new conflicts, addresses,
// shortening of the introduction and cache.
class Fassung085KonfliktLinkTest {

    // search in the English Wikipedia, pages in a different order than the rank (index)
    private val suche = """
        {"batchcomplete":true,"continue":{"gsroffset":5,"continue":"gsroffset||"},"query":{"pages":[
        {"pageid":448193,"ns":0,"title":"Cabo Delgado Province","index":4,"extract":"Cabo Delgado is the northernmost province of Mozambique.","fullurl":"https://en.wikipedia.org/wiki/Cabo_Delgado_Province","langlinks":[{"lang":"de","title":"Provinz Cabo Delgado"}]},
        {"pageid":3726172,"ns":0,"title":"Palma, Mozambique","index":5,"extract":"Palma is a town on the northeast coast of Mozambique.","fullurl":"https://en.wikipedia.org/wiki/Palma,_Mozambique","langlinks":[{"lang":"de","title":"Palma (Mosambik)"}]},
        {"pageid":56119804,"ns":0,"title":"Insurgency in Cabo Delgado","index":1,"extract":"The insurgency in Cabo Delgado is an ongoing Islamist insurgency in Cabo Delgado Province, Mozambique, by militants who pledged allegiance to the Islamic State.","fullurl":"https://en.wikipedia.org/wiki/Insurgency_in_Cabo_Delgado"}
        ]}}
    """.trimIndent()

    // two German pages: one exists, one is missing (missing, the API still returns an address)
    private val deutsch = """
        {"batchcomplete":true,"query":{"normalized":[{"fromencoded":false,"from":"Krieg_im_Sudan_(seit_2023)","to":"Krieg im Sudan (seit 2023)"}],"pages":[
        {"title":"Gibtesnicht Xyz","missing":true,"fullurl":"https://de.wikipedia.org/wiki/Gibtesnicht_Xyz"},
        {"pageid":1,"ns":0,"title":"Krieg im Sudan (seit 2023)","extract":"Seit Mitte April 2023 kämpfen im Sudan rivalisierende Fraktionen des Militärs.\nDie Kämpfe begannen in Khartum.","fullurl":"https://de.wikipedia.org/wiki/Krieg_im_Sudan_(seit_2023)"}
        ]}}
    """.trimIndent()

    private val fehlend = """{"batchcomplete":true,"query":{"pages":[{"title":"Insurgency in Cabo Delgado","missing":true,"fullurl":"https://de.wikipedia.org/wiki/Insurgency_in_Cabo_Delgado"}]}}"""

    private val mehrdeutig = """
        {"query":{"pages":[{"pageid":5,"ns":0,"title":"Kongokrieg","extract":"Kongokrieg steht für mehrere Kriege.","fullurl":"https://de.wikipedia.org/wiki/Kongokrieg","pageprops":{"disambiguation":""}}]}}
    """.trimIndent()

    private val umgeleitet = """
        {"query":{"redirects":[{"from":"Ukraine war","to":"Russo-Ukrainian war"}],"pages":[{"pageid":9,"ns":0,"title":"Russo-Ukrainian war","extract":"The Russo-Ukrainian war began in February 2014.","fullurl":"https://en.wikipedia.org/wiki/Russo-Ukrainian_war","langlinks":[{"lang":"de","title":"Russisch-Ukrainischer Krieg"}]}]}}
    """.trimIndent()

    // ------------------------------------------------------------ evaluating the responses

    @Test
    fun search_hits_sorted_by_rank_with_german_language_link() {
        val seiten = requireNotNull(KonfliktArtikel.parsePages(suche))
        assertEquals(listOf("Insurgency in Cabo Delgado", "Cabo Delgado Province", "Palma, Mozambique"), seiten.map { it.titel })
        assertNull(seiten[0].deTitel)
        assertEquals("Provinz Cabo Delgado", seiten[1].deTitel)
        assertEquals("Palma (Mosambik)", seiten[2].deTitel)
        assertTrue(seiten.all { it.vorhanden && !it.mehrdeutig })
    }

    @Test
    fun missing_page_detected_and_existing_yields_intro() {
        val seiten = requireNotNull(KonfliktArtikel.parsePages(deutsch))
        val fehlt = seiten.first { it.titel == "Gibtesnicht Xyz" }
        assertFalse(fehlt.vorhanden)
        val da = seiten.first { it.titel.startsWith("Krieg im Sudan") }
        assertTrue(da.vorhanden)
        assertTrue(da.auszug.contains("\n"))
        val artikel = KonfliktArtikel.articleFrom("de", da)
        assertEquals("https://de.wikipedia.org/wiki/Krieg_im_Sudan_(seit_2023)", artikel.url)
        assertEquals(da.auszug.replace("\n", "\n\n"), artikel.auszug)
    }

    @Test
    fun invalid_responses_are_unknown_never_missing() {
        assertNull(KonfliktArtikel.parsePages(""))
        assertNull(KonfliktArtikel.parsePages("<html>Fehler</html>"))
        assertNull(KonfliktArtikel.parsePages("""{"error":{"code":"ratelimited","info":"zu viele Abrufe"}}"""))
        assertEquals(Stand.UNBEKANNT, KonfliktArtikel.qualityCheck("de", null).stand)
        assertEquals(Stand.UNBEKANNT, KonfliktArtikel.qualityCheck("de", emptyList()).stand)
        assertEquals(Stand.UNBEKANNT, KonfliktArtikel.qualityCheck("de", KonfliktArtikel.parsePages("""{"query":{"pages":[]}}""")).stand)
    }

    @Test
    fun check_distinguishes_present_and_missing() {
        val fehlt = KonfliktArtikel.qualityCheck("de", KonfliktArtikel.parsePages(fehlend))
        assertEquals(Stand.FEHLT, fehlt.stand)
        assertNull(fehlt.artikel)
        val da = KonfliktArtikel.qualityCheck("en", KonfliktArtikel.parsePages(umgeleitet))
        assertEquals(Stand.DA, da.stand)
        // title after the redirect, not the requested one
        assertEquals("Russo-Ukrainian war", da.artikel?.titel)
        assertEquals("https://en.wikipedia.org/wiki/Russo-Ukrainian_war", da.artikel?.url)
    }

    @Test
    fun disambiguation_yields_no_text() {
        val s = requireNotNull(KonfliktArtikel.parsePages(mehrdeutig)).single()
        assertTrue(s.mehrdeutig)
        assertEquals("", KonfliktArtikel.articleFrom("de", s).auszug)
        // and never counts as a hit for a new conflict
        assertNull(KonfliktArtikel.bestPageMatch("Government of DR Congo (Zaire)|M23", listOf(s)))
    }

    @Test
    fun url_without_fullurl_is_built_from_title() {
        val s = KonfliktArtikel.Seite("Krieg im Sudan (seit 2023)", true, "Text", "", null, false, 1)
        assertEquals("https://de.wikipedia.org/wiki/Krieg_im_Sudan_%28seit_2023%29", KonfliktArtikel.articleFrom("de", s).url)
        // foreign address in fullurl is not taken over
        val f = KonfliktArtikel.Seite("Titel", true, "", "https://example.org/wiki/Titel", null, false, 1)
        assertEquals("https://en.wikipedia.org/wiki/Titel", KonfliktArtikel.articleFrom("en", f).url)
    }

    // ------------------------------------------------------------ Language choice

    private fun da(sprache: String) = KonfliktArtikel.Pruefung(Stand.DA, KonfliktArtikel.Artikel(sprache, "T-$sprache", "https://$sprache.wikipedia.org/wiki/T", "Text $sprache"))
    private val fehlt = KonfliktArtikel.Pruefung(Stand.FEHLT)
    private val unbekannt = KonfliktArtikel.Pruefung(Stand.UNBEKANNT)

    @Test
    fun german_first_english_only_without_german_article() {
        assertEquals("de", KonfliktArtikel.chooseValue(true, da("de"), da("en")).artikel?.sprache)
        assertEquals("en", KonfliktArtikel.chooseValue(true, fehlt, da("en")).artikel?.sprache)
        assertTrue(KonfliktArtikel.chooseValue(true, fehlt, da("en")).endgueltig)
        // not queried (null) is not needed if the German one is there
        assertEquals("de", KonfliktArtikel.chooseValue(true, da("de"), null).artikel?.sprache)
    }

    @Test
    fun english_system_language_gives_english_german_as_fallback() {
        assertEquals("en", KonfliktArtikel.chooseValue(false, da("de"), da("en")).artikel?.sprache)
        assertEquals("en", KonfliktArtikel.chooseValue(false, null, da("en")).artikel?.sprache)
        assertEquals("de", KonfliktArtikel.chooseValue(false, da("de"), fehlt).artikel?.sprache)
    }

    @Test
    fun no_response_no_fallback_and_save_nothing() {
        // German fetch without response: do not fall back to English as if "fehlt" (missing) were confirmed
        val w = KonfliktArtikel.chooseValue(true, unbekannt, da("en"))
        assertFalse(w.endgueltig)
        val ohne = KonfliktArtikel.chooseValue(true, unbekannt, null)
        assertNull(ohne.artikel)
        assertFalse(ohne.endgueltig)
        // German confirmed missing, English without response
        val halb = KonfliktArtikel.chooseValue(true, fehlt, unbekannt)
        assertNull(halb.artikel)
        assertFalse(halb.endgueltig)
    }

    @Test
    fun both_missing_is_a_final_nothing() {
        val w = KonfliktArtikel.chooseValue(true, fehlt, fehlt)
        assertNull(w.artikel)
        assertTrue(w.endgueltig)
    }

    // ------------------------------------------------------------ addresses and titles

    @Test
    fun titles_from_curated_slugs_are_decoded() {
        assertEquals("Bürgerkrieg in Myanmar seit 2021", KonfliktArtikel.titleFromSlug("B%C3%BCrgerkrieg_in_Myanmar_seit_2021"))
        assertEquals("CPP–NPA–NDF rebellion", KonfliktArtikel.titleFromSlug("CPP%E2%80%93NPA%E2%80%93NDF_rebellion"))
        assertEquals("Jama'at Nusrat al-Islam wal-Muslimin", KonfliktArtikel.titleFromSlug("Jama'at_Nusrat_al-Islam_wal-Muslimin"))
        assertEquals("Kashmir conflict", KonfliktArtikel.titleFromSlug("Kashmir_conflict"))
    }

    @Test
    fun all_curated_titles_are_decoded_and_en_exists() {
        val ucdp = loadUcdpSnapshot()
        val schluessel = ucdp.nachLand.values.flatten().map { it.seiteA + "|" + it.seiteB }.distinct().filter { KonfliktWiki.hasCuratedLink(it) }
        assertTrue("kuratierte Konflikte erwartet", schluessel.size >= 50)
        for (k in schluessel) {
            val en = KonfliktWiki.curatedEn(k)
            assertNotNull("en-Titel fehlt: $k", en)
            assertFalse("en-Titel nicht entkodiert: $en", en!!.contains('%') || en.contains('_'))
            val de = KonfliktWiki.curatedDe(k)
            if (de != null) assertFalse("de-Titel nicht entkodiert: $de", de.contains('%') || de.contains('_'))
        }
        // without German article it is null, never a guessed title
        assertNull(KonfliktWiki.curatedDe("Government of Nigeria|IPOB"))
        assertEquals("Insurgency in Southeastern Nigeria", KonfliktWiki.curatedEn("Government of Nigeria|IPOB"))
        assertNull(KonfliktWiki.curatedEn("Government of Fantasialand|Rebellen"))
    }

    @Test
    fun api_urls_encode_the_title_once() {
        val u = KonfliktArtikel.articleTitleUrl("de", "Bürgerkrieg in Myanmar seit 2021")
        assertTrue(u.startsWith("https://de.wikipedia.org/w/api.php?action=query&format=json&formatversion=2"))
        assertTrue(u.contains("redirects=1"))
        assertTrue(u.contains("prop=extracts|info|pageprops|langlinks"))
        assertTrue(u.endsWith("&titles=B%C3%BCrgerkrieg+in+Myanmar+seit+2021"))
        val s = KonfliktArtikel.urlForSearch("Mozambique Islamic State conflict")
        assertTrue(s.startsWith("https://en.wikipedia.org/w/api.php?"))
        assertTrue(s.contains("generator=search"))
        assertTrue(s.contains("gsrsearch=Mozambique+Islamic+State+conflict"))
        assertTrue(s.contains("gsrlimit=5"))
        // no e-mail, no name, no path in the address
        assertFalse(u.contains("@") || s.contains("@"))
    }

    @Test
    fun title_from_url_of_the_list() {
        assertEquals("Insurgency in Cabo Delgado", KonfliktArtikel.titleFromUrl("https://en.wikipedia.org/wiki/Insurgency_in_Cabo_Delgado"))
        assertEquals("Bürgerkrieg in Myanmar", KonfliktArtikel.titleFromUrl("https://de.wikipedia.org/wiki/B%C3%BCrgerkrieg_in_Myanmar#Verlauf"))
        assertNull(KonfliktArtikel.titleFromUrl("https://en.wikipedia.org/wiki/Category:Wars"))
        assertNull(KonfliktArtikel.titleFromUrl("https://example.org/"))
    }

    // ------------------------------------------------------------ Assigning new conflicts

    @Test
    fun state_versus_group_takes_article_with_country_in_intro() {
        val seiten = requireNotNull(KonfliktArtikel.parsePages(suche))
        // title without country, introduction names Mozambique and the Islamic State: fits
        val b = KonfliktArtikel.bestPageMatch("Government of Mozambique|IS", seiten)
        assertEquals("Insurgency in Cabo Delgado", b?.titel)
        // province and town are not conflicts
        assertNull(KonfliktArtikel.bestPageMatch("Government of Mozambique|IS", seiten.filter { it.titel != "Insurgency in Cabo Delgado" }))
    }

    @Test
    fun group_must_be_named_else_no_link() {
        val seiten = requireNotNull(KonfliktArtikel.parsePages(suche))
        // the introduction names no Naparama: nothing confirmed, the fixed search link stays
        assertNull(KonfliktArtikel.bestPageMatch("Government of Mozambique|Naparama", seiten))
        // abbreviations of two letters without a known name prove nothing
        assertNull(KonfliktArtikel.bestPageMatch("Government of Mozambique|XY", seiten))
    }

    @Test
    fun two_states_must_both_be_in_the_title() {
        val z = KonfliktArtikel.decomposeKey("Government of Cambodia (Kampuchea)|Government of Thailand")
        assertNotNull(KonfliktArtikel.scoreArticleMatch(z, "Cambodian–Thai border dispute"))
        assertNull(KonfliktArtikel.scoreArticleMatch(z, "Cambodian civil conflict"))
        // the state in the introduction is not enough with two states
        assertNull(KonfliktArtikel.scoreArticleMatch(z, "Border dispute", "Cambodia and Thailand dispute a border."))
    }

    @Test
    fun titles_without_conflict_word_and_lists_do_not_count() {
        val z = KonfliktArtikel.decomposeKey("Government of Haiti|Viv Ansanm")
        assertNull(KonfliktArtikel.scoreArticleMatch(z, "Haiti", "Viv Ansanm is a coalition of gangs in Haiti."))
        assertNull(KonfliktArtikel.scoreArticleMatch(z, "List of conflicts in Haiti", "Viv Ansanm"))
        assertNull(KonfliktArtikel.scoreArticleMatch(z, "Timeline of the Haitian conflict", "Viv Ansanm"))
        assertNotNull(KonfliktArtikel.scoreArticleMatch(z, "Haitian conflict", "Viv Ansanm fights the government of Haiti."))
    }

    @Test
    fun single_events_of_a_year_are_not_the_conflict_article() {
        val z = KonfliktArtikel.decomposeKey("Government of Mali|FLA")
        val text = "Mali conflict with the FLA."
        assertNull(KonfliktArtikel.scoreArticleMatch(z, "2026 Mali offensives", text))
        assertNull(KonfliktArtikel.scoreArticleMatch(z, "Battle of Anefis (2026) conflict", text))
        assertNotNull(KonfliktArtikel.scoreArticleMatch(z, "Mali War", text))
    }

    @Test
    fun rank_breaks_the_tie() {
        val a = KonfliktArtikel.Seite("Mali War", true, "Mali war with JNIM and the Islamic State.", "", null, false, 2)
        val b = KonfliktArtikel.Seite("Mali conflict", true, "Mali conflict with JNIM and the Islamic State.", "", null, false, 1)
        assertEquals("Mali conflict", KonfliktArtikel.bestPageMatch("Government of Mali|JNIM", listOf(a, b))?.titel)
    }

    @Test
    fun at_most_two_search_terms_without_names_or_paths() {
        assertEquals(listOf("Nigeria IPOB conflict", "Nigeria conflict"), KonfliktArtikel.searchTerms("Government of Nigeria|IPOB"))
        assertEquals(listOf("Pakistan HGB IMP conflict", "Pakistan conflict"), KonfliktArtikel.searchTerms("Government of Pakistan|HGB, IMP, TTP"))
        assertEquals(listOf("Mozambique Islamic State conflict", "Mozambique conflict"), KonfliktArtikel.searchTerms("Government of Mozambique|IS"))
        assertEquals(listOf("Cambodia Thailand conflict"), KonfliktArtikel.searchTerms("Government of Cambodia (Kampuchea)|Government of Thailand"))
        assertEquals(listOf("United Kingdom Yemen conflict"), KonfliktArtikel.searchTerms("Government of United Kingdom, Government of United States of America|Government of Yemen (North Yemen)"))
    }

    @Test
    fun hits_from_list_of_ongoing_conflicts() {
        val liste = listOf(
            KonfliktWiki.Eintrag("Insurgency in Cabo Delgado", url = "https://en.wikipedia.org/wiki/Insurgency_in_Cabo_Delgado", sprache = "en"),
            KonfliktWiki.Eintrag("Haitian conflict", url = "https://en.wikipedia.org/wiki/Haitian_conflict", sprache = "en"),
        )
        // the group is not in the list title: no hit without introduction
        assertNull(KonfliktArtikel.bestConflictEntry("Government of Mozambique|IS", liste))
        assertNull(KonfliktArtikel.bestConflictEntry("Government of Haiti|Viv Ansanm", liste))
        // state against state is in the title
        val staaten = listOf(KonfliktWiki.Eintrag("Cambodian–Thai border dispute", url = "https://en.wikipedia.org/wiki/Cambodian%E2%80%93Thai_border_dispute", sprache = "en"))
        assertEquals("Cambodian–Thai border dispute", KonfliktArtikel.bestConflictEntry("Government of Cambodia (Kampuchea)|Government of Thailand", staaten)?.name)
    }

    // ------------------------------------------------------------ shortening the introduction

    @Test
    fun short_intro_stays_as_delivered() {
        assertEquals("Ein Satz.", KonfliktArtikel.shortenIntro("Ein Satz."))
        assertEquals("Erster Absatz.\n\nZweiter Absatz.", KonfliktArtikel.shortenIntro("Erster Absatz.\r\n\nZweiter Absatz.\n"))
        assertEquals("", KonfliktArtikel.shortenIntro("  \n "))
    }

    @Test
    fun long_intro_ends_at_paragraph_or_sentence() {
        val satz = "Das ist ein Satz mit genug Worten, damit der Absatz lang wird. "
        val absatz1 = satz.repeat(8).trim()
        val absatz2 = satz.repeat(8).trim()
        val zwei = KonfliktArtikel.shortenIntro(absatz1 + "\n" + absatz2)
        // the second paragraph no longer fits: only the first stays, unchanged
        assertEquals(absatz1, zwei)
        val lang = satz.repeat(30).trim()
        val gekuerzt = KonfliktArtikel.shortenIntro(lang)
        assertTrue(gekuerzt.length <= KonfliktArtikel.MAX_ZEICHEN)
        assertTrue(gekuerzt.endsWith("."))
        assertTrue(lang.startsWith(gekuerzt))
        assertFalse(gekuerzt.contains("…"))
    }

    @Test
    fun truncation_does_not_split_after_single_capital() {
        // a sentence end after "Gen." counts, after the single letter "J." it does not
        val k = KonfliktArtikel.shortenIntro("x".repeat(250) + " Gen. J. " + "z".repeat(900))
        assertTrue(k.endsWith("Gen."))
        assertFalse(k.endsWith("J."))
    }

    // ------------------------------------------------------------ Cache

    @Test
    fun cache_keeps_24_hours_even_without_article() {
        val key = "Government of Testland|Testgruppe-" + System.nanoTime()
        val t0 = 1_700_000_000_000L
        assertNull(KonfliktArtikel.remembered(key, true, t0))
        val artikel = KonfliktArtikel.Artikel("de", "Titel", "https://de.wikipedia.org/wiki/Titel", "Text")
        KonfliktArtikel.rememberIt(key, true, artikel, t0)
        KonfliktArtikel.rememberIt(key, false, null, t0)
        assertEquals("Titel", KonfliktArtikel.remembered(key, true, t0 + 1_000L)?.artikel?.titel)
        // a confirmed nothing is a result, not an absence in the cache
        val leer = KonfliktArtikel.remembered(key, false, t0 + 1_000L)
        assertNotNull(leer)
        assertNull(leer?.artikel)
        // both expire after 24 hours
        assertNull(KonfliktArtikel.remembered(key, true, t0 + KonfliktArtikel.GUELTIG_MS))
        assertNull(KonfliktArtikel.remembered(key, false, t0 + KonfliktArtikel.GUELTIG_MS + 1))
        // time before saving (clock set back) does not count
        assertNull(KonfliktArtikel.remembered(key, true, t0 - 1))
    }

    @Test
    fun cache_is_persisted_and_reloaded() {
        val key = "Government of Testland|Sicherung-" + System.nanoTime()
        val jetzt = System.currentTimeMillis()
        KonfliktArtikel.rememberIt(key, true, KonfliktArtikel.Artikel("en", "T", "https://en.wikipedia.org/wiki/T", "A"), jetzt)
        assertEquals("https://en.wikipedia.org/wiki/T", KonfliktArtikel.cachedArticleUrl(key, true))
        val daten = KonfliktArtikel.cacheSnapshot(jetzt)
        assertTrue(daten.containsKey("de|$key"))
        // old entries do not go into the backup
        assertTrue(KonfliktArtikel.cacheSnapshot(jetzt + KonfliktArtikel.GUELTIG_MS + 1).none { it.key == "de|$key" })
    }

    // ------------------------------------------------------------ Helpers

    private fun loadUcdpSnapshot(): Konflikte.Stand {
        val kandidaten = listOf(
            File("src/main/assets/globus/konflikte.json"),
            File("app/src/main/assets/globus/konflikte.json"),
            File("../app/src/main/assets/globus/konflikte.json"),
        )
        val datei = kandidaten.firstOrNull { it.isFile }
            ?: error("assets/globus/konflikte.json nicht gefunden (cwd=${File(".").absolutePath})")
        return requireNotNull(Konflikte.readFrom(datei.readText(Charsets.UTF_8)))
    }
}
