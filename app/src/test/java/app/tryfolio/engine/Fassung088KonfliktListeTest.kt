package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.88] Offline-Test (kein Netz) fuer Zeilen der deutschen Liste laufender Konflikte ohne deutschen Artikel: Erkennung der aus dem
// Namen gebauten Adresse, Suchbegriff, Auswahl des englischen Treffers. Die Antworten sind gekuerzte echte Antworten der MediaWiki-API
// (generator=search im englischen Wikipedia, abgerufen am 07.12.2026). Auf der deutschen Liste fehlen "Ituri-Konflikt" und
// "Aufstand in Cabo Delgado" (Rotlinks).
class Fassung088KonfliktListeTest {

    private val ituri = """{"batchcomplete":true,"query":{"pages":[{"pageid":1545860,"ns":0,"title":"Ituri Province","index":2,"extract":"Ituri Province (French: Province de l'Ituri) is one of the 26 provinces of the Democratic Republic of the Congo.","fullurl":"https://en.wikipedia.org/wiki/Ituri_Province","langlinks":[{"lang":"de","title":"Ituri (Provinz)"}]},{"pageid":1585788,"ns":0,"title":"Ituri conflict","index":1,"extract":"The Ituri conflict (French: Guerre d'Ituri) is an ongoing low intensity asymmetrical conflict between the agricultural Lendu and the pastoral Hema.","fullurl":"https://en.wikipedia.org/wiki/Ituri_conflict"},{"pageid":74528488,"ns":0,"title":"Internally displaced persons in the Democratic Republic of the Congo","index":3,"extract":"The Democratic Republic of the Congo has one of the largest populations of internally displaced persons.","fullurl":"https://en.wikipedia.org/wiki/Internally_displaced_persons_in_the_Democratic_Republic_of_the_Congo"},{"pageid":83512991,"ns":0,"title":"Ituri war (2017–present)","index":5,"extract":"Since December 2017, renewed war broke out between Lendu militias and Hema militias over land disputes in Ituri.","fullurl":"https://en.wikipedia.org/wiki/Ituri_war_(2017%E2%80%93present)"}]}}"""

    private val cabo = """{"batchcomplete":true,"query":{"pages":[{"pageid":1836107,"ns":0,"title":"Mueda District","index":3,"extract":"Mueda is a district of the province of Cabo Delgado, in Moçambique.","fullurl":"https://en.wikipedia.org/wiki/Mueda_District"},{"pageid":56119804,"ns":0,"title":"Insurgency in Cabo Delgado","index":1,"extract":"The insurgency in Cabo Delgado is an ongoing Islamist insurgency in Cabo Delgado Province, Mozambique.","fullurl":"https://en.wikipedia.org/wiki/Insurgency_in_Cabo_Delgado"},{"pageid":68710327,"ns":0,"title":"2021 Cabo Delgado offensives","index":2,"extract":"From July to November 2021, the Mozambique Defence Armed Forces and Rwanda Defence Force.","fullurl":"https://en.wikipedia.org/wiki/2021_Cabo_Delgado_offensives"},{"pageid":76391043,"ns":0,"title":"Battle of Mocímboa da Praia","index":5,"extract":"On June 27, 2020, jihadists raided the city of Mocímboa da Praia.","fullurl":"https://en.wikipedia.org/wiki/Battle_of_Moc%C3%ADmboa_da_Praia"}]}}"""

    private val begriffsklaerung = """{"query":{"pages":[{"pageid":5,"ns":0,"title":"Kivu conflict","index":1,"extract":"Kivu conflict may refer to:","fullurl":"https://en.wikipedia.org/wiki/Kivu_conflict","pageprops":{"disambiguation":""}}]}}"""

    private fun eintrag(name: String, url: String, sprache: String = "de") = KonfliktWiki.Eintrag(name = name, url = url, sprache = sprache)

    // ------------------------------------------------------------ Erkennung

    @Test
    fun gebaute_adresse_gilt_als_ohne_artikel_echter_link_nicht() {
        val rot = eintrag("Ituri-Konflikt", KonfliktWiki.gebauteAdresse("Ituri-Konflikt", "de"))
        assertTrue(KonfliktWiki.ohneArtikelLink(rot))
        assertTrue(KonfliktWiki.ohneArtikelLink(eintrag("Aufstand in Cabo Delgado", "")))
        // echter Link der Liste (anderer Titel als der Name) bleibt
        assertFalse(KonfliktWiki.ohneArtikelLink(eintrag("Kaschmir", "https://de.wikipedia.org/wiki/Kaschmir-Konflikt")))
        // englische Zeilen nie
        assertFalse(KonfliktWiki.ohneArtikelLink(eintrag("Ituri conflict", KonfliktWiki.gebauteAdresse("Ituri conflict", "en"), "en")))
    }

    @Test
    fun gebaute_adresse_kodiert_umlaute_und_leerzeichen() {
        assertEquals("https://de.wikipedia.org/wiki/Aufstand_in_Cabo_Delgado", KonfliktWiki.gebauteAdresse("Aufstand in Cabo Delgado", "de"))
        assertEquals("https://de.wikipedia.org/wiki/B%C3%BCrgerkrieg_in_%C3%84thiopien", KonfliktWiki.gebauteAdresse("Bürgerkrieg in Äthiopien", "de"))
    }

    // ------------------------------------------------------------ Suchbegriff

    @Test
    fun suchbegriff_nimmt_nur_unterscheidende_woerter_und_conflict() {
        assertEquals("Ituri conflict", KonfliktArtikel.listenSuchbegriff("Ituri-Konflikt"))
        assertEquals("Cabo Delgado conflict", KonfliktArtikel.listenSuchbegriff("Aufstand in Cabo Delgado"))
        assertEquals("Fano conflict", KonfliktArtikel.listenSuchbegriff("Fano (Miliz)"))
        assertEquals(setOf("ituri"), KonfliktArtikel.kernListe("Ituri-Konflikt"))
        assertEquals(setOf("cabo", "delgado"), KonfliktArtikel.kernListe("Aufstand in Cabo Delgado"))
    }

    @Test
    fun name_nur_aus_allgemeinen_konfliktwoertern_hat_keinen_kern() {
        assertTrue(KonfliktArtikel.kernListe("Bürgerkrieg").isEmpty())
        assertTrue(KonfliktArtikel.kernListe("Krieg und Konflikt").isEmpty())
        assertNull(KonfliktArtikel.besterListenTreffer("Konflikt", KonfliktArtikel.parseSeiten(ituri)!!))
    }

    @Test
    fun suchbegriff_ohne_namen_oder_pfade() {
        val s = KonfliktArtikel.listenSuchbegriff("Aufstand in Cabo Delgado") + KonfliktWiki.englischeSuche("Aufstand in Cabo Delgado")
        assertFalse(s.contains("@"))
        assertFalse(s.contains("\\"))
        assertEquals("https://en.wikipedia.org/w/index.php?search=Cabo+Delgado+conflict", KonfliktWiki.englischeSuche("Aufstand in Cabo Delgado"))
    }

    // ------------------------------------------------------------ Treffer

    @Test
    fun ituri_findet_den_englischen_konfliktartikel_nicht_die_provinz() {
        val t = KonfliktArtikel.besterListenTreffer("Ituri-Konflikt", KonfliktArtikel.parseSeiten(ituri)!!)
        assertNotNull(t)
        assertEquals("Ituri conflict", t!!.titel)
        val a = KonfliktArtikel.artikelAus("en", t)
        assertEquals("https://en.wikipedia.org/wiki/Ituri_conflict", a.url)
        assertEquals("en", a.sprache)
        assertTrue(a.auszug.startsWith("The Ituri conflict"))
    }

    @Test
    fun cabo_delgado_findet_den_aufstand_nicht_die_offensive_oder_den_distrikt() {
        val t = KonfliktArtikel.besterListenTreffer("Aufstand in Cabo Delgado", KonfliktArtikel.parseSeiten(cabo)!!)
        assertEquals("Insurgency in Cabo Delgado", t?.titel)
    }

    @Test
    fun kein_treffer_wenn_ein_unterscheidendes_wort_im_titel_fehlt() {
        // "Konflikt im Ostkongo": Kern "ostkongo" steht in keinem Titel, nie ein falscher Artikel
        assertNull(KonfliktArtikel.besterListenTreffer("Konflikt im Ostkongo", KonfliktArtikel.parseSeiten(ituri)!!))
        // nur die Offensive vorhanden: Jahr am Anfang zaehlt nicht
        val nurOffensive = KonfliktArtikel.parseSeiten(cabo)!!.filter { it.titel.startsWith("2021") }
        assertNull(KonfliktArtikel.besterListenTreffer("Aufstand in Cabo Delgado", nurOffensive))
    }

    @Test
    fun begriffsklaerung_und_fehlende_seiten_zaehlen_nicht() {
        assertNull(KonfliktArtikel.besterListenTreffer("Kivu-Konflikt", KonfliktArtikel.parseSeiten(begriffsklaerung)!!))
        assertNull(KonfliktArtikel.besterListenTreffer("Ituri-Konflikt", emptyList()))
    }
}
