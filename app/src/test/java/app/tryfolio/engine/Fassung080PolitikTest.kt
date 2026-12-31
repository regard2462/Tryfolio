package app.tryfolio.engine

import app.tryfolio.i18n.PolitikTexte
import app.tryfolio.market.Daten
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

// [Politics per country 0.80] Reader of globus/politik.json, validity, key lines, seat distribution, texts and bundling.
class Fassung080PolitikTest {
    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private val de = { k: String, w: List<String> -> PolitikTexte.text(true, k, w) }
    private val en = { k: String, w: List<String> -> PolitikTexte.text(false, k, w) }

    // Form as bauen.py writes it (spot check DE and US)
    private val beispiel = """
        {"v":1,"stand":"2026-11-14","quelle":"CIA World Factbook (public domain), Wikidata (CC0 1.0)","l":{
         "DEU":{"f":{"de":"Parlamentarische Republik","en":"Parliamentary republic"},
          "o":{"a":{"de":"Bundespräsident","en":"President"},"n":"Frank-Walter Steinmeier","s":"2017-03-19"},
          "r":{"a":{"de":"Bundeskanzler","en":"Chancellor"},"n":"Friedrich Merz","s":"2025-05-06"},
          "p":{"k":[{"n":"Bundestag","s":630,"t":"u"},{"n":"Bundesrat","s":69,"t":"o"}],"pk":"Bundestag","pd":"2025-02-23",
           "m":[{"n":"CDU","s":164,"r":1},{"n":"AfD","s":152},{"n":"SPD","s":120,"r":1}]},
          "g":{"de":"Bundesverfassungsgericht","en":"Federal Constitutional Court"},
          "w":{"n":{"de":"Bundestagswahl 2029","en":"2029 German federal election"},"d":"2029-02-28"},
          "b":[{"k":"zb","n":"Deutsche Bundesbank","c":"Bundesbank","u":"https://www.bundesbank.de","l":"Joachim Nagel","i":1},
               {"k":"fa","n":{"de":"Bundesanstalt für Finanzdienstleistungsaufsicht","en":"Federal Financial Supervisory Authority"},"c":"BaFin","u":"https://www.bafin.de"},
               {"k":"bo","n":"Frankfurter Wertpapierbörse","u":"http://www.boerse-frankfurt.de"},
               {"k":"xx","n":"Unbekannte Art"}]},
         "USA":{"f":{"de":"Bundesrepublik","en":"federal republic"},
          "o":{"a":"President","n":"Name"},"r":{"a":"President","n":"Name"},
          "p":{"n":{"de":"Kongress der Vereinigten Staaten","en":"United States Congress"},
           "k":[{"n":{"de":"Repräsentantenhaus","en":"House of Representatives"},"s":435,"t":"u"},{"n":{"de":"Senat","en":"Senate"},"s":100,"t":"o"}]},
          "b":[{"k":"zb","n":{"de":"Federal Reserve","en":"Federal Reserve"},"c":"Fed"},{"k":"wa","n":"Securities and Exchange Commission","c":"SEC","u":"https://www.sec.gov"}]},
         "XXX":{}}}
    """.trimIndent()

    private val datei = LaenderPolitik.readFrom(beispiel)!!

    @Test
    fun parserReadsExample() {
        assertEquals("2026-11-14", datei.stand)
        assertTrue(datei.mitWikidata)
        assertEquals("2025-02-23", datei.laender.getValue("DEU").parlament!!.parteiStand)
        // An entry without content is dropped
        assertEquals(setOf("DEU", "USA"), datei.laender.keys)
        val d = datei.laender.getValue("DEU")
        assertEquals("Parlamentarische Republik", d.form!!.je(true))
        assertEquals("Parliamentary republic", d.form!!.je(false))
        assertEquals("Bundeskanzler", d.chef!!.amt!!.je(true))
        assertEquals("Friedrich Merz", d.chef!!.name!!.je(false))
        assertEquals("2025-05-06", d.chef!!.seit)
        assertEquals(2, d.parlament!!.kammern.size)
        assertEquals(LaenderPolitik.KammerArt.OBER, d.parlament!!.kammern[1].art)
        assertEquals("2029-02-28", d.wahl!!.tag)
        assertEquals("Federal Constitutional Court", d.gericht!!.je(false))
        // An unknown type is dropped, an address without https is dropped
        assertEquals(3, d.behoerden.size)
        assertEquals("https://www.bafin.de", d.authorityOf(LaenderPolitik.Art.FINANZAUFSICHT)!!.url)
        assertNull(d.authorityOf(LaenderPolitik.Art.BOERSE)!!.url)
        assertEquals(true, d.authorityOf(LaenderPolitik.Art.ZENTRALBANK)!!.unabhaengig)
        assertNull(datei.laender.getValue("USA").authorityOf(LaenderPolitik.Art.ZENTRALBANK)!!.unabhaengig)
        // Plain text applies to both languages
        assertEquals("Deutsche Bundesbank", d.authorityOf(LaenderPolitik.Art.ZENTRALBANK)!!.name.je(false))
    }

    @Test
    fun validityCheck() {
        assertNull(LaenderPolitik.readFrom(""))
        assertNull(LaenderPolitik.readFrom("kaputt"))
        assertNull(LaenderPolitik.readFrom("[]"))
        // An empty response must never replace the built-in file
        assertNull(LaenderPolitik.readFrom("""{"v":1,"l":{}}"""))
        assertNull(LaenderPolitik.readFrom("""{"v":1,"l":{"DE":{"f":"x"}}}"""))
        // A parliament without a chamber, a chamber without seats and an election with a wrong date do not count
        val l = LaenderPolitik.readFrom("""{"v":1,"l":{"AAA":{"f":"x","p":{"k":[{"n":"K","s":0}]},"w":{"n":"W","d":"morgen"}}}}""")!!.laender.getValue("AAA")
        assertNull(l.parlament)
        assertNull(l.wahl)
    }

    @Test
    fun headlinesGermany() {
        val d = datei.laender.getValue("DEU")
        val kern = LaenderPolitik.coreSystem(d.form!!.je(true), "Bundeskanzler", "Friedrich Merz", d, true, de)
        assertEquals(listOf("Parlamentarische Republik", "Bundeskanzler Friedrich Merz", "Bundestag 630 Sitze"), kern)
        assertEquals(listOf("Zentralbank unabhängig", "Aufsicht BaFin"), LaenderPolitik.coreAuthorities(d, true, de))
        assertEquals(listOf("Central bank independent", "Supervisor BaFin"), LaenderPolitik.coreAuthorities(d, false, en))
    }

    @Test
    fun headlinesUsa() {
        val u = datei.laender.getValue("USA")
        // Two chambers with names: the name of the parliament and the sum of the seats
        assertEquals(
            listOf("Bundesrepublik", "Präsident Name", "Kongress der Vereinigten Staaten 535 Sitze"),
            LaenderPolitik.coreSystem("Bundesrepublik", "Präsident", "Name", u, true, de),
        )
        // Central bank without maintained independence: symbol, supervision from the securities supervisor
        assertEquals(listOf("Zentralbank Fed", "Aufsicht SEC"), LaenderPolitik.coreAuthorities(u, true, de))
        // Without office and name the part is dropped
        assertEquals(listOf("Republik"), LaenderPolitik.coreSystem("Republik", null, null, Land0, true, de))
    }

    private val Land0 = LaenderPolitik.Land(null, null, null, null, null, null, emptyList())

    @Test
    fun seatDistribution() {
        val d = datei.laender.getValue("DEU")
        val v = LaenderPolitik.distributionOf(d.parlament!!)!!
        assertEquals("Bundestag", v.kammer.name.je(true))
        assertEquals(630, v.gesamt)
        assertEquals(listOf("CDU", "AfD", "SPD"), v.parteien.map { it.name.je(true) })
        assertEquals(164 + 120, v.regierung)
        assertEquals(630 - 436, v.sonstige)
        val a = LaenderPolitik.angleShares(v)
        assertEquals(4, a.size)
        assertEquals(1f, a.sum(), 1e-4f)
        // Without parties no distribution
        assertNull(LaenderPolitik.distributionOf(datei.laender.getValue("USA").parlament!!))
        // More seats than the chamber has: do not show
        val zuViel = LaenderPolitik.readFrom("""{"v":1,"l":{"AAA":{"p":{"k":[{"n":"K","s":10}],"m":[{"n":"A","s":8},{"n":"B","s":5}]}}}}""")!!
        assertNull(LaenderPolitik.distributionOf(zuViel.laender.getValue("AAA").parlament!!))
    }

    @Test
    fun personNamesFromCountryFileTakePrecedence() {
        val d = datei.laender.getValue("DEU")
        // Same surname: name from the country file, office and date from politik.json
        val (n, a) = LaenderPolitik.personOf("Friedrich Merz (Stand 11/2026)", d.chef, true)
        assertEquals("Friedrich Merz", n)
        assertEquals("2025-05-06", a!!.seit)
        // Different name: office and date belong to someone else and are dropped
        val (n2, a2) = LaenderPolitik.personOf("Olaf Scholz", d.chef, true)
        assertEquals("Olaf Scholz", n2)
        assertNull(a2)
        // Without a country file politik.json applies
        assertEquals("Friedrich Merz", LaenderPolitik.personOf(null, d.chef, true).first)
        assertNull(LaenderPolitik.personOf(null, null, true).first)
    }

    @Test
    fun textsInBothLanguages() {
        assertEquals(PolitikTexte.keyOf(true), PolitikTexte.keyOf(false))
        for (deutsch in listOf(true, false)) for (k in PolitikTexte.keyOf(deutsch)) {
            val t = PolitikTexte.text(deutsch, k, listOf("a", "b"))
            assertTrue(k, t.isNotBlank() && !t.contains("{") && !t.contains("–") && !t.contains("—") && !t.contains(";"))
        }
        // Every type and every form has a name
        for (a in LaenderPolitik.Art.values()) assertTrue(a.name, PolitikTexte.text(true, "art." + a.kuerzel).isNotBlank())
        assertTrue(PolitikTexte.text(true, "info.system", listOf("11/2026")).contains("Wikidata (CC0 1.0)"))
        assertTrue(PolitikTexte.text(false, "info.behoerden", listOf("11/2026")).contains("IOSCO"))
        // Every authority list of the source statement has a condition in both languages
        for (n in listOf("BIS", "NGFS", "IOSCO", "ISO 10383", "UN Statistics Division", "IOTA", "CIAT")) for (deutsch in listOf(true, false)) assertTrue(n, PolitikTexte.text(deutsch, "bed.$n").isNotBlank())
    }

    @Test
    fun fileIsBundled() {
        assertEquals(1, app.tryfolio.engine.Datenbuendel.SCHEMA[LaenderPolitik.DATEI])
        assertTrue(Alter.listedFiles().contains(LaenderPolitik.DATEI))
        assertTrue(Daten.PRUEFER.containsKey(LaenderPolitik.DATEI))
        // The checker rejects empty content and accepts the form of bauen.py
        assertFalse(Daten.PRUEFER.getValue(LaenderPolitik.DATEI)("""{"v":1,"l":{}}"""))
        assertTrue(Daten.PRUEFER.getValue(LaenderPolitik.DATEI)(beispiel))
        // Both copies (app and archive) are identical
        val a = asset("globus/politik.json").readBytes()
        val b = listOf(File("../daten/globus/politik.json"), File("daten/globus/politik.json")).first { it.exists() }.readBytes()
        assertTrue(a.contentEquals(b))
        val notice = listOf("NOTICE", "../NOTICE").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)
        assertTrue(notice.contains("politik.json: CIA World Factbook (public domain)"))
        assertTrue(notice.contains("ISO 10383"))
        val plan = listOf("tools/daten/dateien.json", "../tools/daten/dateien.json").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)
        assertTrue(plan.contains("\"name\": \"globus/politik.json\""))
    }

    // Areas of the map without their own government or without authorities (uninhabited, military and outlying areas, disputed areas)
    private val ausnahmen = setOf(
        "ATA", "PSE", "ATF", "HMD", "IOT", "PGA", "UMI", "USG", "ESB", "WSB", "BRT", "SCR", "SGS", "PCN", "NFK", "ASM", "CCK", "ALA", "SPM", "WLF", "BLM", "MAF", "SXM", "SHN", "AIA", "MSR",
        "COK", "NIU", "FLK", "GIB", "IMN", "GGY", "JEY", "VAT", "ESH", "ABW", "CUW", "CYM", "BMU", "TCA", "VGB", "VIR", "GUM", "MNP", "FRO",
    )

    @Test
    fun allGlobeCountriesHaveAnEntry() {
        val gebuendelt = LaenderPolitik.readFrom(asset("globus/politik.json").readText(Charsets.UTF_8))
        // The file is created with tools/politik/bauen.py from Wikidata; as long as it is empty, the test stays skipped
        assumeTrue("politik.json ist noch leer (bauen.py abrufen)", gebuendelt != null)
        val roh = Laenderrisiken.json.parseToJsonElement(asset("globus/laender.json").readText())
        val codes = (roh as kotlinx.serialization.json.JsonObject)["c"]!!.let { c ->
            (c as kotlinx.serialization.json.JsonArray).map { (it as kotlinx.serialization.json.JsonArray)[1].toString().trim('"') }
        }
        val fehlt = codes.filter { it !in ausnahmen && it !in gebuendelt!!.laender.keys }
        assertTrue("Ohne Eintrag: $fehlt", fehlt.isEmpty())
        for (k in gebuendelt!!.laender.keys) assertTrue(k, k in codes)
        // Spot check from the Factbook: Germany and USA
        val de = gebuendelt.laender.getValue("DEU")
        assertEquals(630, LaenderPolitik.mainChamber(de.parlament!!).sitze)
        assertTrue(de.chef!!.name!!.je(false).contains("Merz"))
        assertNotNull(de.gericht)
        assertTrue(LaenderPolitik.distributionOf(de.parlament!!)!!.parteien.size >= 5)
        val us = gebuendelt.laender.getValue("USA")
        assertEquals(listOf(435, 100), us.parlament!!.kammern.map { it.sitze })
        assertNotNull(us.chef)
        // Every seat distribution fits into its chamber
        for ((k, l) in gebuendelt.laender) l.parlament?.let { p -> LaenderPolitik.mainChamber(p); if (p.parteien.isNotEmpty()) assertNotNull(k, LaenderPolitik.distributionOf(p)) }
        for (k in listOf("DEU", "USA")) assertNotNull(k, gebuendelt.laender.getValue(k).authorityOf(LaenderPolitik.Art.ZENTRALBANK))
    }

    // Authorities from the member lists (tools/politik/behoerden.py), without Wikidata
    @Test
    fun authoritiesFromMemberLists() {
        val gebuendelt = LaenderPolitik.readFrom(asset("globus/politik.json").readText(Charsets.UTF_8))!!
        val art = LaenderPolitik.Art.values()
        for (k in listOf("DEU", "USA")) {
            val l = gebuendelt.laender.getValue(k)
            assertTrue(k, l.behoerden.isNotEmpty())
            for (a in listOf(LaenderPolitik.Art.ZENTRALBANK, LaenderPolitik.Art.BOERSE, LaenderPolitik.Art.STATISTIK, LaenderPolitik.Art.STEUER)) assertNotNull("$k $a", l.authorityOf(a))
            assertNotNull(k, l.authorityOf(LaenderPolitik.Art.FINANZAUFSICHT) ?: l.authorityOf(LaenderPolitik.Art.WERTPAPIERAUFSICHT))
        }
        assertEquals("BaFin", gebuendelt.laender.getValue("DEU").authorityOf(LaenderPolitik.Art.FINANZAUFSICHT)!!.kuerzel)
        assertEquals("SEC", gebuendelt.laender.getValue("USA").authorityOf(LaenderPolitik.Art.WERTPAPIERAUFSICHT)!!.kuerzel)
        // Websites https, no duplicate entries per country, at most five exchanges
        val roh = Laenderrisiken.json.parseToJsonElement(asset("globus/politik.json").readText(Charsets.UTF_8)) as kotlinx.serialization.json.JsonObject
        for ((k, v) in roh["l"] as kotlinx.serialization.json.JsonObject) {
            val b = ((v as kotlinx.serialization.json.JsonObject)["b"] as? kotlinx.serialization.json.JsonArray) ?: continue
            val schluessel = HashSet<String>()
            for (e in b) {
                val o = e as kotlinx.serialization.json.JsonObject
                val u = (o["u"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                if (u != null) assertTrue("$k $u", u.startsWith("https://") && !u.contains(' '))
                val n = (o["n"] as kotlinx.serialization.json.JsonPrimitive).content
                val kat = (o["k"] as kotlinx.serialization.json.JsonPrimitive).content
                assertTrue("$k doppelt: $kat $n", schluessel.add("$kat|${n.lowercase()}"))
                assertNotNull("$k Art $kat", LaenderPolitik.Art.von(kat))
            }
            assertTrue(k, b.count { (it as kotlinx.serialization.json.JsonObject)["k"].toString() == "\"bo\"" } <= 5)
        }
        assertTrue(art.size >= 10)
        // Sources of the lists are in the file, with an https address
        assertTrue(gebuendelt.listen.map { it.name }.containsAll(listOf("BIS", "IOSCO", "ISO 10383")))
        assertTrue(gebuendelt.listen.all { it.url != null })
    }

    @Test
    fun listSourcesAreRead() {
        val d = LaenderPolitik.readFrom("""{"v":1,"stand":"2026-11-14","quelle":"x","q":[{"n":"BIS","u":"https://www.bis.org/"},{"n":"ohne","u":"http://x.org"},{"u":"https://y.org"}],"l":{"DEU":{"f":"Republik"}}}""")!!
        assertEquals(listOf("BIS", "ohne"), d.listen.map { it.name })
        assertEquals("https://www.bis.org/", d.listen[0].url)
        // An address without https is dropped
        assertNull(d.listen[1].url)
        assertTrue(LaenderPolitik.readFrom(beispiel)!!.listen.isEmpty())
    }
}
