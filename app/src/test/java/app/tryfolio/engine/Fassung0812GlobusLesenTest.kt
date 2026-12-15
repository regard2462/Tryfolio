package app.tryfolio.engine

import java.io.File
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Einlesen der Laenderkarte ohne Zwischenobjekte (08.12.2026): Boegen als Ganzzahlen, Verdichten in einem Feld statt einer Liste aus Float-Objekten.
// Das Ergebnis bleibt gleich, die Karte hat 250 Gebiete.
class Fassung0812GlobusLesenTest {

    private fun datei(): File =
        listOf("src/main/assets/globus/laender.json", "../app/src/main/assets/globus/laender.json").map { File(it) }.first { it.exists() }

    @Test fun verdichtenTeiltLangeKantenUndZaehltRichtig() {
        // offene Linie von 0 bis 3 Grad: zwei Stuecke zu 1,5 Grad und der Endpunkt
        assertEquals(3 * 3, GlobusLesen.verdichten(floatArrayOf(0f, 0f, 3f, 0f), false).size)
        // geschlossener Ring aus drei nahen Punkten: ein Stueck je Kante
        val ring = GlobusLesen.verdichten(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f), true)
        assertEquals(3 * 3, ring.size)
        for (i in ring.indices step 3) {
            val l = sqrt((ring[i] * ring[i] + ring[i + 1] * ring[i + 1] + ring[i + 2] * ring[i + 2]).toDouble())
            assertEquals(1.0, l, 1e-5)
        }
        // Ueber die Datumsgrenze: von 179 nach -179 sind es zwei Grad, nicht 358
        assertEquals(3 * 3, GlobusLesen.verdichten(floatArrayOf(179f, 0f, -179f, 0f), false).size)
        assertEquals(0, GlobusLesen.verdichten(FloatArray(0), true).size)
    }

    @Test fun karteWirdGelesen() {
        val k = GlobusLesen.lesen(datei().readText())
        assertNotNull(k)
        assertEquals(250, k!!.laender.size)
        assertEquals(1636, k.linien.size)
        assertEquals("DEU", k.nachA2("DE")?.a3)
        assertTrue(k.laender.all { it.ringe.isNotEmpty() && it.a3.length == 3 })
        // Deutschland liegt bei 10 Grad Ost, 51 Grad Nord
        assertEquals("DEU", k.landBei(10.0, 51.0)?.a3)
    }

    @Test fun fremdesFormatGibtNull() {
        assertNull(GlobusLesen.lesen("{\"v\":2,\"q\":50,\"arcs\":[],\"c\":[]}"))
        assertNull(GlobusLesen.lesen("{\"v\":1,\"q\":0,\"arcs\":[],\"c\":[]}"))
        assertNull(GlobusLesen.lesen("kein json"))
    }
}
