package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Insidermeldungen kommen auf dem Geraet direkt von den Behoerden: Stimmrechtsexport der BaFin, Suchadressen, Felder fuer das
// Nachholen in Etappen und die Kennung der Fuehrungsperson.
class Fassung085InsiderGeraetTest {

    @Before fun salz() { Nahestehend.salzSetzen("testsalz") }

    private val kopf = "Emittent;Sitz;ISIN;Meldepflichtiger;Sitz;Land;Stimmrechte;Instrumente;Summe;Datum"

    @Test fun stimmrechteExportWirdGelesenKopfzeileFaellt() {
        val csv = listOf(
            kopf,
            "Beispiel AG;Berlin;DE0000000001;Muster Holding GmbH;Hamburg;Deutschland;5,12;0,00;5,12;01.10.2025",
            "Beispiel AG;Berlin;DE0000000001;Fonds Inc.;Boston;USA;3,04;;;15.03.2024",
        ).joinToString("\n")
        val l = Bafin.stimmrechteLesen(csv.encodeToByteArray())
        assertEquals(2, l.size)
        assertEquals("Muster Holding GmbH", l[0].m)
        assertEquals(5.12, l[0].gesamt, 1e-9)
        assertEquals("2025-10-01", l[0].d)
        assertEquals("USA", l[1].ml)
        assertEquals(3.04, l[1].gesamt, 1e-9)
    }

    @Test fun stimmrechteExportInLatin1WirdGelesen() {
        val csv = "$kopf\nParagon GmbH;Delbrück;DE0000000002;Stadt Bochum;Bochum;Deutschland;3,10;0;3,10;02.02.2025"
        val l = Bafin.stimmrechteLesen(csv.toByteArray(Charsets.ISO_8859_1))
        assertEquals("Delbrück", l.single().es)
    }

    @Test fun suchAdresseKenntZeitraumUndEmittent() {
        assertTrue(Bafin.suchAdresse(3).contains("zeitraum=2"))
        assertTrue(Bafin.suchAdresse(3).endsWith("d-5010980-p=3"))
        val alle = Bafin.suchAdresse(1, Bafin.ZEITRAUM_ALLE, "DE0007164600")
        assertTrue(alle.contains("zeitraum=0"))
        assertTrue(alle.contains("emittentIsin=DE0007164600&"))
        assertEquals(150, Bafin.letzteSeite("d-5010980-p=400", 150))
        assertEquals(50, Bafin.letzteSeite("d-5010980-p=400"))
    }

    @Test fun bafinDateiTraegtDieFelderDesNachholens() {
        val d = Bafin.Datei(
            stand = "2026-11-29", offen = listOf("11", "12"), nachholVon = "2025-11-29", stimmrechteAbgerufen = 5L,
            stimmrechte = listOf(Bafin.Anteil(e = "X AG", m = "Y GmbH", s = 5.0, d = "2026-01-01")),
        )
        val text = Bafin.schreiben(d)
        assertTrue(Nahestehend.gekennzeichnet(text))
        assertEquals(d, Bafin.lesen(text))
    }

    @Test fun euDateiTraegtNachholVon() {
        val d = EuInsider.Datei(land = "FR", nachholVon = "2026-06-01")
        assertEquals("2026-06-01", EuInsider.lesen(EuInsider.schreiben(d))!!.nachholVon)
        assertEquals("", EuInsider.lesen(EuInsider.schreiben(EuInsider.Datei(land = "FR")))!!.nachholVon)
    }

    @Test fun stufeWirdAusDemEndeDerDateiGelesen() {
        assertEquals(0, Nahestehend.stufe("{\"a\":1}"))
        assertEquals(3, Nahestehend.stufe("{\"a\":1,\"namen\":3}"))
        assertEquals(Nahestehend.STUFE, Nahestehend.stufe(Nahestehend.kennzeichnen("{\"a\":1}")))
        assertFalse(Nahestehend.gekennzeichnet("{\"a\":1,\"namen\":3}"))
    }

    // Die Fuehrungsperson und ihre Angehoerigen zaehlen als eine Entscheidung, ohne dass ein Name gespeichert ist
    @Test fun angehoerigerUndFuehrungspersonTeilenDieKennungDerEntscheidung() {
        fun g(p: String, r: String, fuer: String = "") = Nahestehend.eu(
            "SE", EuInsider.Geschaeft(e = "Bolag AB", isin = "SE0000000001", p = p, fuer = fuer, r = r, art = "K", d = "2026-11-20", n = 100.0, wert = 50_000.0, w = "SEK", i = "Aktie"),
        )
        val fuehrung = g("Erik Svensson", "S")
        val angehoerige = g("Anna Svensson", "N", fuer = "Erik Svensson")
        assertEquals(Nahestehend.PLATZHALTER, angehoerige.p)
        assertEquals(fuehrung.fuehrung, angehoerige.fuehrung)
        assertNotEquals(fuehrung.fuehrung, g("Karl Berg", "F").fuehrung)
        // Trend: eine Entscheidung, nicht zwei
        val t = EuInsider.trend(listOf(fuehrung, angehoerige), "2026-01-01")!!
        assertEquals(1, t.kaeufer)
        // Der Name der Fuehrungsperson steht nicht in der Meldung der Angehoerigen
        assertFalse(angehoerige.toString().contains("Erik"))
        assertFalse(EuInsider.schreiben(EuInsider.Datei(land = "SE", geschaefte = listOf(angehoerige))).contains("Svensson"))
    }

    @Test fun anzeigeNenntRolleUndFirmaOhneNamen() {
        val a = Nahestehend.eu(
            "SE", EuInsider.Geschaeft(e = "Bolag AB", isin = "SE0000000001", p = "Anna Svensson", fuer = "Erik Svensson", r = "N", art = "K", d = "2026-11-20"),
        )
        assertEquals("Nahestehende Person zu Führungskraft von Bolag AB", Nahestehend.anzeige(a.p, a.e, de = true))
        assertEquals("Closely associated person of a manager at Bolag AB", Nahestehend.anzeige(a.p, a.e, de = false))
    }
}
