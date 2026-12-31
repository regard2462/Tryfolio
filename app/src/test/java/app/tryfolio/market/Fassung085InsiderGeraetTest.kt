package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Insider filings come directly from the authorities on the device: BaFin voting rights export, search addresses, fields for
// catching up in stages and the ID of the executive.
class Fassung085InsiderGeraetTest {

    @Before fun hashSalt() { Nahestehend.setSalt("testsalz") }

    private val kopf = "Emittent;Sitz;ISIN;Meldepflichtiger;Sitz;Land;Stimmrechte;Instrumente;Summe;Datum"

    @Test fun votingRightsExportIsReadHeaderDropped() {
        val csv = listOf(
            kopf,
            "Beispiel AG;Berlin;DE0000000001;Muster Holding GmbH;Hamburg;Deutschland;5,12;0,00;5,12;01.10.2025",
            "Beispiel AG;Berlin;DE0000000001;Fonds Inc.;Boston;USA;3,04;;;15.03.2024",
        ).joinToString("\n")
        val l = Bafin.parseVotingRights(csv.encodeToByteArray())
        assertEquals(2, l.size)
        assertEquals("Muster Holding GmbH", l[0].m)
        assertEquals(5.12, l[0].gesamt, 1e-9)
        assertEquals("2025-10-01", l[0].d)
        assertEquals("USA", l[1].ml)
        assertEquals(3.04, l[1].gesamt, 1e-9)
    }

    @Test fun votingRightsExportInLatin1IsRead() {
        val csv = "$kopf\nParagon GmbH;Delbrück;DE0000000002;Stadt Bochum;Bochum;Deutschland;3,10;0;3,10;02.02.2025"
        val l = Bafin.parseVotingRights(csv.toByteArray(Charsets.ISO_8859_1))
        assertEquals("Delbrück", l.single().es)
    }

    @Test fun searchUrlKnowsPeriodAndIssuer() {
        assertTrue(Bafin.searchUrl(3).contains("zeitraum=2"))
        assertTrue(Bafin.searchUrl(3).endsWith("d-5010980-p=3"))
        val alle = Bafin.searchUrl(1, Bafin.ZEITRAUM_ALLE, "DE0007164600")
        assertTrue(alle.contains("zeitraum=0"))
        assertTrue(alle.contains("emittentIsin=DE0007164600&"))
        assertEquals(150, Bafin.lastPageNumber("d-5010980-p=400", 150))
        assertEquals(50, Bafin.lastPageNumber("d-5010980-p=400"))
    }

    @Test fun bafinFileCarriesBackfillFields() {
        val d = Bafin.Datei(
            stand = "2026-11-29", offen = listOf("11", "12"), nachholVon = "2025-11-29", stimmrechteAbgerufen = 5L,
            stimmrechte = listOf(Bafin.Anteil(e = "X AG", m = "Y GmbH", s = 5.0, d = "2026-01-01")),
        )
        val text = Bafin.writeOut(d)
        assertTrue(Nahestehend.isFlaggedRelated(text))
        assertEquals(d, Bafin.readFrom(text))
    }

    @Test fun euFileCarriesBackfillFrom() {
        val d = EuInsider.Datei(land = "FR", nachholVon = "2026-06-01")
        assertEquals("2026-06-01", EuInsider.readFrom(EuInsider.writeOut(d))!!.nachholVon)
        assertEquals("", EuInsider.readFrom(EuInsider.writeOut(EuInsider.Datei(land = "FR")))!!.nachholVon)
    }

    @Test fun stageIsReadFromFileEnd() {
        assertEquals(0, Nahestehend.levelOf("{\"a\":1}"))
        assertEquals(3, Nahestehend.levelOf("{\"a\":1,\"namen\":3}"))
        assertEquals(Nahestehend.STUFE, Nahestehend.levelOf(Nahestehend.markAnonymized("{\"a\":1}")))
        assertFalse(Nahestehend.isFlaggedRelated("{\"a\":1,\"namen\":3}"))
    }

    // The executive and their relatives count as one decision, without a name being stored
    @Test fun relativeAndManagerShareDecisionId() {
        fun g(p: String, r: String, fuer: String = "") = Nahestehend.eu(
            "SE", EuInsider.Geschaeft(e = "Bolag AB", isin = "SE0000000001", p = p, fuer = fuer, r = r, art = "K", d = "2026-11-20", n = 100.0, wert = 50_000.0, w = "SEK", i = "Aktie"),
        )
        val fuehrung = g("Erik Svensson", "S")
        val angehoerige = g("Anna Svensson", "N", fuer = "Erik Svensson")
        assertEquals(Nahestehend.PLATZHALTER, angehoerige.p)
        assertEquals(fuehrung.fuehrung, angehoerige.fuehrung)
        assertNotEquals(fuehrung.fuehrung, g("Karl Berg", "F").fuehrung)
        // Trend: one decision, not two
        val t = EuInsider.trend(listOf(fuehrung, angehoerige), "2026-01-01")!!
        assertEquals(1, t.kaeufer)
        // The executive's name is not in the relatives' filing
        assertFalse(angehoerige.toString().contains("Erik"))
        assertFalse(EuInsider.writeOut(EuInsider.Datei(land = "SE", geschaefte = listOf(angehoerige))).contains("Svensson"))
    }

    @Test fun displayNamesRoleAndCompanyWithoutName() {
        val a = Nahestehend.eu(
            "SE", EuInsider.Geschaeft(e = "Bolag AB", isin = "SE0000000001", p = "Anna Svensson", fuer = "Erik Svensson", r = "N", art = "K", d = "2026-11-20"),
        )
        assertEquals("Nahestehende Person zu Führungskraft von Bolag AB", Nahestehend.displayOf(a.p, a.e, de = true))
        assertEquals("Closely associated person of a manager at Bolag AB", Nahestehend.displayOf(a.p, a.e, de = false))
    }
}
