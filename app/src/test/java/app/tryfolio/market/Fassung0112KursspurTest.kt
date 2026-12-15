package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Series
import app.tryfolio.engine.SpeicherVerwaltung085
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

// Aufzeichnung der Tagesschlusskurse: nur abgeschlossene Tage, nur Werte in Depot und Merkliste, Grenzen, Split, Aufraeumen und die
// Speicherverwaltung. Alle Kurse sind erfunden, kein Netz.
class Fassung0112KursspurTest {
    private val TAG = 86_400_000L
    private lateinit var dir: File

    // Heute ist Tag 20_800 seit 1970
    private val heute = 20_800L
    private val jetzt = heute * TAG + 12 * 3_600_000L

    private fun kerze(tag: Long, c: Double) = Candle(tag * TAG + 14 * 3_600_000L, c, c + 1, c - 1, c)
    private fun reihe(von: Long, bis: Long, start: Double = 100.0) = (von..bis).map { kerze(it, start + (it - von)) }

    @Before fun vorher() {
        dir = Files.createTempDirectory("kursspur").toFile()
        Kursspur.einrichten(dir)
        Kursspur.erlaubt = { it in setOf("ABC", "XYZ.DE", "OHL", "CL=F") }
        Kursspur.maxSymbole = Kursspur.MAX_SYMBOLE
        Kursspur.schreibungen = 0
    }

    @After fun nachher() {
        Kursspur.erlaubt = { false }
        Kursspur.einrichten(null)
        dir.deleteRecursively()
    }

    // ------------------------------------------------------------ Reine Regeln

    @Test fun nurAbgeschlosseneTageMitPositivemKurs() {
        val neu = listOf(kerze(heute - 3, 10.0), kerze(heute - 2, 0.0), kerze(heute - 1, Double.NaN), kerze(heute - 1, 12.0), kerze(heute, 13.0), kerze(heute + 1, 14.0))
        val r = Kursspur.zusammen(emptyList(), neu, heute)
        assertEquals(listOf(heute - 3, heute - 1), r.map { it.t / TAG })
        assertEquals(listOf(10.0, 12.0), r.map { it.close })
        assertTrue(r.all { it.open == it.close && it.high == it.close && it.low == it.close })
    }

    @Test fun neuerKursUeberschreibtJeTagUndLueckenBleiben() {
        val alt = Kursspur.zusammen(emptyList(), listOf(kerze(100, 10.0), kerze(103, 13.0)), heute)
        val r = Kursspur.zusammen(alt, listOf(kerze(103, 13.04), kerze(105, 15.0)), heute)
        // Keine Interpolation: 101, 102 und 104 fehlen weiter
        assertEquals(listOf(100L, 103L, 105L), r.map { it.t / TAG })
        assertEquals(13.04, r[1].close, 1e-9)
    }

    @Test fun hoechstensMaxTageDieAeltestenFallenWeg() {
        val r = Kursspur.zusammen(emptyList(), reihe(1, 50), heute, maxTage = 10)
        assertEquals(10, r.size)
        assertEquals(41L, r.first().t / TAG)
        assertEquals(50L, r.last().t / TAG)
        // Auch beim Zusammenfuehren mit einer alten Reihe
        val r2 = Kursspur.zusammen(r, reihe(51, 60, 150.0), heute, maxTage = 10)
        assertEquals((51L..60L).toList(), r2.map { it.t / TAG })
    }

    @Test fun splitRechnetAelterTageUm() {
        // Alt: vor dem Split 200 bis 209, danach 2 zu 1: die Quelle liefert jetzt 100 bis 104.5 fuer dieselben Tage
        val alt = Kursspur.zusammen(emptyList(), (1L..10L).map { kerze(it, 200.0 + it) }, heute)
        val neu = (6L..10L).map { kerze(it, (200.0 + it) / 2) } + kerze(11, 106.0)
        val r = Kursspur.zusammen(alt, neu, heute)
        assertEquals((1L..11L).toList(), r.map { it.t / TAG })
        assertEquals(100.5, r[0].close, 1e-9)
        assertEquals(103.0, r[5].close, 1e-9)
        assertEquals(106.0, r.last().close, 1e-9)
    }

    @Test fun uneinheitlicheVerhaeltnisseBehaltenNurDieNeueReihe() {
        val alt = Kursspur.zusammen(emptyList(), (1L..6L).map { kerze(it, 100.0) }, heute)
        val neu = listOf(kerze(4, 50.0), kerze(5, 80.0), kerze(6, 120.0))
        val r = Kursspur.zusammen(alt, neu, heute)
        assertEquals(listOf(4L, 5L, 6L), r.map { it.t / TAG })
        assertEquals(listOf(50.0, 80.0, 120.0), r.map { it.close })
    }

    @Test fun ohneGemeinsameTageBleibtDieAlteReihe() {
        val alt = Kursspur.zusammen(emptyList(), reihe(1, 5), heute)
        val r = Kursspur.zusammen(alt, reihe(10, 12, 500.0), heute)
        assertEquals(8, r.size)
        assertEquals(alt.first().close, r.first().close, 1e-9)
    }

    // ------------------------------------------------------------ Aufzeichnen

    @Test fun nurWerteInDepotUndMerkliste() {
        assertEquals(0, Kursspur.aufzeichnen("FREMD", reihe(1, 5), "1d", "yahoo", jetzt))
        assertFalse(Kursspur.hat("FREMD"))
        assertTrue(Kursspur.aufzeichnen("ABC", reihe(1, 5), "1d", "yahoo", jetzt) > 0)
        assertTrue(Kursspur.hat("ABC"))
        assertEquals(5, Kursspur.reihe("ABC").size)
    }

    @Test fun nurTagesverlaufUndNurEchteQuellen() {
        assertEquals(0, Kursspur.aufzeichnen("ABC", reihe(1, 5), "1wk", "yahoo", jetzt))
        assertEquals(0, Kursspur.aufzeichnen("ABC", reihe(1, 5), "5m", "yahoo", jetzt))
        assertEquals(0, Kursspur.aufzeichnen("ABC", emptyList(), "1d", "yahoo", jetzt))
        // Eigene Kursdatei und EIA liefern nichts zum Zurueckschreiben
        assertEquals(0, Kursspur.aufzeichnen("ABC", reihe(1, 5), "1d", "eigene", jetzt))
        assertEquals(0, Kursspur.aufzeichnen("ABC", reihe(1, 5), "1d", "eia", jetzt))
        // Kerzen aus dem Terminkontrakt-Kuerzel CL=F zaehlen nur von der Hauptquelle
        assertEquals(0, Kursspur.aufzeichnen("CL=F", reihe(1, 5), "1d", null, jetzt))
        assertEquals(0, Kursspur.aufzeichnen("CL=F", reihe(1, 5), "1d", "tiingo", jetzt))
        assertTrue(Kursspur.aufzeichnen("CL=F", reihe(1, 5), "1d", "yahoo", jetzt) > 0)
        assertFalse(Kursspur.hat("ABC"))
        // Weitere Boersen mit Praefix bleiben aussen vor
        Kursspur.erlaubt = { true }
        assertEquals(0, Kursspur.aufzeichnen("MOEX:GAZP", reihe(1, 5), "1d", "moex", jetzt))
    }

    @Test fun laufenderTagWirdNieAufgezeichnet() {
        Kursspur.aufzeichnen("ABC", reihe(heute - 3, heute), "1d", "yahoo", jetzt)
        assertEquals(listOf(heute - 3, heute - 2, heute - 1), Kursspur.reihe("ABC").map { it.t / TAG })
    }

    @Test fun ohneNeueTageKeineSchreibung() {
        Kursspur.aufzeichnen("ABC", reihe(1, 5), "1d", "yahoo", jetzt)
        val n = Kursspur.schreibungen
        Kursspur.aufzeichnen("ABC", reihe(1, 5), "1d", "yahoo", jetzt)
        // Ein Ausschnitt mit denselben Kursen aendert nichts
        Kursspur.aufzeichnen("ABC", (2L..4L).map { kerze(it, 99.0 + it) }, "1d", "yahoo", jetzt)
        assertEquals(n, Kursspur.schreibungen)
        Kursspur.aufzeichnen("ABC", reihe(1, 6), "1d", "yahoo", jetzt)
        assertEquals(n + 1, Kursspur.schreibungen)
    }

    @Test fun ueberlebtNeustart() {
        Kursspur.aufzeichnen("XYZ.DE", reihe(1, 5), "1d", "yahoo", jetzt)
        Kursspur.einrichten(dir)
        assertEquals(listOf(100.0, 101.0, 102.0, 103.0, 104.0), Kursspur.reihe("XYZ.DE").map { it.close })
    }

    @Test fun hoechstensMaxSymboleDerAelteste_faellt_weg() {
        Kursspur.maxSymbole = 2
        Kursspur.erlaubt = { true }
        Kursspur.aufzeichnen("A1", reihe(1, 3), "1d", "yahoo", jetzt)
        File(dir, dir.list()!!.first()).setLastModified(1_000L)
        Kursspur.aufzeichnen("A2", reihe(1, 3), "1d", "yahoo", jetzt)
        Kursspur.aufzeichnen("A3", reihe(1, 3), "1d", "yahoo", jetzt)
        assertFalse(Kursspur.hat("A1"))
        assertTrue(Kursspur.hat("A2") && Kursspur.hat("A3"))
        assertEquals(2, dir.list()!!.count { it.startsWith("spur-") })
    }

    // ------------------------------------------------------------ Ergaenzen bei Ausfall

    @Test fun ausfallDerQuellenFuelltDenVerlaufMitEchtenKursen() {
        Kursspur.aufzeichnen("ABC", (1L..20L).filter { it % 7 != 0L }.map { kerze(it, 100.0 + it) }, "1d", "yahoo", jetzt)
        val leer = Series(emptyList())
        val s = Kursspur.ergaenzt("ABC", leer, 0L, heute * TAG, "1d")
        // Nur die aufgezeichneten Tage, nichts dazwischen erfunden
        assertEquals(18, s.candles.size)
        assertFalse(s.candles.any { it.t / TAG == 7L })
        // Quelle liefert nur die letzten Tage: Aufzeichnung schliesst davor an, im gleichen Massstab
        val kurz = Series((15L..20L).map { kerze(it, 100.0 + it) })
        val voll = Kursspur.ergaenzt("ABC", kurz, 0L, heute * TAG, "1d")
        assertEquals(18, voll.candles.size)
        assertEquals(101.0, voll.candles.first().close, 1e-9)
    }

    @Test fun passtDerMassstabNichtKommtNichtsDazu() {
        Kursspur.aufzeichnen("ABC", (1L..10L).map { kerze(it, 400.0) }, "1d", "yahoo", jetzt)
        // Quelle meldet nach einem Split 100 (ohne gemeinsame Tage, Anschluss ausserhalb 30 Prozent)
        val s = Kursspur.ergaenzt("ABC", Series((20L..22L).map { kerze(it, 100.0) }), 0L, heute * TAG, "1d")
        assertEquals(3, s.candles.size)
    }

    @Test fun fremdeWerteOhneAufzeichnungBleibenUnveraendert() {
        val s = Series(listOf(kerze(5, 10.0)))
        assertTrue(Kursspur.ergaenzt("OHL", s, 0L, heute * TAG, "1d") === s)
        assertTrue(Kursspur.ergaenzt("ABC", s, 0L, heute * TAG, "5m") === s)
        Kursspur.erlaubt = { false }
        assertTrue(Kursspur.ergaenzt("ABC", s, 0L, heute * TAG, "1d") === s)
    }

    // ------------------------------------------------------------ Aufraeumen und Speicherverwaltung

    @Test fun aufraeumenLoeschtNurVergesseneWerteNachNeunzigTagen() {
        Kursspur.erlaubt = { true }
        for (s in listOf("BEHALTEN", "ALT", "NEU")) Kursspur.aufzeichnen(s, reihe(1, 3), "1d", "yahoo", jetzt)
        val dateien = dir.listFiles()!!.filter { it.name.startsWith("spur-") }
        // Zwei Dateien sind 100 Tage alt, eine frisch
        val alt = jetzt - 100 * TAG
        for (f in dateien) if (!f.name.contains("4e4555")) f.setLastModified(alt)
        assertEquals(1, Kursspur.aufraeumen(setOf("BEHALTEN"), jetzt))
        assertTrue(Kursspur.hat("BEHALTEN"))
        assertFalse(Kursspur.hat("ALT"))
        assertTrue(Kursspur.hat("NEU"))
    }

    @Test fun speicherverwaltungZaehltDieAufzeichnungUndLeertSieNurAufWunsch() {
        val daten = Files.createTempDirectory("daten").toFile()
        try {
            Kursspur.einrichten(File(daten, Kursspur.ORDNER))
            Kursspur.aufzeichnen("ABC", reihe(1, 30), "1d", "yahoo", jetzt)
            File(daten, "logos").mkdirs(); File(daten, "logos/a.png").writeBytes(ByteArray(300))
            val stand = SpeicherVerwaltung085.messen(daten)
            val spur = stand.first { it.kategorie == SpeicherVerwaltung085.Kategorie.AUFZEICHNUNG }
            assertEquals(1, spur.dateien)
            assertTrue(spur.bytes > 100)
            // Alle Caches leeren laesst die Aufzeichnung stehen
            SpeicherVerwaltung085.leeren(daten, null)
            assertEquals(0L, SpeicherVerwaltung085.messen(daten).first { it.kategorie == SpeicherVerwaltung085.Kategorie.LOGOS }.bytes)
            assertEquals(1, SpeicherVerwaltung085.messen(daten).first { it.kategorie == SpeicherVerwaltung085.Kategorie.AUFZEICHNUNG }.dateien)
            // Nur ausdruecklich
            assertTrue(SpeicherVerwaltung085.leeren(daten, SpeicherVerwaltung085.Kategorie.AUFZEICHNUNG) > 0)
            Kursspur.neuLaden()
            assertFalse(Kursspur.hat("ABC"))
        } finally {
            daten.deleteRecursively()
        }
    }
}
