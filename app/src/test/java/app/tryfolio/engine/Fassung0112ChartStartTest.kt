package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Series
import app.tryfolio.market.SerieCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

// Start des Tagescharts: gespeicherte Reihe nur bei gleichem Platz und Tag, Vorab nur in den leeren Chart bei regulärem Handel des
// Heimatplatzes, Wechsel der Reihe nur bei echter Änderung, Kopf ohne Tagesprozent eines anderen Tages. Alle Werte erfunden.
class Fassung0112ChartStartTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private fun ms(monat: Int, tag: Int, std: Int, min: Int = 0): Long = ZonedDateTime.of(2026, monat, tag, std, min, 0, 0, berlin).toInstant().toEpochMilli()
    private fun kerzen(von: Long, bis: Long, niveau: Double, schritt: Long = 120_000L): List<Candle> =
        generateSequence(von) { it + schritt }.takeWhile { it <= bis }.map { Candle(it, niveau, niveau + 0.1, niveau - 0.1, niveau) }.toList()

    private val platzMitZweit = ChartStart.platz("ABC", "ABC.F")
    private val platzNurHeimat = ChartStart.platz("ABC", null)

    // Dienstag 01.12.: Fenster 10:00 bis 02:00, Kerzen bis 12:00
    private fun heute(platz: String, niveau: Double = 100.0, bis: Long = ms(12, 1, 12)) =
        Series(kerzen(ms(12, 1, 10), bis, niveau), ms(12, 1, 10), ms(12, 2, 2), platz)

    // Montag 30.11.: Fenster 10:00 bis 02:00 des Folgetags
    private val gestern = Series(kerzen(ms(11, 30, 10), ms(12, 1, 1, 58), 98.0), ms(11, 30, 10), ms(12, 1, 2), platzMitZweit)

    @Test fun platzKennungUnterscheidetHeimatUndZweitnotiz() {
        assertEquals("ABC|ABC.F", platzMitZweit)
        assertEquals("ABC|", platzNurHeimat)
        assertTrue(platzMitZweit != platzNurHeimat)
    }

    @Test fun gespeichertPassendeReiheStehtSofortDa() {
        val jetzt = ms(12, 1, 14)
        assertTrue(ChartStart.zeigbar(heute(platzMitZweit), false, platzMitZweit, true, jetzt, berlin))
        assertTrue(ChartStart.zeigbar(heute(platzMitZweit), true, platzMitZweit, true, jetzt, berlin))
    }

    @Test fun gespeichertAndererPlatzBleibtPlatzhalter() {
        val jetzt = ms(12, 1, 14)
        // gemerkt ohne Zweitnotiz, erwartet mit Zweitnotiz (und umgekehrt)
        assertFalse(ChartStart.zeigbar(heute(platzNurHeimat), true, platzMitZweit, true, jetzt, berlin))
        assertFalse(ChartStart.zeigbar(heute(platzMitZweit), true, platzNurHeimat, true, jetzt, berlin))
        assertFalse(ChartStart.zeigbar(heute(ChartStart.platz("ABC", "ABC.SG")), true, platzMitZweit, true, jetzt, berlin))
    }

    @Test fun gespeichertOhneKennungAusAltemStandBleibtPlatzhalter() {
        assertFalse(ChartStart.zeigbar(heute(""), true, platzMitZweit, true, ms(12, 1, 14), berlin))
    }

    @Test fun gespeichertVomVortagBleibtPlatzhalterAuchBeiGleichemPlatz() {
        // Dienstag 14:00: nach dem Montag kann ein neuer Tag begonnen haben, die gespeicherte Reihe ist nicht frisch
        assertFalse(ChartStart.zeigbar(gestern, false, platzMitZweit, true, ms(12, 1, 14), berlin))
        // Montag Abend: der Tag läuft noch
        assertTrue(ChartStart.zeigbar(gestern, false, platzMitZweit, true, ms(11, 30, 20), berlin))
        // Wochenende: nach dem Freitag beginnt kein neuer Tag
        val freitag = Series(kerzen(ms(11, 27, 10), ms(11, 28, 1, 58), 98.0), ms(11, 27, 10), ms(11, 28, 2), platzMitZweit)
        assertTrue(ChartStart.zeigbar(freitag, false, platzMitZweit, true, ms(11, 28, 20), berlin))
        assertTrue(ChartStart.zeigbar(freitag, false, platzMitZweit, true, ms(11, 29, 12), berlin))
    }

    @Test fun andereZeitraeumeBrauchenKeinenPlatz() {
        assertTrue(ChartStart.zeigbar(Series(kerzen(ms(11, 20, 10), ms(11, 20, 11), 90.0)), false, "", false, ms(12, 1, 14), berlin))
    }

    @Test fun vorabNurInLeerenChartBeiRegularemHandel() {
        val leer = Series(emptyList())
        assertTrue(ChartStart.vorabZeigen(leer, true))
        assertFalse(ChartStart.vorabZeigen(leer, false))
        // eine schon gezeigte Reihe (gespeichert) wird nie von der Vorab-Reihe überschrieben
        assertFalse(ChartStart.vorabZeigen(heute(platzMitZweit), true))
    }

    @Test fun heimatHandeltNurBeiRegularerSitzungOhneAnderenPlatz() {
        assertTrue(ChartStart.heimatHandelt("REGULAR", ""))
        assertFalse(ChartStart.heimatHandelt("REGULAR", "FRA"))
        assertFalse(ChartStart.heimatHandelt("PRE", ""))
        assertFalse(ChartStart.heimatHandelt("POST", ""))
        assertFalse(ChartStart.heimatHandelt("CLOSED", ""))
    }

    @Test fun gleicheReiheLoestKeinenWechselAus() {
        val a = heute(platzMitZweit)
        assertEquals(ChartStart.Wechsel.KEINER, ChartStart.wechsel(a, heute(platzMitZweit)))
        // nur die Kennung unterscheidet sich: für das Auge dieselbe Reihe
        assertEquals(ChartStart.Wechsel.KEINER, ChartStart.wechsel(a, heute(platzNurHeimat)))
        assertEquals(ChartStart.Wechsel.KEINER, ChartStart.wechsel(Series(emptyList()), Series(emptyList())))
    }

    @Test fun ersteReiheInLeeremChartKommtSofort() {
        assertEquals(ChartStart.Wechsel.SOFORT, ChartStart.wechsel(Series(emptyList()), heute(platzMitZweit)))
        // ohne Antwort verschwindet die gezeigte Reihe wie bisher
        assertEquals(ChartStart.Wechsel.SOFORT, ChartStart.wechsel(heute(platzMitZweit), Series(emptyList())))
    }

    @Test fun fortsetzungDerGezeigtenReiheKommtSofortOhneUeberblenden() {
        val alt = heute(platzMitZweit, bis = ms(12, 1, 12))
        val neu = heute(platzMitZweit, bis = ms(12, 1, 12, 30))
        assertEquals(ChartStart.Wechsel.SOFORT, ChartStart.wechsel(alt, neu))
        // die letzte Kerze wächst noch (anderer Schlusskurs), der Rest bleibt
        val wachsend = alt.copy(candles = alt.candles.dropLast(1) + alt.candles.last().copy(close = 100.4))
        assertEquals(ChartStart.Wechsel.SOFORT, ChartStart.wechsel(alt, wachsend))
    }

    @Test fun andererVerlaufOderAndereAchseWirdUeberblendet() {
        // Vorab des Heimatplatzes gegen die endgültige Reihe mit anderem Niveau und breiterem Fenster (Vorbörse gegen deutsche Notierung)
        val vorab = Series(kerzen(ms(12, 1, 10), ms(12, 1, 13), 100.0, 60_000L), ms(12, 1, 10), ms(12, 2, 2))
        val endgueltig = Series(kerzen(ms(12, 1, 8), ms(12, 1, 13), 99.2, 30_000L), ms(12, 1, 8), ms(12, 2, 2), platzMitZweit)
        assertEquals(ChartStart.Wechsel.SANFT, ChartStart.wechsel(vorab, endgueltig))
        // gleiche Kerzenzeiten, anderes Niveau
        assertEquals(ChartStart.Wechsel.SANFT, ChartStart.wechsel(heute(platzMitZweit, 100.0), heute(platzMitZweit, 97.0)))
        // gleiche Kerzen, aber andere Zeitachse
        val breiter = heute(platzMitZweit).copy(dayStart = ms(12, 1, 8))
        assertEquals(ChartStart.Wechsel.SANFT, ChartStart.wechsel(heute(platzMitZweit), breiter))
    }

    @Test fun ablaufOeffnenMitUnpassendemSpeicherUndAbruf() {
        val jetzt = ms(12, 1, 14)
        var gezeigt = Series(emptyList())
        // Speicher: heute gemerkt, aber ohne Zweitnotiz, erwartet ist der Platz mit Zweitnotiz: Platzhalter
        val speicher = heute(platzNurHeimat, 100.0)
        if (ChartStart.zeigbar(speicher, false, platzMitZweit, true, jetzt, berlin)) gezeigt = speicher
        assertTrue(gezeigt.candles.isEmpty())
        // Vorab: Heimatplatz nicht in der regulären Sitzung (Vorbörse), nichts
        if (ChartStart.vorabZeigen(gezeigt, ChartStart.heimatHandelt("PRE", ""))) gezeigt = speicher
        assertTrue(gezeigt.candles.isEmpty())
        // Antwort: kommt sofort in den leeren Chart
        val antwort = heute(platzMitZweit, 99.2)
        assertEquals(ChartStart.Wechsel.SOFORT, ChartStart.wechsel(gezeigt, antwort))
        gezeigt = antwort
        // Auffrischung nach 60 Sekunden mit denselben Kerzen: kein Wechsel, nichts blinkt
        assertEquals(ChartStart.Wechsel.KEINER, ChartStart.wechsel(gezeigt, heute(platzMitZweit, 99.2)))
    }

    @Test fun ablaufOeffnenMitPassendemSpeicherUndNeuerAntwort() {
        val jetzt = ms(12, 1, 14)
        val speicher = heute(platzMitZweit, 99.2, bis = ms(12, 1, 12))
        assertTrue(ChartStart.zeigbar(speicher, false, platzMitZweit, true, jetzt, berlin))
        var gezeigt = speicher
        // Vorab überschreibt die gezeigte Reihe nie
        assertFalse(ChartStart.vorabZeigen(gezeigt, true))
        // Antwort setzt die Reihe fort: sofort, ohne Überblenden
        val antwort = heute(platzMitZweit, 99.2, bis = ms(12, 1, 13, 50))
        assertEquals(ChartStart.Wechsel.SOFORT, ChartStart.wechsel(gezeigt, antwort))
        gezeigt = antwort
        assertEquals(ChartStart.Wechsel.KEINER, ChartStart.wechsel(gezeigt, antwort.copy()))
    }

    @Test fun kopfMitGemerktemKursVonHeuteZeigtAlles() {
        val jetzt = ms(12, 1, 14)
        assertEquals(ChartStart.KopfZeige.ALLES, ChartStart.kopf(ms(12, 1, 8, 30), jetzt, berlin, true))
        assertEquals(ChartStart.KopfZeige.ALLES, ChartStart.kopf(ms(12, 1, 8, 30), jetzt, berlin, false))
    }

    @Test fun kopfMitGemerktemKursVonAnderemTagWartetAufDenFrischenKurs() {
        val jetzt = ms(12, 1, 14)
        val gestern = ms(11, 30, 2, 31)
        // der frische Kurs kommt in Kürze: nichts zeigen, kein Prozent von gestern neben dem Kurs von heute
        assertEquals(ChartStart.KopfZeige.NICHTS, ChartStart.kopf(gestern, jetzt, berlin, true))
        // Abruf beendet ohne Kurs: der alte Kurs mit Stand, aber ohne Tagesprozent
        assertEquals(ChartStart.KopfZeige.OHNE_PROZENT, ChartStart.kopf(gestern, jetzt, berlin, false))
        // unbekannte Zeit zählt als anderer Tag
        assertEquals(ChartStart.KopfZeige.NICHTS, ChartStart.kopf(0L, jetzt, berlin, true))
    }

    @Test fun gespeicherteReiheBehaeltKennungBeimLesen() {
        val s = heute(platzMitZweit)
        val gelesen = SerieCodec.lesen(SerieCodec.kodieren(s))!!
        assertEquals(platzMitZweit, gelesen.platz)
        assertEquals(s.candles, gelesen.candles)
        assertEquals(s.dayStart, gelesen.dayStart)
    }

    @Test fun alterStandOhneKennungWirdGelesenUndHatKeinenPlatz() {
        val alt = """{"s":0,"e":0,"t":[1000,2000],"o":[1.0,1.0],"h":[1.0,1.0],"l":[1.0,1.0],"c":[1.0,1.1],"v":[0.0,0.0]}"""
        val gelesen = SerieCodec.lesen(alt)!!
        assertEquals("", gelesen.platz)
        assertEquals(2, gelesen.candles.size)
    }
}
