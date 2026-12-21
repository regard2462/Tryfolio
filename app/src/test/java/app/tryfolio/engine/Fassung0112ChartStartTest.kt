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

// Start of the day chart: stored series only for the same venue and day, preview only into the empty chart during regular trading of the
// home venue, series switch only on a real change, header without the day percent of another day. All values invented.
class Fassung0112ChartStartTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private fun ms(monat: Int, tag: Int, std: Int, min: Int = 0): Long = ZonedDateTime.of(2026, monat, tag, std, min, 0, 0, berlin).toInstant().toEpochMilli()
    private fun kerzen(von: Long, bis: Long, niveau: Double, schritt: Long = 120_000L): List<Candle> =
        generateSequence(von) { it + schritt }.takeWhile { it <= bis }.map { Candle(it, niveau, niveau + 0.1, niveau - 0.1, niveau) }.toList()

    private val platzMitZweit = ChartStart.platz("ABC", "ABC.F")
    private val platzNurHeimat = ChartStart.platz("ABC", null)

    // Tuesday 01.12.: window 10:00 to 02:00, candles up to 12:00
    private fun heute(platz: String, niveau: Double = 100.0, bis: Long = ms(12, 1, 12)) =
        Series(kerzen(ms(12, 1, 10), bis, niveau), ms(12, 1, 10), ms(12, 2, 2), platz)

    // Monday 30.11.: window 10:00 to 02:00 of the following day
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
        // remembered without secondary listing, expected with secondary listing (and vice versa)
        assertFalse(ChartStart.zeigbar(heute(platzNurHeimat), true, platzMitZweit, true, jetzt, berlin))
        assertFalse(ChartStart.zeigbar(heute(platzMitZweit), true, platzNurHeimat, true, jetzt, berlin))
        assertFalse(ChartStart.zeigbar(heute(ChartStart.platz("ABC", "ABC.SG")), true, platzMitZweit, true, jetzt, berlin))
    }

    @Test fun gespeichertOhneKennungAusAltemStandBleibtPlatzhalter() {
        assertFalse(ChartStart.zeigbar(heute(""), true, platzMitZweit, true, ms(12, 1, 14), berlin))
    }

    @Test fun gespeichertVomVortagBleibtPlatzhalterAuchBeiGleichemPlatz() {
        // Tuesday 14:00: after Monday a new day may have started, the stored series is not fresh
        assertFalse(ChartStart.zeigbar(gestern, false, platzMitZweit, true, ms(12, 1, 14), berlin))
        // Monday evening: the day is still running
        assertTrue(ChartStart.zeigbar(gestern, false, platzMitZweit, true, ms(11, 30, 20), berlin))
        // Weekend: no new day begins after Friday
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
        // an already shown series (stored) is never overwritten by the preview series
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
        // only the ID differs: the same series to the eye
        assertEquals(ChartStart.Wechsel.KEINER, ChartStart.wechsel(a, heute(platzNurHeimat)))
        assertEquals(ChartStart.Wechsel.KEINER, ChartStart.wechsel(Series(emptyList()), Series(emptyList())))
    }

    @Test fun ersteReiheInLeeremChartKommtSofort() {
        assertEquals(ChartStart.Wechsel.SOFORT, ChartStart.wechsel(Series(emptyList()), heute(platzMitZweit)))
        // without a response the shown series disappears as before
        assertEquals(ChartStart.Wechsel.SOFORT, ChartStart.wechsel(heute(platzMitZweit), Series(emptyList())))
    }

    @Test fun fortsetzungDerGezeigtenReiheKommtSofortOhneUeberblenden() {
        val alt = heute(platzMitZweit, bis = ms(12, 1, 12))
        val neu = heute(platzMitZweit, bis = ms(12, 1, 12, 30))
        assertEquals(ChartStart.Wechsel.SOFORT, ChartStart.wechsel(alt, neu))
        // the last candle is still growing (different closing price), the rest stays
        val wachsend = alt.copy(candles = alt.candles.dropLast(1) + alt.candles.last().copy(close = 100.4))
        assertEquals(ChartStart.Wechsel.SOFORT, ChartStart.wechsel(alt, wachsend))
    }

    @Test fun andererVerlaufOderAndereAchseWirdUeberblendet() {
        // Preview of the home venue against the final series with a different level and wider window (pre-market against German listing)
        val vorab = Series(kerzen(ms(12, 1, 10), ms(12, 1, 13), 100.0, 60_000L), ms(12, 1, 10), ms(12, 2, 2))
        val endgueltig = Series(kerzen(ms(12, 1, 8), ms(12, 1, 13), 99.2, 30_000L), ms(12, 1, 8), ms(12, 2, 2), platzMitZweit)
        assertEquals(ChartStart.Wechsel.SANFT, ChartStart.wechsel(vorab, endgueltig))
        // same candle times, different level
        assertEquals(ChartStart.Wechsel.SANFT, ChartStart.wechsel(heute(platzMitZweit, 100.0), heute(platzMitZweit, 97.0)))
        // same candles, but a different time axis
        val breiter = heute(platzMitZweit).copy(dayStart = ms(12, 1, 8))
        assertEquals(ChartStart.Wechsel.SANFT, ChartStart.wechsel(heute(platzMitZweit), breiter))
    }

    @Test fun ablaufOeffnenMitUnpassendemSpeicherUndAbruf() {
        val jetzt = ms(12, 1, 14)
        var gezeigt = Series(emptyList())
        // Cache: remembered today, but without secondary listing, expected is the venue with secondary listing: placeholder
        val speicher = heute(platzNurHeimat, 100.0)
        if (ChartStart.zeigbar(speicher, false, platzMitZweit, true, jetzt, berlin)) gezeigt = speicher
        assertTrue(gezeigt.candles.isEmpty())
        // Preview: home venue not in the regular session (pre-market), nothing
        if (ChartStart.vorabZeigen(gezeigt, ChartStart.heimatHandelt("PRE", ""))) gezeigt = speicher
        assertTrue(gezeigt.candles.isEmpty())
        // Response: goes into the empty chart immediately
        val antwort = heute(platzMitZweit, 99.2)
        assertEquals(ChartStart.Wechsel.SOFORT, ChartStart.wechsel(gezeigt, antwort))
        gezeigt = antwort
        // Refresh after 60 seconds with the same candles: no switch, nothing flickers
        assertEquals(ChartStart.Wechsel.KEINER, ChartStart.wechsel(gezeigt, heute(platzMitZweit, 99.2)))
    }

    @Test fun ablaufOeffnenMitPassendemSpeicherUndNeuerAntwort() {
        val jetzt = ms(12, 1, 14)
        val speicher = heute(platzMitZweit, 99.2, bis = ms(12, 1, 12))
        assertTrue(ChartStart.zeigbar(speicher, false, platzMitZweit, true, jetzt, berlin))
        var gezeigt = speicher
        // Preview never overwrites the shown series
        assertFalse(ChartStart.vorabZeigen(gezeigt, true))
        // Response continues the series: immediately, without crossfade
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
        // the fresh price is coming shortly: show nothing, no percent of yesterday next to today's price
        assertEquals(ChartStart.KopfZeige.NICHTS, ChartStart.kopf(gestern, jetzt, berlin, true))
        // Fetch finished without a price: the old price with its date, but without day percent
        assertEquals(ChartStart.KopfZeige.OHNE_PROZENT, ChartStart.kopf(gestern, jetzt, berlin, false))
        // unknown time counts as a different day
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
