package app.tryfolio.ui

import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Werkzeugliste in Analytics: zehn Zeilen als Buendel, jedes Werkzeug in genau einem.
class Fassung080WerkzeugBuendelTest {
    private val buendel = WERKZEUG_GRUPPEN.flatMap { it.second }

    @Test
    fun zehnZeilenInDreiGruppen() {
        assertEquals(3, WERKZEUG_GRUPPEN.size)
        assertEquals(10, buendel.size)
        assertEquals(10, buendel.map { it.schluessel }.toSet().size)
    }

    @Test
    fun jedesWerkzeugStehtInGenauEinemBuendel() {
        val alle = buendel.flatMap { it.werkzeuge }
        // Nichts doppelt
        assertEquals(alle.size, alle.toSet().size)
        // Nichts fehlt: alle Werkzeuge und der Depotverlauf
        assertEquals(PortfolioTool.entries.map { it.name }.toSet() + WZ_VERLAUF, alle.toSet())
        assertEquals(alle, WERKZEUG_SCHLUESSEL)
        PortfolioTool.entries.forEach { t -> assertEquals(1, buendel.count { t.name in it.werkzeuge }) }
    }

    @Test
    fun startseiteJeWerkzeug() {
        PortfolioTool.entries.forEach { t ->
            val b = buendelVon(t)
            assertNotNull("ohne Buendel: $t", b)
            // Die Seite des Werkzeugs im Blatt ist seine Stelle im Buendel
            assertTrue(b!!.tools.indexOf(t) >= 0)
        }
        assertEquals(CHECK_SEITEN, buendelVon(PortfolioTool.SCENARIO)!!.tools)
        assertEquals(listOf(PortfolioTool.STUFEN, PortfolioTool.HAEUSER), buendelVon(PortfolioTool.HAEUSER)!!.tools)
        assertEquals(1, buendelVon(PortfolioTool.FINDER)!!.tools.size)
    }

    @Test
    fun nurDepotverlaufUndFinderStehenAllein() {
        val allein = buendel.filter { it.werkzeuge.size == 1 }.map { it.schluessel }.toSet()
        assertEquals(setOf(WZ_VERLAUF, PortfolioTool.FINDER.name), allein)
        assertTrue(buendel.first { it.schluessel == WZ_VERLAUF }.verlauf)
    }

    @Test
    fun titelUndUnterzeilenNichtLeerInDeUndEn() {
        for ((deutsch, s) in listOf(true to De, false to En)) {
            buendel.filter { it.werkzeuge.size > 1 }.forEach { b ->
                assertTrue("Titel ${b.schluessel}", s.dp("wb.${b.schluessel}").isNotBlank())
                b.tools.forEach { t ->
                    val name = if (t == PortfolioTool.CHECK) s.ptCheckRules else s.ptTitle(t.name)
                    assertTrue("Name $t", name.isNotBlank() && name != t.name)
                    assertTrue("Unterzeile $t", s.ptSubtitle(t.name).isNotBlank())
                }
                val unter = b.tools.joinToString(" · ") { t -> if (t == PortfolioTool.CHECK) s.ptCheckRules else s.ptTitle(t.name) }
                assertTrue(unter.isNotBlank())
                assertFalse(unter.contains('—') || unter.contains('?'))
            }
            // Einzelne Zeilen behalten ihre Unterzeile
            assertTrue(s.ptSubtitle(PortfolioTool.FINDER.name).isNotBlank())
            assertTrue(s.dvSubtitle.isNotBlank() && s.pvTitle.isNotBlank())
            assertTrue("sprache $deutsch", s.wzGruppeDepot.isNotBlank() && s.wzGruppePlanen.isNotBlank() && s.wzGruppeFinden.isNotBlank())
        }
        assertEquals("Depot-Check", De.dp("wb.DEPOTCHECK"))
        assertEquals("Portfolio check", En.dp("wb.DEPOTCHECK"))
    }

    @Test
    fun jedeZeileHatEinSymbolUndKeinSymbolDoppelt() {
        buendel.forEach { b ->
            assertTrue("ohne Symbol: ${b.schluessel}", b.symbol in WERKZEUG_SYMBOLE.keys && werkzeugFormen(b.symbol).isNotEmpty())
            // Das Symbol gehoert zu einem Werkzeug des Buendels
            assertTrue(b.symbol in b.werkzeuge)
        }
        assertEquals(buendel.size, buendel.map { it.symbol }.toSet().size)
    }

    @Test
    fun neuOeffnenVergisstDieGemerkteSeite() {
        letzteBuendelSeite.clear()
        letzteBuendelSeite["DEPOTCHECK"] = 3
        letzteBuendelSeite["RENDITE"] = 1
        buendelNeuOeffnen(PortfolioTool.CRASH.name)
        assertFalse("DEPOTCHECK" in letzteBuendelSeite)
        assertEquals(1, letzteBuendelSeite["RENDITE"])
        // Unbekannte Namen und der Depotverlauf lassen alles stehen
        buendelNeuOeffnen(WZ_VERLAUF)
        buendelNeuOeffnen(null)
        assertEquals(1, letzteBuendelSeite["RENDITE"])
        letzteBuendelSeite.clear()
    }

    @Test
    fun personenRechnenNurMitDenSeitenDieSieKoennen() {
        assertTrue(PERSONEN_ERLAUBT.containsAll(PERSONEN_WERKZEUGE))
        assertTrue(PERSONEN_ERLAUBT.containsAll(CHECK_SEITEN))
        // Rendite und Sparplan-Rueckblick brauchen das eigene Konto
        assertFalse(PortfolioTool.PERFORMANCE in PERSONEN_ERLAUBT)
        assertFalse(PortfolioTool.SPARPLAN in PERSONEN_ERLAUBT)
        // Jedes Personen-Werkzeug hat ein Buendel mit mindestens seiner eigenen Seite
        PERSONEN_WERKZEUGE.forEach { t -> assertTrue(buendelVon(t)!!.tools.any { it in PERSONEN_ERLAUBT }) }
    }
}
