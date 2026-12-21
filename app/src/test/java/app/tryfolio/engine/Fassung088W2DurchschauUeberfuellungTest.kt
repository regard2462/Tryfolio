package app.tryfolio.engine

import app.tryfolio.engine.Einflussverzeichnis.Bestand
import app.tryfolio.engine.Einflussverzeichnis.Wertbild
import app.tryfolio.engine.WirkungsDurchschau.EtfAnteil
import app.tryfolio.market.Gesamt13f
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Portfolio look-through in the impact network and 13F crowding (0.88 wave 2).
class Fassung088W2DurchschauUeberfuellungTest {

    // ---- impact network: look-through

    private fun wb(s: String, n: String?) = Wertbild(s, "TECH", "DE", "DE")
    private fun direkt(s: String, g: Double) = Bestand(Wertbild(s, "TECH", "DE", "DE"), s, g)

    @Test fun direkteAktieMitBoersenendungUndEtfAnteilZaehlenEinmal() {
        // SAP.DE directly with 5 percent, the same company as SAP in an ETF with 2 percent of the portfolio: one position with 7 percent
        val r = WirkungsDurchschau.zusammenfuehren(listOf(direkt("SAP.DE", 0.05)), listOf(EtfAnteil("SAP", "SAP SE", 0.02)), wertbild = ::wb)
        assertEquals(1, r.size)
        assertEquals("SAP.DE", r.single().wert.symbol)
        assertEquals(0.07, r.single().gewicht, 1e-9)
        assertEquals(0.02, r.single().ueberEtf, 1e-9)
    }

    @Test fun firmaNurUeberEtfBekommtEigenenEintrag() {
        val r = WirkungsDurchschau.zusammenfuehren(listOf(direkt("SAP.DE", 0.05)), listOf(EtfAnteil("NVDA", "NVIDIA", 0.03)), wertbild = ::wb)
        assertEquals(setOf("SAP.DE", "NVDA"), r.map { it.wert.symbol }.toSet())
        val nv = r.first { it.wert.symbol == "NVDA" }
        assertEquals(0.03, nv.gewicht, 1e-9)
        assertEquals(0.03, nv.ueberEtf, 1e-9)
        assertEquals(0.05, r.first { it.wert.symbol == "SAP.DE" }.gewicht, 1e-9)
        assertEquals(0.0, r.first { it.wert.symbol == "SAP.DE" }.ueberEtf, 1e-9)
    }

    @Test fun mehrereEtfZeilenDerselbenFirmaAddieren() {
        val r = WirkungsDurchschau.zusammenfuehren(emptyList(), listOf(EtfAnteil("NVDA", "NVIDIA", 0.03), EtfAnteil("NVDA", "NVIDIA", 0.01)), wertbild = ::wb)
        assertEquals(1, r.size)
        assertEquals(0.04, r.single().gewicht, 1e-9)
        assertEquals(0.04, r.single().ueberEtf, 1e-9)
    }

    @Test fun zweiNotierungenDerselbenFirmaTragenDenEtfAnteilEinmal() {
        val r = WirkungsDurchschau.zusammenfuehren(
            listOf(direkt("SAP.DE", 0.05), direkt("SAP", 0.01)), listOf(EtfAnteil("SAP", "SAP SE", 0.02)), wertbild = ::wb,
        )
        // Sum of all positions: 0.05 + 0.01 + 0.02, the ETF share is counted with the larger one
        assertEquals(0.08, r.sumOf { it.gewicht }, 1e-9)
        assertEquals(0.02, r.sumOf { it.ueberEtf }, 1e-9)
        assertEquals(0.02, r.first { it.wert.symbol == "SAP.DE" }.ueberEtf, 1e-9)
    }

    @Test fun nullUndUnendlichBleibenDraussen() {
        val r = WirkungsDurchschau.zusammenfuehren(
            emptyList(), listOf(EtfAnteil("A", "A", 0.0), EtfAnteil("B", "B", Double.NaN), EtfAnteil("C", "C", Double.POSITIVE_INFINITY)), wertbild = ::wb,
        )
        assertTrue(r.isEmpty())
    }

    @Test fun etfAnteilSummiertUeberEtf() {
        val r = WirkungsDurchschau.zusammenfuehren(listOf(direkt("SAP.DE", 0.05)), listOf(EtfAnteil("SAP", "SAP SE", 0.02), EtfAnteil("ASML", "ASML", 0.01)), wertbild = ::wb)
        assertEquals(0.03, WirkungsDurchschau.etfAnteil(r), 1e-9)
    }

    @Test fun durchschauWirkungWirdUebernommen() {
        val w = listOf(
            Durchschau.Wirkung("SAP", "SAP SE", 0.05, 0.02, listOf("EXS1")),
            Durchschau.Wirkung("ASML", "ASML", 0.0, 0.01, listOf("EXS1")),
            Durchschau.Wirkung("X", "X", 0.04, 0.0, emptyList()),
        )
        val a = WirkungsDurchschau.ausDurchschau(w)
        assertEquals(listOf("SAP", "ASML"), a.map { it.symbol })
        assertEquals(0.02, a.first().ueberEtf, 1e-9)
    }

    // ---- 13F crowding

    private fun wert(k: String, h: Int, hv: Int, w: Double = 1e9, top: List<Double> = emptyList(), sonder: Boolean = false) = Gesamt13f.Wert(
        k, k, h, hv, 0, 0, 0, 0, w, 1.0, 1.0, 1.0, 0.0,
        top.map { Gesamt13f.Halter("H", 1.0, it, null) }, sonder,
    )

    private fun datei(vararg w: Gesamt13f.Wert, melder: Int = 1000, vorher: Int = 1000) =
        Gesamt13f.Datei("2026-09-30", "2026-06-30", "2026-12-04", melder, vorher, 900, w.associateBy { it.kuerzel })

    @Test fun belegungVeraenderungUndKonzentration() {
        val a = wert("A", 600, 580, 1000.0, listOf(200.0, 150.0, 100.0, 50.0, 30.0))
        val d = datei(a, melder = 1000, vorher = 1000)
        val u = Ueberfuellung13f.rechnen(d, a)!!
        assertEquals(0.6, u.belegung, 1e-9)
        assertEquals(0.58, u.vorher!!, 1e-9)
        assertEquals(2.0, u.aenderungPunkte!!, 1e-9)
        assertEquals(0.53, u.konzentration!!, 1e-9)
    }

    @Test fun rangUndStufeNachAnteilDerWerte() {
        // 100 comparable securities with 50 to 149 holders
        val alle = (0 until 100).map { wert("W$it", 50 + it, 50 + it) }
        val d = datei(*alle.toTypedArray(), melder = 1000)
        val spitze = Ueberfuellung13f.rechnen(d, alle.last())!!
        assertEquals(1, spitze.rang)
        assertEquals(100, spitze.von)
        assertEquals(Ueberfuellung13f.Stufe.SEHR_DICHT, spitze.stufe)
        // Rank 10 of 100: top 10 percent
        val zehnter = Ueberfuellung13f.rechnen(d, alle[90])!!
        assertEquals(10, zehnter.rang)
        assertEquals(Ueberfuellung13f.Stufe.DICHT, zehnter.stufe)
        // Rank 11: normal
        assertEquals(Ueberfuellung13f.Stufe.NORMAL, Ueberfuellung13f.rechnen(d, alle[89])!!.stufe)
        // The last one
        assertEquals(100, Ueberfuellung13f.rechnen(d, alle.first())!!.rang)
    }

    @Test fun gleichVieleHalterTeilenSichDenRang() {
        val a = wert("A", 100, 100)
        val b = wert("B", 100, 100)
        val c = wert("C", 50, 50)
        val d = datei(a, b, c)
        assertEquals(1, Ueberfuellung13f.rechnen(d, a)!!.rang)
        assertEquals(1, Ueberfuellung13f.rechnen(d, b)!!.rang)
        assertEquals(3, Ueberfuellung13f.rechnen(d, c)!!.rang)
    }

    @Test fun kleineWerteHabenKeinenRangUndSonderfaelleKeineZeile() {
        val klein = wert("K", 10, 12)
        val gross = wert("G", 200, 200)
        val sonder = wert("S", 300, 0, sonder = true)
        val d = datei(klein, gross, sonder)
        val k = Ueberfuellung13f.rechnen(d, klein)!!
        assertNull(k.rang)
        assertEquals(Ueberfuellung13f.Stufe.NORMAL, k.stufe)
        assertNull(Ueberfuellung13f.rechnen(d, sonder))
        // Special cases and small values are not counted in the comparison
        assertEquals(1, Ueberfuellung13f.rechnen(d, gross)!!.von)
    }

    @Test fun ohneVorquartalKeineVeraenderung() {
        val neu = wert("N", 100, 0)
        val u = Ueberfuellung13f.rechnen(datei(neu), neu)!!
        assertNull(u.vorher)
        assertNull(u.aenderungPunkte)
        assertNull(Ueberfuellung13f.rechnen(null, neu))
        assertNull(Ueberfuellung13f.rechnen(datei(neu), null))
    }

    @Test fun konzentrationBrauchtMindestensDreiHalter() {
        val a = wert("A", 100, 100, 1000.0, listOf(500.0, 100.0))
        assertNull(Ueberfuellung13f.rechnen(datei(a), a)!!.konzentration)
    }

    @Test fun mitgelieferteDateiRechnetPlausibel() {
        val f = listOf("src/main/assets/${Gesamt13f.DATEI}", "../app/src/main/assets/${Gesamt13f.DATEI}").map { File(it) }.first { it.exists() }
        val d = Gesamt13f.lesen(f.readText())
        assertNotNull(d)
        val u = Ueberfuellung13f.rechnen(d, Gesamt13f.fuer(d, "AAPL"))!!
        assertTrue(u.belegung in 0.3..1.0)
        assertTrue(u.rang!! <= 20)
        assertEquals(Ueberfuellung13f.Stufe.SEHR_DICHT, u.stufe)
        assertTrue(u.konzentration!! in 0.05..0.9)
        // A rarely held security is at the bottom
        val klein = d!!.werte.values.filter { it.halter in 50..80 && !it.sonder }.first()
        assertEquals(Ueberfuellung13f.Stufe.NORMAL, Ueberfuellung13f.rechnen(d, klein)!!.stufe)
    }
}
