package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.88] Offline test (no network) for rows of the German list of ongoing conflicts without a German article: detecting the address
// built from the name, search term, choice of the English match. The responses are shortened real responses of the MediaWiki API
// (generator=search in English Wikipedia, fetched on 07.12.2026). The German list lacks "Ituri-Konflikt" and
// "Aufstand in Cabo Delgado" (red links).
class Fassung088KonfliktListeTest {

    private val ituri = """{"batchcomplete":true,"query":{"pages":[{"pageid":1545860,"ns":0,"title":"Ituri Province","index":2,"extract":"Ituri Province (French: Province de l'Ituri) is one of the 26 provinces of the Democratic Republic of the Congo.","fullurl":"https://en.wikipedia.org/wiki/Ituri_Province","langlinks":[{"lang":"de","title":"Ituri (Provinz)"}]},{"pageid":1585788,"ns":0,"title":"Ituri conflict","index":1,"extract":"The Ituri conflict (French: Guerre d'Ituri) is an ongoing low intensity asymmetrical conflict between the agricultural Lendu and the pastoral Hema.","fullurl":"https://en.wikipedia.org/wiki/Ituri_conflict"},{"pageid":74528488,"ns":0,"title":"Internally displaced persons in the Democratic Republic of the Congo","index":3,"extract":"The Democratic Republic of the Congo has one of the largest populations of internally displaced persons.","fullurl":"https://en.wikipedia.org/wiki/Internally_displaced_persons_in_the_Democratic_Republic_of_the_Congo"},{"pageid":83512991,"ns":0,"title":"Ituri war (2017–present)","index":5,"extract":"Since December 2017, renewed war broke out between Lendu militias and Hema militias over land disputes in Ituri.","fullurl":"https://en.wikipedia.org/wiki/Ituri_war_(2017%E2%80%93present)"}]}}"""

    private val cabo = """{"batchcomplete":true,"query":{"pages":[{"pageid":1836107,"ns":0,"title":"Mueda District","index":3,"extract":"Mueda is a district of the province of Cabo Delgado, in Moçambique.","fullurl":"https://en.wikipedia.org/wiki/Mueda_District"},{"pageid":56119804,"ns":0,"title":"Insurgency in Cabo Delgado","index":1,"extract":"The insurgency in Cabo Delgado is an ongoing Islamist insurgency in Cabo Delgado Province, Mozambique.","fullurl":"https://en.wikipedia.org/wiki/Insurgency_in_Cabo_Delgado"},{"pageid":68710327,"ns":0,"title":"2021 Cabo Delgado offensives","index":2,"extract":"From July to November 2021, the Mozambique Defence Armed Forces and Rwanda Defence Force.","fullurl":"https://en.wikipedia.org/wiki/2021_Cabo_Delgado_offensives"},{"pageid":76391043,"ns":0,"title":"Battle of Mocímboa da Praia","index":5,"extract":"On June 27, 2020, jihadists raided the city of Mocímboa da Praia.","fullurl":"https://en.wikipedia.org/wiki/Battle_of_Moc%C3%ADmboa_da_Praia"}]}}"""

    private val begriffsklaerung = """{"query":{"pages":[{"pageid":5,"ns":0,"title":"Kivu conflict","index":1,"extract":"Kivu conflict may refer to:","fullurl":"https://en.wikipedia.org/wiki/Kivu_conflict","pageprops":{"disambiguation":""}}]}}"""

    private fun entryFor(name: String, url: String, sprache: String = "de") = KonfliktWiki.Eintrag(name = name, url = url, sprache = sprache)

    // ------------------------------------------------------------ Detection

    @Test
    fun built_url_counts_as_no_article_real_link_does_not() {
        val rot = entryFor("Ituri-Konflikt", KonfliktWiki.constructedWikiUrl("Ituri-Konflikt", "de"))
        assertTrue(KonfliktWiki.hasNoArticleLink(rot))
        assertTrue(KonfliktWiki.hasNoArticleLink(entryFor("Aufstand in Cabo Delgado", "")))
        // real link of the list (title differs from the name) stays
        assertFalse(KonfliktWiki.hasNoArticleLink(entryFor("Kaschmir", "https://de.wikipedia.org/wiki/Kaschmir-Konflikt")))
        // never English rows
        assertFalse(KonfliktWiki.hasNoArticleLink(entryFor("Ituri conflict", KonfliktWiki.constructedWikiUrl("Ituri conflict", "en"), "en")))
    }

    @Test
    fun built_url_encodes_umlauts_and_spaces() {
        assertEquals("https://de.wikipedia.org/wiki/Aufstand_in_Cabo_Delgado", KonfliktWiki.constructedWikiUrl("Aufstand in Cabo Delgado", "de"))
        assertEquals("https://de.wikipedia.org/wiki/B%C3%BCrgerkrieg_in_%C3%84thiopien", KonfliktWiki.constructedWikiUrl("Bürgerkrieg in Äthiopien", "de"))
    }

    // ------------------------------------------------------------ search term

    @Test
    fun search_term_takes_only_distinctive_words_and_conflict() {
        assertEquals("Ituri conflict", KonfliktArtikel.listSearchTerm("Ituri-Konflikt"))
        assertEquals("Cabo Delgado conflict", KonfliktArtikel.listSearchTerm("Aufstand in Cabo Delgado"))
        assertEquals("Fano conflict", KonfliktArtikel.listSearchTerm("Fano (Miliz)"))
        assertEquals(setOf("ituri"), KonfliktArtikel.coreListWords("Ituri-Konflikt"))
        assertEquals(setOf("cabo", "delgado"), KonfliktArtikel.coreListWords("Aufstand in Cabo Delgado"))
    }

    @Test
    fun name_of_only_generic_conflict_words_has_no_core() {
        assertTrue(KonfliktArtikel.coreListWords("Bürgerkrieg").isEmpty())
        assertTrue(KonfliktArtikel.coreListWords("Krieg und Konflikt").isEmpty())
        assertNull(KonfliktArtikel.bestListMatch("Konflikt", KonfliktArtikel.parsePages(ituri)!!))
    }

    @Test
    fun search_term_without_names_or_paths() {
        val s = KonfliktArtikel.listSearchTerm("Aufstand in Cabo Delgado") + KonfliktWiki.englishSearchUrl("Aufstand in Cabo Delgado")
        assertFalse(s.contains("@"))
        assertFalse(s.contains("\\"))
        assertEquals("https://en.wikipedia.org/w/index.php?search=Cabo+Delgado+conflict", KonfliktWiki.englishSearchUrl("Aufstand in Cabo Delgado"))
    }

    // ------------------------------------------------------------ matches

    @Test
    fun ituri_finds_english_conflict_article_not_the_province() {
        val t = KonfliktArtikel.bestListMatch("Ituri-Konflikt", KonfliktArtikel.parsePages(ituri)!!)
        assertNotNull(t)
        assertEquals("Ituri conflict", t!!.titel)
        val a = KonfliktArtikel.articleFrom("en", t)
        assertEquals("https://en.wikipedia.org/wiki/Ituri_conflict", a.url)
        assertEquals("en", a.sprache)
        assertTrue(a.auszug.startsWith("The Ituri conflict"))
    }

    @Test
    fun cabo_delgado_finds_insurgency_not_offensive_or_district() {
        val t = KonfliktArtikel.bestListMatch("Aufstand in Cabo Delgado", KonfliktArtikel.parsePages(cabo)!!)
        assertEquals("Insurgency in Cabo Delgado", t?.titel)
    }

    @Test
    fun no_hit_when_a_distinctive_word_is_missing_in_title() {
        // "Konflikt im Ostkongo": core "ostkongo" is in no title, never a wrong article
        assertNull(KonfliktArtikel.bestListMatch("Konflikt im Ostkongo", KonfliktArtikel.parsePages(ituri)!!))
        // only the offensive present: a year at the start does not count
        val nurOffensive = KonfliktArtikel.parsePages(cabo)!!.filter { it.titel.startsWith("2021") }
        assertNull(KonfliktArtikel.bestListMatch("Aufstand in Cabo Delgado", nurOffensive))
    }

    @Test
    fun disambiguation_and_missing_pages_do_not_count() {
        assertNull(KonfliktArtikel.bestListMatch("Kivu-Konflikt", KonfliktArtikel.parsePages(begriffsklaerung)!!))
        assertNull(KonfliktArtikel.bestListMatch("Ituri-Konflikt", emptyList()))
    }
}
