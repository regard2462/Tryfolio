package app.tryfolio.engine

import app.tryfolio.market.FirmaWikidata
import app.tryfolio.market.FirmenSpeicher
import app.tryfolio.market.StrukturAbruf
import app.tryfolio.market.StrukturNetz
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Eigentuemer und Rechte (0.81): doppelte Halter unter anderer Schreibweise zusammenfuehren, schwache Angaben aus Wikidata weglassen,
// Ebene unter einem Halter (Eigentuemer, Beteiligungen, Toechter) beim Aufklappen laden. Alle Namen sind erfunden oder Konzerne.
class Fassung081EigentuemerTest {

    private fun h(name: String, kapital: Double?, beleg: Int, art: String = Struktur.Art.FONDS, aktivist: Boolean = false) =
        Struktur.Halter(name, art, kapital = kapital, aktivist = aktivist, beleg = beleg)

    private fun beleg(stand: String) = Struktur.Beleg("SEC Schedule 13G", "https://www.sec.gov/x", stand)

    // ---------------------------------------------------------------- Namen

    @Test
    fun schreibweisenDesselbenHaltersGebenDenselbenSchluessel() {
        val vanguard = listOf("The Vanguard Group", "VANGUARD GROUP INC", "Vanguard Group, Inc.", "Vanguard Group")
        assertEquals(1, vanguard.map { StrukturRegeln.halterSchluessel(it) }.distinct().size)
        assertEquals("vanguard", StrukturRegeln.halterSchluessel("The Vanguard Group"))
        assertEquals(StrukturRegeln.halterSchluessel("BlackRock, Inc."), StrukturRegeln.halterSchluessel("BLACKROCK INC"))
        // Eine andere Einheit des Konzerns bleibt eine andere Zeile
        assertTrue(StrukturRegeln.halterSchluessel("BlackRock Fund Advisors") != StrukturRegeln.halterSchluessel("BlackRock, Inc."))
        // Nur Rechtsform: kein Schluessel, nie zusammengefuehrt
        assertEquals("", StrukturRegeln.halterSchluessel("The Group Inc"))
    }

    // ---------------------------------------------------------------- Doppelte

    @Test
    fun juengsteMeldungGewinntNichtDerGroessereAnteil() {
        val belege = listOf(beleg("2025-07-29"), beleg("2026-03-26"))
        val l = StrukturRegeln.ohneDoppelte(listOf(h("The Vanguard Group", 8.74, 0), h("VANGUARD GROUP INC", 7.31, 1)), belege)
        assertEquals(1, l.size)
        assertEquals("VANGUARD GROUP INC", l[0].name)
        assertEquals(7.31, l[0].kapital!!, 1e-9)
        // Umgekehrte Reihenfolge, gleiches Ergebnis
        val u = StrukturRegeln.ohneDoppelte(listOf(h("VANGUARD GROUP INC", 7.31, 1), h("The Vanguard Group", 8.74, 0)), belege)
        assertEquals(7.31, u[0].kapital!!, 1e-9)
    }

    @Test
    fun beiGleichemStandGiltDerGroessereAnteilUndDieStelleBleibt() {
        val belege = listOf(beleg("2026-03-26"), beleg("2026-03-26"))
        val l = StrukturRegeln.ohneDoppelte(
            listOf(h("BlackRock, Inc.", 7.25, 0), h("Andere AG", 3.0, 0), h("BLACKROCK INC", 7.43, 1, aktivist = true)),
            belege,
        )
        assertEquals(listOf("BLACKROCK INC", "Andere AG"), l.map { it.name })
        assertEquals(7.43, l[0].kapital!!, 1e-9)
        assertTrue(l[0].aktivist)
        // Der Aktivist bleibt es auch, wenn die Meldung ohne Absicht die juengere ist
        val b = listOf(beleg("2026-01-01"), beleg("2026-06-01"))
        val k = StrukturRegeln.ohneDoppelte(listOf(h("Beispiel Fonds LP", 5.0, 0, aktivist = true), h("Beispiel Fonds, LP", 4.0, 1)), b)
        assertEquals(1, k.size)
        assertTrue(k[0].aktivist)
        assertEquals(4.0, k[0].kapital!!, 1e-9)
    }

    @Test
    fun sammelzeilenUndNamenloseBleiben() {
        val l = StrukturRegeln.ohneDoppelte(
            listOf(
                Struktur.Halter("", Struktur.Art.STREUBESITZ, kapital = 40.0),
                Struktur.Halter("", Struktur.Art.STREUBESITZ, kapital = 10.0),
                Struktur.Halter("Institutionen", Struktur.Art.INSTITUTIONEN, kapital = 20.0),
                Struktur.Halter("Institutionen", Struktur.Art.INSTITUTIONEN, kapital = 25.0),
            ),
            emptyList(),
        )
        assertEquals(4, l.size)
    }

    @Test
    fun unmoeglicheAnteileEntfallenDerHalterBleibt() {
        val e = Struktur.Ergebnis(
            firma = "Testfirma",
            halter = listOf(h("Wikidata Eigner AG", 120.0, 0, Struktur.Art.HOLDING), h("Gueltig Fonds", 5.0, 0), h("Null Fonds", 0.0, 0)),
            belege = listOf(beleg("2026-01-01")),
        )
        val b = StrukturRegeln.bereinigt(e)
        assertEquals(3, b.halter.size)
        assertNull(b.halter[0].kapital)
        assertEquals(5.0, b.halter[1].kapital!!, 1e-9)
        assertNull(b.halter[2].kapital)
        // Die Weitergabe an andere Teile der App laeuft ueber dieselbe Bereinigung
        val liste = app.tryfolio.halterAusErgebnis(e.copy(halter = listOf(h("The Vanguard Group", 8.0, 0), h("VANGUARD GROUP INC", 7.0, 0))))
        assertEquals(1, liste.size)
    }

    // ---------------------------------------------------------------- Wikidata

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun veralteteEigentuemerAussagenZaehlenNicht() {
        val text = """{"entities":{"Q1":{"claims":{"P127":[
            {"mainsnak":{"datavalue":{"value":{"id":"Q2"}}},"rank":"normal","qualifiers":{"P1107":[{"datavalue":{"value":{"amount":"+0.12"}}}]}},
            {"mainsnak":{"datavalue":{"value":{"id":"Q3"}}},"rank":"deprecated"},
            {"mainsnak":{"datavalue":{"value":{"id":"Q4"}}},"qualifiers":{"P582":[{}]}},
            {"mainsnak":{"datavalue":{"value":{"id":"Q5"}}}}
        ]}}}}"""
        val l = StrukturRegeln.wikidataEigner(text, "Q1")
        assertEquals(listOf("Q2", "Q5"), l.map { it.id })
        assertEquals(12.0, l[0].prozent!!, 1e-9)
        assertNull(l[1].prozent)
    }

    private fun webseiten(text: String): List<JsonObject> = json.parseToJsonElement(text).jsonArray.map { it.jsonObject }

    private fun w(url: String, rang: String = "normal", quali: String = "") =
        """{"mainsnak":{"datavalue":{"value":"$url"}},"rank":"$rang"$quali}"""

    @Test
    fun offizielleWebseiteStattLandesadresse() {
        // Die Adresse mit Landesendung und Sprachangabe verliert gegen die allgemeine
        val uk = w("https://www.vanguardinvestor.co.uk/", quali = sprachQuali)
        val com = w("https://investor.vanguard.com/")
        assertEquals("https://investor.vanguard.com/", FirmaWikidata.besteWebseite(webseiten("[$uk,$com]")))
        // Ohne Qualifikator zaehlt die Landesendung hinter der allgemeinen
        val ukOhne = w("https://www.vanguardinvestor.co.uk/")
        assertEquals("https://investor.vanguard.com/", FirmaWikidata.besteWebseite(webseiten("[$ukOhne,$com]")))
        // Der bevorzugte Rang der Datenbank geht vor
        val bevorzugt = w("https://www.vanguard.co.uk/", rang = "preferred")
        assertEquals("https://www.vanguard.co.uk/", FirmaWikidata.besteWebseite(webseiten("[$com,$bevorzugt]")))
        // Veraltet und beendet zaehlen nie
        val veraltet = w("https://alt.example.com/", rang = "deprecated")
        val beendet = w("https://ende.example.com/", quali = beendetQuali)
        assertEquals("", FirmaWikidata.besteWebseite(webseiten("[$veraltet,$beendet]")))
        assertEquals("https://investor.vanguard.com/", FirmaWikidata.besteWebseite(webseiten("[$veraltet,$beendet,$com]")))
        // Keine Adresse mit Schema: leer
        assertEquals("", FirmaWikidata.besteWebseite(webseiten("[" + w("ftp://x.example.com") + "]")))
    }

    @Test
    fun alteOderUnmoeglicheAngabenBleibenWeg() {
        fun a(ma: Long?, jahr: Int?, g: Int? = 1975) = FirmaWikidata.Angaben(mitarbeiter = ma, mitarbeiterJahr = jahr, gegruendet = g, sitz = "Malvern")
        // Mitarbeiterzahl von 2017 ist zu alt, die von 2024 bleibt, ohne Jahr bleibt sie
        assertNull(FirmaWikidata.brauchbar(a(17_600, 2017), 2026).mitarbeiter)
        assertNull(FirmaWikidata.brauchbar(a(17_600, 2017), 2026).mitarbeiterJahr)
        assertEquals(17_600L, FirmaWikidata.brauchbar(a(17_600, 2024), 2026).mitarbeiter)
        assertEquals(2024, FirmaWikidata.brauchbar(a(17_600, 2024), 2026).mitarbeiterJahr)
        assertEquals(17_600L, FirmaWikidata.brauchbar(a(17_600, null), 2026).mitarbeiter)
        // Unmoegliche Werte
        assertNull(FirmaWikidata.brauchbar(a(0, 2025), 2026).mitarbeiter)
        assertNull(FirmaWikidata.brauchbar(a(9_000_000, 2025), 2026).mitarbeiter)
        assertNull(FirmaWikidata.brauchbar(a(100, 2025, g = 3000), 2026).gegruendet)
        assertNull(FirmaWikidata.brauchbar(a(100, 2025, g = 1200), 2026).gegruendet)
        assertEquals(1975, FirmaWikidata.brauchbar(a(100, 2025), 2026).gegruendet)
        // Was nicht betroffen ist, bleibt
        assertEquals("Malvern", FirmaWikidata.brauchbar(a(17_600, 2017), 2026).sitz)
    }

    // ---------------------------------------------------------------- Ebene unter einem Halter

    private class Netz(val antworten: (String) -> String?) : StrukturNetz {
        var wiki = 0
        override suspend fun sec(url: String): String? = null
        override suspend fun secBis(url: String, max: Long, genug: (String) -> Boolean): String? = null
        override suspend fun wiki(url: String): String? { wiki++; return antworten(url) }
    }

    private class Speicher : FirmenSpeicher {
        override fun lesen(name: String): String? = null
        override fun schreiben(name: String, text: String) {}
    }

    private val anteilZehn = ""","qualifiers":{"P1107":[{"datavalue":{"value":{"amount":"+0.1"}}}]}"""
    private val beendetQuali = ""","qualifiers":{"P582":[{}]}"""
    private val sprachQuali = ""","qualifiers":{"P407":[{"datavalue":{"value":{"id":"Q1860"}}}]}"""

    private fun ver(id: String, quali: String = "") = """{"mainsnak":{"datavalue":{"value":{"entity-type":"item","id":"$id"}}}$quali}"""

    private val entitaet = """{"entities":{"Q100":{"id":"Q100","claims":{
        "P31":[${ver("Q4830453")}],
        "P159":[${ver("Q649")}],
        "P127":[${ver("Q200", anteilZehn)},${ver("Q205")}],
        "P749":[${ver("Q201")}],
        "P355":[${ver("Q300")},${ver("Q301")},${ver("Q302", beendetQuali)}],
        "P1830":[${ver("Q400")}]
    }}}}"""

    private val suche = """{"search":[{"id":"Q100","label":"Beispiel Fonds"}]}"""

    private val labels = """{"entities":{
        "Q200":{"labels":{"en":{"language":"en","value":"Alpha Holding"}}},
        "Q201":{"labels":{"en":{"language":"en","value":"Parent Organisation"}}},
        "Q205":{"labels":{"en":{"language":"en","value":"Beispiel Fonds AG"}}},
        "Q300":{"labels":{"en":{"language":"en","value":"Tochter Eins"}}},
        "Q301":{"labels":{"en":{"language":"en","value":"Tochter Zwei"}}},
        "Q400":{"labels":{"en":{"language":"en","value":"Beteiligung X"}}}
    }}"""

    private fun antwort(url: String): String? = when {
        "wbsearchentities" in url -> suche
        "Special:EntityData/Q100" in url -> entitaet
        "props=labels" in url -> labels
        else -> null
    }

    @Test
    fun ebeneLaedtEigentuemerBeteiligungenUndToechter() = runBlocking {
        val netz = Netz(::antwort)
        val a = StrukturAbruf(netz, Speicher(), { 0L }, { })
        val e = a.ebene("Beispiel Fonds", "", "en")!!
        assertEquals("Q100", e.qid)
        // Eigentuemer und Mutter, der Halter selbst (Q205 unter fast gleichem Namen) nicht
        assertEquals(listOf("Alpha Holding", "Parent Organisation"), e.eigner.map { it.name })
        assertEquals(10.0, e.eigner[0].anteil!!, 1e-9)
        assertNull(e.eigner[1].anteil)
        // Beendete Toechter (Enddatum) zaehlen nicht
        assertEquals(listOf("Tochter Eins", "Tochter Zwei"), e.toechter.map { it.name })
        assertEquals(listOf("Beteiligung X"), e.haelt.map { it.name })
        assertEquals("Q300", e.toechter[0].qid)
        assertFalse(e.leer)
        // Zweiter Aufruf: aus dem Speicher, kein Abruf
        val abrufe = netz.wiki
        assertNotNull(a.ebene("Beispiel Fonds", "", "en"))
        assertEquals(abrufe, netz.wiki)
    }

    @Test
    fun ebeneMitKennungOhneSucheUndOhneAntwort() = runBlocking {
        val netz = Netz(::antwort)
        val a = StrukturAbruf(netz, Speicher(), { 0L }, { })
        val e = a.ebene("Beispiel Fonds", "Q100", "en")!!
        assertEquals(2, e.toechter.size)
        // Nur Eintrag und Beschriftungen, keine Suche
        assertEquals(2, netz.wiki)
        // Ohne Netz: null, nicht als leer gemerkt
        val ohne = StrukturAbruf(Netz { null }, Speicher(), { 0L }, { })
        assertNull(ohne.ebene("Beispiel Fonds", "", "en"))
        assertNull(ohne.ebene("Beispiel Fonds", "Q999", "en"))
    }

    @Test
    fun textePassenInBeideSprachen() {
        val schluessel = app.tryfolio.i18n.StrukturTexte.schluessel(true)
        for (k in listOf("org.ebene.eigner", "org.ebene.haelt", "org.ebene.toechter", "org.ebene.leer", "org.ebene.quelle")) {
            assertTrue(k, k in schluessel)
            assertTrue(k, app.tryfolio.i18n.StrukturTexte.text(true, k).isNotBlank() && app.tryfolio.i18n.StrukturTexte.text(false, k).isNotBlank())
        }
    }
}
