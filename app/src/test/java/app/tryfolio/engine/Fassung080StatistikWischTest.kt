package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung080StatistikWischTest {

    private fun knoten(vararg p: Pair<String, Double>) = p.map { Statistics.Node(it.first, it.second) }

    @Test fun fassung080WechselAnDenRaendern() {
        assertEquals(1, Statistics.wechsel(0, 1, 5))
        assertEquals(0, Statistics.wechsel(0, -1, 5))
        assertEquals(4, Statistics.wechsel(4, 1, 5))
        assertEquals(3, Statistics.wechsel(4, -1, 5))
        assertEquals(2, Statistics.wechsel(2, 0, 5))
        assertEquals(0, Statistics.wechsel(0, 1, 1))
        assertEquals(0, Statistics.wechsel(3, 1, 0))
        // Mehrere Schritte (0.84), am Rand gekappt
        assertEquals(4, Statistics.wechsel(2, 7, 5))
        assertEquals(3, Statistics.wechsel(1, 2, 5))
        assertEquals(0, Statistics.wechsel(2, -7, 5))
    }

    @Test fun fassung084ZiehenWechseltMitten() {
        // September (Index 0 von 5): Versatz 1,4 geht auf Index 1 mit Rest 0,4
        val a = Statistics.ziehen(0, 1.4, 5)
        assertEquals(1, a.index); assertEquals(0.4, a.versatz, 1e-9)
        // lang: ueber mehrere Zeitraeume, Rest bleibt
        val b = Statistics.ziehen(0, 3.25, 5)
        assertEquals(3, b.index); assertEquals(0.25, b.versatz, 1e-9)
        // rueckwaerts
        val c = Statistics.ziehen(3, -2.5, 5)
        assertEquals(1, c.index); assertEquals(-0.5, c.versatz, 1e-9)
        // genau 1 rueckt weiter, Versatz 0
        val d = Statistics.ziehen(1, 1.0, 5)
        assertEquals(2, d.index); assertEquals(0.0, d.versatz, 1e-9)
        // kurz: bleibt
        val e = Statistics.ziehen(2, 0.6, 5)
        assertEquals(2, e.index); assertEquals(0.6, e.versatz, 1e-9)
        // Raender: Versatz zum Rand hin bleibt null
        val f = Statistics.ziehen(3, 2.7, 5)
        assertEquals(4, f.index); assertEquals(0.0, f.versatz, 1e-9)
        val g = Statistics.ziehen(1, -3.2, 5)
        assertEquals(0, g.index); assertEquals(0.0, g.versatz, 1e-9)
        val h = Statistics.ziehen(4, 0.5, 5)
        assertEquals(4, h.index); assertEquals(0.0, h.versatz, 1e-9)
        // Gegenrichtung am Rand bleibt moeglich
        val i = Statistics.ziehen(4, -0.5, 5)
        assertEquals(4, i.index); assertEquals(-0.5, i.versatz, 1e-9)
        assertEquals(0, Statistics.ziehen(3, 1.0, 0).index)
    }

    @Test fun fassung084WischSchritteMitSchwung() {
        // wie bisher: kurz = zurueck, ab 0,3 ein Schritt
        assertEquals(0, Statistics.wischSchritte(0.2, 0.0, 2, 5))
        assertEquals(1, Statistics.wischSchritte(0.31, 0.0, 2, 5))
        assertEquals(-1, Statistics.wischSchritte(-0.31, 0.0, 2, 5))
        // Schwung traegt weiter: 0,5 + 10 * 0,12 = 1,7 gibt zwei Schritte
        assertEquals(2, Statistics.wischSchritte(0.5, 10.0, 0, 5))
        assertEquals(-2, Statistics.wischSchritte(-0.5, -10.0, 4, 5))
        // gegen die Bewegung gerichteter Schwung bringt zurueck
        assertEquals(0, Statistics.wischSchritte(0.4, -3.0, 2, 5))
        // Raender kappen
        assertEquals(1, Statistics.wischSchritte(0.5, 40.0, 3, 5))
        assertEquals(0, Statistics.wischSchritte(0.9, 0.0, 4, 5))
        assertEquals(-2, Statistics.wischSchritte(-0.5, -40.0, 2, 5))
    }

    @Test fun fassung080ZuordnungAlterUndNeuerKreise() {
        val alt = Statistics.pack(knoten("A" to 100.0, "B" to 50.0, "C" to 20.0))
        val neu = Statistics.pack(knoten("A" to 80.0, "C" to 40.0, "D" to 10.0))
        val u = Statistics.uebergang(alt, neu).associateBy { it.id }
        assertEquals(setOf("A", "B", "C", "D"), u.keys)
        // bleibt: gleitet
        assertNotNull(u["A"]!!.von); assertNotNull(u["A"]!!.nach)
        assertNotNull(u["C"]!!.von); assertNotNull(u["C"]!!.nach)
        // neu: waechst aus 0
        assertNull(u["D"]!!.von); assertNotNull(u["D"]!!.nach)
        assertEquals(0.0, u["D"]!!.bei(0.0).r, 1e-12)
        assertEquals(u["D"]!!.nach!!.r, u["D"]!!.bei(1.0).r, 1e-12)
        // weg: schrumpft auf 0
        assertNotNull(u["B"]!!.von); assertNull(u["B"]!!.nach)
        assertEquals(u["B"]!!.von!!.r, u["B"]!!.bei(0.0).r, 1e-12)
        assertEquals(0.0, u["B"]!!.bei(1.0).r, 1e-12)
    }

    @Test fun fassung080UebergangStartetAlt() {
        val alt = Statistics.pack(knoten("A" to 100.0, "B" to 50.0))
        val neu = Statistics.pack(knoten("A" to 30.0, "B" to 90.0))
        for (u in Statistics.uebergang(alt, neu)) {
            val a = u.bei(0.0); val b = u.bei(1.0)
            assertEquals(u.von!!.x, a.x, 1e-12); assertEquals(u.von!!.r, a.r, 1e-12)
            assertEquals(u.nach!!.x, b.x, 1e-12); assertEquals(u.nach!!.r, b.r, 1e-12)
            val m = u.bei(0.5)
            assertEquals((u.von!!.r + u.nach!!.r) / 2, m.r, 1e-12)
        }
    }

    @Test fun fassung080RadiusNieNegativBeiUeberschwingen() {
        val alt = Statistics.pack(knoten("A" to 100.0, "B" to 50.0))
        val neu = Statistics.pack(knoten("A" to 100.0))
        val b = Statistics.uebergang(alt, neu).first { it.id == "B" }
        assertEquals(0.0, b.bei(1.05).r, 0.0)
    }

    @Test fun fassung080PackungBleibtAehnlichBeiGleichenKennungen() {
        val erste = Statistics.pack(knoten("INCOME" to 3000.0, "EXPENSES" to 1000.0, "INVESTMENTS" to 2000.0))
        // Andere Betragsfolge: ohne Anker saesse EXPENSES in der Mitte
        val ohne = Statistics.pack(knoten("INCOME" to 500.0, "EXPENSES" to 4000.0, "INVESTMENTS" to 800.0))
        val mit = Statistics.pack(knoten("INCOME" to 500.0, "EXPENSES" to 4000.0, "INVESTMENTS" to 800.0), reihenfolge = erste.map { it.node.id })
        assertEquals("EXPENSES", ohne.first().node.id)
        assertEquals("INCOME", mit.first().node.id)
        // keine Ueberlappung, alle drei vorhanden
        assertEquals(3, mit.size)
        for (i in mit.indices) for (j in i + 1 until mit.size) {
            assertTrue(Math.hypot(mit[i].x - mit[j].x, mit[i].y - mit[j].y) >= mit[i].r + mit[j].r - 1e-6)
        }
        // Der groesste Betrag hat weiter Radius 1
        assertEquals(1.0, mit.first { it.node.id == "EXPENSES" }.r, 1e-9)
    }

    @Test fun fassung080HuelleUndMischung() {
        val a = Statistics.huelle(Statistics.pack(knoten("A" to 100.0, "B" to 50.0)))!!
        val b = Statistics.huelle(Statistics.pack(knoten("A" to 100.0)))!!
        assertNull(Statistics.huelle(emptyList()))
        assertEquals(a.breite, Statistics.mische(a, b, 0.0).breite, 1e-12)
        assertEquals(b.breite, Statistics.mische(a, b, 1.0).breite, 1e-12)
        assertEquals(2.0, b.breite, 1e-9)
    }

    @Test fun fassung080PackenOhneAnkerUnveraendert() {
        val nodes = (1..7).map { Statistics.Node("n$it", it * 137.0 % 900 + 50) }
        assertEquals(Statistics.pack(nodes), Statistics.pack(nodes, reihenfolge = emptyList()))
        assertEquals(1.0, Statistics.pack(nodes).first().r, 1e-9)
    }
}
