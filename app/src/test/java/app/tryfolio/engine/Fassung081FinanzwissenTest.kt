package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

// Fassung 0.81, Runde 5 des Finanzwissens: Kennzeichen "Deutschland" an Lektionen und Fehlerkatalog in beiden Sprachen,
// Hinweis der US-Region zu Thema 9 Lektion 3, Adressteil mit Waehrung, dazu die Rechenfaelle der Web-App (Positionsgroesse,
// Grenzsteuersatz, Regler, Waehrung, Suche) ueber rechner.test.mjs (ohne Node uebersprungen).
class Fassung081FinanzwissenTest {

    private fun datei(pfad: String): File = listOf(
        File("src/main/assets/finanzwissen/$pfad"), File("app/src/main/assets/finanzwissen/$pfad"), File("../app/src/main/assets/finanzwissen/$pfad"),
    ).first { it.exists() }

    private fun json(pfad: String) = Json.parseToJsonElement(datei(pfad).readText(Charsets.UTF_8))

    private fun lektionen(pfad: String): List<JsonObject> =
        json(pfad).jsonObject["module"]!!.jsonArray.flatMap { it.jsonObject["lektionen"]!!.jsonArray.map { l -> l.jsonObject } }

    @Test fun jedeLektionTraegtDasKennzeichenInBeidenSprachen() {
        val de = lektionen("data/kurs.json")
        val en = lektionen("data/en/kurs.json")
        assertEquals(206, de.size)
        assertEquals(de.map { it["id"]!!.jsonPrimitive.content }, en.map { it["id"]!!.jsonPrimitive.content })
        for (l in de + en) assertEquals("Kennzeichen fehlt an ${l["id"]}", "de", l["land"]?.jsonPrimitive?.content)
        // Die Lektionen mit eigener US-Fassung haben dasselbe Kennzeichen an der deutschen Grundfassung
        val us = datei("data/us/lektionen").listFiles()!!.map { it.name.removeSuffix(".json") }
        assertEquals(43, us.size)
        val ids = de.map { it["id"]!!.jsonPrimitive.content }.toSet()
        assertTrue(ids.containsAll(us))
    }

    @Test fun gemeldeteLektionenSindGekennzeichnet() {
        // Befunde 304 und 325 bis 339 (Thema, Lektion)
        val gemeldet = listOf(
            "m01-l01", "m02-l01", "m04-l05", "m04-l08", "m06-l08", "m07-l04", "m08-l06", "m09-l03", "m05-l01", "m05-l06",
            "m11-l03", "m11-l08", "m12-l01", "m12-l07", "m14-l06", "m15-l10", "m15-l02", "m19-l02", "m20-l01", "m20-l10", "m13-l08",
        )
        for (sprache in listOf("data/kurs.json", "data/en/kurs.json")) {
            val land = lektionen(sprache).associate { it["id"]!!.jsonPrimitive.content to it["land"]?.jsonPrimitive?.content }
            for (id in gemeldet) assertEquals("$sprache $id", "de", land[id])
        }
    }

    @Test fun fehlerkatalogKennzeichenInBeidenSprachenGleich() {
        val de = json("data/fehler.json").jsonArray
        val en = json("data/en/fehler.json").jsonArray
        assertEquals(29, de.size)
        assertEquals(de.size, en.size)
        fun marken(a: JsonArray) = a.map { it.jsonObject["land"]?.jsonPrimitive?.content }
        assertEquals(marken(de), marken(en))
        val gesetzt = marken(de).count { it == "de" }
        assertTrue("zu wenige gekennzeichnet: $gesetzt", gesetzt >= 10)
        assertTrue(marken(de).all { it == null || it == "de" })
        // Eintraege, deren Text die deutsche Einlagensicherung, den Abgeltungsteuer-Satz oder den Dispo nennt, tragen die Marke
        for ((i, e) in de.withIndex()) {
            val text = e.jsonObject["text"]!!.jsonPrimitive.content + e.jsonObject["besser"]!!.jsonPrimitive.content
            if (Regex("Abgeltungsteuer|Finanzamt|Freistellungsauftrag|EStG|Einlagensicherung|EZB-Einlagesatz").containsMatchIn(text)) {
                assertEquals("Eintrag $i ohne Marke", "de", e.jsonObject["land"]?.jsonPrimitive?.content)
            }
        }
    }

    @Test fun kopfhinweisZuThema9Lektion3VerweistAufDieUsLektion() {
        val us = json("data/regional.json").jsonObject["us"]!!.jsonObject
        val hinweis = us["kopfhinweise"]!!.jsonObject["m09-l03"]!!.jsonObject
        assertEquals("m09-l06", hinweis["verweis"]!!.jsonPrimitive.content)
        for (sprache in listOf("de", "en")) {
            val text = hinweis[sprache]!!.jsonObject["text"]!!.jsonPrimitive.content
            assertTrue(sprache, "PFIC" in text && "UCITS" in text)
            assertTrue(sprache, "—" !in text && "–" !in text)
        }
        // Keine eigene US-Fassung: der Zaehler der angepassten Lektionen bleibt bei 43
        val lektionen = us["lektionen"]!!.jsonObject
        assertEquals(43, lektionen.size)
        assertTrue("m09-l03" !in lektionen)
        assertTrue("m09-l06" in lektionen)
    }

    @Test fun adressteilNenntLandAnzeigeUndHeimatwaehrung() {
        assertEquals("region=us&waehrung=CHF&heim=USD", Regionen.wissenParameter("CHF", "US"))
        assertEquals("region=de&waehrung=EUR&heim=EUR", Regionen.wissenParameter("EUR", "DE"))
        assertEquals("region=ch&waehrung=USD&heim=CHF", Regionen.wissenParameter("USD", "CH"))
        // Unbrauchbare Angabe: weglassen, die Web-App nimmt Euro
        assertEquals("region=us&heim=USD", Regionen.wissenParameter("€", "US"))
        assertEquals("region=de&heim=EUR", Regionen.wissenParameter("", "DE"))
    }

    private fun node(): String? = listOf("node", "node.exe").firstOrNull {
        runCatching { ProcessBuilder(it, "--version").redirectErrorStream(true).start().also { p -> p.inputStream.readBytes(); p.waitFor(20, TimeUnit.SECONDS) }.exitValue() == 0 }.getOrDefault(false)
    }

    // Die Rechen- und Bedienfaelle dieser Fassung stehen in rechner.test.mjs mit dem Namensanfang "081"
    @Test fun webRechnerFaelle() {
        val knoten = node()
        assumeTrue("node nicht gefunden", knoten != null)
        val test = listOf(File("src/test/js/rechner.test.mjs"), File("app/src/test/js/rechner.test.mjs"), File("../app/src/test/js/rechner.test.mjs")).first { it.exists() }
        val p = ProcessBuilder(knoten, "--test", "--test-name-pattern=081", test.absolutePath).redirectErrorStream(true).start()
        val ausgabe = p.inputStream.readBytes().decodeToString()
        assertTrue(p.waitFor(120, TimeUnit.SECONDS))
        assertTrue(ausgabe, p.exitValue() == 0)
        assertTrue(ausgabe, Regex("# pass ([7-9]|\\d{2,})").containsMatchIn(ausgabe))
    }
}
