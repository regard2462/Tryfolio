package app.tryfolio.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Firmenliste der Damodaran-Branchen (0.86): Lesen, Kuerzel der App, Hervorhebung der angezeigten Aktie, Abgleich der Zahl der
// Karte mit der Liste. Ausschnitte erfunden; der Test der mitgelieferten Dateien prueft, dass Zahl und Liste je Branche passen.
class Fassung0112BranchenFirmenTest {

    private val ausschnitt = """
        {"stand":"2026-12-01","schema":1,"ausgabe":"2026-01-08","jahr":2025,
         "b":{
          "Handel Beispiel":[["Alpha Markt, Inc.","NasdaqGS:ALPH"],["Beta Laden Corp.","OTCPK:BETA"],["Gamma Kette","NYSE:GAM.B"],
                              ["Delta Nordland Ltd.","TSXV:DLT"],["Epsilon Pleite Inc.","OTCPK:EPS.Q"],["Zeta ohne Kuerzel",""]],
          "Software Beispiel":[["Eta Systeme AG","NYSE:ETA"]]}}
    """.trimIndent()

    private val datei = DamodaranFirmen.lesen(ausschnitt)!!

    @Test fun lesenTrenntBoerseUndKuerzelUndBehaeltDieReihenfolge() {
        val h = DamodaranFirmen.firmen(datei, "Handel Beispiel")
        assertEquals(6, h.size)
        assertEquals("Alpha Markt, Inc.", h[0].name)
        assertEquals("NasdaqGS", h[0].boerse)
        assertEquals("ALPH", h[0].kuerzel)
        assertEquals("", h[5].boerse)
        assertEquals(2025, datei.jahr)
        assertEquals("2026-01-08", datei.ausgabe)
        assertTrue(DamodaranFirmen.firmen(datei, "Unbekannt").isEmpty())
    }

    @Test fun kuerzelDerAppNurFuerUsBoersen() {
        val h = DamodaranFirmen.firmen(datei, "Handel Beispiel")
        assertEquals("ALPH", h[0].symbol)
        assertEquals("BETA", h[1].symbol)
        // Zweite Aktiengattung: Punkt wird Bindestrich wie bei Yahoo
        assertEquals("GAM-B", h[2].symbol)
        // Andere Boerse, OTC-Kuerzel mit Zusatz und fehlendes Kuerzel haben keine sichere Entsprechung
        assertNull(h[3].symbol)
        assertNull(h[4].symbol)
        assertNull(h[5].symbol)
        assertNull(DamodaranFirmen.symbolFuer("NYSE", "-"))
    }

    @Test fun angezeigteAktieWirdGefundenAuchMitGattungUndSchreibweise() {
        val h = DamodaranFirmen.firmen(datei, "Handel Beispiel")
        assertEquals(0, DamodaranFirmen.position(h, "ALPH"))
        assertEquals(0, DamodaranFirmen.position(h, "alph"))
        assertEquals(2, DamodaranFirmen.position(h, "GAM-B"))
        assertEquals(-1, DamodaranFirmen.position(h, "ETA"))
        assertEquals(-1, DamodaranFirmen.position(h, ""))
        // Aktie von einer anderen Boerse: kein Treffer, die Liste bleibt ohne Hervorhebung
        assertEquals(-1, DamodaranFirmen.position(h, "ALPH.DE"))
    }

    @Test fun dieselbeFirmaUeberAndereBoerseWirdUeberDenNamenGefunden() {
        val h = DamodaranFirmen.firmen(datei, "Handel Beispiel")
        // Kuerzel mit Endung einer anderen Boerse, Name wie Yahoo ihn liefert (andere Satzzeichen, ohne Rechtsform)
        assertEquals(0, DamodaranFirmen.position(h, "ALPH.DE", "Alpha Markt"))
        assertEquals(1, DamodaranFirmen.position(h, "BETA.F", "BETA LADEN CORPORATION"))
        // Zu kurzer oder fremder Name, kein Treffer
        assertEquals(-1, DamodaranFirmen.position(h, "XYZ.DE", "Alp"))
        assertEquals(-1, DamodaranFirmen.position(h, "XYZ.DE", "Anderer Handel Inc."))
        assertEquals("alphamarkt", DamodaranFirmen.nameNormal("Alpha Markt, Inc."))
    }

    @Test fun abgleichMeldetGleichUndAbweichung() {
        val h = DamodaranFirmen.firmen(datei, "Handel Beispiel")
        val gleich = DamodaranFirmen.abgleich(6, 2025, h, datei.jahr)
        assertTrue(gleich.gleich)
        val abw = DamodaranFirmen.abgleich(5, 2024, h, datei.jahr)
        assertFalse(abw.gleich)
        assertEquals(5, abw.karteZahl)
        assertEquals(2024, abw.karteJahr)
        assertEquals(6, abw.listeZahl)
        assertEquals(2025, abw.listeJahr)
    }

    @Test fun kaputteDateienWerdenAbgelehnt() {
        assertNull(DamodaranFirmen.lesen("{}"))
        assertNull(DamodaranFirmen.lesen("""{"stand":"2026-12-01","jahr":2025,"b":{"X":[["nur Name"]]}}"""))
        assertNull(DamodaranFirmen.lesen("""{"stand":"gestern","jahr":2025,"b":{"X":[["Name","NYSE:X"]]}}"""))
        assertNull(DamodaranFirmen.lesen("""{"stand":"2026-12-01","jahr":2025,"b":{}}"""))
    }

    private fun asset(name: String): String {
        val f = listOf("src/main/assets/$name", "app/src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }
        return f.readText(Charsets.UTF_8)
    }

    // Die mitgelieferten Dateien: jede Branche der Karte mit Firmenzahl hat eine Liste gleicher Laenge, im selben Stand
    @Test fun zahlDerKarteUndListeStimmenJeBranche() {
        val karte = Damodaran.lesen(asset(Damodaran.DATEI))
        val liste = DamodaranFirmen.lesen(asset(DamodaranFirmen.DATEI))
        assertNotNull(karte)
        assertNotNull(liste)
        assertEquals(karte!!.jahre.last(), liste!!.jahr)
        var geprueft = 0
        for ((name, b) in karte.branchen) {
            if (b.firmen <= 0 || name !in liste.branchen) continue
            assertEquals("Branche $name", b.firmen, DamodaranFirmen.firmen(liste, name).size)
            geprueft++
        }
        assertTrue("zu wenige Branchen geprueft: $geprueft", geprueft >= 90)
    }

    // Die Branche, die ein Handelskonzern auf der Wertpapierseite zeigt (Yahoo „Internet Retail“): 23 Firmen mit dem Konzern darin
    @Test fun handelsbrancheMitDerAngezeigtenAktieHervorgehoben() {
        val karte = Damodaran.lesen(asset(Damodaran.DATEI))!!
        val liste = DamodaranFirmen.lesen(asset(DamodaranFirmen.DATEI))!!
        val b = Damodaran.branche(karte, "Internet Retail")!!
        assertEquals("Retail (General)", b.name)
        val firmen = DamodaranFirmen.firmen(liste, b.name)
        assertEquals(b.firmen, firmen.size)
        val i = DamodaranFirmen.position(firmen, "AMZN")
        assertTrue(i >= 0)
        assertEquals("Amazon.com, Inc.", firmen[i].name)
        assertEquals(firmen.map { it.name.lowercase() }.sorted(), firmen.map { it.name.lowercase() })
    }

    @Test fun jeFirmaHatNamenUndKuerzelOhneZusatz() {
        val liste = DamodaranFirmen.lesen(asset(DamodaranFirmen.DATEI))!!
        for (f in liste.branchen.values.flatten()) {
            assertTrue(f.name.isNotBlank())
            assertFalse("Name mit Boersenzusatz: ${f.name}", f.name.endsWith(":${f.kuerzel})") && f.kuerzel.isNotEmpty())
        }
    }
}
