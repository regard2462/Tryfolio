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

// [0.88] Offline-Test (kein Netz) fuer den Sprachrueckfall bei Wikipedia: Reihenfolge, Sitelinks, Wahl mit gefaelschten Antworten
// (deutsch fehlt, deutsch da, beide fehlen, keine Antwort), Kodierung der Titel, Status der Kurzfassung.
class Fassung088WikiRueckfallTest {

    // Gefaelschter Abruf: je Sprache ein Versuch; zaehlt, welche Sprachen wirklich gefragt wurden
    private class Quelle(val antworten: Map<String, Versuch<String>>) {
        val gefragt = ArrayList<String>()
        suspend fun hole(l: String): Versuch<String> { gefragt += l; return antworten[l] ?: Versuch.unbekannt }
    }

    private fun wahl(deutsch: Boolean, q: Quelle, gegen: Boolean = false): Wahl<String> =
        runBlocking { WikiRueckfall.waehle(WikiRueckfall.reihe(deutsch, gegen)) { q.hole(it) } }

    // ------------------------------------------------------------ Reihenfolge

    @Test
    fun reihe_deutsch_dann_englisch_englisch_nur_englisch() {
        assertEquals(listOf("de", "en"), WikiRueckfall.reihe(true))
        assertEquals(listOf("en"), WikiRueckfall.reihe(false))
        assertEquals(listOf("en", "de"), WikiRueckfall.reihe(false, gegenrichtung = true))
        assertEquals(listOf("de", "en"), WikiRueckfall.reihe(true, gegenrichtung = true))
    }

    // ------------------------------------------------------------ Wahl

    @Test
    fun deutscher_artikel_da_dann_kein_englischer_abruf() {
        val q = Quelle(mapOf("de" to Versuch.da("Text de"), "en" to Versuch.da("Text en")))
        val w = wahl(true, q) as Wahl.Gefunden
        assertEquals("de", w.sprache)
        assertEquals("Text de", w.wert)
        assertFalse(w.rueckfall)
        assertEquals(listOf("de"), q.gefragt)
    }

    @Test
    fun deutscher_artikel_fehlt_dann_englischer() {
        val q = Quelle(mapOf("de" to Versuch.fehlt, "en" to Versuch.da("Text en")))
        val w = wahl(true, q) as Wahl.Gefunden
        assertEquals("en", w.sprache)
        assertEquals("Text en", w.wert)
        assertTrue(w.rueckfall)
        assertEquals(listOf("de", "en"), q.gefragt)
    }

    @Test
    fun beide_fehlen_ist_ein_bestaetigtes_nichts() {
        val q = Quelle(mapOf("de" to Versuch.fehlt, "en" to Versuch.fehlt))
        assertTrue(wahl(true, q) is Wahl.Nichts)
        assertEquals(listOf("de", "en"), q.gefragt)
    }

    @Test
    fun keine_antwort_zu_deutsch_kein_zweiter_abruf_und_nichts_bestaetigt() {
        // 403, 429, kein Netz, Serverfehler: nicht auf Englisch ausweichen, nicht wiederholen
        val q = Quelle(mapOf("de" to Versuch.unbekannt, "en" to Versuch.da("Text en")))
        assertTrue(wahl(true, q) is Wahl.Unbekannt)
        assertEquals(listOf("de"), q.gefragt)
    }

    @Test
    fun keine_antwort_zu_englisch_nach_fehlendem_deutsch_ist_unbekannt_nicht_nichts() {
        val q = Quelle(mapOf("de" to Versuch.fehlt, "en" to Versuch.unbekannt))
        assertTrue(wahl(true, q) is Wahl.Unbekannt)
        assertEquals(listOf("de", "en"), q.gefragt)
    }

    @Test
    fun englische_app_fragt_nur_englisch() {
        val q = Quelle(mapOf("en" to Versuch.fehlt, "de" to Versuch.da("Text de")))
        assertTrue(wahl(false, q) is Wahl.Nichts)
        assertEquals(listOf("en"), q.gefragt)
    }

    @Test
    fun englische_app_mit_gegenrichtung_faellt_auf_deutsch() {
        val q = Quelle(mapOf("en" to Versuch.fehlt, "de" to Versuch.da("Text de")))
        val w = wahl(false, q, gegen = true) as Wahl.Gefunden
        assertEquals("de", w.sprache)
        assertTrue(w.rueckfall)
    }

    @Test
    fun englische_app_mit_englischem_artikel_bleibt_ohne_rueckfall() {
        val q = Quelle(mapOf("en" to Versuch.da("Text en")))
        val w = wahl(false, q) as Wahl.Gefunden
        assertEquals("en", w.sprache)
        assertFalse(w.rueckfall)
    }

    // ------------------------------------------------------------ Sitelinks

    @Test
    fun sitelinks_dewiki_fehlt_dann_enwiki() {
        val seiten = mapOf("enwiki" to "Ituri conflict", "frwiki" to "Conflit de l'Ituri")
        assertEquals("en" to "Ituri conflict", WikiRueckfall.ausSitelinks(seiten, WikiRueckfall.reihe(true)))
        assertNull(WikiRueckfall.sitelink(seiten, "de"))
    }

    @Test
    fun sitelinks_dewiki_da_geht_vor() {
        val seiten = mapOf("dewiki" to "Kaschmir-Konflikt", "enwiki" to "Kashmir conflict")
        assertEquals("de" to "Kaschmir-Konflikt", WikiRueckfall.ausSitelinks(seiten, WikiRueckfall.reihe(true)))
        assertEquals("en" to "Kashmir conflict", WikiRueckfall.ausSitelinks(seiten, WikiRueckfall.reihe(false)))
    }

    @Test
    fun sitelinks_leer_oder_ohne_passende_sprache_ist_null() {
        assertNull(WikiRueckfall.ausSitelinks(emptyMap(), WikiRueckfall.reihe(true)))
        assertNull(WikiRueckfall.ausSitelinks(mapOf("dewiki" to "  ", "enwiki" to ""), WikiRueckfall.reihe(true)))
        // Englische App ohne enwiki: kein deutscher Titel
        assertNull(WikiRueckfall.ausSitelinks(mapOf("dewiki" to "Nur deutsch"), WikiRueckfall.reihe(false)))
    }

    // ------------------------------------------------------------ Adressen und Kodierung

    @Test
    fun titel_mit_leerzeichen_und_umlauten_werden_einmal_kodiert() {
        assertEquals("https://de.wikipedia.org/wiki/B%C3%BCrgerkrieg_im_S%C3%BCdsudan", WikiRueckfall.artikelAdresse("de", "Bürgerkrieg im Südsudan"))
        assertEquals("https://en.wikipedia.org/wiki/Moc%C3%ADmboa_da_Praia", WikiRueckfall.artikelAdresse("en", "Mocímboa da Praia"))
        // schon mit Unterstrichen und mit Randleerzeichen
        assertEquals("Ituri-Konflikt", WikiRueckfall.kodiert("  Ituri-Konflikt "))
        assertEquals("Krieg_im_Sudan_%28seit_2023%29", WikiRueckfall.kodiert("Krieg im Sudan (seit 2023)"))
    }

    @Test
    fun sonderzeichen_im_titel_bleiben_im_pfad_eindeutig() {
        assertEquals("AT%26T", WikiRueckfall.kodiert("AT&T"))
        assertEquals("AC%2FDC", WikiRueckfall.kodiert("AC/DC"))
        assertEquals("C%2B%2B", WikiRueckfall.kodiert("C++"))
        assertEquals("Jama%27at_Nusrat", WikiRueckfall.kodiert("Jama'at Nusrat"))
        assertEquals("Dscham%C4%81%CA%BFat_Nusrat", WikiRueckfall.kodiert("Dschamāʿat Nusrat"))
        assertEquals("100%25_Wasser", WikiRueckfall.kodiert("100% Wasser"))
        assertFalse(WikiRueckfall.kodiert("a b+c").contains("+"))
        assertFalse(WikiRueckfall.kodiert("a b+c").contains(" "))
    }

    @Test
    fun kurzfassung_adresse_zeigt_auf_die_sprache_der_wahl() {
        assertEquals("https://en.wikipedia.org/api/rest_v1/page/summary/Ituri_conflict", WikiRueckfall.kurzfassungAdresse("en", "Ituri conflict"))
        assertEquals("https://de.wikipedia.org/api/rest_v1/page/summary/Fano_%28Miliz%29", WikiRueckfall.kurzfassungAdresse("de", "Fano (Miliz)"))
    }

    @Test
    fun adressen_enthalten_keine_persoenlichen_angaben() {
        val a = WikiRueckfall.artikelAdresse("en", "Test Titel") + WikiRueckfall.kurzfassungAdresse("de", "Test Titel")
        assertFalse(a.contains("@"))
        assertFalse(a.contains("C:\\"))
        assertFalse(a.contains("/Users/"))
    }

    // ------------------------------------------------------------ Status der Kurzfassung

    @Test
    fun status_404_ist_fehlt_alles_andere_ohne_text_ist_unbekannt() {
        assertEquals(Stand.DA, WikiRueckfall.standVonStatus(200, true))
        assertEquals(Stand.UNBEKANNT, WikiRueckfall.standVonStatus(200, false))
        assertEquals(Stand.FEHLT, WikiRueckfall.standVonStatus(404, false))
        assertEquals(Stand.FEHLT, WikiRueckfall.standVonStatus(404, true))
        assertEquals(Stand.FEHLT, WikiRueckfall.standVonStatus(410, false))
        for (c in listOf(0, 301, 400, 403, 429, 500, 502, 503)) assertEquals("Status $c", Stand.UNBEKANNT, WikiRueckfall.standVonStatus(c, true))
    }

    @Test
    fun kurzfassung_liest_text_und_stand_und_verwirft_begriffsklaerung_und_leere() {
        val gut = """{"type":"standard","title":"Ituri conflict","extract":"The Ituri conflict is an ongoing conflict.","timestamp":"2026-11-01T12:30:00Z"}"""
        val k = WikiRueckfall.kurzfassung(gut)!!
        assertEquals("The Ituri conflict is an ongoing conflict.", k.first)
        assertTrue(k.second > 0)
        assertNull(WikiRueckfall.kurzfassung("""{"type":"disambiguation","title":"Ituri","extract":"Ituri may refer to:"}"""))
        assertNull(WikiRueckfall.kurzfassung("""{"type":"standard","title":"X","extract":"   "}"""))
        assertNull(WikiRueckfall.kurzfassung("""{"type":"standard","title":"X"}"""))
        assertNull(WikiRueckfall.kurzfassung("<html>Fehlerseite</html>"))
        assertNull(WikiRueckfall.kurzfassung(""))
        // ohne Zeitpunkt: Text bleibt, Stand 0
        assertEquals(0L, WikiRueckfall.kurzfassung("""{"type":"standard","extract":"Text ohne Zeit."}""")!!.second)
    }

    // ------------------------------------------------------------ Ganzer Artikel: englischer Titel ueber den Sprachlink

    @Test
    fun englischer_titel_aus_dem_sprachlink() {
        val mit = """{"batchcomplete":true,"query":{"pages":[{"pageid":1,"ns":0,"title":"Fano (Miliz)","langlinks":[{"lang":"en","title":"Fano (militia)"}]}]}}"""
        val ohne = """{"batchcomplete":true,"query":{"pages":[{"pageid":1,"ns":0,"title":"Nur deutsch"}]}}"""
        val fehlt = """{"batchcomplete":true,"query":{"pages":[{"title":"Gibtesnicht","missing":true}]}}"""
        assertEquals("Fano (militia)", WikiArtikel.englischerTitel(mit))
        assertNull(WikiArtikel.englischerTitel(ohne))
        assertNull(WikiArtikel.englischerTitel(fehlt))
        assertNull(WikiArtikel.englischerTitel("<html>"))
        val enc: (String) -> String = { java.net.URLEncoder.encode(it, "UTF-8") }
        assertTrue(WikiArtikel.englischAdresse("de", "Fano_(Miliz)", enc).endsWith("&titles=Fano+%28Miliz%29"))
        assertTrue(WikiArtikel.englischAdresse("de", "Fano (Miliz)", enc).startsWith("https://de.wikipedia.org/w/api.php?action=query&prop=langlinks&lllang=en"))
    }
}

