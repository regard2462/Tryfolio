package app.tryfolio.engine

import app.tryfolio.market.Daten
import app.tryfolio.market.Quellen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Aufgabe B6: freie Copytrading- und Behoerdendaten im Datenbuendel-Schema, Leseweg ueber Daten.text,
// Pruefer und Fehlerdiagnose fuer Senat / Kongress.
class Fassung083CopytradingB6Test {

    private val freieB6 = listOf(
        "copytrading/senat.json",
        "copytrading/haus.json",
        "copytrading/regierung.json",
        "copytrading/kongress.json",
        "copytrading/vermoegen.json",
        "behoerden/entlassungen.json",
        "behoerden/lobbying.json",
    )

    private val ausserhalbDesBuendels = listOf(
        "copytrading/praesident.json",
        "copytrading/bilder.json",
        "copytrading/verlauf.json",
        "behoerden/lobby_welt.json",
    )

    private fun asset(name: String): File =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name", "app/src/main/assets/$name")
            .map { File(it) }
            .first { it.exists() }

    @After fun aufraeumen() {
        Daten.fuerTest()
        Quellen.fuerTest(null)
    }

    @Test fun freieCopytradingDateienSindImSchemaProfilGruppeUndManifest() {
        val m = Datenbuendel.manifestLesen(asset("daten/manifest.json").readText(Charsets.UTF_8))
        assertNotNull(m)
        m!!
        for (name in freieB6) {
            assertEquals("SCHEMA fehlt: $name", 1, Datenbuendel.SCHEMA[name])
            assertTrue("Alter-Profil fehlt: $name", name in Alter.dateien())
            assertTrue("Datenstand-Gruppe fehlt: $name", Datenstand.gruppe(name) != Datenstand.Gruppe.WEITERE)
            assertTrue("Manifest-Eintrag fehlt: $name", name in m.dateien)
            assertTrue("Groesse ueber MAX_DATEI: $name", asset(name).length() <= Datenbuendel.MAX_DATEI)
        }
    }

    @Test fun dateienAusserhalbDesBuendelsStehenNichtImSchema() {
        for (name in ausserhalbDesBuendels) {
            assertFalse("Gehoert nicht ins SCHEMA: $name", Datenbuendel.SCHEMA.containsKey(name))
        }
    }

    @Test fun prueferVerstehenDieEingebautenDateienUndLehnenKaputteAb() {
        for (name in freieB6) {
            val pruefer = Daten.PRUEFER[name]
            assertNotNull("PRUEFER fehlt: $name", pruefer)
            assertTrue("PRUEFER lehnt eingebaute Datei ab: $name", Daten.probeLesen(name, asset(name).readText(Charsets.UTF_8)))
            assertFalse("PRUEFER akzeptiert kaputtes JSON: $name", Daten.probeLesen(name, "{kaputt"))
        }
    }

    @Test fun datenTextLiefertEingebauteDateienUndErlaubtUeberlagerung() {
        Daten.fuerTest()
        val vorher = Daten.assetLeser
        try {
            val sim = mapOf("copytrading/kongress.json" to """{"format":1,"stand":"2026-11-23","aktuell":[],"ehemalig":[]}""".toByteArray(Charsets.UTF_8))
            Daten.assetLeser = { name -> sim[name] ?: asset(name).readBytes() }
            val text = Daten.text("copytrading/kongress.json")
            assertTrue(text.contains("2026-11-23"))
            assertNotNull(KongressBestand.lesen(text))
        } finally {
            Daten.assetLeser = vorher
        }
    }

    @Test fun quellenInhalteZeichnenSenatUndKongressFehlerUndErholungAuf() {
        Quellen.fuerTest(null)
        Quellen.inhaltGelesen("senat", false)
        Quellen.inhaltGelesen("kongress", false)
        assertEquals(1, Quellen.inhalte.value.getValue("senat").inFolge)
        assertEquals(0L, Quellen.inhalte.value.getValue("senat").gueltig)
        assertEquals(1, Quellen.inhalte.value.getValue("kongress").inFolge)

        Quellen.inhaltGelesen("senat", true)
        assertEquals(0, Quellen.inhalte.value.getValue("senat").inFolge)
        assertTrue(Quellen.inhalte.value.getValue("senat").gueltig > 0L)
    }
}
