package app.tryfolio.market

import app.tryfolio.market.WikiRueckfall.Stand
import app.tryfolio.market.WikiRueckfall.Versuch
import app.tryfolio.market.WikiRueckfall.Wahl
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.88] Offline test (no network) for the language fallback at Wikipedia: order, sitelinks, choice with faked responses
// (German missing, German present, both missing, no response), encoding of the titles, status of the summary.
class Fassung088WikiRueckfallTest {

    // Faked fetch: one attempt per language; counts which languages were really asked
    private class Quelle(val antworten: Map<String, Versuch<String>>) {
        val gefragt = ArrayList<String>()
        suspend fun getOrFetch(l: String): Versuch<String> { gefragt += l; return antworten[l] ?: Versuch.unbekannt }
    }

    private fun choiceOf(deutsch: Boolean, q: Quelle, gegen: Boolean = false): Wahl<String> =
        runBlocking { WikiRueckfall.chooseValue(WikiRueckfall.seriesOf(deutsch, gegen)) { q.getOrFetch(it) } }

    // ------------------------------------------------------------ Order

    @Test
    fun order_german_then_english_english_only_english() {
        assertEquals(listOf("de", "en"), WikiRueckfall.seriesOf(true))
        assertEquals(listOf("en"), WikiRueckfall.seriesOf(false))
        assertEquals(listOf("en", "de"), WikiRueckfall.seriesOf(false, gegenrichtung = true))
        assertEquals(listOf("de", "en"), WikiRueckfall.seriesOf(true, gegenrichtung = true))
    }

    // ------------------------------------------------------------ Choice

    @Test
    fun german_article_present_then_no_english_fetch() {
        val q = Quelle(mapOf("de" to Versuch.da("Text de"), "en" to Versuch.da("Text en")))
        val w = choiceOf(true, q) as Wahl.Gefunden
        assertEquals("de", w.sprache)
        assertEquals("Text de", w.wert)
        assertFalse(w.rueckfall)
        assertEquals(listOf("de"), q.gefragt)
    }

    @Test
    fun german_article_missing_then_english() {
        val q = Quelle(mapOf("de" to Versuch.fehlt, "en" to Versuch.da("Text en")))
        val w = choiceOf(true, q) as Wahl.Gefunden
        assertEquals("en", w.sprache)
        assertEquals("Text en", w.wert)
        assertTrue(w.rueckfall)
        assertEquals(listOf("de", "en"), q.gefragt)
    }

    @Test
    fun both_missing_is_a_confirmed_nothing() {
        val q = Quelle(mapOf("de" to Versuch.fehlt, "en" to Versuch.fehlt))
        assertTrue(choiceOf(true, q) is Wahl.Nichts)
        assertEquals(listOf("de", "en"), q.gefragt)
    }

    @Test
    fun no_german_response_no_second_fetch_and_nothing_confirmed() {
        // 403, 429, no network, server error: do not switch to English, do not repeat
        val q = Quelle(mapOf("de" to Versuch.unbekannt, "en" to Versuch.da("Text en")))
        assertTrue(choiceOf(true, q) is Wahl.Unbekannt)
        assertEquals(listOf("de"), q.gefragt)
    }

    @Test
    fun no_english_response_after_missing_german_is_unknown_not_nothing() {
        val q = Quelle(mapOf("de" to Versuch.fehlt, "en" to Versuch.unbekannt))
        assertTrue(choiceOf(true, q) is Wahl.Unbekannt)
        assertEquals(listOf("de", "en"), q.gefragt)
    }

    @Test
    fun english_app_asks_only_english() {
        val q = Quelle(mapOf("en" to Versuch.fehlt, "de" to Versuch.da("Text de")))
        assertTrue(choiceOf(false, q) is Wahl.Nichts)
        assertEquals(listOf("en"), q.gefragt)
    }

    @Test
    fun english_app_with_reverse_direction_falls_back_to_german() {
        val q = Quelle(mapOf("en" to Versuch.fehlt, "de" to Versuch.da("Text de")))
        val w = choiceOf(false, q, gegen = true) as Wahl.Gefunden
        assertEquals("de", w.sprache)
        assertTrue(w.rueckfall)
    }

    @Test
    fun english_app_with_english_article_has_no_fallback() {
        val q = Quelle(mapOf("en" to Versuch.da("Text en")))
        val w = choiceOf(false, q) as Wahl.Gefunden
        assertEquals("en", w.sprache)
        assertFalse(w.rueckfall)
    }

    // ------------------------------------------------------------ Sitelinks

    @Test
    fun sitelinks_dewiki_missing_then_enwiki() {
        val seiten = mapOf("enwiki" to "Ituri conflict", "frwiki" to "Conflit de l'Ituri")
        assertEquals("en" to "Ituri conflict", WikiRueckfall.pickFromSitelinks(seiten, WikiRueckfall.seriesOf(true)))
        assertNull(WikiRueckfall.sitelink(seiten, "de"))
    }

    @Test
    fun sitelinks_dewiki_present_takes_precedence() {
        val seiten = mapOf("dewiki" to "Kaschmir-Konflikt", "enwiki" to "Kashmir conflict")
        assertEquals("de" to "Kaschmir-Konflikt", WikiRueckfall.pickFromSitelinks(seiten, WikiRueckfall.seriesOf(true)))
        assertEquals("en" to "Kashmir conflict", WikiRueckfall.pickFromSitelinks(seiten, WikiRueckfall.seriesOf(false)))
    }

    @Test
    fun sitelinks_empty_or_without_matching_language_is_null() {
        assertNull(WikiRueckfall.pickFromSitelinks(emptyMap(), WikiRueckfall.seriesOf(true)))
        assertNull(WikiRueckfall.pickFromSitelinks(mapOf("dewiki" to "  ", "enwiki" to ""), WikiRueckfall.seriesOf(true)))
        // English app without enwiki: no German title
        assertNull(WikiRueckfall.pickFromSitelinks(mapOf("dewiki" to "Nur deutsch"), WikiRueckfall.seriesOf(false)))
    }

    // ------------------------------------------------------------ Addresses and encoding

    @Test
    fun titles_with_spaces_and_umlauts_are_encoded_once() {
        assertEquals("https://de.wikipedia.org/wiki/B%C3%BCrgerkrieg_im_S%C3%BCdsudan", WikiRueckfall.countryArticleUrl("de", "Bürgerkrieg im Südsudan"))
        assertEquals("https://en.wikipedia.org/wiki/Moc%C3%ADmboa_da_Praia", WikiRueckfall.countryArticleUrl("en", "Mocímboa da Praia"))
        // already with underscores and with surrounding spaces
        assertEquals("Ituri-Konflikt", WikiRueckfall.urlEncoded("  Ituri-Konflikt "))
        assertEquals("Krieg_im_Sudan_%28seit_2023%29", WikiRueckfall.urlEncoded("Krieg im Sudan (seit 2023)"))
    }

    @Test
    fun special_characters_in_title_stay_unambiguous_in_path() {
        assertEquals("AT%26T", WikiRueckfall.urlEncoded("AT&T"))
        assertEquals("AC%2FDC", WikiRueckfall.urlEncoded("AC/DC"))
        assertEquals("C%2B%2B", WikiRueckfall.urlEncoded("C++"))
        assertEquals("Jama%27at_Nusrat", WikiRueckfall.urlEncoded("Jama'at Nusrat"))
        assertEquals("Dscham%C4%81%CA%BFat_Nusrat", WikiRueckfall.urlEncoded("Dschamāʿat Nusrat"))
        assertEquals("100%25_Wasser", WikiRueckfall.urlEncoded("100% Wasser"))
        assertFalse(WikiRueckfall.urlEncoded("a b+c").contains("+"))
        assertFalse(WikiRueckfall.urlEncoded("a b+c").contains(" "))
    }

    @Test
    fun summary_url_points_to_chosen_language() {
        assertEquals("https://en.wikipedia.org/api/rest_v1/page/summary/Ituri_conflict", WikiRueckfall.summaryUrl("en", "Ituri conflict"))
        assertEquals("https://de.wikipedia.org/api/rest_v1/page/summary/Fano_%28Miliz%29", WikiRueckfall.summaryUrl("de", "Fano (Miliz)"))
    }

    @Test
    fun urls_contain_no_personal_data() {
        val a = WikiRueckfall.countryArticleUrl("en", "Test Titel") + WikiRueckfall.summaryUrl("de", "Test Titel")
        assertFalse(a.contains("@"))
        assertFalse(a.contains("C:\\"))
        assertFalse(a.contains("/Users/"))
    }

    // ------------------------------------------------------------ Status of the summary

    @Test
    fun status_404_is_missing_anything_else_without_text_is_unknown() {
        assertEquals(Stand.DA, WikiRueckfall.stateFromStatus(200, true))
        assertEquals(Stand.UNBEKANNT, WikiRueckfall.stateFromStatus(200, false))
        assertEquals(Stand.FEHLT, WikiRueckfall.stateFromStatus(404, false))
        assertEquals(Stand.FEHLT, WikiRueckfall.stateFromStatus(404, true))
        assertEquals(Stand.FEHLT, WikiRueckfall.stateFromStatus(410, false))
        for (c in listOf(0, 301, 400, 403, 429, 500, 502, 503)) assertEquals("Status $c", Stand.UNBEKANNT, WikiRueckfall.stateFromStatus(c, true))
    }

    @Test
    fun summary_reads_text_and_date_drops_disambiguation_and_empty() {
        val gut = """{"type":"standard","title":"Ituri conflict","extract":"The Ituri conflict is an ongoing conflict.","timestamp":"2026-11-01T12:30:00Z"}"""
        val k = WikiRueckfall.parseSummary(gut)!!
        assertEquals("The Ituri conflict is an ongoing conflict.", k.first)
        assertTrue(k.second > 0)
        assertNull(WikiRueckfall.parseSummary("""{"type":"disambiguation","title":"Ituri","extract":"Ituri may refer to:"}"""))
        assertNull(WikiRueckfall.parseSummary("""{"type":"standard","title":"X","extract":"   "}"""))
        assertNull(WikiRueckfall.parseSummary("""{"type":"standard","title":"X"}"""))
        assertNull(WikiRueckfall.parseSummary("<html>Fehlerseite</html>"))
        assertNull(WikiRueckfall.parseSummary(""))
        // without timestamp: text stays, state 0
        assertEquals(0L, WikiRueckfall.parseSummary("""{"type":"standard","extract":"Text ohne Zeit."}""")!!.second)
    }

    // ------------------------------------------------------------ Whole article: English title via the language link

    @Test
    fun english_title_from_language_link() {
        val mit = """{"batchcomplete":true,"query":{"pages":[{"pageid":1,"ns":0,"title":"Fano (Miliz)","langlinks":[{"lang":"en","title":"Fano (militia)"}]}]}}"""
        val ohne = """{"batchcomplete":true,"query":{"pages":[{"pageid":1,"ns":0,"title":"Nur deutsch"}]}}"""
        val fehlt = """{"batchcomplete":true,"query":{"pages":[{"title":"Gibtesnicht","missing":true}]}}"""
        assertEquals("Fano (militia)", WikiArtikel.parseEnglishTitle(mit))
        assertNull(WikiArtikel.parseEnglishTitle(ohne))
        assertNull(WikiArtikel.parseEnglishTitle(fehlt))
        assertNull(WikiArtikel.parseEnglishTitle("<html>"))
        val enc: (String) -> String = { java.net.URLEncoder.encode(it, "UTF-8") }
        assertTrue(WikiArtikel.englishTitleUrl("de", "Fano_(Miliz)", enc).endsWith("&titles=Fano+%28Miliz%29"))
        assertTrue(WikiArtikel.englishTitleUrl("de", "Fano (Miliz)", enc).startsWith("https://de.wikipedia.org/w/api.php?action=query&prop=langlinks&lllang=en"))
    }
}

