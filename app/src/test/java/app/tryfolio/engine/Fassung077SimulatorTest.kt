package app.tryfolio.engine

import app.tryfolio.engine.InsiderSimulator.Betrag
import app.tryfolio.engine.InsiderSimulator.Je
import app.tryfolio.engine.InsiderSimulator.Regeln
import app.tryfolio.market.SecInsider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// [0.77] Insider simulator: clusters by adjustable rules and their return against the S&P 500.
class Fassung077SimulatorTest {

    private fun kauf(k: String, person: String, tag: String, wert: Double, rolle: String = "S") =
        SecInsider.Geschaeft(a = "$k-$person-$tag", k = k, e = "$k Inc.", p = person, r = rolle, kauf = true, d = tag, f = tag, wert = wert)

    // Three buyers within eight days, then a single purchase a month later
    private val xyz = listOf(
        kauf("XYZ", "A1", "2025-07-01", 20_000.0), kauf("XYZ", "A2", "2025-07-05", 30_000.0),
        kauf("XYZ", "A3", "2025-07-08", 40_000.0, rolle = "N"), kauf("XYZ", "A4", "2025-08-01", 10_000.0),
    )

    private fun tage(k: List<InsiderSimulator.Cl>) = k.map { it.tag }

    @Test(timeout = 20_000)
    fun standardregelFindetDenClusterAmMeldetagDesDrittenKaeufers() {
        val c = InsiderSimulator.cluster(xyz, InsiderSimulator.STANDARD)
        assertEquals(listOf("2025-07-08"), tage(c))
        assertEquals(3, c.single().insider)
        assertEquals(90_000.0, c.single().betrag, 0.0)
        assertTrue(InsiderSimulator.STANDARD.standard)
    }

    @Test(timeout = 20_000)
    fun mindestzahlUndFenster() {
        // two insiders: the cluster already forms on 5 July, 8 July falls within the 90-day lock
        assertEquals(listOf("2025-07-05"), tage(InsiderSimulator.cluster(xyz, Regeln(mindest = 2))))
        assertEquals(listOf("2025-07-01"), tage(InsiderSimulator.cluster(xyz, Regeln(mindest = 1))))
        // five-day window: on 8 July only two buyers (5th and 8th)
        assertTrue(InsiderSimulator.cluster(xyz, Regeln(fenster = 5)).isEmpty())
        assertEquals(listOf("2025-07-05"), tage(InsiderSimulator.cluster(xyz, Regeln(mindest = 2, fenster = 5))))
        assertTrue(InsiderSimulator.cluster(xyz, Regeln(mindest = 4)).isEmpty())
    }

    @Test(timeout = 20_000)
    fun rolleBetragJeKaufUndJeCluster() {
        // management only: the major shareholder (N) drops out, with three buyers no cluster remains
        assertTrue(InsiderSimulator.cluster(xyz, Regeln(nurFuehrung = true)).isEmpty())
        assertEquals(listOf("2025-07-05"), tage(InsiderSimulator.cluster(xyz, Regeln(mindest = 2, nurFuehrung = true))))
        // per purchase from 25,000: the purchase of 1 July does not count
        assertTrue(InsiderSimulator.cluster(xyz, Regeln(betrag = Betrag(Je.KAUF, 25_000.0))).isEmpty())
        assertEquals(listOf("2025-07-08"), tage(InsiderSimulator.cluster(xyz, Regeln(mindest = 2, betrag = Betrag(Je.KAUF, 25_000.0)))))
        // per cluster: sum of the purchases in the window
        assertEquals(listOf("2025-07-08"), tage(InsiderSimulator.cluster(xyz, Regeln(betrag = Betrag(Je.CLUSTER, 90_000.0)))))
        assertTrue(InsiderSimulator.cluster(xyz, Regeln(betrag = Betrag(Je.CLUSTER, 250_000.0))).isEmpty())
    }

    // Prices from 1 June 2025 on, every day: stock 100 + t, index 1000 + 2 t
    private val t0 = LocalDate.parse("2025-06-01").toEpochDay()

    private fun reihe(tage: Int, start: Double, steigung: Double) =
        KongressAuswertung.Kurse.aus((0 until tage).associate { (t0 + it) to start + steigung * it })

    private val aktie = reihe(500, 100.0, 1.0)
    private val index = reihe(500, 1000.0, 2.0)

    private fun rechnen(r: Regeln, kurse: (String) -> KongressAuswertung.Kurse? = { aktie }, ix: KongressAuswertung.Kurse? = index) =
        InsiderSimulator.rechnen(InsiderSimulator.cluster(xyz, r), kurse, ix, r, "2026-09-30", "2025-04-01")

    @Test(timeout = 20_000)
    fun renditeGegenDenIndex() {
        val e = rechnen(InsiderSimulator.STANDARD)!!
        // Entry on 9 July (day 38) at 138, after 60 trading days 198; index 1076 and 1196
        assertEquals(198.0 / 138.0 - 1, e.rendite, 1e-4)
        assertEquals(1196.0 / 1076.0 - 1, e.index, 1e-4)
        assertEquals(1.0, e.treffer, 0.0)
        assertEquals(1, e.ausgewertet)
        assertEquals(60, e.halten)
        assertEquals(listOf(2025), e.jahre.map { it.j })
        assertEquals("XYZ", e.bester.k)
        assertEquals(21, e.kurve.size)
        assertEquals(60.0, e.kurve.last()[0], 0.0)
        assertEquals(0.0, e.kurve.first()[1], 0.0)
    }

    @Test(timeout = 20_000)
    fun haltedauerKurveUndKosten() {
        assertEquals(21, rechnen(Regeln(halten = 20))!!.kurve.size)
        val l = rechnen(Regeln(halten = 250))!!.kurve
        assertEquals(250.0, l.last()[0], 0.0)
        assertEquals(240.0, l[l.size - 2][0], 0.0)
        // one percent per buy and sell, only for the stock
        val netto = rechnen(Regeln(kosten = 1.0))!!
        assertEquals((198.0 / 138.0) * 0.99 / 1.01 - 1, netto.rendite, 1e-4)
        assertEquals(1196.0 / 1076.0 - 1, netto.index, 1e-4)
        assertTrue(netto.rendite < rechnen(InsiderSimulator.STANDARD)!!.rendite)
        assertEquals(-0.01980, InsiderSimulator.nachKosten(0.0, 0.01), 1e-4)
    }

    @Test(timeout = 20_000)
    fun ohneKurseOffenUndOhneIndex() {
        // Prices for only 90 days: 60 trading days after 9 July suffice, 120 do not
        val kurz = reihe(120, 100.0, 1.0)
        val kurzIx = reihe(120, 1000.0, 2.0)
        assertNotNull(rechnen(InsiderSimulator.STANDARD, { kurz }, kurzIx))
        assertNull(rechnen(Regeln(halten = 120), { kurz }, kurzIx))
        // Stock without prices
        assertNull(rechnen(InsiderSimulator.STANDARD, { null }))
        // without an index no calculation
        assertNull(rechnen(InsiderSimulator.STANDARD, ix = null))
        val m = InsiderSimulator.rechnen(
            InsiderSimulator.cluster(xyz + listOf(kauf("ABC", "B1", "2025-07-02", 1.0e5)), Regeln(mindest = 1)),
            { s -> if (s == "XYZ") aktie else null }, index, Regeln(mindest = 1), "2026-09-30", "2025-04-01",
        )!!
        assertEquals(1, m.ohneKurse)
        assertEquals(1, m.ausgewertet)
        assertEquals(2, m.cluster)
    }
}
