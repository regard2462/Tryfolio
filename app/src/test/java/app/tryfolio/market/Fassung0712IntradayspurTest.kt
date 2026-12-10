package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Series
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

// Aufzeichnung der Intraday-Kerzen: Speichern, Aufraeumen und Zusammenfuehren. Alle Kurse sind erfunden, kein Netz.
class Fassung0712IntradayspurTest {
    private val TAG = 86_400_000L
    private val MIN = 60_000L
    private val ZWEI = 2 * MIN
    private lateinit var dir: File

    // Heute ist Tag 20_800 seit 1970, 20:00 UTC
    private val heute = 20_800L
    private val jetzt = heute * TAG + 20 * 3_600_000L

    // Kerze eines Tags um h:m UTC
    private fun k(tag: Long, h: Int, m: Int, c: Double) = Candle(tag * TAG + h * 3_600_000L + m * MIN, c, c + 0.5, c - 0.5, c, 100.0)
    // Kerzen von 14:30 bis 14:30 + n * 2 Minuten, Kurs steigt je Kerze um 0.1
    private fun tag(tag: Long, n: Int, start: Double = 100.0) = (0 until n).map { k(tag, 14, 30, start + it * 0.1).let { c -> c.copy(t = c.t + it * ZWEI) } }

    @Before fun vorher() {
        dir = Files.createTempDirectory("intraspur").toFile()
        Intradayspur.einrichten(dir)
        Kursspur.erlaubt = { it in setOf("ABC", "XYZ.DE") }
        Intradayspur.maxDateien = Intradayspur.MAX_DATEIEN
        Intradayspur.schreibungen = 0
        Intradayspur.schreibPause = 0L
    }

    @After fun nachher() {
        Kursspur.erlaubt = { false }
        Intradayspur.einrichten(null)
        Intradayspur.schreibPause = Intradayspur.SCHREIB_PAUSE_MS
        dir.deleteRecursively()
    }

    // ------------------------------------------------------------ Zusammenfuehren

    @Test fun nurAbgeschlosseneKerzenMitPositivemKurs() {
        val neu = listOf(k(heute, 14, 30, 10.0), k(heute, 14, 32, 0.0), k(heute, 14, 34, Double.NaN), k(heute, 19, 58, 11.0), k(heute, 19, 59, 12.0))
        val r = Intradayspur.zusammen(emptyList(), neu, ZWEI, jetzt - 30_000L)
        // Die Kerze 19:58 endet erst um 20:00, also nach jetzt - 30 s: noch laufend
        assertEquals(listOf(k(heute, 14, 30, 10.0).t), r.map { it.t })
    }

    @Test fun neueKerzeUeberschreibtAlteAmSelbenZeitpunkt() {
        val alt = Intradayspur.zusammen(emptyList(), tag(heute - 1, 5), ZWEI, jetzt)
        val neu = listOf(alt[2].copy(close = alt[2].close + 0.02))
        val r = Intradayspur.zusammen(alt, neu, ZWEI, jetzt)
        assertEquals(5, r.size)
        assertEquals(alt[2].close + 0.02, r[2].close, 1e-9)
    }

    @Test fun hoechstensZehnHandelstageUndLueckenBleiben() {
        var r = emptyList<Candle>()
        for (t in 1L..14L) r = Intradayspur.zusammen(r, tag(heute - 20 + t, 3), ZWEI, jetzt)
        val tage = r.map { it.t / TAG }.distinct()
        assertEquals(10, tage.size)
        assertEquals(heute - 20 + 14, tage.last())
        assertEquals(30, r.size)
    }

    @Test fun hoechstensMaxKerzen() {
        val viele = (0 until 100).map { k(heute - 1, 8, 0, 50.0).let { c -> c.copy(t = c.t + it * ZWEI) } }
        val r = Intradayspur.zusammen(emptyList(), viele, ZWEI, jetzt, maxKerzen = 40)
        assertEquals(40, r.size)
        assertEquals(viele.last().t, r.last().t)
    }

    @Test fun splitVerwirftDieAlteReihe() {
        val alt = tag(heute - 2, 6, 200.0)
        val neu = tag(heute - 2, 6, 100.0).drop(3) + tag(heute - 1, 4, 100.0)
        val r = Intradayspur.zusammen(alt, neu, ZWEI, jetzt)
        assertEquals(neu.map { it.t }, r.map { it.t })
    }

    @Test fun ohneGemeinsamePunkteBleibtAlteReiheBeiKleinemSprung() {
        val alt = tag(heute - 3, 4, 100.0)
        val r = Intradayspur.zusammen(alt, tag(heute - 1, 4, 101.0), ZWEI, jetzt)
        assertEquals(8, r.size)
        val gross = Intradayspur.zusammen(alt, tag(heute - 1, 4, 50.0), ZWEI, jetzt)
        assertEquals(4, gross.size)
    }

    // ------------------------------------------------------------ Luecken fuellen

    @Test fun luckeImHandelstagWirdMitGespeichertenKerzenGefuellt() {
        val voll = tag(heute - 1, 30)
        val frisch = voll.filterIndexed { i, _ -> i !in 10..14 }
        val r = Intradayspur.fuellen(frisch, voll, ZWEI)
        assertEquals(voll.map { it.t }, r.map { it.t })
        assertEquals(voll[12].close, r[12].close, 0.0)
    }

    @Test fun nichtsWirdErfundenWennDasArchivDieLueckeNichtKennt() {
        val voll = tag(heute - 1, 30)
        val frisch = voll.filterIndexed { i, _ -> i !in 10..14 }
        val archiv = voll.filterIndexed { i, _ -> i !in 10..14 }
        assertSame(frisch, Intradayspur.fuellen(frisch, archiv, ZWEI))
    }

    @Test fun randKerzenKommenNieDazu() {
        val voll = tag(heute - 1, 30)
        val frisch = voll.subList(5, 25)
        val r = Intradayspur.fuellen(frisch, voll, ZWEI)
        assertSame(frisch, r)
    }

    @Test fun nachtUndWochenendeWerdenNichtGefuellt() {
        // Frisch: Tag 1 bis 14:40 und Tag 2 ab 14:30; im Archiv stehen Kerzen mitten in der Nacht (selbes Raster)
        val t1 = tag(heute - 2, 6)
        val t2 = tag(heute - 1, 6)
        val nacht = (1..5).map { k(heute - 2, 21, 30, 100.0).let { c -> c.copy(t = c.t + it * ZWEI) } }
        val r = Intradayspur.fuellen(t1 + t2, t1 + nacht + t2, ZWEI)
        // Der Tag heute - 2 ist in der Antwort vorhanden, die Nacht liegt nicht in einer kurzen Luecke
        assertEquals(12, r.size)
    }

    @Test fun ganzerFehlenderTagZwischenFrischenTagenWirdGefuellt() {
        val t1 = tag(heute - 3, 6, 100.0)
        val t2 = tag(heute - 2, 6, 101.0)
        val t3 = tag(heute - 1, 6, 102.0)
        val r = Intradayspur.fuellen(t1 + t3, t1 + t2 + t3, ZWEI)
        assertEquals(18, r.size)
        assertEquals(t2.map { it.t }, r.filter { it.t / TAG == heute - 2 }.map { it.t })
    }

    @Test fun kerzenNebenDemRasterWerdenNichtEingesetzt() {
        val voll = tag(heute - 1, 20)
        val frisch = voll.filterIndexed { i, _ -> i != 8 }
        val schief = voll.map { if (it.t == voll[8].t) it.copy(t = it.t + 30_000L) else it }
        assertSame(frisch, Intradayspur.fuellen(frisch, schief, ZWEI))
    }

    @Test fun andererMassstabFuelltNicht() {
        val voll = tag(heute - 1, 20, 100.0)
        val frisch = voll.filterIndexed { i, _ -> i !in 8..9 }.map { it.copy(open = it.open / 2, high = it.high / 2, low = it.low / 2, close = it.close / 2) }
        assertSame(frisch, Intradayspur.fuellen(frisch, voll, ZWEI))
    }

    // ------------------------------------------------------------ Ersatz bei fehlender Antwort

    @Test fun ersatzNurFuerMehrtageszeitraeumeUndNurWennFrisch() {
        val archiv = (1L..6L).flatMap { tag(heute - 7 + it, 3) }
        assertTrue(Intradayspur.ersatz(archiv, "1d", jetzt).isEmpty())
        val fuenf = Intradayspur.ersatz(archiv, "5d", jetzt)
        assertEquals(5, fuenf.map { it.t / TAG }.distinct().size)
        assertEquals(archiv.last().t, fuenf.last().t)
        assertEquals(archiv.size, Intradayspur.ersatz(archiv, "1mo", jetzt).size)
        // Letzte Kerze vor mehr als drei Tagen: nichts
        assertTrue(Intradayspur.ersatz(archiv, "5d", jetzt + 5 * TAG).isEmpty())
        assertTrue(Intradayspur.ersatz(emptyList(), "5d", jetzt).isEmpty())
    }

    // ------------------------------------------------------------ Speichern, Lesen, Aufraeumen

    @Test fun aufzeichnenSchreibtUndLiestNeuVonDerPlatte() {
        val n = Intradayspur.aufzeichnen("ABC", tag(heute - 1, 10), "2m", null, jetzt)
        assertEquals(10, n)
        assertEquals(10, Intradayspur.reihe("ABC", "2m").size)
        // Neuer Start: aus der Datei gelesen
        Intradayspur.einrichten(dir)
        val r = Intradayspur.reihe("ABC", "2m")
        assertEquals(10, r.size)
        assertEquals(tag(heute - 1, 10)[3].close, r[3].close, 1e-9)
        assertEquals(tag(heute - 1, 10)[3].volume, r[3].volume, 1e-9)
        // Unveraenderte Antwort: keine Aenderung, kein Schreiben
        val s = Intradayspur.schreibungen
        assertEquals(0, Intradayspur.aufzeichnen("ABC", tag(heute - 1, 10), "2m", null, jetzt))
        assertEquals(s, Intradayspur.schreibungen)
    }

    @Test fun fremdeWerteQuellenUndAbstaendeWerdenNichtAufgezeichnet() {
        assertEquals(0, Intradayspur.aufzeichnen("FREMD", tag(heute - 1, 5), "2m", null, jetzt))
        assertEquals(0, Intradayspur.aufzeichnen("ABC", tag(heute - 1, 5), "1d", null, jetzt))
        assertEquals(0, Intradayspur.aufzeichnen("ABC", tag(heute - 1, 5), "2m", app.tryfolio.engine.Quellenrang.Q.EIGENE, jetzt))
        assertEquals(0, Intradayspur.aufzeichnen("ABC", emptyList(), "2m", null, jetzt))
        assertFalse(Intradayspur.hat("ABC", "2m"))
    }

    @Test fun jeAbstandEineEigeneReihe() {
        Intradayspur.aufzeichnen("ABC", tag(heute - 1, 5), "2m", null, jetzt)
        Intradayspur.aufzeichnen("ABC", tag(heute - 1, 3), "15m", null, jetzt)
        assertEquals(5, Intradayspur.reihe("ABC", "2m").size)
        assertEquals(3, Intradayspur.reihe("ABC", "15m").size)
    }

    @Test fun schreibpauseHaeltAbEinsMitSichernNach() {
        Intradayspur.schreibPause = 10 * 60_000L
        Intradayspur.aufzeichnen("ABC", tag(heute - 1, 5), "2m", null, jetzt)
        val s = Intradayspur.schreibungen
        Intradayspur.aufzeichnen("ABC", tag(heute - 1, 8), "2m", null, jetzt + 60_000L)
        assertEquals(s, Intradayspur.schreibungen)
        assertEquals(8, Intradayspur.reihe("ABC", "2m").size)
        Intradayspur.sichern()
        assertEquals(s + 1, Intradayspur.schreibungen)
        Intradayspur.einrichten(dir)
        assertEquals(8, Intradayspur.reihe("ABC", "2m").size)
    }

    @Test fun hoechstensMaxDateienDieAeltesteFaelltWeg() {
        Kursspur.erlaubt = { it in setOf("A", "B", "C") }
        Intradayspur.maxDateien = 2
        Intradayspur.aufzeichnen("A", tag(heute - 1, 3), "2m", null, jetzt)
        File(dir, dir.listFiles()!!.first { it.name.startsWith("intra-") }.name).setLastModified(1_000_000L)
        Intradayspur.aufzeichnen("B", tag(heute - 1, 3), "2m", null, jetzt)
        Intradayspur.aufzeichnen("C", tag(heute - 1, 3), "2m", null, jetzt)
        assertEquals(2, dir.listFiles()!!.count { it.name.startsWith("intra-") })
        Intradayspur.einrichten(dir)
        assertFalse(Intradayspur.hat("A", "2m"))
        assertTrue(Intradayspur.hat("B", "2m"))
        assertTrue(Intradayspur.hat("C", "2m"))
    }

    @Test fun ergaenztFuelltLueckenDerSerieUndLaesstAndereSerienUnberuehrt() {
        val voll = tag(heute - 1, 30)
        Intradayspur.aufzeichnen("ABC", voll, "2m", null, jetzt)
        val frisch = Series(voll.filterIndexed { i, _ -> i !in 10..14 }, dayStart = 5L, dayEnd = 9L, platz = "X")
        val r = Intradayspur.ergaenzt("ABC", frisch, "1d", "2m", jetzt)
        assertEquals(30, r.candles.size)
        assertEquals(5L, r.dayStart)
        assertEquals("X", r.platz)
        // Wert ausserhalb der Aufzeichnung und Tagesabstand: dieselbe Serie
        assertSame(frisch, Intradayspur.ergaenzt("FREMD", frisch, "1d", "2m", jetzt))
        assertSame(frisch, Intradayspur.ergaenzt("ABC", frisch, "1d", "1d", jetzt))
        // Ohne Antwort: Tageschart bleibt leer, 5d nimmt die gespeicherten Kerzen
        val leer = Series(emptyList())
        assertSame(leer, Intradayspur.ergaenzt("ABC", leer, "1d", "2m", jetzt))
        assertEquals(30, Intradayspur.ergaenzt("ABC", leer, "5d", "2m", jetzt).candles.size)
    }

    @Test fun aufraeumenLoeschtNurAlteUnbenutzteDateien() {
        Intradayspur.aufzeichnen("ABC", tag(heute - 1, 5), "2m", null, jetzt)
        Intradayspur.aufzeichnen("XYZ.DE", tag(heute - 1, 5), "15m", null, jetzt)
        val alle = dir.listFiles()!!.filter { it.name.startsWith("intra-") }
        assertEquals(2, alle.size)
        // Frisch geaendert: bleibt, auch ohne Bezug
        assertEquals(0, Intradayspur.aufraeumen(emptySet(), System.currentTimeMillis()))
        // 31 Tage spaeter: nur der Wert ohne Bezug faellt weg
        val spaeter = System.currentTimeMillis() + 31 * TAG
        assertEquals(1, Intradayspur.aufraeumen(setOf("ABC"), spaeter))
        assertTrue(Intradayspur.hat("ABC", "2m"))
        assertFalse(Intradayspur.hat("XYZ.DE", "15m"))
    }

    @Test fun kursspurDateienBleibenBeimAufraeumenUnberuehrt() {
        File(dir, "spur-414243.txt").writeText("v1;ABC\n20700;10.0\n")
        Intradayspur.aufzeichnen("ABC", tag(heute - 1, 5), "2m", null, jetzt)
        Intradayspur.aufraeumen(emptySet(), System.currentTimeMillis() + 400 * TAG)
        assertTrue(File(dir, "spur-414243.txt").exists())
    }

    @Test fun neuLadenVerwirftDenZwischenspeicher() {
        Intradayspur.aufzeichnen("ABC", tag(heute - 1, 5), "2m", null, jetzt)
        dir.listFiles()!!.forEach { it.delete() }
        Intradayspur.neuLaden()
        assertTrue(Intradayspur.reihe("ABC", "2m").isEmpty())
    }
}
