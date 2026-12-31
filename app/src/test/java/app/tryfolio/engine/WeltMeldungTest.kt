package app.tryfolio.engine

import app.tryfolio.data.Settings
import app.tryfolio.engine.Einflussverzeichnis.Bestand
import app.tryfolio.engine.Einflussverzeichnis.Wertbild
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Notification "Betrifft dein Depot" (affects your portfolio): sparing and only for named securities in the portfolio.
class WeltMeldungTest {
    private fun fileOf(name: String): String =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText()

    private val index by lazy { Einflussverzeichnis.buildIndex(fileOf(WeltDaten.EINFLUSS), fileOf(WeltDaten.ROHSTOFFE)) }
    private val heute = LocalDate.of(2026, 11, 10).toEpochDay()

    private val nvidia = Bestand(Wertbild("NVDA", "HALBLEITER", "US", "US"), "NVIDIA", 0.20)
    private val tsm = Bestand(Wertbild("TSM", "HALBLEITER", "TW", "TW"), "TSMC", 0.10)
    private val vw = Bestand(Wertbild("VOW3.DE", "FAHRZEUGE", "DE", "DE"), "Volkswagen", 0.30)
    private val intel = Bestand(Wertbild("INTC", "HALBLEITER", "US", "US"), "Intel", 0.05)

    private fun situationOf(abw: Double, vn: Double = 100.0) = Engpaesse.Lage(vn * (1 + abw / 100), 0.0, 0.0, vn, null, null)
    private fun overviewOf(vararg l: Pair<String, Engpaesse.Lage>) = Engpaesse.Uebersicht(0L, 20_000, l.toMap())

    @Test(timeout = 20_000)
    fun eventsOrderedByStrength() {
        val u = overviewOf("chokepoint11" to situationOf(-35.0), "chokepoint6" to situationOf(-60.0), "chokepoint1" to situationOf(-10.0), "chokepoint3" to situationOf(-80.0, vn = 3.0))
        val sp = mapOf("TWN" to Spannungen.Wert(0L, "TWN", 100, 3.0, 20_000), "UKR" to Spannungen.Wert(0L, "UKR", 100, 1.4, 20_000))
        val e = WeltMeldung.eventList(u, sp)
        // A decline below 20 % does not count, nor does too little traffic in the previous year or a factor below 2
        assertEquals(listOf("engpass:chokepoint6", "engpass:chokepoint11", "spannung:TWN"), e.map { it.groesse })
        assertTrue(e.zipWithNext().all { (a, b) -> a.staerke >= b.staerke })
        assertTrue(WeltMeldung.eventList(null, emptyMap()).isEmpty())
    }

    @Test(timeout = 20_000)
    fun reportsOnlyNamedStocksInPortfolio() {
        val e = WeltMeldung.eventList(overviewOf("chokepoint11" to situationOf(-35.0)), emptyMap())
        val m = WeltMeldung.pickFrom(index, e, listOf(nvidia, tsm, vw), WeltMeldung.Gemerkt(), heute)!!
        assertEquals("engpass:chokepoint11", m.ereignis.groesse)
        // NVIDIA and TSMC are named in the route's list, Volkswagen only via the sector
        assertEquals(listOf("NVIDIA", "TSMC"), m.namen)
        assertEquals(0, m.rest)
        // Only Volkswagen in the portfolio: affected but not named, so no notification
        assertNull(WeltMeldung.pickFrom(index, e, listOf(vw), WeltMeldung.Gemerkt(), heute))
        // Securities only on the watchlist (share 0) do not count
        assertNull(WeltMeldung.pickFrom(index, e, listOf(Bestand(nvidia.wert, "NVIDIA", 0.0)), WeltMeldung.Gemerkt(), heute))
    }

    @Test(timeout = 20_000)
    fun moreThanThreeNamesAreCounted() {
        val e = WeltMeldung.eventList(overviewOf("chokepoint11" to situationOf(-35.0)), emptyMap())
        val depot = listOf(
            nvidia, tsm, Bestand(Wertbild("VVSM.DE", "HALBLEITER", "DE", "DE"), "VanEck", 0.04),
            Bestand(Wertbild("SEC0.DE", "HALBLEITER", "DE", "DE"), "iShares", 0.03),
        )
        val m = WeltMeldung.pickFrom(index, e, depot, WeltMeldung.Gemerkt(), heute)!!
        assertEquals(3, m.namen.size)
        assertEquals(1, m.rest)
        assertEquals(listOf("NVIDIA", "TSMC", "VanEck"), m.namen)
    }

    @Test(timeout = 20_000)
    fun atMostOnePerDayAndEachEventOncePerMonth() {
        val e = WeltMeldung.eventList(
            overviewOf("chokepoint11" to situationOf(-35.0), "chokepoint5" to situationOf(-30.0)), emptyMap(),
        )
        val depot = listOf(nvidia, tsm, Bestand(Wertbild("MAERSK-B.CO", "VERKEHR", "DK", "DK"), "Maersk", 0.1))
        val m = WeltMeldung.pickFrom(index, e, depot, WeltMeldung.Gemerkt(), heute)!!
        val gemerkt = WeltMeldung.rememberIt(WeltMeldung.Gemerkt(), m, heute)
        // Nothing more on the same day
        assertNull(WeltMeldung.pickFrom(index, e, depot, gemerkt, heute))
        // The next day the other event, not the same again
        val zweite = WeltMeldung.pickFrom(index, e, depot, gemerkt, heute + 1)
        assertNotNull(zweite)
        assertTrue(zweite!!.ereignis.groesse != m.ereignis.groesse)
        // After 30 days the same event may come again
        val spaeter = WeltMeldung.pickFrom(index, e, depot, gemerkt, heute + 31)!!
        assertEquals(m.ereignis.groesse, spaeter.ereignis.groesse)
    }

    @Test(timeout = 20_000)
    fun oldEntriesLeaveStoredState() {
        val e = WeltMeldung.eventList(overviewOf("chokepoint11" to situationOf(-35.0)), emptyMap())
        val m = WeltMeldung.pickFrom(index, e, listOf(nvidia), WeltMeldung.Gemerkt(), heute)!!
        val alt = WeltMeldung.Gemerkt(heute - 60, mapOf("engpass:chokepoint1" to heute - 60))
        val neu = WeltMeldung.rememberIt(alt, m, heute)
        assertEquals(heute, neu.tag)
        assertEquals(setOf("engpass:chokepoint11"), neu.ids.keys)
        val l = WeltMeldung.readFrom(WeltMeldung.writeOut(neu))!!
        assertEquals(neu.ids, l.ids)
        assertNull(WeltMeldung.readFrom("kein json"))
    }

    @Test(timeout = 20_000)
    fun tensionAreaWithNamedStock() {
        val sp = mapOf("TWN" to Spannungen.Wert(0L, "TWN", 100, 2.5, 20_000))
        val e = WeltMeldung.eventList(null, sp)
        val m = WeltMeldung.pickFrom(index, e, listOf(intel, tsm, vw), WeltMeldung.Gemerkt(), heute)
        // The list of the Taiwan area names TSMC, Intel only via the sector
        assertNotNull(m)
        assertEquals(listOf("TSMC"), m!!.namen)
        assertEquals(Einflussverzeichnis.Typ.SPANNUNG, m.ereignis.typ)
    }

    @Test(timeout = 20_000)
    fun kindCanBeDisabled() {
        val s = Settings()
        assertTrue(Mitteilungsarten.an(s, Mitteilungsarten.Art.WELT))
        val aus = Mitteilungsarten.setTo(s, Mitteilungsarten.Art.WELT, false)
        assertFalse(Mitteilungsarten.an(aus, Mitteilungsarten.Art.WELT))
        assertEquals(setOf("welt"), Mitteilungsarten.blockedChannels(aus))
        assertTrue(Mitteilungsarten.an(Mitteilungsarten.setTo(aus, Mitteilungsarten.Art.WELT, true), Mitteilungsarten.Art.WELT))
        assertTrue(Mitteilungsarten.Art.WELT in Mitteilungsarten.kindsOf(false))
    }
}
