package app.tryfolio.engine

import app.tryfolio.i18n.InstitutionenTexte
import app.tryfolio.market.Daten
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// [global institutions, exchange and institutions, government and agenda 0.81] readers of globus/institutionen.json,
// globus/boersen.json and globus/parteien.json, validity, spot checks DE, US, CN, IN, BR, TR, AR, texts and bundling.
class Fassung081GlobusInstitutionenTest {
    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private val institutionen by lazy { Institutionen.readFrom(asset("globus/institutionen.json").readText(Charsets.UTF_8))!! }
    private val boersen by lazy { LaenderBoersen.readFrom(asset("globus/boersen.json").readText(Charsets.UTF_8))!! }
    private val parteien by lazy { LaenderParteien.readFrom(asset("globus/parteien.json").readText(Charsets.UTF_8))!! }
    private val politik by lazy { LaenderPolitik.readFrom(asset("globus/politik.json").readText(Charsets.UTF_8))!! }

    private val proben = listOf("DEU", "USA", "CHN", "IND", "BRA", "TUR", "ARG")

    // ------------------------------------------------------------ institutions

    @Test
    fun institutionParserReadsExample() {
        val d = Institutionen.readFrom(
            """{"v":1,"stand":"2026-11-14","q":[{"n":"Q","u":"https://example.org/a"},{"n":"Ohne"}],"o":[
              {"id":"x","k":"X","g":"club","n":{"de":"Name","en":"Name EN"},"z":"Zweck","a":{"de":"Anleger","en":"Investors"},
               "s":"Ort","y":1999,"w":"http://unsicher.example","l":{"a":{"de":"Leitung","en":"Chair"},"n":"Person"},"m":["DEU","FR","USA"],"mn":3},
              {"id":"y","n":"Ohne Zweck"}]}""",
        )!!
        assertEquals(1, d.karten.size)
        val k = d.karten[0]
        assertEquals("X", k.kurz)
        assertEquals("Name EN", k.name.je(false))
        assertEquals("Zweck", k.zweck.je(false))
        // only https, only three-letter country codes
        assertNull(k.web)
        assertEquals(listOf("DEU", "USA"), k.mitglieder)
        assertEquals("Leitung Person", Institutionen.leadershipText(k.leitung!!, true))
        assertEquals("Chair Person", Institutionen.leadershipText(k.leitung!!, false))
        assertEquals("https://example.org/a", d.quellen[0].url)
        assertNull(d.quellen[1].url)
        assertEquals(listOf("x"), Institutionen.cardsOfCountry(d, "DEU").map { it.id })
        assertTrue(Institutionen.cardsOfCountry(d, "CHN").isEmpty())
        assertNull(Institutionen.readFrom("""{"v":1,"o":[]}"""))
        assertNull(Institutionen.readFrom("kein json"))
    }

    @Test
    fun institutionsBundled() {
        val ids = institutionen.karten.map { it.id }
        for (id in listOf("un", "who", "imf", "wb", "wto", "bis", "oecd", "g7", "g20", "fsb", "iosco", "bcbs", "ecb", "fed", "opec", "nato", "eu", "asean", "brics", "pc", "ratings")) {
            assertTrue(id, id in ids)
        }
        assertEquals(ids.size, ids.toSet().size)
        for (k in institutionen.karten) {
            for (t in listOf(k.name, k.zweck, k.anleger)) assertTrue(k.id, t.de.isNotBlank() && t.en.isNotBlank())
            // no dashes and semicolons in the texts
            for (t in listOfNotNull(k.name, k.zweck, k.anleger, k.sitz, k.termine)) for (s in listOf(t.de, t.en)) assertTrue("${k.id}: $s", !s.contains("–") && !s.contains("—") && !s.contains(";"))
            k.web?.let { assertTrue(k.id, it.startsWith("https://")) }
            assertEquals(k.id, k.mitglieder.size, if (k.mitglieder.isEmpty()) 0 else k.anzahl)
        }
        fun mit(id: String) = institutionen.karten.first { it.id == id }
        assertEquals(193, mit("un").anzahl)
        assertEquals(32, mit("nato").anzahl)
        assertEquals(27, mit("eu").anzahl)
        assertEquals(7, mit("g7").anzahl)
        assertEquals(19, mit("g20").anzahl)
        assertEquals(1, mit("fed").anzahl)
        assertTrue(mit("ratings").mitglieder.isEmpty())
    }

    @Test
    fun institutionSamplesByCountry() {
        fun von(a3: String) = Institutionen.cardsOfCountry(institutionen, a3).map { it.id }.toSet()
        assertTrue(von("DEU").containsAll(listOf("un", "imf", "wto", "oecd", "g7", "g20", "nato", "eu", "ecb", "fsb", "bcbs", "pc")))
        // the Fed is not a membership; the USA has withdrawn from the WHO
        assertTrue(von("USA").containsAll(listOf("un", "g7", "g20", "nato", "oecd")))
        assertFalse("fed" in von("USA") || "who" in von("USA"))
        assertFalse("ecb" in von("USA") || "eu" in von("USA"))
        assertTrue(von("CHN").containsAll(listOf("un", "wto", "g20", "brics", "fsb", "bcbs")))
        assertFalse("nato" in von("CHN") || "oecd" in von("CHN") || "g7" in von("CHN"))
        assertTrue(von("IND").containsAll(listOf("g20", "brics", "fsb", "bcbs")))
        assertTrue(von("BRA").containsAll(listOf("g20", "brics", "pc")))
        assertTrue(von("TUR").containsAll(listOf("nato", "oecd", "g20")))
        assertFalse("eu" in von("TUR"))
        assertTrue(von("ARG").containsAll(listOf("g20", "fsb", "imf")))
        assertFalse("oecd" in von("ARG") || "brics" in von("ARG"))
    }

    // ------------------------------------------------------------ exchange and institutions

    @Test
    fun exchangeParserReadsExample() {
        val d = LaenderBoersen.readFrom(
            """{"v":1,"stand":"2026-11-14","ks":"Juni 2025","q":[{"n":"V-Dem","u":"https://v-dem.net/"}],"l":{
              "AAA":{"k":"d","b":{"n":"Boerse","o":"Betreiber","z":"09:00 bis 17:30","a":2,"s":"Aufsicht","si":"u","ls":{"de":"Erlaubt","en":"Allowed"},"az":"b","at":"Text"},
                     "u":{"rl":0.9,"ko":0.1,"ld":0.8,"fe":1.5,"j":2025},"c":{"i":0.7,"j":2017,"t":[0.1,null,0.3]}},
              "BBB":{"k":"q"},"CC":{"k":"d"},"DDD":{}}}""",
        )!!
        assertEquals(setOf("AAA"), d.laender.keys)
        val a = d.laender.getValue("AAA")
        assertEquals('d', a.klasse)
        assertEquals(2, a.boerse!!.abwicklung)
        assertEquals('u', a.boerse!!.aufsichtStufe)
        assertEquals('b', a.boerse!!.zugang)
        assertEquals("Allowed", a.boerse!!.leerverkauf!!.je(false))
        // values outside 0 to 1 are dropped
        assertNull(a.vdem!!.meinung)
        assertEquals(0.9, LaenderBoersen.corruptionFreeScore(a.vdem!!)!!, 1e-9)
        assertEquals(listOf(0.1, null, 0.3), a.zentralbank!!.teile)
        assertEquals(LaenderBoersen.Stufe.HOCH, LaenderBoersen.levelOf(0.7))
        assertEquals(LaenderBoersen.Stufe.MITTEL, LaenderBoersen.levelOf(0.69))
        assertEquals(LaenderBoersen.Stufe.NIEDRIG, LaenderBoersen.levelOf(0.39))
        assertEquals(LaenderBoersen.Stufe.MITTEL, LaenderBoersen.centralBankLevel(0.59))
        assertEquals(0.5, LaenderBoersen.median(d) { 0.5 }!!, 1e-9)
        assertNull(LaenderBoersen.readFrom("""{"v":1,"l":{}}"""))
    }

    @Test
    fun exchangeSamples() {
        val klassen = mapOf("DEU" to 'd', "USA" to 'd', "CHN" to 'e', "IND" to 'e', "BRA" to 'e', "TUR" to 'e', "ARG" to 's')
        for (a3 in proben) {
            val l = boersen.laender.getValue(a3)
            assertEquals(a3, klassen.getValue(a3), l.klasse)
            assertNotNull(a3, l.boerse)
            assertNotNull(a3, l.boerse!!.aufsicht)
            assertNotNull(a3, l.vdem)
            assertNotNull(a3, l.zentralbank)
            for (w in listOf(l.vdem!!.rechtsstaat, l.vdem!!.korruption, l.vdem!!.demokratie, l.vdem!!.meinung, l.zentralbank!!.index)) assertTrue(a3, w != null && w in 0.0..1.0)
            assertTrue(a3, l.vdem!!.jahr >= 2024)
            assertEquals(6, l.zentralbank!!.teile.size)
        }
        assertEquals("BaFin", boersen.laender.getValue("DEU").boerse!!.aufsicht)
        assertEquals("SEC", boersen.laender.getValue("USA").boerse!!.aufsicht)
        assertEquals(1, boersen.laender.getValue("USA").boerse!!.abwicklung)
        assertEquals('g', boersen.laender.getValue("CHN").boerse!!.aufsichtStufe)
        assertEquals('k', boersen.laender.getValue("ARG").boerse!!.zugang)
        // rule of law: Germany clearly ahead of Turkey, China and Argentina
        val rs = { a: String -> boersen.laender.getValue(a).vdem!!.rechtsstaat!! }
        assertTrue(rs("DEU") > rs("ARG") && rs("ARG") > rs("TUR") && rs("DEU") > rs("CHN"))
        // central bank index up to 2017, year is shown with it
        assertEquals(2017, boersen.laender.getValue("TUR").zentralbank!!.jahr)
        // enough countries with values
        assertTrue(boersen.laender.values.count { it.vdem != null } > 150)
        assertTrue(boersen.laender.values.count { it.zentralbank != null } > 120)
        val de = { k: String, w: List<String> -> InstitutionenTexte.text(true, k, w) }
        val kern = LaenderBoersen.coreOf(boersen.laender.getValue("DEU"), de)
        assertEquals("Industrieland (MSCI)", kern[0])
        assertEquals("Aufsicht BaFin Teil der Regierung", kern[1])
        assertEquals("Rechtsstaat stark", kern[2])
    }

    @Test
    fun exchangeSystemForCatalogAndG20() {
        // G20 complete: main exchange, operator, hours, settlement, supervision (Argentina: settlement not verified)
        for (a3 in listOf("ARG", "AUS", "BRA", "CAN", "CHN", "FRA", "DEU", "IND", "IDN", "ITA", "JPN", "KOR", "MEX", "RUS", "SAU", "ZAF", "TUR", "GBR", "USA")) {
            val b = boersen.laender.getValue(a3).boerse!!
            assertNotNull(a3, b.betreiber)
            assertNotNull(a3, b.zeiten)
            assertNotNull(a3, b.aufsicht)
            if (a3 != "ARG") assertNotNull(a3, b.abwicklung)
        }
        // countries with stocks in the catalog (alpha-2 of the catalog file) have at least main exchange and supervision
        for (a3 in listOf("USA", "JPN", "DEU", "GBR", "FRA", "ITA", "ESP", "CHE", "NLD", "SWE", "DNK", "FIN", "AUT", "NOR", "IRL", "CHN", "CAN", "LUX", "IND", "KOR", "BRA", "TWN", "BMU", "AUS", "SGP", "HKG", "BEL", "CZE", "ISR", "MEX", "CYP", "URY", "GRC", "GGY", "BGR")) {
            val b = boersen.laender.getValue(a3).boerse
            assertNotNull(a3, b)
            assertNotNull(a3, b!!.aufsicht)
        }
        // other countries: main exchange and supervision from the authorities in politik.json
        assertTrue(boersen.laender.values.count { it.boerse != null } > 120)
        assertEquals("Moscow Exchange", boersen.laender.getValue("RUS").boerse!!.name)
        assertEquals('x', boersen.laender.getValue("RUS").klasse)
        assertNotNull(boersen.laender.getValue("NGA").boerse!!.aufsicht)
    }

    // ------------------------------------------------------------ Government and agenda

    @Test
    fun partyParserReadsExample() {
        val d = LaenderParteien.readFrom(
            """{"v":1,"stand":"2026-11-14","rs":"2026-10-30","ra":"2026-11-14","q":[],"l":{
              "AAA":{"r":[{"n":"Rot","m":["Rote Partei","Zweite"]},{"n":"Ohne"}],"p":[
                {"n":"Rote Partei","y":2024,"q":"c24","lr":3.5,"ec":3.4,"sv":2.0,"dr":7.0,"rd":5.0,"pt":9.0,"eu":6.0},
                {"n":"Leer","y":2024,"q":"c24"},{"n":"Zu gross","y":2024,"q":"c24","lr":11.0}]},
              "BBB":{}}}""",
        )!!
        assertEquals("2026-10-30", d.regierungStand)
        assertEquals("2026-11-14", d.abruf)
        val l = d.laender.getValue("AAA")
        assertEquals(1, l.positionen.size)
        assertEquals(2, l.regierung.size)
        val p = LaenderParteien.position(l, l.regierung[0])!!
        assertNull(LaenderParteien.position(l, l.regierung[1]))
        assertEquals(listOf("staatAusbauen", "deregulieren", "schutz", "euPro"), LaenderParteien.statementsOf(p))
        assertEquals("mitteLinks", LaenderParteien.situationOf(3.4))
        assertEquals("links", LaenderParteien.situationOf(2.9))
        assertEquals("mitte", LaenderParteien.situationOf(5.0))
        assertEquals("mitteRechts", LaenderParteien.situationOf(7.0))
        assertEquals("rechts", LaenderParteien.situationOf(7.01))
        assertNull(LaenderParteien.readFrom("""{"v":1,"l":{}}"""))
    }

    @Test
    fun partySamples() {
        val de = parteien.laender.getValue("DEU")
        // Wikipedia combines CDU and CSU as Union, both are in the seat distribution
        assertEquals(listOf("Union (CDU, CSU)", "Social Democratic Party"), de.regierung.map { it.name })
        assertEquals(2, de.regierung[0].parteien.size)
        assertTrue(de.positionen.size >= 5)
        val cdu = LaenderParteien.position(de, de.regierung[0])!!
        assertEquals("c24", cdu.quelle)
        assertTrue(cdu.wirtschaft!! > 5.5)
        val spd = LaenderParteien.position(de, de.regierung[1])!!
        assertTrue(spd.wirtschaft!! < 4.5 && spd.steuern!! < 3.5)
        assertTrue("staatAusbauen" in LaenderParteien.statementsOf(spd))
        // every position belongs to a party of the seat distribution in politik.json, every reference of the government too
        for ((a3, l) in parteien.laender) {
            val namen = politik.laender[a3]?.parlament?.parteien?.map { it.name.de }.orEmpty().toSet()
            for (p in l.positionen) assertTrue("$a3 ${p.name}", p.name in namen)
            for (r in l.regierung) for (m in r.parteien) assertTrue("$a3 $m", m in namen)
        }
        // USA and India: position from the Global Party Survey 2019. China is a one-party system without position
        assertTrue(parteien.laender.values.count { it.regierung.isNotEmpty() } >= 190)
        for (a3 in listOf("USA", "IND")) {
            val l = parteien.laender.getValue(a3)
            assertTrue(a3, l.regierung.isNotEmpty() && l.positionen.any { it.quelle == "gps" })
        }
        val cn = parteien.laender.getValue("CHN")
        assertTrue(cn.regierung.isNotEmpty() && cn.positionen.isEmpty() && cn.einpartei)
        // Latin America (CHES 2020): PT in Brazil economically left
        val br = parteien.laender.getValue("BRA")
        val pt = LaenderParteien.position(br, br.regierung[0])!!
        assertEquals("cla", pt.quelle)
        assertTrue(pt.wirtschaft!! < 3.5)
        // Turkey: AKP and MHP with position, Argentina: LLA without position (party founded after the survey)
        val tr = parteien.laender.getValue("TUR")
        assertTrue(tr.regierung.take(2).all { LaenderParteien.position(tr, it) != null })
        val ar = parteien.laender.getValue("ARG")
        assertNull(LaenderParteien.position(ar, ar.regierung[0]))
        // every scale lies between 0 and 10
        for (l in parteien.laender.values) for (p in l.positionen) for (w in listOfNotNull(p.links, p.wirtschaft, p.steuern, p.regulierung, p.umverteilung, p.handel, p.eu)) assertTrue(w in 0.0..10.0)
    }

    @Test
    fun governingPartiesSetSeatDistribution() {
        val l = politik.laender.getValue("DEU")
        val neu = LaenderParteien.markCountry(l, parteien.laender.getValue("DEU"))
        val v = LaenderPolitik.distributionOf(neu.parlament!!)!!
        assertEquals(164 + 120 + 44, v.regierung)
        assertEquals(setOf("CDU", "SPD", "CSU"), v.parteien.filter { it.regierung }.map { it.name.je(true).substringAfterLast('(').trimEnd(')') }.toSet())
        // without data or without a match the country stays the same
        assertTrue(LaenderParteien.markCountry(l, null) === l)
        assertTrue(LaenderParteien.markCountry(l, LaenderParteien.Land(listOf(LaenderParteien.Regierung("X", listOf("Gibt es nicht"))), emptyList())) === l)
    }

    // ------------------------------------------------------------ texts, bundling

    @Test
    fun textsInBothLanguages() {
        assertEquals(InstitutionenTexte.keyOf(true), InstitutionenTexte.keyOf(false))
        for (deutsch in listOf(true, false)) for (k in InstitutionenTexte.keyOf(deutsch)) {
            val t = InstitutionenTexte.text(deutsch, k, listOf("a", "b", "c"))
            assertTrue(k, t.isNotBlank() && !t.contains("{") && !t.contains("–") && !t.contains("—") && !t.contains(";"))
        }
        // every key the data needs has a text
        for (c in "defsx") assertTrue(c.toString(), InstitutionenTexte.text(true, "klasse.$c").isNotBlank())
        for (c in "utgx") assertTrue(c.toString(), InstitutionenTexte.text(true, "kern.aufsicht.$c", listOf("A")).isNotBlank())
        for (c in "utg") assertTrue(c.toString(), InstitutionenTexte.text(false, "stufe.$c").isNotBlank())
        for (c in "obk") assertTrue(c.toString(), InstitutionenTexte.text(false, "zugang.$c").isNotBlank())
        for (i in 0..5) assertTrue(i.toString(), InstitutionenTexte.text(true, "zb.$i").isNotBlank())
        for (s in LaenderBoersen.Stufe.values()) for (k in listOf("kern.rechtsstaat.", "kern.zentralbank.")) assertTrue(k, InstitutionenTexte.text(true, k + s.name.lowercase()).isNotBlank())
        for (z in listOf("links", "mitteLinks", "mitte", "mitteRechts", "rechts")) assertTrue(z, InstitutionenTexte.text(false, "lage.$z").isNotBlank())
        for (z in listOf("steuernSenken", "staatAusbauen", "deregulieren", "regulieren", "umverteilungGegen", "umverteilungFuer", "schutz", "freihandel", "euPro", "euKontra")) {
            assertTrue(z, InstitutionenTexte.text(true, "ag.$z").isNotBlank() && InstitutionenTexte.text(false, "ag.$z").isNotBlank())
        }
        for (q in listOf("c24", "cla", "pg", "gps")) assertTrue(q, InstitutionenTexte.text(true, "q.$q").isNotBlank())
        val quellen = parteien.laender.values.flatMap { it.positionen.map { p -> p.quelle } }.toSet()
        assertTrue(quellen.all { InstitutionenTexte.text(true, "q.$it").isNotBlank() })
    }

    @Test
    fun filesAreBundled() {
        for (name in listOf("globus/institutionen.json", "globus/boersen.json", "globus/parteien.json")) {
            assertEquals(name, 1, Datenbuendel.SCHEMA[name])
            assertTrue(name, Alter.listedFiles().contains(name))
            assertTrue(name, Daten.PRUEFER.containsKey(name))
            // Both copies (app and archive) are identical
            val a = asset(name).readBytes()
            val b = listOf(File("../daten/$name"), File("daten/$name")).first { it.exists() }.readBytes()
            assertTrue(name, a.contentEquals(b))
            val plan = listOf("tools/daten/dateien.json", "../tools/daten/dateien.json").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)
            assertTrue(name, plan.contains("\"name\": \"$name\""))
        }
        // checker rejects empty input and accepts the bundled files
        assertFalse(Daten.PRUEFER.getValue("globus/institutionen.json")("""{"v":1,"o":[]}"""))
        assertFalse(Daten.PRUEFER.getValue("globus/boersen.json")("""{"v":1,"l":{}}"""))
        assertFalse(Daten.PRUEFER.getValue("globus/parteien.json")("""{"v":1,"l":{}}"""))
        for (name in listOf("globus/institutionen.json", "globus/boersen.json", "globus/parteien.json")) {
            assertTrue(name, Daten.PRUEFER.getValue(name)(asset(name).readText(Charsets.UTF_8)))
        }
        val notice = listOf("NOTICE", "../NOTICE").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)
        assertTrue(notice.contains("globus/institutionen.json"))
        assertTrue(notice.contains("V-Dem v16 (CC BY-SA 4.0"))
        assertTrue(notice.contains("Chapel Hill Expert Survey"))
    }

    // ------------------------------------------------------------ exchange for all countries

    private val kartenLaender by lazy {
        val d = kotlinx.serialization.json.Json.parseToJsonElement(asset("globus/laender.json").readText(Charsets.UTF_8))
        val sperr = setOf("ATA", "WSB", "ESB", "BRT", "SCR", "PGA", "HMD", "ATF", "SGS", "IOT", "UMI", "USG")
        (d as kotlinx.serialization.json.JsonObject)["c"]!!.let { it as kotlinx.serialization.json.JsonArray }
            .map { (it as kotlinx.serialization.json.JsonArray)[1].let { p -> (p as kotlinx.serialization.json.JsonPrimitive).content } }
            .filter { it !in sperr }.toSet()
    }

    @Test
    fun exchangeParserReadsNewFields() {
        val d = LaenderBoersen.readFrom(
            """{"v":1,"stand":"2026-11-14","ks":"Juni 2025","fs":"Oktober 2025","q":[{"k":"wb","n":"Weltbank","u":"https://data.worldbank.org/"},{"k":"wp","n":"Wikipedia"}],"l":{
              "AAA":{"kf":"a","b":{"n":"Regionalboerse","rg":1,"tz":"UTC+1","q":{"n":"wp","tz":"cia"}},"m":{"c":45.2,"cj":2023,"f":120,"fj":2023}},
              "BBB":{"x":1},"CCC":{"kf":"q"},"DDD":{"m":{"c":-1.0,"f":-4}},"EEE":{"b":{"n":"X","tz":"keine Zeit"}}}}""",
        )!!
        assertEquals(setOf("AAA", "BBB", "EEE"), d.laender.keys)
        assertEquals("Oktober 2025", d.ftseStand)
        val a = d.laender.getValue("AAA")
        assertEquals('a', a.klasseFtse)
        assertTrue(a.boerse!!.regional)
        assertEquals("UTC+1", a.boerse!!.zeitzone)
        assertEquals(setOf("wp", "cia"), a.boerse!!.quellen)
        assertEquals(45.2, a.markt!!.boersenwert!!, 1e-9)
        assertEquals(120, a.markt!!.firmen)
        assertEquals(2023, a.markt!!.firmenJahr)
        assertTrue(d.laender.getValue("BBB").ohneBoerse)
        // time zone without UTC is dropped
        assertNull(d.laender.getValue("EEE").boerse!!.zeitzone)
        assertEquals(listOf("wp", "wb"), LaenderBoersen.sourcesFor(d, a).map { it.schluessel })
        val kern = LaenderBoersen.coreOf(d.laender.getValue("BBB")) { k, _ -> k }
        assertEquals(listOf("kern.ohneBoerse"), kern)
    }

    @Test
    fun everyCountryHasExchangeOrNoneOfItsOwn() {
        // every country of the map (without uninhabited areas) has an exchange, a market cap or the note "no own exchange"
        val fehlt = kartenLaender.filter { a3 ->
            val l = boersen.laender[a3]
            l == null || (l.boerse == null && l.markt == null && !l.ohneBoerse)
        }
        assertTrue("ohne Eintrag: $fehlt", fehlt.isEmpty())
        // whoever has an exchange does not also have the no-exchange note
        for ((a3, l) in boersen.laender) assertFalse(a3, l.ohneBoerse && (l.boerse != null || l.markt != null))
        assertTrue(boersen.laender.values.count { it.boerse != null } >= 160)
        assertTrue(boersen.laender.values.count { it.klasseFtse != null } >= 70)
        assertTrue(boersen.laender.values.count { it.markt?.boersenwert != null } >= 90)
        assertTrue(boersen.laender.values.count { it.markt?.firmen != null } >= 90)
        assertTrue(boersen.laender.values.count { it.boerse?.zeitzone != null } >= 150)
    }

    @Test
    fun exchangeSamplesPerContinent() {
        fun b(a3: String) = boersen.laender.getValue(a3)
        // Africa
        assertEquals("Nairobi Securities Exchange", b("KEN").boerse!!.name)
        assertEquals("UTC+3", b("KEN").boerse!!.zeitzone)
        assertEquals('f', b("KEN").klasseFtse)
        assertTrue(b("KEN").markt!!.firmen!! > 30)
        assertTrue(b("CIV").boerse!!.regional && b("SEN").boerse!!.regional && b("BEN").boerse!!.regional)
        assertTrue(b("CMR").boerse!!.regional && b("GAB").boerse!!.name.contains("BVMAC"))
        assertTrue(b("COD").ohneBoerse && b("MDG").ohneBoerse)
        // Americas
        assertTrue(b("ATG").boerse!!.regional && b("LCA").boerse!!.name.contains("ECSE"))
        assertEquals('a', b("MEX").klasseFtse)
        assertEquals('f', b("PER").klasseFtse)
        assertTrue(b("BOL").boerse != null && b("BOL").boerse!!.zeitzone == "UTC-4")
        assertTrue(b("CUB").ohneBoerse && b("PRI").ohneBoerse)
        // Asia
        assertEquals('f', b("VNM").klasseFtse)
        assertEquals('s', b("IND").klasseFtse)
        assertEquals('d', b("JPN").klasseFtse)
        assertEquals("UTC+5:30", b("IND").boerse!!.zeitzone)
        assertTrue(b("PRK").ohneBoerse && b("AFG").ohneBoerse)
        // Europe
        assertEquals('d', b("DEU").klasseFtse)
        assertEquals('f', b("SRB").klasseFtse)
        assertNotNull(b("ALB").boerse)
        assertTrue(b("LIE").ohneBoerse && b("MCO").ohneBoerse && b("AND").ohneBoerse)
        // Oceania
        assertEquals("South Pacific Stock Exchange", b("FJI").boerse!!.name)
        assertNotNull(b("PNG").boerse)
        assertEquals('d', b("NZL").klasseFtse)
        assertTrue(b("TUV").ohneBoerse && b("NRU").ohneBoerse)
    }

    @Test
    fun exchangeSourcesBelongToTheList() {
        val schluessel = boersen.quellen.mapNotNull { it.schluessel }.toSet()
        for (k in listOf("msci", "ftse", "vdem", "cbie", "wb", "wp", "cia", "pol", "h")) assertTrue(k, k in schluessel)
        for ((a3, l) in boersen.laender) {
            for (q in l.boerse?.quellen.orEmpty()) assertTrue("$a3 $q", q in schluessel)
            for (q in LaenderBoersen.sourcesFor(boersen, l)) assertTrue(a3, q.schluessel in schluessel)
        }
        // World Bank and Wikipedia state their license in the name
        assertTrue(boersen.quellen.first { it.schluessel == "wb" }.name.contains("CC BY 4.0"))
        assertTrue(boersen.quellen.first { it.schluessel == "wp" }.name.contains("CC BY-SA 4.0"))
        assertTrue(LaenderBoersen.sourcesFor(boersen, boersen.laender.getValue("DEU")).map { it.schluessel }.containsAll(listOf("msci", "ftse", "wb", "h")))
        for (c in "dasf") for (deutsch in listOf(true, false)) assertTrue(c.toString(), InstitutionenTexte.text(deutsch, "klasse.ftse.$c").isNotBlank())
        for (k in listOf("kern.ohneBoerse", "boerse.zeitzone", "boerse.regional", "boerse.wert", "boerse.firmen", "boerse.klasseFtse", "boerse.info2")) {
            assertTrue(k, InstitutionenTexte.text(true, k, listOf("a", "b")).isNotBlank() && InstitutionenTexte.text(false, k, listOf("a", "b")).isNotBlank())
        }
    }
}
