package app.tryfolio.engine

import app.tryfolio.i18n.LaenderIndizes084Texte
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import app.tryfolio.ui.pflichtQuelle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Neue Laenderzeilen aus Paket 2: Innovationsindex der WIPO (Ranglisten, CC BY 4.0), Laenderrisikopraemie von Damodaran
// und die graue und schwarze Liste der FATF (CC BY 4.0), beide in den Risiken des Laenderblatts. Parser mit Beispieldaten, die mitgelieferten Dateien gegen bekannte Eigenschaften.
class Fassung084LaenderIndizesTest {
    private fun asset(name: String): File =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private fun repoDatei(name: String): File = listOf(File(name), File("../$name")).first { it.exists() }

    private val hauptRang = """{"stand":"2026-11-12","i":{"hdi":{"AAA":[2023,0.9],"BBB":[2023,0.8]}},"hdiAb":2021,"hdi":{}}"""

    // ------------------------------------------------------------ Ranglisten mit Zusatzdatei

    @Test fun zusatzdateiBringtDenInnovationsindex() {
        val wipo = """{"stand":"2026-02-20","i":{"innov":{"AAA":[2025,60.0],"BBB":[2025,45.5],"CCC":[2025,45.5],"DDD":[2025,30.1]}}}"""
        val d = Ranglisten.lesen(hauptRang, wipo)!!
        assertEquals(1, Ranglisten.platz(d, Ranglisten.Index.INNOVATION, "AAA")!!.rang)
        // Gleiche Werte teilen den Platz
        assertEquals(2, Ranglisten.platz(d, Ranglisten.Index.INNOVATION, "BBB")!!.rang)
        assertEquals(2, Ranglisten.platz(d, Ranglisten.Index.INNOVATION, "CCC")!!.rang)
        assertEquals(4, Ranglisten.platz(d, Ranglisten.Index.INNOVATION, "DDD")!!.rang)
        assertEquals(4, Ranglisten.platz(d, Ranglisten.Index.INNOVATION, "DDD")!!.von)
        // Reihenfolge der Plaetze: die alten Indizes zuerst, Innovation zuletzt (die drei Kacheln oben bleiben)
        assertEquals(listOf(Ranglisten.Index.HDI, Ranglisten.Index.INNOVATION), Ranglisten.plaetze(d, "AAA").map { it.index })
        assertEquals(Ranglisten.Index.HUMANKAPITAL.ordinal + 1, Ranglisten.Index.INNOVATION.ordinal)
    }

    @Test fun kaputteOderFehlendeZusatzdateiVerwirftNurSichSelbst() {
        for (z in listOf(null, "", "kein json", """{"i":{"innov":{"AAA":[2025,"x"]}}}""", """{"i":{"innov":{"AAA":[2025]}}}""", """{"stand":"2026-02-20"}""")) {
            val d = Ranglisten.lesen(hauptRang, z)
            assertNotNull(z, d)
            assertNull(Ranglisten.platz(d!!, Ranglisten.Index.INNOVATION, "AAA"))
            assertEquals(1, Ranglisten.platz(d, Ranglisten.Index.HDI, "AAA")!!.rang)
        }
        // Die Hauptdatei bleibt streng: ein unlesbarer Wert dort ergibt keine Datei
        assertNull(Ranglisten.lesen("""{"stand":"2026-11-12","i":{"hdi":{"AAA":[2023,"x"]}}}"""))
    }

    @Test fun hauptdateiWirdVonEinemZusatzNichtUeberschrieben() {
        val zusatz = """{"i":{"hdi":{"AAA":[2023,0.1]}}}"""
        val d = Ranglisten.lesen(hauptRang, zusatz)!!
        assertEquals(0.9, d.indizes.getValue(Ranglisten.Index.HDI).getValue("AAA").wert, 1e-12)
    }

    @Test fun wipoDateiDecktDieWirtschaftenAb() {
        val text = asset("globus/ranglisten-wipo.json").readText(Charsets.UTF_8)
        val d = Ranglisten.lesen(hauptText(), text)!!
        val alle = d.indizes.getValue(Ranglisten.Index.INNOVATION)
        assertTrue(alle.size in 130..150)
        assertTrue(alle.values.all { it.jahr == 2025 && it.wert in 0.0..100.0 })
        // Drei Stellen gespeichert (mit einer Stelle stimmten 20 Raenge nicht mit der Quelle), angezeigt wird eine
        assertEquals(1, Ranglisten.Index.INNOVATION.stellen)
        assertEquals(55.455, alle.getValue("DEU").wert, 1e-9)
        // Bekannte Eigenschaft der Quelle: die Schweiz fuehrt, Deutschland liegt im oberen Viertel
        assertEquals(1, Ranglisten.platz(d, Ranglisten.Index.INNOVATION, "CHE")!!.rang)
        val de = Ranglisten.platz(d, Ranglisten.Index.INNOVATION, "DEU")!!
        assertTrue(de.rang in 5..25)
        assertEquals(alle.size, de.von)
        // Jeder Code gibt es als Land der App
        assertTrue(alle.keys.all { it in laenderCodes() })
    }

    private fun hauptText() = asset(Ranglisten.DATEI).readText(Charsets.UTF_8)

    private fun laenderCodes(): Set<String> =
        Json.parseToJsonElement(asset("globus/laender.json").readText(Charsets.UTF_8)).jsonObject.getValue("c").jsonArray
            .map { (it as JsonArray)[1].let { c -> (c as JsonPrimitive).content } }.toSet()

    // ------------------------------------------------------------ Laenderpraemie

    private val praemieBeispiel = """{"stand":"2026-02-16","schema":1,"bezug":"2026-01","reife":4.23,"us":4.46,
        "l":{"DEU":[0.0,4.23,0.0,0],"BGR":[2.07,6.3,1.36,0],"RUS":[3.9,8.13,2.56,1]}}"""

    @Test fun praemieParserLiestWerteUndMarkiertSchaetzungen() {
        val d = LaenderPraemie.lesen(praemieBeispiel)!!
        assertEquals(4.23, d.reife, 1e-12)
        assertEquals(2026, LaenderPraemie.bezugJahr(d))
        assertEquals(1, LaenderPraemie.bezugMonat(d))
        val bg = LaenderPraemie.fuer(d, "BGR")!!
        assertEquals(2.07, bg.laenderPraemie, 1e-12)
        assertEquals(6.3, bg.aktienPraemie, 1e-12)
        assertEquals(1.36, bg.ausfallAufschlag, 1e-12)
        assertFalse(bg.geschaetzt)
        assertTrue(LaenderPraemie.fuer(d, "RUS")!!.geschaetzt)
        assertEquals(0.0, LaenderPraemie.fuer(d, "DEU")!!.laenderPraemie, 0.0)
        assertNull(LaenderPraemie.fuer(d, "XXX"))
    }

    @Test fun praemieParserLehntKaputtesAb() {
        assertNull(LaenderPraemie.lesen("kein json"))
        assertNull(LaenderPraemie.lesen(praemieBeispiel.replace("2026-01", "2026-13")))
        assertNull(LaenderPraemie.lesen(praemieBeispiel.replace("\"stand\":\"2026-02-16\"", "\"stand\":\"gestern\"")))
        assertNull(LaenderPraemie.lesen(praemieBeispiel.replace("[2.07,6.3,1.36,0]", "[2.07,6.3]")))
        assertNull(LaenderPraemie.lesen(praemieBeispiel.replace("[2.07,6.3,1.36,0]", "[-1.0,6.3,1.36,0]")))
        assertNull(LaenderPraemie.lesen(praemieBeispiel.replace("\"l\":{\"DEU\":[0.0,4.23,0.0,0],\"BGR\":[2.07,6.3,1.36,0],\"RUS\":[3.9,8.13,2.56,1]}", "\"l\":{}")))
    }

    @Test fun praemieDateiGegenBekannteEigenschaften() {
        val d = LaenderPraemie.lesen(asset(LaenderPraemie.DATEI).readText(Charsets.UTF_8))!!
        assertTrue(d.laender.size in 150..200)
        assertEquals(4.23, d.reife, 1e-9)
        // Aktienrisikopraemie gesamt = reifer Markt + Laenderpraemie (Block mit Rating; Rundung auf zwei Stellen)
        for ((a3, e) in d.laender) {
            if (!e.geschaetzt) assertEquals(a3, d.reife + e.laenderPraemie, e.aktienPraemie, 0.021)
            assertTrue(a3, e.laenderPraemie in 0.0..40.0)
        }
        // Deutschland und die Schweiz tragen keinen Aufschlag, ein Staat im Zahlungsverzug einen hohen
        assertEquals(0.0, LaenderPraemie.fuer(d, "DEU")!!.laenderPraemie, 0.0)
        assertEquals(0.0, LaenderPraemie.fuer(d, "CHE")!!.laenderPraemie, 0.0)
        assertTrue(LaenderPraemie.fuer(d, "VEN")!!.laenderPraemie > 20.0)
        // Russland hat kein Rating in der Tabelle: Schaetzung
        assertTrue(LaenderPraemie.fuer(d, "RUS")!!.geschaetzt)
        assertFalse(LaenderPraemie.fuer(d, "BGR")!!.geschaetzt)
        assertTrue(d.laender.keys.all { it in laenderCodes() })
    }

    // ------------------------------------------------------------ FATF

    private val fatfBeispiel = """{"stand":"2026-10-30","schema":1,"l":{"KEN":1,"MMR":2,"IRN":3}}"""

    @Test fun fatfParserLiestDieStufen() {
        val d = LaenderFatf.lesen(fatfBeispiel)!!
        assertEquals(LaenderFatf.Stufe.GRAU, LaenderFatf.fuer(d, "KEN"))
        assertEquals(LaenderFatf.Stufe.SCHWARZ_SORGFALT, LaenderFatf.fuer(d, "MMR"))
        assertEquals(LaenderFatf.Stufe.SCHWARZ_GEGENMASSNAHMEN, LaenderFatf.fuer(d, "IRN"))
        // Nur gelistete Laender haben eine Stufe
        assertNull(LaenderFatf.fuer(d, "DEU"))
        assertEquals("2026-10-30", d.stand)
        // Ohne Adresse in der Datei gilt die Startseite der FATF, fremde Adressen zaehlen nicht
        assertEquals(LaenderFatf.SEITE, d.url)
        assertEquals(LaenderFatf.SEITE, LaenderFatf.lesen(fatfBeispiel.replace("\"schema\":1", "\"url\":\"https://example.org/x\"" ))!!.url)
        assertEquals("https://www.fatf-gafi.org/en/x.html", LaenderFatf.lesen(fatfBeispiel.replace("\"schema\":1", "\"url\":\"https://www.fatf-gafi.org/en/x.html\"" ))!!.url)
    }

    @Test fun fatfParserLehntKaputtesAb() {
        assertNull(LaenderFatf.lesen("kein json"))
        assertNull(LaenderFatf.lesen(fatfBeispiel.replace("\"KEN\":1", "\"KEN\":7")))
        assertNull(LaenderFatf.lesen(fatfBeispiel.replace("2026-10-30", "gestern")))
        assertNull(LaenderFatf.lesen("""{"stand":"2026-10-30","l":{}}"""))
    }

    @Test fun fatfDateiGegenDieSeitenVomOktober2026() {
        val d = LaenderFatf.lesen(asset(LaenderFatf.DATEI).readText(Charsets.UTF_8))!!
        assertEquals("2026-10-30", d.stand)
        assertTrue(d.url.startsWith("https://www.fatf-gafi.org/") && d.url.contains("october-2026"))
        // Schwarze Liste: Nordkorea und Iran mit Gegenmassnahmen, Myanmar mit verstaerkter Sorgfalt
        assertEquals(LaenderFatf.Stufe.SCHWARZ_GEGENMASSNAHMEN, LaenderFatf.fuer(d, "PRK"))
        assertEquals(LaenderFatf.Stufe.SCHWARZ_GEGENMASSNAHMEN, LaenderFatf.fuer(d, "IRN"))
        assertEquals(LaenderFatf.Stufe.SCHWARZ_SORGFALT, LaenderFatf.fuer(d, "MMR"))
        // Graue Liste (Oktober 2026): 18 Laender, darunter Kenia und Vietnam
        for (a in listOf("KEN", "VNM", "AGO", "BOL", "BIH", "CMR", "HTI", "IRQ", "KWT", "LAO", "LBN", "NPL", "PNG", "SSD", "SYR", "VEN", "VGB", "YEM"))
            assertEquals(a, LaenderFatf.Stufe.GRAU, LaenderFatf.fuer(d, a))
        assertEquals(18, d.laender.values.count { it == LaenderFatf.Stufe.GRAU })
        // Im Oktober 2026 entfernt: Bulgarien, Elfenbeinkueste, DR Kongo, Monaco
        for (a in listOf("BGR", "CIV", "COD", "MCO")) assertNull(a, LaenderFatf.fuer(d, a))
        assertTrue(d.laender.keys.all { it in laenderCodes() })
    }

    @Test fun fatfTexteUndQuelle() {
        for (s in LaenderFatf.Stufe.entries) {
            for (de in listOf(true, false)) assertTrue(LaenderIndizes084Texte.text(de, "fatf.${s.name}.info", "30.10.2026").contains("30.10.2026"))
        }
        val q = pflichtQuelle(LaenderIndizes084Texte.t("quelle.fatf", "October 2026"), "https://www.fatf-gafi.org/en/publications/x.html")
        assertNotNull(q)
        // Die FATF verlangt: FATF (Monat, Jahr), Titel, Adresse
        assertTrue(q!!.name.startsWith("FATF (October 2026), Jurisdictions under Increased Monitoring"))
        assertTrue(q.name.contains("CC BY 4.0"))
    }

    // ------------------------------------------------------------ Texte, Pflege und Nennung

    @Test fun textePassenZueinander() {
        val de = LaenderIndizes084Texte.schluessel(true)
        val en = LaenderIndizes084Texte.schluessel(false)
        assertEquals(de, en)
        for (k in de) {
            val d = LaenderIndizes084Texte.text(true, k)
            val e = LaenderIndizes084Texte.text(false, k)
            assertTrue(k, d.isNotBlank() && e.isNotBlank())
            for (t in listOf(d, e)) {
                assertFalse("Gedankenstrich in $k", t.contains('—') || t.contains('–'))
                assertFalse("Semikolon in $k", t.contains(';'))
                assertFalse("Fragezeichen in $k", t.contains('?'))
            }
            assertEquals(k, Regex("\\{\\d}").findAll(d).map { it.value }.toSet(), Regex("\\{\\d}").findAll(e).map { it.value }.toSet())
        }
        assertTrue(LaenderIndizes084Texte.text(true, "praemie.geschaetzt", "3,90 %").contains("geschätzt"))
        assertTrue(LaenderIndizes084Texte.text(false, "praemie.geschaetzt", "3.90%").contains("estimated"))
    }

    @Test fun dateienSindGepflegtUndAlsGueltigErkannt() {
        for (n in listOf("globus/ranglisten-wipo.json", LaenderPraemie.DATEI, LaenderFatf.DATEI)) {
            assertTrue(n in Alter.dateien())
            assertEquals(1, Datenbuendel.SCHEMA[n])
            assertTrue(asset(n).length() < 60_000)
            assertTrue(app.tryfolio.market.Daten.probeLesen(n, asset(n).readText(Charsets.UTF_8)))
            val liste = repoDatei("tools/daten/dateien.json").readText(Charsets.UTF_8)
            assertTrue(liste.contains("\"name\": \"$n\"") || liste.contains("\"name\":\"$n\""))
        }
        assertEquals(Alter.STANDARD, Alter.profilFuer(LaenderPraemie.DATEI))
        assertEquals(Alter.STANDARD, Alter.profilFuer("globus/ranglisten-wipo.json"))
        assertEquals(Alter.HALBJAHR, Alter.profilFuer(LaenderFatf.DATEI))
        assertTrue("globus/ranglisten-wipo.json" in Ranglisten.ZUSATZ)
    }

    @Test fun damodaranStehtImQuellenAnhang() {
        val q = pflichtQuelle(LaenderIndizes084Texte.t("quelle.damodaran"), LaenderPraemie.SEITE)
        assertNotNull(q)
        assertEquals("Aswath Damodaran, NYU Stern", q!!.name)
        assertEquals(LaenderPraemie.SEITE, q.url)
    }

    @Test fun nennungInDerQuellenliste() {
        val notice = repoDatei("NOTICE").readText(Charsets.UTF_8).replace(Regex("\\s+"), " ")
        assertTrue(notice.contains("globus/ranglisten-wipo.json: WIPO, Global Innovation Index 2025"))
        assertTrue(notice.contains("Creative Commons Attribution 4.0 International license (https://creativecommons.org/licenses/by/4.0/)"))
        assertTrue(notice.contains("globus/laenderpraemie.json: Aswath Damodaran, NYU Stern"))
        assertTrue(notice.contains("globus/fatf.json: FATF (Financial Action Task Force)"))
        // Hinweis bei Anpassung, den die FATF-Lizenz verlangt
        assertTrue(notice.contains("This is an adaptation of an original work by the Financial Action Task Force (FATF)."))
    }
}
