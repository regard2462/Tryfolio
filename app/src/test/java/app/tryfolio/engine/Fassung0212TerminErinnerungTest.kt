package app.tryfolio.engine

import app.tryfolio.data.PriceAlert
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

// Reminder for an event date (earnings, ex-dividend): lead time saved and changed, time of the
// notification, removal. Invented values, fixed time zone.
class Fassung0212TerminErinnerungTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val tag = 86_400_000L
    private val termin = LocalDate.of(2027, 2, 3).toEpochDay()

    private fun alarm(art: String, vorlauf: Int = Terminerinnerung.STANDARD, symbol: String = "NVO", merk: String = "") =
        PriceAlert("a-$art-$symbol", symbol, "Novo Nordisk", 0.0, above = true, createdAt = 1L, art = art, vorlaufTage = vorlauf, merk = merk)

    private fun daten(quartal: Long? = null, ex: Long? = null, heute: Long, jetzt: Long) = Alarmarten.Daten(
        kurs = 100.0, volumen = 1.0, schnitt50 = null, normalVolumen = null, exTag = ex, insider = emptyList(), heute = heute, land = "DE",
        aktuell = true, quartalTag = quartal, jetzt = jetzt,
    )

    private fun um(datum: LocalDate, stunde: Int, minute: Int = 0) = datum.atTime(stunde, minute).atZone(zone).toInstant().toEpochMilli()

    // ------------------------------------------------------------ Lead time saved

    @Test fun stufenUndStandard() {
        assertEquals(listOf(0, 1, 3, 7), Terminerinnerung.STUFEN)
        assertEquals(1, Terminerinnerung.STANDARD)
        assertEquals(1, alarm(Alarmarten.QUARTAL).copy().vorlaufTage)
    }

    @Test fun setzenLegtMitVorlaufAn() {
        val l = Terminerinnerung.setzen(emptyList(), "NVO", Alarmarten.QUARTAL, 3) { alarm(Alarmarten.QUARTAL, symbol = "NVO") }
        assertEquals(1, l.size)
        assertEquals(3, Terminerinnerung.vorlauf(l, "NVO", Alarmarten.QUARTAL))
        assertEquals(Alarmarten.QUARTAL, l[0].art)
        assertNull(Terminerinnerung.vorlauf(l, "NVO", Alarmarten.EXDIV))
        assertNull(Terminerinnerung.vorlauf(l, "AAPL", Alarmarten.QUARTAL))
    }

    @Test fun setzenAendertDenVorlaufUndLeertDenMerker() {
        val alt = listOf(alarm(Alarmarten.EXDIV, vorlauf = 1, merk = termin.toString()), alarm(Alarmarten.QUARTAL, symbol = "AAPL"))
        val neu = Terminerinnerung.setzen(alt, "NVO", Alarmarten.EXDIV, 7) { error("kein neuer Alarm") }
        assertEquals(2, neu.size)
        assertEquals(7, Terminerinnerung.vorlauf(neu, "NVO", Alarmarten.EXDIV))
        assertEquals("", neu.first { it.symbol == "NVO" }.merk)
        // other alarms stay untouched
        assertEquals(alt[1], neu[1])
    }

    @Test fun nurTerminartenUndNurWaehlbareStufen() {
        assertEquals(emptyList<PriceAlert>(), Terminerinnerung.setzen(emptyList(), "NVO", Alarmarten.NEWS, 1) { alarm(Alarmarten.NEWS) })
        val l = Terminerinnerung.setzen(emptyList(), "NVO", Alarmarten.QUARTAL, 99) { alarm(Alarmarten.QUARTAL) }
        assertEquals(7, l[0].vorlaufTage)
    }

    @Test fun vorlaufUeberlebtDieSpeicherung() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val a = alarm(Alarmarten.QUARTAL, vorlauf = 7)
        assertEquals(7, json.decodeFromString(PriceAlert.serializer(), json.encodeToString(PriceAlert.serializer(), a)).vorlaufTage)
        // old states without the field: default one day
        val alt = """{"id":"x","symbol":"NVO","name":"Novo","target":0.0,"above":true,"art":"QUARTAL"}"""
        assertEquals(1, json.decodeFromString(PriceAlert.serializer(), alt).vorlaufTage)
    }

    // ------------------------------------------------------------ Removal

    @Test fun entfernenLoeschtNurDieEineErinnerung() {
        val l = listOf(alarm(Alarmarten.QUARTAL), alarm(Alarmarten.EXDIV), alarm(Alarmarten.QUARTAL, symbol = "AAPL"), alarm(Alarmarten.NEWS))
        val r = Terminerinnerung.entfernen(l, "NVO", Alarmarten.QUARTAL)
        assertEquals(3, r.size)
        assertNull(Terminerinnerung.vorlauf(r, "NVO", Alarmarten.QUARTAL))
        assertEquals(1, Terminerinnerung.vorlauf(r, "NVO", Alarmarten.EXDIV))
        assertEquals(1, Terminerinnerung.vorlauf(r, "AAPL", Alarmarten.QUARTAL))
        assertTrue(r.any { it.art == Alarmarten.NEWS })
    }

    // ------------------------------------------------------------ Time of the notification

    @Test fun erinnerungszeitIstNeunUhrAmTagDesVorlaufs() {
        assertEquals(um(LocalDate.of(2027, 2, 3), 9), Alarmarten.erinnerungsZeit(termin, 0, zone))
        assertEquals(um(LocalDate.of(2027, 2, 2), 9), Alarmarten.erinnerungsZeit(termin, 1, zone))
        assertEquals(um(LocalDate.of(2027, 1, 31), 9), Alarmarten.erinnerungsZeit(termin, 3, zone))
        assertEquals(um(LocalDate.of(2027, 1, 27), 9), Alarmarten.erinnerungsZeit(termin, 7, zone))
    }

    @Test fun faelligErstAbDerErinnerungszeit() {
        val davor = um(LocalDate.of(2027, 2, 2), 8, 59)
        val ab = um(LocalDate.of(2027, 2, 2), 9)
        assertFalse(Alarmarten.erinnerungFaellig(termin, 1, termin - 1, davor, zone))
        assertTrue(Alarmarten.erinnerungFaellig(termin, 1, termin - 1, ab, zone))
        // on the day of the event itself (also with lead time 1) and until the end of the day
        assertTrue(Alarmarten.erinnerungFaellig(termin, 1, termin, um(LocalDate.of(2027, 2, 3), 23, 59), zone))
        // never again after the event
        assertFalse(Alarmarten.erinnerungFaellig(termin, 1, termin + 1, um(LocalDate.of(2027, 2, 4), 10), zone))
    }

    @Test fun jederVorlaufMeldetZuSeinerZeit() {
        for (v in Terminerinnerung.STUFEN) {
            val zeit = Alarmarten.erinnerungsZeit(termin, v, zone)
            assertFalse("Vorlauf $v eine Minute davor", Alarmarten.erinnerungFaellig(termin, v, termin - v, zeit - 60_000L, zone))
            assertTrue("Vorlauf $v zur Zeit", Alarmarten.erinnerungFaellig(termin, v, termin - v, zeit, zone))
        }
    }

    @Test fun spaetGesetzteErinnerungMeldetSofort() {
        // One week chosen, event in two days: the time is long past, the notification comes at the next check
        assertTrue(Alarmarten.erinnerungFaellig(termin, 7, termin - 2, um(LocalDate.of(2027, 2, 1), 15), zone))
    }

    @Test fun ohneZeitpunktZaehltNurDerTag() {
        assertFalse(Alarmarten.erinnerungFaellig(termin, 3, termin - 4, -1L, zone))
        assertTrue(Alarmarten.erinnerungFaellig(termin, 3, termin - 3, -1L, zone))
        assertTrue(Alarmarten.erinnerungFaellig(termin, 0, termin, -1L, zone))
        assertFalse(Alarmarten.erinnerungFaellig(termin, 0, termin + 1, -1L, zone))
    }

    // ------------------------------------------------------------ Notification via the existing path

    @Test fun quartalszahlenMeldenZurErinnerungszeitUndNurEinmal() {
        val a = alarm(Alarmarten.QUARTAL, vorlauf = 3)
        val zeit = Alarmarten.erinnerungsZeit(termin, 3, ZoneId.systemDefault())
        val heute = termin - 3
        assertFalse(Alarmarten.pruefen(a, daten(quartal = termin, heute = heute, jetzt = zeit - 60_000L)).gemeldet)
        val e = Alarmarten.pruefen(a, daten(quartal = termin, heute = heute, jetzt = zeit))
        assertTrue(e.gemeldet)
        assertEquals("ALERT_EARNINGS", e.tag)
        assertEquals(termin.toDouble(), e.extra, 0.0)
        assertEquals(3, e.neu.vorlaufTage)
        // already notified: no second time, not two days later either
        assertFalse(Alarmarten.pruefen(e.neu, daten(quartal = termin, heute = heute + 2, jetzt = zeit + 2 * tag)).gemeldet)
    }

    @Test fun amTagSelbstMeldetAuchDieExDividende() {
        val a = alarm(Alarmarten.EXDIV, vorlauf = 0)
        val zeit = Alarmarten.erinnerungsZeit(termin, 0, ZoneId.systemDefault())
        assertFalse(Alarmarten.pruefen(a, daten(ex = termin, heute = termin - 1, jetzt = zeit - tag)).gemeldet)
        val e = Alarmarten.pruefen(a, daten(ex = termin, heute = termin, jetzt = zeit))
        assertTrue(e.gemeldet)
        assertEquals("ALERT_EXDIV", e.tag)
        assertFalse(Alarmarten.pruefen(e.neu, daten(ex = termin, heute = termin, jetzt = zeit + 3_600_000L)).gemeldet)
    }

    @Test fun geaenderterVorlaufMeldetNeuFuerDenselbenTermin() {
        val gemeldet = alarm(Alarmarten.QUARTAL, vorlauf = 1, merk = termin.toString())
        val z = Alarmarten.erinnerungsZeit(termin, 7, ZoneId.systemDefault())
        assertFalse(Alarmarten.pruefen(gemeldet, daten(quartal = termin, heute = termin - 6, jetzt = z + tag)).gemeldet)
        val neu = Terminerinnerung.setzen(listOf(gemeldet), "NVO", Alarmarten.QUARTAL, 7) { error("vorhanden") }[0]
        assertTrue(Alarmarten.pruefen(neu, daten(quartal = termin, heute = termin - 6, jetzt = z + tag)).gemeldet)
    }
}
