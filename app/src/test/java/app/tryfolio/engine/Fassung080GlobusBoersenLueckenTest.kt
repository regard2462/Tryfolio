package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// [Boersenluecken 0.80] Luecken im Boersensystem je Land aus weiteren offenen Quellen: Zugang nach Chinn-Ito, EU-Regeln fuer
// Leerverkauf und Abwicklung, Zeitzone aus IANA, Handelszeiten mit Beleg. Jedes Feld traegt einen Quellenschluessel der Liste.
class Fassung080GlobusBoersenLueckenTest {
    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private val d by lazy { LaenderBoersen.lesen(asset("globus/boersen.json").readText(Charsets.UTF_8))!! }

    private fun boerse(a3: String) = d.laender.getValue(a3).boerse!!

    @Test
    fun zugangFuerJedesLandMitBoerseSofernIndexVorliegt() {
        val mit = d.laender.values.mapNotNull { it.boerse }
        val ohneZugang = d.laender.filterValues { it.boerse != null && it.boerse!!.zugang == null }.keys
        // Chinn-Ito deckt 182 Laender ab, ohne Wert bleiben nur wenige Gebiete
        assertTrue(ohneZugang.toString(), ohneZugang.size <= 15)
        assertTrue(mit.count { it.zugang != null } >= 150)
        val ken = boerse("KEN")
        assertEquals('b', ken.zugang)
        assertTrue(ken.zugangText!!.je(true).contains("Chinn-Ito"))
        assertTrue(ken.zugangText!!.je(false).contains("0.70"))
        // Von Hand gesetzte Werte bleiben
        assertEquals('k', boerse("RUS").zugang)
        assertEquals('o', boerse("DEU").zugang)
        assertEquals("Offen für Ausländer", boerse("DEU").zugangText!!.je(true))
    }

    @Test
    fun euStaatenHabenLeerverkaufUndAbwicklung() {
        val eu = listOf(
            "AUT", "BEL", "BGR", "HRV", "CYP", "CZE", "DNK", "EST", "FIN", "FRA", "DEU", "GRC", "HUN", "IRL", "ITA", "LVA", "LTU", "LUX",
            "MLT", "NLD", "POL", "PRT", "ROU", "SVK", "SVN", "ESP", "SWE",
        )
        for (a3 in eu) {
            val b = boerse(a3)
            assertNotNull(a3, b.leerverkauf)
            assertEquals(a3, 2, b.abwicklung)
            assertTrue(a3, "eu" in b.quellen || "h" in b.quellen)
        }
        assertEquals("esma", d.quellen.first { it.schluessel == "esma" }.schluessel)
    }

    @Test
    fun zeitzoneFuerGebieteOhneHauptstadtUndHandelszeitenMitBeleg() {
        assertEquals("UTC+8", boerse("HKG").zeitzone)
        assertEquals("UTC+8", boerse("MAC").zeitzone)
        assertEquals("UTC+2", boerse("PSE").zeitzone)
        assertEquals("09:00 bis 17:00", boerse("HUN").zeiten)
        assertEquals("10:00 bis 17:45", boerse("ROU").zeiten)
        assertEquals("09:00 bis 17:35", boerse("LUX").zeiten)
        assertEquals("10:00 bis 14:00", boerse("ZMB").zeiten)
        assertEquals(3, boerse("MUS").abwicklung)
        assertEquals("Nasdaq Baltic", boerse("EST").betreiber)
        assertEquals("Euronext", boerse("PRT").betreiber)
    }

    @Test
    fun jederQuellenschluesselDerFelderStehtInDerListe() {
        val schluessel = d.quellen.mapNotNull { it.schluessel }.toSet()
        for ((a3, l) in d.laender) for (q in l.boerse?.quellen.orEmpty()) assertTrue("$a3 $q", q in schluessel)
        for (k in listOf("ci", "mic", "iana", "eu", "esma", "bsehu", "bvb", "wpa")) assertTrue(k, k in schluessel)
        // Quellen mit Adresse nur ueber https
        for (q in d.quellen) assertTrue(q.name, q.url == null || q.url.startsWith("https://"))
    }
}
