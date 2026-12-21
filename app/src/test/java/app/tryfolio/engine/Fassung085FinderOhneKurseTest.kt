package app.tryfolio.engine

import app.tryfolio.engine.FinderTop20.Datei
import app.tryfolio.engine.FinderTop20.Ende
import app.tryfolio.engine.FinderTop20.Kopf
import app.tryfolio.engine.FinderTop20.Stichtag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// review Top 20 without prices in the file: status of the end of data from the stored
// returns, the app recalculates the prices of the stocks from its price series.
class Fassung085FinderOhneKurseTest {

    private fun tag(d: String) = LocalDate.parse(d).toEpochDay()

    private fun stichtag(t: String = "2025-01-31", kauf: String = "2025-02-03") = Stichtag(
        t = t, kauf = kauf, ph = "C", soll = 500, gem = 450, bew = 440, ana = 95, dat = listOf(90, 80, 95, 100),
        k = listOf("AAA", "BBB"), p = listOf(700, 650), b = listOf(70, 80, 50, 65, 70, 80, 50, 65),
        ik = listOf(100.0, 50.0), ks = 1000.0, km = 100.0, r = listOf(0.2, 0.1, 0.05, 0.12), qp = listOf(1100, 1250), qs = listOf(1050, 1200),
    )

    private fun kopf(mit: Boolean = false) = Kopf(
        stand = "2026-11-24", bis = "2026-11-23", mitgliederStand = "2026-08-18", gewichte = mapOf("BEWERTUNG" to 25.0), bereiche = listOf("BEWERTUNG"),
        vergleich = mapOf("spx" to "^SP500TR", "msci" to "URTH"), kostenKauf = 10.0, phasen = mapOf("B" to 0.7, "C" to 0.85),
        vergleichEnde = if (mit) mapOf("spx" to Ende(1200.0, 600.0, "2026-11-23")) else emptyMap(),
        werte = if (mit) mapOf("AAA" to Ende(150.0, 120.0, "2026-11-23")) else emptyMap(),
    )

    @Test fun ohneKurseLaesstEndwerteUndIndexwerteWeg() {
        val d = FinderTop20.ohneKurse(Datei(kopf(mit = true), listOf(stichtag())))
        assertTrue(d.kopf.werte.isEmpty())
        assertTrue(d.kopf.vergleichEnde.isEmpty())
        val s = d.stichtage.single()
        assertTrue(s.ik.isEmpty())
        assertNull(s.ks)
        assertNull(s.km)
        // portfolio, average, portfolio series and list stay; return and series of the comparison indices are missing
        assertEquals(listOf(0.2, null, null, 0.12), s.r)
        assertEquals(listOf(1100, 1250), s.qp)
        assertTrue(s.qs.isEmpty() && s.qm.isEmpty())
        assertEquals(listOf("AAA", "BBB"), s.k)
        val text = FinderTop20.schreiben(d)
        assertFalse(text.contains("\"werte\""))
        assertFalse(text.contains("\"vergleichEnde\""))
        assertFalse(text.contains("\"ik\""))
        assertFalse(text.contains("\"qs\""))
        assertEquals(d, FinderTop20.lesen(text))
    }

    // index series as from the app's price fetches: S&P 500 TR +10 %, MSCI World +5 % up to the end of data
    private fun indizes(d: Datei) = FinderTop20.indizesErgaenzen(
        d, reihe("2025-02-01" to 1000.0, "2026-11-23" to 1100.0), reihe("2025-02-01" to 100.0, "2026-11-23" to 105.0),
    )

    @Test fun heuteRechnetOhneEndwerteMitDenGespeichertenRenditen() {
        val roh = FinderTop20.ohneKurse(Datei(kopf(), listOf(stichtag())))
        assertNull(FinderTop20Ansicht.heute(roh, emptyMap()).getValue("2025-01-31").spx)
        val d = indizes(roh)
        val h = FinderTop20Ansicht.heute(d, emptyMap()).getValue("2025-01-31")
        assertEquals(1.2, h.depot!!, 1e-9)
        assertEquals(1.1, h.spx!!, 1e-9)
        assertEquals(1.05, h.msci!!, 1e-9)
        assertEquals(0.1, h.diff!!, 1e-9)
        // even with today's prices it stays at the status of the end of data as long as there are no final values
        val live = FinderTop20Ansicht.heute(d, mapOf("AAA" to 999.0, "^SP500TR" to 5000.0)).getValue("2025-01-31")
        assertEquals(1.2, live.depot!!, 1e-9)
        assertEquals(d.kopf.bis, FinderTop20Ansicht.wirksamesEnde(d, emptyMap(), tag("2026-12-31")))
    }

    private fun reihe(vararg p: Pair<String, Double>) = p.map { (t, v) -> FinderTop20Ansicht.ms(tag(t)) to v }

    @Test fun laufzeitSchreibtDenStandDesDatenendesMitDenReihenDerAppFort() {
        val d = FinderTop20.ohneKurse(Datei(kopf(), listOf(stichtag())))
        val s = d.stichtage.single()
        val reihen = mapOf(
            "AAA" to reihe("2025-02-03" to 100.0, "2026-11-23" to 140.0, "2026-11-27" to 154.0),
            "BBB" to reihe("2025-02-03" to 50.0, "2026-11-23" to 50.0, "2026-11-27" to 50.0),
            "^SP500TR" to reihe("2025-02-03" to 1000.0, "2026-11-23" to 1100.0, "2026-11-27" to 1210.0),
            "URTH" to reihe("2025-02-03" to 100.0, "2026-11-23" to 105.0, "2026-11-27" to 105.0),
        )
        val l = FinderTop20Ansicht.laufzeit(d, s, reihen)!!
        // end of data from the file (1.2), then the rise of the stocks since the end of data, weighted by their value there:
        // (1.54 + 1.0) divided by (1.4 + 1.0)
        assertEquals(1.2 * (2.54 / 2.4), l.heute.depot!!, 1e-9)
        assertEquals(1.1 * (1210.0 / 1100.0), l.heute.spx!!, 1e-9)
        assertEquals(1.05 * 1.0, l.heute.msci!!, 1e-9)
        assertEquals(tag("2026-11-27"), l.ende)
        assertEquals(listOf("AAA", "BBB"), l.zeilen.map { it.symbol })
        // rows: ratio to the purchase up to the end of the series
        assertEquals(1.54 / 2.54, l.zeilen[0].gewicht!!, 1e-9)
        assertEquals(0.54, l.zeilen[0].rendite!!, 1e-9)
        assertEquals(1.54 - 1.1 * (1210.0 / 1100.0), l.zeilen[0].differenz!!, 1e-9)
        assertEquals(0.0, l.zeilen[1].rendite!!, 1e-9)
        assertEquals(70.0, l.zeilen[0].punkte, 1e-9)
    }

    @Test fun laufzeitOhneKursAmDatenendeBleibtBeimStandDerDatei() {
        val d = FinderTop20.ohneKurse(Datei(kopf(), listOf(stichtag())))
        val s = d.stichtage.single()
        // only points on the purchase date and at the end, none near the end of data: no rise known
        val reihen = mapOf(
            "AAA" to reihe("2025-02-03" to 100.0, "2026-11-27" to 150.0),
            "^SP500TR" to reihe("2025-02-03" to 1000.0, "2026-11-27" to 1200.0),
        )
        val l = FinderTop20Ansicht.laufzeit(d, s, reihen)!!
        assertEquals(1.2, l.heute.depot!!, 1e-9)
        // without index in the file: ratio of the series from the purchase date to its end
        assertEquals(1.2, l.heute.spx!!, 1e-9)
        assertNull(l.heute.msci)
        assertEquals(0.5, l.zeilen[0].rendite!!, 1e-9)
    }

    @Test fun laufzeitLaesstWerteOhneKursAmKauftagWegUndGibtNullOhneAlle() {
        val d = FinderTop20.ohneKurse(Datei(kopf(), listOf(stichtag())))
        val s = d.stichtage.single()
        val reihen = mapOf(
            "AAA" to reihe("2025-02-03" to 100.0, "2026-11-23" to 200.0, "2026-11-27" to 200.0),
            // BBB listed only long after the purchase date
            "BBB" to reihe("2025-06-01" to 10.0, "2026-11-23" to 20.0, "2026-11-27" to 20.0),
        )
        val l = FinderTop20Ansicht.laufzeit(d, s, reihen)!!
        assertNull(l.zeilen[1].rendite)
        assertNull(l.zeilen[1].gewicht)
        assertEquals(1.0, l.zeilen[0].gewicht!!, 1e-9)
        assertEquals(1.0 * 1.2, l.heute.depot!!, 1e-9)
        assertNull(FinderTop20Ansicht.laufzeit(d, s, emptyMap()))
        // last price before the purchase date too old: no price on the purchase date
        val z = FinderTop20Ansicht.laufzeit(d, s, mapOf("AAA" to reihe("2024-12-01" to 100.0, "2026-11-27" to 200.0)))!!
        assertNull(z.zeilen[0].rendite)
    }

    @Test fun mitgelieferteDateiHatKeineKurseAberAlleStichtageLassenSichBewerten() {
        val f = listOf("src/main/assets/indikatoren/finder_top20.json", "../app/src/main/assets/indikatoren/finder_top20.json").map { File(it) }.first { it.exists() }
        val roh = FinderTop20.lesen(f.readText(Charsets.UTF_8))
        assertNotNull(roh)
        roh!!
        assertTrue(roh.kopf.werte.isEmpty() && roh.kopf.vergleichEnde.isEmpty())
        // no values of the comparison indices in the file
        assertTrue(roh.stichtage.all { it.qs.isEmpty() && it.qm.isEmpty() && it.r.getOrNull(1) == null && it.r.getOrNull(2) == null })
        assertFalse(f.readText(Charsets.UTF_8).contains("\"qs\""))
        // daily series from the first purchase date to the end of data
        val von = roh.stichtage.minOf { it.kaufTag } - 3
        val tage = (von..tag(roh.kopf.bis))
        val d = FinderTop20.indizesErgaenzen(
            roh, tage.map { FinderTop20Ansicht.ms(it) to 1000.0 + (it - von) }, tage.map { FinderTop20Ansicht.ms(it) to 100.0 + (it - von) * 0.05 },
        )
        val h = FinderTop20Ansicht.heute(d, emptyMap())
        assertEquals(d.stichtage.size, h.size)
        assertTrue(h.values.all { it.depot != null && it.spx != null })
        val kern = FinderTop20Ansicht.kern(d.stichtage, h, d.kopf.bis)
        assertEquals(d.stichtage.size, kern.anzahl)
        assertNotNull(kern.mittelProJahr)
        // like the summary from the returns of the file
        val z = FinderTop20.zusammenfassen(d.stichtage, d.kopf.bis)
        assertEquals(z.anzahl, kern.anzahl)
        assertEquals(z.schlagen, kern.schlagen)
    }

    @Test fun indizesErgaenzenRechnetRenditeUndReiheWieDasWerkzeug() {
        val roh = FinderTop20.ohneKurse(Datei(kopf(), listOf(stichtag())))
        val spx = reihe("2025-02-01" to 1000.0, "2025-05-03" to 1050.0, "2026-11-23" to 1100.0)
        val d = FinderTop20.indizesErgaenzen(roh, spx, null)
        val s = d.stichtage.single()
        assertEquals(0.1, s.r[1]!!, 1e-9)
        assertNull(s.r[2])
        assertEquals(0.2, s.r[0]!!, 1e-9)
        assertEquals(0.12, s.r[3]!!, 1e-9)
        // grid: every three months after the purchase, plus the end of data; value times 1000
        val gi = FinderTop20.gitter(s.kaufTag, tag("2026-11-23"))
        assertEquals(gi.size, s.qs.size)
        assertEquals(1050, s.qs.first())
        assertEquals(1100, s.qs.last())
        assertTrue(s.qm.isEmpty())
        // without series everything stays as it is
        assertEquals(roh, FinderTop20.indizesErgaenzen(roh, null, null))
    }
}
