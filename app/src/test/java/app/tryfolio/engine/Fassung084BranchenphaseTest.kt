package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

// Branchen im Bullen- oder Baerenmarkt (0.84): Listen, Namen, Sortierung.
class Fassung084BranchenphaseTest {
    private val tag = 86_400_000L

    private fun reihe(f: (Int) -> Double) = (0 until 300).map { it * tag to f(it) }

    @Test
    fun listenGroessenUndEindeutigkeit() {
        // [0.90] Die USA-Liste ist die der Branchentrends (seit 0.89 mit Halbleitern, Software, Metallen und Bergbau u. a.: 21 Eintraege)
        assertEquals(Branchentrends.BRANCHEN.size, Branchenphase.USA.size)
        assertEquals(21, Branchenphase.USA.size)
        assertEquals(19, Branchenphase.EUROPA.size)
        assertEquals(21, Branchenphase.USA.map { it.symbol }.toSet().size)
        assertEquals(19, Branchenphase.EUROPA.map { it.symbol }.toSet().size)
        assertTrue(Branchenphase.EUROPA.all { it.symbol.endsWith(".DE") })
    }

    @Test
    fun weitereRegionenGroessenEndungenUndEindeutigkeit() {
        assertEquals(11, Branchenphase.GLOBAL.size)
        assertEquals(17, Branchenphase.JAPAN.size)
        assertEquals(9, Branchenphase.KANADA.size)
        assertTrue(Branchenphase.JAPAN.all { it.symbol.endsWith(".T") })
        assertEquals((1617..1633).map { "$it.T" }, Branchenphase.JAPAN.map { it.symbol })
        assertTrue(Branchenphase.KANADA.all { it.symbol.endsWith(".TO") })
        assertTrue(Branchenphase.GLOBAL.none { it.symbol.contains('.') })
        assertEquals(listOf("global", "usa", "europa", "japan", "kanada"), Branchenphase.REGIONEN.map { it.schluessel })
        // je Region eindeutige Symbole und Namen, ueber alle Regionen keine doppelten Symbole
        for (r in Branchenphase.REGIONEN) {
            assertEquals(r.schluessel, r.liste.size, r.liste.map { it.symbol }.toSet().size)
            assertEquals(r.schluessel, r.liste.size, r.liste.map { it.de }.toSet().size)
            assertEquals(r.schluessel, r.liste.size, r.liste.map { it.en }.toSet().size)
            // Yahoo-Abfrage fasst hoechstens 20 Symbole: laengere Listen (USA mit 21) gehen in Stuecken zu 20 (MarketApi.abfrageStuecke)
            assertTrue(r.schluessel, MarketApi.abfrageStuecke(r.liste.map { it.symbol }).all { it.size <= 20 })
            assertEquals(r.schluessel, r.liste.size, MarketApi.abfrageStuecke(r.liste.map { it.symbol }).sumOf { it.size })
        }
        val alle = Branchenphase.REGIONEN.flatMap { it.liste }
        assertEquals(alle.size, alle.map { it.symbol }.toSet().size)
    }

    @Test
    fun fehlkurseWerdenEntferntEchteEinbruecheBleiben() {
        val sauber = (0 until 100).map { it * tag to 100.0 + it }
        // zwei Tage 0,5 statt rund 150, danach wieder normal
        val mitFehler = sauber.mapIndexed { i, k -> if (i == 50 || i == 51) k.first to 0.5 else k }
        val b = Branchenphase.bereinigt(mitFehler)
        assertEquals(98, b.size)
        assertTrue(b.all { it.second > 99.0 })
        // ein echter Einbruch von 20 % bleibt, ebenso ein dauerhaft neues Niveau
        val einbruch = (0 until 100).map { it * tag to if (it < 50) 100.0 else 70.0 }
        assertEquals(100, Branchenphase.bereinigt(einbruch).size)
        val p = Branchenphase.phasen(listOf(Branchenphase.Eintrag("A", "A", "A")), mapOf("A" to mitFehler.let { l -> l + (100 until 300).map { it * tag to 200.0 } }))
        assertEquals(Marktphase.Art.BULLE, p[0].art)
    }

    @Test
    fun namenInDeutschUndEnglisch() {
        val alle = Branchenphase.REGIONEN.flatMap { it.liste }
        for (e in alle) {
            assertTrue(e.symbol, e.de.isNotBlank() && e.en.isNotBlank())
            assertEquals(e.de, Branchenphase.name(alle, e.symbol, false))
            assertEquals(e.en, Branchenphase.name(alle, e.symbol, true))
        }
        assertEquals("XYZ", Branchenphase.name(Branchenphase.EUROPA, "XYZ", false))
    }

    @Test
    fun baerZuerstDannKorrekturDannBulle() {
        val liste = listOf(
            Branchenphase.Eintrag("A", "A", "A"), Branchenphase.Eintrag("B", "B", "B"),
            Branchenphase.Eintrag("C", "C", "C"), Branchenphase.Eintrag("D", "D", "D"),
        )
        val kurse = mapOf(
            // Bulle: steigt stetig
            "A" to reihe { 100.0 + it },
            // Bulle mit Korrektur: steigt auf 200, faellt auf 175 (-12,5 %)
            "B" to reihe { if (it < 100) 100.0 + it else 200.0 - (it - 100) * 25.0 / 199 },
            // Baer: steigt auf 200, faellt auf 100
            "C" to reihe { if (it < 100) 100.0 + it else 200.0 - (it - 100) * 100.0 / 199 },
            // Baer, weniger tief: faellt auf 150 (-25 %)
            "D" to reihe { if (it < 100) 100.0 + it else 200.0 - (it - 100) * 50.0 / 199 },
        )
        val p = Branchenphase.phasen(liste, kurse)
        assertEquals(listOf("C", "D", "B", "A"), p.map { it.schluessel })
        assertEquals(Marktphase.Art.BAER, p[0].art)
        assertTrue(p[2].korrektur)
        assertEquals(Marktphase.Art.BULLE, p[3].art)
    }

    @Test
    fun ohneKurseOderZuKurzKeinEintrag() {
        val liste = listOf(Branchenphase.Eintrag("A", "A", "A"), Branchenphase.Eintrag("B", "B", "B"))
        val p = Branchenphase.phasen(liste, mapOf("A" to reihe { 100.0 + it }, "B" to (0 until 10).map { it * tag to 1.0 }))
        assertEquals(listOf("A"), p.map { it.schluessel })
    }
}
