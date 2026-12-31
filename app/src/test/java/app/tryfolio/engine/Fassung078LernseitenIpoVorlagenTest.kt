package app.tryfolio.engine

import app.tryfolio.engine.FinderVorlagen.Feld
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Learning pages „Wirkt das?“ (does it work?), IPO statistics and new finder presets with CSV [0.76]; invented values, offline.
class Fassung078LernseitenIpoVorlagenTest {

    private val TAG = 86_400_000L
    private val JETZT = 1_800_000_000_000L

    private fun fileOf(pfad: String): String {
        val kandidaten = listOf(File("src/main/assets/$pfad"), File("app/src/main/assets/$pfad"), File("../app/src/main/assets/$pfad"))
        return kandidaten.first { it.exists() }.readText()
    }

    // ------------------------------------------------------------ Insider cluster and IPO (bundled files)

    @Test
    fun clusterFileReadable() {
        val c = WirktDas.parseCluster(fileOf("copytrading/cluster.json"))
        assertNotNull(c)
        c!!
        assertEquals(60, c.halten)
        assertTrue(c.ausgewertet > 100)
        assertEquals(c.ausgewertet, c.jahre.sumOf { it.n })
        // The curve starts at zero and ends at the return after the holding period
        assertEquals(0.0, c.kurve.first()[1], 1e-9)
        assertEquals(c.halten.toDouble(), c.kurve.last()[0], 1e-9)
        assertEquals(c.rendite, c.kurve.last()[1], 1e-3)
        assertEquals(c.index, c.kurve.last()[2], 1e-3)
        assertTrue(c.treffer in 0.0..1.0)
    }

    @Test
    fun brokenClusterYieldsNull() {
        assertNull(WirktDas.parseCluster("{}"))
        assertNull(WirktDas.parseCluster("kein json"))
    }

    @Test
    fun ipoFileReadableAndTotal() {
        val i = WirktDas.parseIpoStudy(fileOf("lernen/ipo.json"))
        assertNotNull(i)
        i!!
        val g = WirktDas.ipoTotals(i)
        assertEquals(1980, g.von)
        assertEquals(2025, g.bis)
        // Ritter states 9,343 IPOs for 1980 to 2025
        assertEquals(9343, g.n)
        // Mean of the first days about 19 %, share with a loss on the first day about 16.5 %
        assertEquals(19.0, g.t1, 0.6)
        assertEquals(16.5, g.neg, 0.6)
        // 1999: 476 IPOs, 71.2 % on the first day
        val j99 = i.jahre.first { it.j == 1999 }
        assertEquals(476, j99.n)
        assertEquals(71.2, j99.t1, 1e-9)
        assertNull(i.jahre.first { it.j == 2025 }.m3)
    }

    @Test
    fun ipoTotalWeightedByCount() {
        val i = WirktDas.Ipo("", listOf(
            WirktDas.IpoJahr(2000, 100, 10.0, 10.0, m3 = -20.0),
            WirktDas.IpoJahr(2001, 300, 20.0, 30.0, m3 = 10.0),
            WirktDas.IpoJahr(2002, 50, 0.0, 0.0),
        ))
        val g = WirktDas.ipoTotals(i)
        assertEquals(450, g.n)
        assertEquals((1000.0 + 6000.0) / 450, g.t1, 1e-9)
        assertEquals((1000.0 + 9000.0) / 450, g.neg, 1e-9)
        assertEquals((-2000.0 + 3000.0) / 400, g.m3!!, 1e-9)
        assertEquals(0.5, g.m3Anteil!!, 1e-9)
    }

    // ------------------------------------------------------------ Option writer log

    private fun optionContract(strike: Double, geld: Double, verfallS: Long, iv: Double = 0.4) =
        Optionsanalyse.Kontrakt(false, strike, verfallS, geld, geld, geld + 0.05, 10, 100, iv)

    @Test
    fun bestPutByAnnualizedReturn() {
        val jetzt = JETZT
        val verfall = jetzt / 1000 + 30 * 86_400L
        // Price 100: the put at 90 yields 1.0 (1.11 %), the one at 95 yields 2.0 (2.1 %)
        val p = WirktDas.bestPut("AAA", 100.0, listOf(optionContract(90.0, 1.0, verfall), optionContract(95.0, 2.0, verfall)), jetzt)!!
        assertEquals(95.0, p.strike, 1e-9)
        assertEquals(2.0, p.praemie, 1e-9)
        assertEquals(verfall, p.verfall)
        assertEquals(2.0 / 95.0 * 365 / 30, p.jahr, 1e-9)
        assertNull(WirktDas.bestPut("AAA", 100.0, emptyList(), jetzt))
    }

    @Test
    fun nominalAgainstRealized() {
        val aufnahme = JETZT
        val verfall = aufnahme / 1000 + 30 * 86_400L
        fun put(s: String, strike: Double, praemie: Double, schluss: Double?) = WirktDas.Put(s, aufnahme, verfall, strike, praemie, strike * 1.05, praemie / strike * 365 / 30, schluss)
        // A expires worthless, B is exercised at 80 (loss 20 minus 2 premium), C open
        val liste = listOf(put("A", 100.0, 2.0, 110.0), put("B", 100.0, 2.0, 80.0), put("C", 100.0, 2.0, null))
        assertEquals(0.02, liste[0].realisiert!!, 1e-9)
        assertEquals(-0.18, liste[1].realisiert!!, 1e-9)
        assertNull(liste[2].realisiert)
        val b = WirktDas.balanceOf(liste)
        assertEquals(3, b.gesamt)
        assertEquals(1, b.offen)
        assertEquals(2, b.fertig)
        assertEquals(0.02, b.nominal!!, 1e-9)
        assertEquals((0.02 - 0.18) / 2, b.realisiert!!, 1e-9)
        assertEquals(0.5, b.verlustAnteil!!, 1e-9)
        assertEquals(-0.18, b.schlechtester!!, 1e-9)
        // per year: 30 days
        assertEquals(0.02 * 365 / 30, b.nominalJahr!!, 1e-9)
        assertEquals((0.02 - 0.18) / 2 * 365 / 30, b.realisiertJahr!!, 1e-9)
        assertNull(WirktDas.balanceOf(listOf(liste[2])).realisiertJahr)
    }

    @Test
    fun dueOnlyAfterExpiryDay() {
        val verfall = JETZT / 1000
        val p = WirktDas.Put("A", JETZT - 30 * TAG, verfall, 100.0, 2.0, 105.0, 0.3)
        assertTrue(!WirktDas.dueOnes(p, JETZT + 10 * 3_600_000L))
        assertTrue(WirktDas.dueOnes(p, JETZT + 40 * 3_600_000L))
        assertTrue(!WirktDas.dueOnes(p.copy(schluss = 90.0), JETZT + 40 * 3_600_000L))
    }

    @Test
    fun selectionWithoutDuplicatesAndCapped() {
        val v = JETZT / 1000 + 30 * 86_400L
        fun p(s: String, jahr: Double, strike: Double = 100.0) = WirktDas.Put(s, JETZT, v, strike, 1.0, 105.0, jahr)
        val vorhanden = listOf(p("A", 0.5))
        val kandidaten = listOf(p("A", 0.9), p("B", 0.8), p("C", 0.7), p("D", 0.6), p("E", 0.5), p("F", 0.4), p("G", 0.3), p("A", 0.2, strike = 95.0))
        val neu = WirktDas.selectItems(kandidaten, vorhanden)
        assertEquals(listOf("B", "C", "D", "E", "F"), neu.map { it.s })
        // another strike of the same stock is a new entry
        assertTrue(WirktDas.selectItems(listOf(p("A", 0.2, strike = 95.0)), vorhanden).isNotEmpty())
    }

    @Test
    fun logRoundTrip() {
        val v = JETZT / 1000 + 30 * 86_400L
        val l = listOf(WirktDas.Put("A", JETZT, v, 100.0, 1.0, 105.0, 0.3), WirktDas.Put("B", JETZT - TAG, v, 50.0, 0.5, 52.0, 0.2, schluss = 51.0))
        val text = WirktDas.serializePutLog(l)
        val zurueck = WirktDas.parsePutLog(text)!!
        assertEquals(l.sortedBy { it.am }, zurueck)
        assertNull(WirktDas.parsePutLog("kaputt"))
        assertTrue(WirktDas.shouldRecordAgain(emptyList(), JETZT))
        assertTrue(!WirktDas.shouldRecordAgain(l, JETZT + 3_600_000L))
        assertTrue(WirktDas.shouldRecordAgain(l, JETZT + 21 * 3_600_000L))
    }

    // ------------------------------------------------------------ Copying Congress

    @Test
    fun congressGapInPoints() {
        fun s(a: Double?, b: Double?) = KongressAuswertung.Strategie(emptyList(), emptyList(), emptyList(), a, b, null, 0.0)
        assertEquals(-3.1, WirktDas.congressGap(s(0.10, 0.131))!!, 1e-9)
        assertNull(WirktDas.congressGap(s(null, 0.1)))
        assertNull(WirktDas.congressGap(s(0.1, null)))
    }

    // ------------------------------------------------------------ Finder presets

    @Test
    fun newTemplatesComplete() {
        val ids = listOf("NETTOKASSE", "RUECKKAEUFE", "FCF_RENDITE", "KGV_ROE", "SOLIDE_DIVIDENDE", "RSI_UEBERKAUFT", "RSI_UEBERVERKAUFT", "MEISTGESHORTET")
        ids.forEach { id ->
            val v = FinderVorlagen.templateOf(id)
            assertNotNull(id, v)
            assertTrue(id, v!!.grenzen.isNotEmpty())
            assertTrue(id, app.tryfolio.i18n.De.afTemplate(id) != id)
            assertTrue(id, app.tryfolio.i18n.En.afTemplate(id) != id)
            assertTrue(id, app.tryfolio.i18n.De.afTemplateIdea(id).isNotBlank())
            assertTrue(id, app.tryfolio.i18n.En.afTemplateIdea(id).isNotBlank())
            v.grenzen.forEach { g ->
                assertTrue(g.feld.name, app.tryfolio.i18n.De.afField(g.feld.name).isNotBlank())
                assertTrue(g.feld.name, app.tryfolio.i18n.En.afField(g.feld.name).isNotBlank())
            }
        }
    }

    @Test
    fun newFieldsHaveLabels() {
        listOf(Feld.NETTOKASSE, Feld.FCF_RENDITE, Feld.RUECKKAUF_RENDITE).forEach { f ->
            assertTrue(f.name, app.tryfolio.i18n.De.afField(f.name) != f.name)
            assertTrue(f.name, app.tryfolio.i18n.En.afField(f.name) != f.name)
        }
    }

    @Test
    fun derivedFields() {
        val d = Aktienfinder.Daten(
            "X", "X", "US", boersenwert = 2e9, kasse = 500e6, schulden = 200e6, freierCashflow = 160e6, mitDetails = true,
            werte = mapOf(Feld.RUECKKAUF_BETRAG to 60e6),
        )
        assertEquals(15.0, FinderVorlagen.valueFor(d, Feld.NETTOKASSE)!!, 1e-9)
        assertEquals(8.0, FinderVorlagen.valueFor(d, Feld.FCF_RENDITE)!!, 1e-9)
        assertEquals(3.0, FinderVorlagen.valueFor(d, Feld.RUECKKAUF_RENDITE)!!, 1e-9)
        val netto = FinderVorlagen.templateOf("NETTOKASSE")!!
        val fcf = FinderVorlagen.templateOf("FCF_RENDITE")!!
        val rueck = FinderVorlagen.templateOf("RUECKKAEUFE")!!
        assertEquals(FinderVorlagen.Pruefung.JA, FinderVorlagen.verify(d, netto.grenzen))
        assertEquals(FinderVorlagen.Pruefung.JA, FinderVorlagen.verify(d, fcf.grenzen))
        assertEquals(FinderVorlagen.Pruefung.JA, FinderVorlagen.verify(d, rueck.grenzen))
        // Without a buyback despite a loaded profile: not met; debt above cash: no net cash
        assertEquals(FinderVorlagen.Pruefung.NEIN, FinderVorlagen.verify(d.copy(werte = emptyMap()), rueck.grenzen))
        assertEquals(FinderVorlagen.Pruefung.NEIN, FinderVorlagen.verify(d.copy(schulden = 900e6), netto.grenzen))
        // Without market value no return
        assertNull(FinderVorlagen.valueFor(d.copy(boersenwert = null), Feld.FCF_RENDITE))
    }

    @Test
    fun buybackFromTimeSeries() {
        fun answerFor(laufend: String?, jahr: String?): String {
            fun partOf(typ: String, d: String, v: Double) =
                """{"meta":{"symbol":["A"],"type":["$typ"]},"$typ":[{"asOfDate":"$d","currencyCode":"USD","reportedValue":{"raw":$v}}]}"""
            val l = listOfNotNull(laufend?.let { partOf("trailingRepurchaseOfCapitalStock", "2026-06-30", it.toDouble()) }, jahr?.let { partOf("annualRepurchaseOfCapitalStock", "2025-09-30", it.toDouble()) })
            return """{"timeseries":{"result":[${l.joinToString(",")}]}}"""
        }
        // Payouts are negative; the value of the last twelve months takes precedence
        assertEquals(95.0, FinderVorlagen.parseBuybackAmount(answerFor("-95", "-90"))!!, 1e-9)
        assertEquals(90.0, FinderVorlagen.parseBuybackAmount(answerFor(null, "-90"))!!, 1e-9)
        // Issuing new shares (positive) is not a buyback
        assertNull(FinderVorlagen.parseBuybackAmount(answerFor("5", null)))
        assertNull(FinderVorlagen.parseBuybackAmount("""{"timeseries":{"result":[]}}"""))
        assertNull(FinderVorlagen.parseBuybackAmount("kaputt"))
    }

    @Test
    fun csvWithFieldsAndQuotes() {
        val d1 = Aktienfinder.Daten("AAA", "Alpha, \"Inc\"", "US", "Software", kgv = 12.5, boersenwert = 2.5e9, mitDetails = true)
        val d2 = Aktienfinder.Daten("BBB", "Beta", "DE", "Auto", boersenwert = 5e8, mitDetails = true)
        fun e(d: Aktienfinder.Daten, g: Double) = Aktienfinder.Ergebnis(d, g, emptyMap(), Aktienfinder.Einordnung.FAIR, emptyList(), 1.0, emptyMap())
        val grenzen = listOf(FinderVorlagen.Grenze(Feld.BOERSENWERT, 1e9), FinderVorlagen.Grenze(Feld.RSI, max = 30.0))
        val felder = FinderExport.fieldsOf(grenzen)
        // Basic fields first, fields of the limits behind, none twice
        assertEquals(FinderExport.GRUNDFELDER + Feld.RSI, felder)
        val csv = FinderExport.csv(listOf(e(d1, 61.234), e(d2, 40.0)), listOf(Feld.BOERSENWERT, Feld.KGV), listOf("Symbol", "Name", "Land", "Branche", "Punkte")) { it.name }
        val zeilen = csv.trimEnd().split("\r\n")
        assertEquals("Symbol,Name,Land,Branche,Punkte,BOERSENWERT,KGV", zeilen[0])
        assertEquals("AAA,\"Alpha, \"\"Inc\"\"\",US,Software,61.23,2500000000,12.5", zeilen[1])
        assertEquals("BBB,Beta,DE,Auto,40,500000000,", zeilen[2])
        // 0.77: German with semicolon and decimal comma, industry with display names
        val de = FinderExport.csv(listOf(e(d1, 61.234)), listOf(Feld.BOERSENWERT, Feld.KGV), listOf("Symbol", "Name", "Land", "Branche", "Punkte"), deutsch = true, branche = { "Programme" }) { it.name }
        assertEquals("Symbol;Name;Land;Branche;Punkte;BOERSENWERT;KGV\r\nAAA;\"Alpha, \"\"Inc\"\"\";US;Programme;61,23;2500000000;12,5\r\n", de)
    }

    @Test
    fun csvOnlySafeMatches() {
        val sicher = Aktienfinder.Daten("S", "S", "US", boersenwert = 3e9, mitDetails = true)
        val offen = Aktienfinder.Daten("O", "O", "US", boersenwert = 3e9, mitDetails = false)
        val zuKlein = Aktienfinder.Daten("K", "K", "US", boersenwert = 1e8, mitDetails = true)
        fun e(d: Aktienfinder.Daten) = Aktienfinder.Ergebnis(d, 50.0, emptyMap(), Aktienfinder.Einordnung.FAIR, emptyList(), 1.0, emptyMap())
        val grenzen = listOf(FinderVorlagen.Grenze(Feld.BOERSENWERT, 1e9), FinderVorlagen.Grenze(Feld.ROE, 10.0))
        // O is still waiting for the profile (ROE missing), S has loaded it, but without ROE: NO
        val l = listOf(e(sicher), e(offen), e(zuKlein))
        assertEquals(emptyList<String>(), FinderExport.matchFor(l, grenzen, JETZT).map { it.symbol })
        val mit = Aktienfinder.Daten("S", "S", "US", boersenwert = 3e9, mitDetails = true, eigenkapitalRendite = 15.0)
        assertEquals(listOf("S"), FinderExport.matchFor(listOf(e(mit), e(offen), e(zuKlein)), grenzen, JETZT).map { it.symbol })
        // Without limits all
        assertEquals(3, FinderExport.matchFor(l, emptyList(), JETZT).size)
    }
}
