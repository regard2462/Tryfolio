package app.tryfolio.engine

import app.tryfolio.engine.Einflussverzeichnis.Art
import app.tryfolio.engine.Einflussverzeichnis.Bestand
import app.tryfolio.engine.Einflussverzeichnis.Wertbild
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Impact network: entries of a size, measured direction, order of the overview.
class WirkungsnetzTest {
    private fun fileOf(name: String): String =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText()

    private val index by lazy { Einflussverzeichnis.buildIndex(fileOf(WeltDaten.EINFLUSS), fileOf(WeltDaten.ROHSTOFFE)) }
    private val heute = LocalDate.of(2026, 11, 10).toEpochDay()

    private val nvidia = Bestand(Wertbild("NVDA", "HALBLEITER", "US", "US"), "NVIDIA", 0.20)
    private val vw = Bestand(Wertbild("VOW3.DE", "FAHRZEUGE", "DE", "DE"), "Volkswagen", 0.30)
    private val bank = Bestand(Wertbild("DBK.DE", "BANKEN", "DE", "DE"), "Deutsche Bank", 0.10)
    private val watch = Bestand(Wertbild("TSM", "HALBLEITER", "TW", "TW"), "TSMC", 0.0)

    private fun resultOf(f: Empfindlichkeit.Faktor, wert: Double, u: Empfindlichkeit.Urteil) = Empfindlichkeit.Ergebnis(
        553, 16800, 17400, 0.5, 0.4, 0.5 to 0.5, listOf(Empfindlichkeit.Koeffizient(f, wert, 5.0, wert to wert, 4.0 to 4.0, u)), emptyList(),
    )

    @Test(timeout = 20_000)
    fun chokepointHitsPortfolioAndWatchlist() {
        val e = Wirkungsnetz.entryFor(index, "engpass:chokepoint11", listOf(nvidia, vw, bank), listOf(watch), emptyMap(), heute)!!
        assertEquals(listOf("VOW3.DE", "NVDA"), e.depot.map { it.bestand.wert.symbol })
        assertEquals(listOf("TSM"), e.watchlist.map { it.bestand.wert.symbol })
        assertEquals(0.50, e.depotAnteil, 1e-9)
        assertEquals(3, e.treffer)
        // Without evidenced direction only "affected"
        assertTrue(e.depot.all { it.richtung == 0 && it.gemessen == null })
        assertTrue("TW" in e.laender && "CN" in e.laender)
        assertTrue("HALBLEITER" in e.branchen)
        assertTrue(e.belege.isNotEmpty())
        // Named security: derived via the route's list; vehicles only via the sector
        assertEquals(Einflussverzeichnis.ZielArt.WERT, e.depot.first { it.bestand.wert.symbol == "NVDA" }.kante.ziel.art)
        assertEquals(Einflussverzeichnis.ZielArt.BRANCHE, e.depot.first { it.bestand.wert.symbol == "VOW3.DE" }.kante.ziel.art)
    }

    @Test(timeout = 20_000)
    fun directionOnlyWhereSourcedOrMeasured() {
        // Oil -> oil and gas producers rise: direction is in the file (+1), airlines fall (-1)
        val xom = Bestand(Wertbild("XOM", "OEL_GAS", "US", "US"), "Exxon", 0.1)
        val dal = Bestand(Wertbild("DAL", "LUFTFAHRT", "US", "US"), "Delta", 0.1)
        val e = Wirkungsnetz.entryFor(index, "oel", listOf(xom, dal, vw), emptyList(), emptyMap(), heute)!!
        assertEquals(1, e.depot.first { it.bestand.wert.symbol == "XOM" }.richtung)
        assertEquals(-1, e.depot.first { it.bestand.wert.symbol == "DAL" }.richtung)
        assertEquals(0, e.depot.first { it.bestand.wert.symbol == "VOW3.DE" }.richtung)
        // An evidenced measurement against oil sets the direction and the kind "measured"
        val messungen = mapOf("VOW3.DE" to resultOf(Empfindlichkeit.Faktor.OEL, -0.3, Empfindlichkeit.Urteil.BELEGT))
        val m = Wirkungsnetz.entryFor(index, "oel", listOf(xom, dal, vw), emptyList(), messungen, heute)!!.depot.first { it.bestand.wert.symbol == "VOW3.DE" }
        assertEquals(-1, m.gemessen)
        assertEquals(-1, m.richtung)
        assertEquals(Art.GEMESSEN, m.art)
    }

    @Test(timeout = 20_000)
    fun onlySupportedMeasurementCounts() {
        assertEquals(1, Wirkungsnetz.measuredDirection(resultOf(Empfindlichkeit.Faktor.HALBLEITER, 1.0, Empfindlichkeit.Urteil.BELEGT), "halbleiter"))
        assertNull(Wirkungsnetz.measuredDirection(resultOf(Empfindlichkeit.Faktor.HALBLEITER, 1.0, Empfindlichkeit.Urteil.WECHSELT), "halbleiter"))
        assertNull(Wirkungsnetz.measuredDirection(resultOf(Empfindlichkeit.Faktor.HALBLEITER, 1.0, Empfindlichkeit.Urteil.NICHT_BELEGT), "halbleiter"))
        // Different factor measured: no evidence for this size
        assertNull(Wirkungsnetz.measuredDirection(resultOf(Empfindlichkeit.Faktor.GOLD, 1.0, Empfindlichkeit.Urteil.BELEGT), "halbleiter"))
        assertNull(Wirkungsnetz.measuredDirection(null, "oel"))
        // Sizes without proxy (programme, chokepoint) have no measurement
        assertNull(Wirkungsnetz.factorFor("programm:chips-us"))
        assertEquals(Empfindlichkeit.Faktor.KUPFER, Wirkungsnetz.factorFor("rohstoff:KUPFER"))
    }

    @Test(timeout = 20_000)
    fun countryAsVariable() {
        val e = Wirkungsnetz.entryFor(index, "land:DE", listOf(nvidia, vw, bank), listOf(watch), emptyMap(), heute)!!
        assertEquals(listOf("VOW3.DE", "DBK.DE"), e.depot.map { it.bestand.wert.symbol })
        assertTrue(e.watchlist.isEmpty())
        assertEquals(Einflussverzeichnis.Typ.LAND, e.groesse.typ)
        assertEquals(listOf("DE"), e.laender)
    }

    @Test(timeout = 20_000)
    fun unknownOrExpiredVariables() {
        assertNull(Wirkungsnetz.entryFor(index, "gibt-es-nicht", listOf(nvidia), emptyList(), emptyMap(), heute))
        val spaet = LocalDate.of(2030, 1, 1).toEpochDay()
        assertNull(Wirkungsnetz.entryFor(index, "programm:chips-us", listOf(nvidia), emptyList(), emptyMap(), spaet))
        assertNotNull(Wirkungsnetz.entryFor(index, "programm:chips-us", listOf(nvidia), emptyList(), emptyMap(), heute))
    }

    @Test(timeout = 20_000)
    fun overviewOrdersByPortfolioShare() {
        val u = Wirkungsnetz.overviewOf(index, listOf(nvidia, vw, bank), listOf(watch), emptyMap(), heute)
        val t = Wirkungsnetz.withHits(u)
        assertTrue(t.isNotEmpty())
        // Descending by portfolio share
        assertTrue(t.zipWithNext().all { (a, b) -> a.depotAnteil >= b.depotAnteil })
        // Sizes without hits are at the back and have none
        val ohne = u.filter { it.treffer == 0 }
        assertTrue(ohne.isNotEmpty())
        assertEquals(t.size, u.indexOfFirst { it.treffer == 0 })
        // The bank is hit by interest rates, not by Taiwan
        val zins = u.first { it.groesse.id == "zins" }
        assertEquals(listOf("DBK.DE"), zins.depot.map { it.bestand.wert.symbol })
        assertTrue(u.first { it.groesse.id == "engpass:chokepoint11" }.depot.none { it.bestand.wert.symbol == "DBK.DE" })
        // Commodity sizes without hits do not appear
        assertTrue(u.none { it.groesse.typ == Einflussverzeichnis.Typ.ROHSTOFF && it.treffer == 0 })
    }
}
