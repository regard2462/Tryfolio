package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Zeichenwerkzeuge im erweiterten Chart (0.81): Anker in Zeit und Kurs, Fibonacci-Stufen, Treffertest, Speichern.
class Fassung081ZeichnungenTest {
    // Fuenf Kerzen, zwischen der dritten und vierten eine Luecke (Wochenende): sie fliesst nicht in den Abstand ein
    private val zeiten = longArrayOf(1_000L, 2_000L, 3_000L, 8_000L, 9_000L)
    private val zeit = { i: Int -> zeiten[i] }
    private val n = zeiten.size

    @Test fun positionLiegtAufKerzenUndDazwischen() {
        zeiten.forEachIndexed { i, t -> assertEquals(i.toDouble(), ZeichenGeometrie.position(n, zeit, t), 1e-9) }
        assertEquals(0.5, ZeichenGeometrie.position(n, zeit, 1_500L), 1e-9)
        // Mitten in der Luecke ist die Mitte zwischen den beiden Kerzen
        assertEquals(2.5, ZeichenGeometrie.position(n, zeit, 5_500L), 1e-9)
    }

    @Test fun positionVorUndNachDemBereichSetztDenAbstandFort() {
        assertEquals(-1.0, ZeichenGeometrie.position(n, zeit, 0L), 1e-9)
        assertEquals(-3.0, ZeichenGeometrie.position(n, zeit, -2_000L), 1e-9)
        assertEquals(5.0, ZeichenGeometrie.position(n, zeit, 10_000L), 1e-9)
        assertTrue(ZeichenGeometrie.position(n, zeit, -5_000_000L).isFinite())
    }

    @Test fun zeitUndPositionGehenHinUndZurueck() {
        val proben = listOf(-5_000L, 0L, 1_000L, 1_250L, 2_999L, 5_500L, 7_999L, 9_000L, 12_345L)
        proben.forEach { t ->
            val pos = ZeichenGeometrie.position(n, zeit, t)
            val zurueck = ZeichenGeometrie.zeitAn(n, zeit, pos)
            assertTrue("t=$t zurueck=$zurueck", kotlin.math.abs(zurueck - t) <= 1L)
        }
        // Eine Kerze und keine Kerze
        assertEquals(0.0, ZeichenGeometrie.position(1, { 5L }, 99L), 0.0)
        assertEquals(5L, ZeichenGeometrie.zeitAn(1, { 5L }, 3.0))
        assertEquals(0L, ZeichenGeometrie.zeitAn(0, { 0L }, 3.0))
    }

    @Test fun ankerBleibtBeiAndererKerzendichteAnDerselbenZeit() {
        // Gleiche Zeit in einem groberen Zeitraum (nur jede zweite Kerze): Bildstelle als Anteil der Breite stimmt
        val grob = longArrayOf(1_000L, 3_000L, 9_000L)
        val fein = ZeichenGeometrie.position(n, zeit, 3_000L) / (n - 1)
        val roh = ZeichenGeometrie.position(grob.size, { grob[it] }, 3_000L) / (grob.size - 1)
        assertEquals(2.0 / 4.0, fein, 1e-9)
        assertEquals(1.0 / 2.0, roh, 1e-9)
        // Auf beiden liegt die Zeit genau auf einer Kerze
        assertEquals(2.0, ZeichenGeometrie.position(n, zeit, 3_000L), 0.0)
        assertEquals(1.0, ZeichenGeometrie.position(grob.size, { grob[it] }, 3_000L), 0.0)
    }

    @Test fun kursUndBildhoeheGehenHinUndZurueck() {
        val lo = 90.0
        val hi = 130.0
        listOf(90.0, 100.0, 123.45, 130.0, 80.0, 150.0).forEach { k ->
            val y = ZeichenGeometrie.yVon(k, lo, hi, 4f, 320f)
            assertEquals(k, ZeichenGeometrie.kursVon(y, lo, hi, 4f, 320f), 1e-3)
        }
        assertEquals(4f, ZeichenGeometrie.yVon(130.0, lo, hi, 4f, 320f), 1e-3f)
        assertEquals(324f, ZeichenGeometrie.yVon(90.0, lo, hi, 4f, 320f), 1e-3f)
    }

    @Test fun fibonacciStufenAmEndpunktUndStartpunkt() {
        assertEquals(listOf(0.0, 0.236, 0.382, 0.5, 0.618, 0.786, 1.0), ZeichenGeometrie.FIB_STUFEN)
        // Anstieg von 100 auf 200: 0 % am Hoch, 100 % am Start
        assertEquals(200.0, ZeichenGeometrie.fibKurs(100.0, 200.0, 0.0), 1e-9)
        assertEquals(100.0, ZeichenGeometrie.fibKurs(100.0, 200.0, 1.0), 1e-9)
        assertEquals(150.0, ZeichenGeometrie.fibKurs(100.0, 200.0, 0.5), 1e-9)
        assertEquals(161.8, ZeichenGeometrie.fibKurs(100.0, 200.0, 0.382), 1e-9)
        assertEquals(138.2, ZeichenGeometrie.fibKurs(100.0, 200.0, 0.618), 1e-9)
        // Fall von 200 auf 100: 0 % am Tief, Stufen darueber
        assertEquals(100.0, ZeichenGeometrie.fibKurs(200.0, 100.0, 0.0), 1e-9)
        assertEquals(123.6, ZeichenGeometrie.fibKurs(200.0, 100.0, 0.236), 1e-9)
        assertEquals(178.6, ZeichenGeometrie.fibKurs(200.0, 100.0, 0.786), 1e-9)
        val alle = ZeichenGeometrie.fibKurse(100.0, 200.0)
        assertEquals(7, alle.size)
        assertTrue(alle.zipWithNext().all { (a, b) -> a.second > b.second })
        // Gleiche Anker: alle Stufen auf demselben Kurs
        assertTrue(ZeichenGeometrie.fibKurse(50.0, 50.0).all { it.second == 50.0 })
    }

    // Abbildung fuer die Trefferproben: 1 Bildpunkt je 10 Zeiteinheiten, Kurs 200 liegt oben bei y = 0
    private val xVon = { t: Long -> t / 10f }
    private val yVon = { p: Double -> (200.0 - p).toFloat() }

    @Test fun trefferWaagerechteUndLinie() {
        val waagerecht = Zeichnung(ChartZeichnungen.WAAGERECHT, 100L, 50.0)
        val linie = Zeichnung(ChartZeichnungen.LINIE, 100L, 100.0, 300L, 140.0)
        assertEquals(2f, ZeichenGeometrie.abstand(waagerecht, xVon, yVon, 999f, 152f), 1e-4f)
        // Linie von (10, 100) nach (30, 60), Mittelpunkt (20, 80)
        assertEquals(0f, ZeichenGeometrie.abstand(linie, xVon, yVon, 20f, 80f), 1e-3f)
        // Ausserhalb der Strecke zaehlt der Abstand zum Endpunkt
        assertEquals(10f, ZeichenGeometrie.abstand(linie, xVon, yVon, 40f, 60f), 1e-3f)
        val liste = listOf(waagerecht, linie)
        assertEquals(1, ZeichenGeometrie.treffer(liste, xVon, yVon, 21f, 80f, 5f))
        assertEquals(0, ZeichenGeometrie.treffer(liste, xVon, yVon, 60f, 151f, 5f))
        assertEquals(-1, ZeichenGeometrie.treffer(liste, xVon, yVon, 60f, 20f, 5f))
        assertEquals(-1, ZeichenGeometrie.treffer(emptyList(), xVon, yVon, 0f, 0f, 50f))
    }

    @Test fun trefferFibonacciAufStufenlinienRechtsVomAnker() {
        // 100 auf 200, Anker bei x = 10 und x = 30, Stufe 50 % liegt bei y = 50
        val fib = Zeichnung(ChartZeichnungen.FIBONACCI, 100L, 100.0, 300L, 200.0)
        assertEquals(0f, ZeichenGeometrie.abstand(fib, xVon, yVon, 80f, 50f), 1e-3f)
        assertEquals(3f, ZeichenGeometrie.abstand(fib, xVon, yVon, 80f, 53f), 1e-3f)
        // Links vom Anker zaehlt der Weg dorthin mit
        assertEquals(10f, ZeichenGeometrie.abstand(fib, xVon, yVon, 0f, 50f), 1e-3f)
        assertEquals(0, ZeichenGeometrie.treffer(listOf(fib), xVon, yVon, 80f, 52f, 6f))
        assertEquals(-1, ZeichenGeometrie.treffer(listOf(fib), xVon, yVon, 0f, 50f, 6f))
        // Zwischen zwei Stufen weit genug von beiden Linien entfernt: kein Treffer
        assertEquals(-1, ZeichenGeometrie.treffer(listOf(fib), xVon, yVon, 80f, 10f, 2f))
    }

    @Test fun ankerAusserhalbDesBereichsWirdNichtAbgeschnittenGerechnetUndErweitertDieSkalaNicht() {
        // Anker lange vor der ersten Kerze: endlicher Bildpunkt links vom Bild, der Clip schneidet ab
        val x = (ZeichenGeometrie.position(n, zeit, -9_000_000L) + 0.5) * 60.0
        assertTrue(x.isFinite() && x < 0.0)
        // Kurs ausserhalb der Skala ist nicht sichtbar, die Skala bleibt wie sie ist
        assertFalse(ZeichenGeometrie.sichtbar(250.0, 90.0, 130.0))
        assertFalse(ZeichenGeometrie.sichtbar(Double.NaN, 90.0, 130.0))
        assertTrue(ZeichenGeometrie.sichtbar(90.0, 90.0, 130.0))
        // Fibonacci mit Anker weit oben: Stufen ausserhalb liegen ausserhalb des Bildes (y < 0)
        val y = ZeichenGeometrie.yVon(ZeichenGeometrie.fibKurs(100.0, 400.0, 0.0), 90.0, 130.0, 0f, 300f)
        assertTrue(y < 0f)
    }

    @Test fun speichernUndLadenJeWert() {
        val fib = Zeichnung(ChartZeichnungen.FIBONACCI, 1_000L, 120.5, 9_000L, 99.25)
        val linie = Zeichnung(ChartZeichnungen.LINIE, 2_000L, 10.0, 3_000L, 12.0)
        val waagerecht = Zeichnung(ChartZeichnungen.WAAGERECHT, 4_000L, 77.7)
        var alle = ChartZeichnungen.setzen(emptyMap(), "SAP.DE", listOf(fib, linie))
        alle = ChartZeichnungen.setzen(alle, "AAPL", listOf(waagerecht))
        val text = ChartZeichnungen.schreiben(alle)
        val neu = ChartZeichnungen.lesen(text)
        assertEquals(listOf(fib, linie), neu["SAP.DE"])
        assertEquals(listOf(waagerecht), neu["AAPL"])
        // Ein Wert zu leeren laesst den anderen stehen
        val ohne = ChartZeichnungen.setzen(neu, "SAP.DE", emptyList())
        assertEquals(setOf("AAPL"), ohne.keys)
        assertTrue(ChartZeichnungen.lesen("kaputt").isEmpty())
        assertTrue(ChartZeichnungen.lesen("").isEmpty())
    }

    @Test fun ungueltigeZeichnungenFallenBeimSpeichernWeg() {
        val gut = Zeichnung(ChartZeichnungen.FIBONACCI, 1_000L, 10.0, 2_000L, 20.0)
        val ohneZweitenAnker = Zeichnung(ChartZeichnungen.FIBONACCI, 1_000L, 10.0)
        val ohneZeit = Zeichnung(ChartZeichnungen.WAAGERECHT, 0L, 10.0)
        val nan = Zeichnung(ChartZeichnungen.LINIE, 1_000L, Double.NaN, 2_000L, 5.0)
        val linieOhneEnde = Zeichnung(ChartZeichnungen.LINIE, 1_000L, 10.0)
        val marke = Zeichnung(ChartZeichnungen.EMOJI, 1_000L, 10.0, text = "stern")
        val gespeichert = ChartZeichnungen.setzen(emptyMap(), "X", listOf(gut, ohneZweitenAnker, ohneZeit, nan, linieOhneEnde, marke))["X"]
        assertEquals(listOf(gut, marke), gespeichert)
        assertTrue(ChartZeichnungen.setzen(emptyMap(), "X", listOf(ohneZeit)).isEmpty())
    }

    @Test fun hoechstensMaxZeichnungenJeWertDieNeuestenBleiben() {
        val viele = List(ChartZeichnungen.MAX + 25) { Zeichnung(ChartZeichnungen.WAAGERECHT, it + 1L, 10.0 + it) }
        val gespeichert = ChartZeichnungen.setzen(emptyMap(), "X", viele)["X"]!!
        assertEquals(ChartZeichnungen.MAX, gespeichert.size)
        assertEquals(26L, gespeichert.first().t1)
        assertEquals(viele.last(), gespeichert.last())
    }

    @Test fun backupTraegtDieZeichnungenMit() {
        val alle = ChartZeichnungen.setzen(emptyMap(), "SAP.DE", listOf(Zeichnung(ChartZeichnungen.FIBONACCI, 1_000L, 10.0, 2_000L, 20.0)))
        val roh = ChartZeichnungen.schreiben(alle)
        val portable = app.tryfolio.data.Backup.PortableSettings(chartZeichnungen = roh)
        assertEquals(alle, ChartZeichnungen.lesen(portable.chartZeichnungen))
        // Aeltere Dateien ohne das Feld ergeben einen leeren Stand
        assertTrue(ChartZeichnungen.lesen(app.tryfolio.data.Backup.PortableSettings().chartZeichnungen).isEmpty())
    }
}
