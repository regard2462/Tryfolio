package app.tryfolio.engine

import app.tryfolio.engine.HistorieJst.Art
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.pow

// Laenderrenditen und Krisen seit 1870 (Jorda-Schularick-Taylor) und Hauspreise real seit 1975 (Dallas Fed).
// Rechenlogik mit festen Beispielen, die Tabelle der Laenderrenditen (erfunden, JstTestdaten) und die Hauspreisdatei gegen
// unabhaengig gerechnete Werte.
class Fassung078HistorieTest {
    private fun asset(name: String): File =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private val jst get() = JstTestdaten.datei
    private val haus by lazy { Hauspreise.lesen(asset("globus/hauspreise.json").readText(Charsets.UTF_8))!! }

    private fun land(akt: List<Double?>, von: Int = 1900, krisen: List<Int> = emptyList()) =
        HistorieJst.Land("XXX", von, mapOf(Art.AKTIEN to akt), emptyList(), krisen)

    // ------------------------------------------------------------ Rechnen mit festen Beispielen

    @Test fun spanneIstGeometrischUndUeberspringtLuecken() {
        val l = land(listOf(0.10, -0.10, null, 0.05))
        val s = HistorieJst.spanne(l, Art.AKTIEN)!!
        assertEquals((1.10 * 0.90 * 1.05).pow(1.0 / 3) - 1.0, s.rendite, 1e-12)
        assertEquals(3, s.jahre)
        assertEquals(1900, s.erstes)
        assertEquals(1903, s.letztes)
        // ab 1901: nur die letzten beiden Werte mit Daten
        val ab = HistorieJst.spanne(l, Art.AKTIEN, 1901)!!
        assertEquals(2, ab.jahre)
        assertEquals(1901, ab.erstes)
        assertNull(HistorieJst.spanne(l, Art.ANLEIHEN))
        assertNull(HistorieJst.spanne(land(listOf(null, null)), Art.AKTIEN))
    }

    @Test fun vermoegenStartetBeiEinsImVorjahrDesErstenWerts() {
        val v = HistorieJst.vermoegen(land(listOf(null, 0.10, null, -0.50)), Art.AKTIEN)
        assertEquals(listOf(1900, 1901, 1903), v.map { it.first })
        assertEquals(1.0, v[0].second, 1e-12)
        assertEquals(1.10, v[1].second, 1e-12)
        assertEquals(0.55, v[2].second, 1e-12)
        assertTrue(HistorieJst.vermoegen(land(listOf(null, null)), Art.AKTIEN).isEmpty())
    }

    @Test fun schlechtesteZehnjahreOhneGemeinsameJahre() {
        // 25 Jahre: ab Jahr 3 bis Jahr 14 jedes Jahr -5 %, sonst +3 %; ein Loch im Jahr 20
        val r = List(25) { i -> if (i in 3..14) -0.05 else 0.03 }.toMutableList<Double?>()
        r[20] = null
        val w = HistorieJst.schlechteste(land(r), Art.AKTIEN, 3)
        assertTrue(w.isNotEmpty())
        // schlechtester Zeitraum liegt ganz im Block der Verluste, Rendite genau -5 %
        assertEquals(-0.05, w[0].rendite, 1e-12)
        assertTrue(w[0].von in 1903..1905)
        // keine zwei Zeitraeume teilen ein Jahr, jeder hat zehn Jahre
        for (a in w) assertEquals(9, a.bis - a.von)
        for (i in w.indices) for (k in i + 1 until w.size) assertTrue(w[i].von > w[k].bis || w[k].von > w[i].bis)
        // aufsteigend sortiert
        assertEquals(w.sortedBy { it.rendite }.map { it.von }, w.map { it.von })
        // Zeitraeume mit Luecke zaehlen nicht
        for (a in w) assertTrue(a.bis < 1920 || a.von > 1920)
        assertTrue(HistorieJst.schlechteste(land(List(9) { 0.01 }), Art.AKTIEN).isEmpty())
    }

    @Test fun ranglisteSortiertUndLaesstKurzeReihenWeg() {
        val lang = List(40) { 0.05 }
        val kurz = List(10) { 0.20 }
        val d = HistorieJst.Datei(
            "2026-11-12", 2020,
            mapOf(
                "AAA" to HistorieJst.Land("AAA", 1900, mapOf(Art.AKTIEN to lang), emptyList(), emptyList()),
                "BBB" to HistorieJst.Land("BBB", 1900, mapOf(Art.AKTIEN to List(40) { 0.07 }), emptyList(), emptyList()),
                "CCC" to HistorieJst.Land("CCC", 1900, mapOf(Art.AKTIEN to kurz), emptyList(), emptyList()),
                "DDD" to HistorieJst.Land("DDD", 1900, mapOf(Art.ZINS to lang), emptyList(), emptyList()),
            ),
            emptyList(), "",
        )
        val r = HistorieJst.rangliste(d)
        assertEquals(listOf("BBB", "AAA"), r.map { it.code })
        assertEquals(7.0, r[0].wert, 1e-9)
        // seit 1920: nur 20 Jahre, unter der Mindestzahl
        assertTrue(HistorieJst.rangliste(d, 1920).isEmpty())
    }

    @Test fun hauspreiseKernzahlen() {
        val l = Hauspreise.Land("XXX", listOf(100.0, 150.0, 200.0), listOf(100.0, 100.0, 200.0))
        val d = Hauspreise.Datei("2026-11-12", "1975Q4", "1976Q2", mapOf("XXX" to l), emptyList(), "")
        val k = Hauspreise.kern(d, l)
        assertEquals(100.0, k.aenderung, 1e-9)
        // Verhaeltnis 1,0 / 1,5 / 1,0, Schnitt 3,5 / 3, letzter Stand 1,0 gegen 7/6
        assertEquals((1.0 / (3.5 / 3.0) - 1.0) * 100.0, k.abweichung, 1e-9)
        assertEquals(1975 to 4, k.ab)
        assertEquals(1976 to 2, k.bis)
        assertEquals(listOf(100.0, 150.0, 200.0), Hauspreise.auf100(l.preis))
        assertEquals(3, Hauspreise.anzahl("1975Q4", "1976Q2"))
        assertEquals(1976 to 1, Hauspreise.quartalAn(d, 1))
        assertNull(Hauspreise.quartal("1975-Q1"))
        assertNull(Hauspreise.quartal("1975Q5"))
    }

    @Test fun hauspreiseLesenVerlangtPassendeLaengen() {
        val gut = """{"stand":"2026-11-12","ab":"1975Q1","bis":"1975Q2","l":{"AAA":{"p":[10000,11000],"e":[10000,10000]}}}"""
        assertNotNull(Hauspreise.lesen(gut))
        assertEquals(110.0, Hauspreise.lesen(gut)!!.laender.getValue("AAA").preis[1], 1e-9)
        val kurz = """{"stand":"2026-11-12","ab":"1975Q1","bis":"1975Q3","l":{"AAA":{"p":[10000,11000],"e":[10000,10000]}}}"""
        assertNull(Hauspreise.lesen(kurz))
        assertNull(Hauspreise.lesen("{}"))
        assertNull(Hauspreise.lesen("kein json"))
    }

    // ------------------------------------------------------------ Laenderrenditen aus der Beispieltabelle, Hauspreise aus der Datei

    @Test fun jstHatAchtzehnLaenderMitKrisenUndKredit() {
        assertEquals(18, jst.laender.size)
        assertEquals(JstTestdaten.LAENDER.toSet(), jst.laender.keys)
        assertEquals(HistorieJst.LAENDER, jst.laender.keys)
        for (l in jst.laender.values) {
            assertTrue(l.a3, l.krisen.isNotEmpty())
            assertEquals(l.a3, JstTestdaten.krisen(l.a3), l.krisen)
            assertTrue(l.a3, HistorieJst.letzterKredit(l) != null)
            assertEquals(l.a3, 2020 - 1871 + 1, l.reihen.getValue(Art.ZINS).size)
            assertEquals(l.a3, 2020 - 1871 + 1, l.kredit.size)
        }
        // Ohne Renditespalten (Kanada, Irland) gibt es keine Aktien-, Anleihen- und Immobilienreihe
        for (a3 in JstTestdaten.OHNE_RENDITEN) {
            assertNull(HistorieJst.aktienRendite(jst.laender.getValue(a3)))
            assertNull(HistorieJst.spanne(jst.laender.getValue(a3), Art.IMMOBILIEN))
        }
        for (a3 in JstTestdaten.LAENDER - JstTestdaten.OHNE_RENDITEN) {
            val l = jst.laender.getValue(a3)
            for (a in listOf(Art.AKTIEN, Art.ANLEIHEN, Art.IMMOBILIEN)) assertNotNull("$a3 $a", HistorieJst.spanne(l, a))
        }
    }

    // Reale Rendite = (1 + nominal) / (1 + Inflation) - 1 bei 2 % Preisanstieg, aus den Formeln der Tabelle
    private fun real(nominal: Double) = (1.0 + nominal) / 1.02 - 1.0
    private fun hundertstel(x: Double) = Math.rint(x * 10000.0) / 10000.0

    @Test fun usaAktienGegenUnabhaengigeRechnung() {
        val usa = jst.laender.getValue("USA")
        val jahre = (1871..2020).toList()
        val rendite = jahre.fold(1.0) { v, j -> v * (1.0 + hundertstel(real(JstTestdaten.aktien("USA", j)))) }.pow(1.0 / 150) - 1.0
        assertEquals(rendite * 100.0, HistorieJst.aktienRendite(usa)!!, 1e-9)
        val ab1950 = (1950..2020).fold(1.0) { v, j -> v * (1.0 + hundertstel(real(JstTestdaten.aktien("USA", j)))) }.pow(1.0 / 71) - 1.0
        assertEquals(ab1950 * 100.0, HistorieJst.aktienRendite(usa, 1950)!!, 1e-9)
        assertEquals(150, HistorieJst.spanne(usa, Art.AKTIEN)!!.jahre)
        assertEquals(1871, HistorieJst.spanne(usa, Art.AKTIEN)!!.erstes)
        assertEquals(hundertstel(real(JstTestdaten.aktien("USA", 2008))), usa.reihen.getValue(Art.AKTIEN)[2008 - 1871]!!, 1e-12)
        // Die drei schlechtesten Zehnjahreszeitraeume ohne gemeinsame Jahre, nachgezaehlt
        val w = HistorieJst.schlechteste(usa, Art.AKTIEN, 3)
        val alle = (1871..2011).map { v -> v to ((v until v + 10).fold(1.0) { x, j -> x * (1.0 + hundertstel(real(JstTestdaten.aktien("USA", j)))) }.pow(0.1) - 1.0) }
        assertEquals(alle.minBy { it.second }.first, w[0].von)
        assertEquals(alle.minBy { it.second }.second, w[0].rendite, 1e-9)
        assertEquals(3, w.size)
        assertTrue(w[0].rendite <= w[1].rendite && w[1].rendite <= w[2].rendite)
        assertTrue(w[0].bis < w[1].von || w[1].bis < w[0].von)
    }

    @Test fun deutschlandOhneHyperinflationsjahre() {
        val deu = jst.laender.getValue("DEU")
        assertEquals(1922 to 1924, deu.leer)
        val akt = deu.reihen.getValue(Art.AKTIEN)
        for (j in 1922..1924) assertNull(akt[j - 1871])
        assertNotNull(akt[1921 - 1871])
        assertNotNull(akt[1925 - 1871])
        assertEquals(147, HistorieJst.spanne(deu, Art.AKTIEN)!!.jahre)
        // Kein Zehnjahreszeitraum enthaelt ein Jahr ohne Wert
        for (z in HistorieJst.schlechteste(deu, Art.AKTIEN, 50)) assertTrue(z.bis < 1922 || z.von > 1924)
        // Das Jahr nach der Luecke rechnet mit dem Preisindex des Vorjahrs und damit normal
        assertEquals(hundertstel(real(JstTestdaten.aktien("DEU", 1925))), akt[1925 - 1871]!!, 1e-12)
        // Kredit zu BIP fehlt in den Jahren der Luecke
        for (j in 1922..1924) assertNull(deu.kredit[j - 1871])
    }

    @Test fun ranglisteDerAktienrenditenHatSechzehnLaender() {
        val seit1870 = HistorieJst.rangliste(jst)
        val seit1950 = HistorieJst.rangliste(jst, 1950)
        assertEquals(16, seit1870.size)
        assertEquals(16, seit1950.size)
        assertEquals(seit1870.map { it.wert }.sortedDescending(), seit1870.map { it.wert })
        assertEquals(seit1950.map { it.wert }.sortedDescending(), seit1950.map { it.wert })
        assertTrue(seit1870.none { it.code == "CAN" || it.code == "IRL" })
        val jpn = (1950..2020).fold(1.0) { v, j -> v * (1.0 + hundertstel(real(JstTestdaten.aktien("JPN", j)))) }.pow(1.0 / 71) - 1.0
        assertEquals(jpn * 100.0, seit1950.first { it.code == "JPN" }.wert, 1e-9)
        // Platz der USA seit 1950 ergibt sich aus der Liste
        val platz = seit1950.indexOfFirst { it.code == "USA" } + 1
        assertTrue(platz in 1..16)
        assertEquals(seit1950.count { it.wert > seit1950.first { r -> r.code == "USA" }.wert } + 1, platz)
    }

    @Test fun hauspreiseSechsundzwanzigLaenderMitVollenReihen() {
        assertEquals(26, haus.laender.size)
        assertEquals("1975Q1", haus.ab)
        assertEquals(206, Hauspreise.anzahl(haus.ab, haus.bis))
        for (l in haus.laender.values) {
            assertEquals(l.a3, 206, l.preis.size)
            assertEquals(l.a3, 206, l.einkommen.size)
        }
        assertEquals(2026 to 2, Hauspreise.quartalAn(haus, 205))
        // US und Deutschland gegen die Quelltabelle (RHPI und RPDI, Python)
        val us = Hauspreise.kern(haus, haus.laender.getValue("USA"))
        assertEquals(139.553, us.aenderung, 0.05)
        assertEquals(11.623, us.abweichung, 0.05)
        val de = Hauspreise.kern(haus, haus.laender.getValue("DEU"))
        assertEquals(7.617, de.aenderung, 0.05)
        assertEquals(-23.853, de.abweichung, 0.05)
    }

    @Test fun lizenzUndZitatStehenInDenDateien() {
        val roh = JstTestdaten.text
        assertTrue(roh.contains("CC BY-NC-SA 4.0"))
        assertTrue(roh.contains("Weitergabe nur unter gleichen Bedingungen"))
        assertEquals(2, jst.zitat.size)
        assertTrue(jst.zitat[0].startsWith("Òscar Jordà, Moritz Schularick, and Alan M. Taylor. 2017."))
        assertTrue(jst.zitat[1].contains("The Rate of Return on Everything, 1870–2015."))
        assertTrue(jst.lizenz.contains("CC BY-NC-SA 4.0"))
        assertEquals(1, haus.zitat.size)
        assertTrue(haus.zitat[0].startsWith("Mack, A., and E. Martínez-García. 2011."))
        assertTrue(haus.hinweis.startsWith("The authors acknowledge use of the dataset described in Mack and Martínez-García (2011)."))
        // Nennung und Lizenz in der Quellenliste des Projekts
        val notice = listOf("NOTICE", "../NOTICE").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)
        assertTrue(notice.contains("macrohistory.net") && notice.contains("CC BY-NC-SA 4.0") && notice.contains("same licence terms") && notice.contains("at run time"))
        assertTrue(notice.contains("globus/hauspreise.json") && notice.contains("private gain"))
    }

    @Test fun dateienSindGepflegtUndAlsGueltigErkannt() {
        // Die Laenderrenditen liegen nicht als Datei bei, die App holt sie selbst
        assertTrue(asset("globus").list()!!.none { it.startsWith("jst") })
        assertTrue("globus/jst.json" !in Alter.dateien() && "globus/jst.json" !in Datenbuendel.SCHEMA)
        for (n in listOf("globus/hauspreise.json")) {
            assertTrue(n in Alter.dateien())
            assertEquals(1, Datenbuendel.SCHEMA[n])
            assertTrue(asset(n).length() < 300_000)
            val im = listOf(File("../daten/$n"), File("daten/$n")).first { it.exists() }
            assertEquals(asset(n).readText(Charsets.UTF_8), im.readText(Charsets.UTF_8))
            assertTrue(app.tryfolio.market.Daten.probeLesen(n, asset(n).readText(Charsets.UTF_8)))
        }
        assertEquals(Alter.QUARTAL, Alter.profilFuer("globus/hauspreise.json"))
    }
}
