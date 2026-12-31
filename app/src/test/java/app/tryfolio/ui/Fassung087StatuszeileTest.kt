package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.engine.MarketHours
import app.tryfolio.i18n.I18n
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

// 0.87: the status line below the price is a single line: "Xetra Frankfurt öffnet morgen 9:00", without "geschlossen" and without "Uhr".
class Fassung087StatuszeileTest {

    private val zone = TimeZone.getDefault()
    private val lang = I18n.lang

    @Before fun beforeState() { TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin")) }

    @After fun afterState() { TimeZone.setDefault(zone); I18n.lang = lang }

    private fun utc(j: Int, m: Int, t: Int, h: Int, min: Int = 0): Instant =
        LocalDate.of(j, m, t).atTime(h, min).toInstant(ZoneOffset.UTC)

    private fun isHomeListing(jetzt: Instant): String =
        hoursLabel(MarketHours.status(null, false, jetzt.toEpochMilli()), "SAP.DE", jetzt)

    private fun generalStub(jetzt: Instant): String =
        hoursLabel(MarketHours.status(null, false, jetzt.toEpochMilli()), "", jetzt)

    // Wednesday 2.12.2026 21:00 Berlin: Xetra opens on Thursday
    private val mittwochAbend = utc(2026, 12, 2, 20)
    private val mittwochFrueh = utc(2026, 12, 2, 6)
    private val freitagAbend = utc(2026, 12, 4, 20)

    @Test fun homeGerman() {
        I18n.lang = Lang.DE
        assertEquals("Xetra Frankfurt öffnet morgen 9:00", isHomeListing(mittwochAbend))
        assertEquals("Xetra Frankfurt öffnet heute 9:00", isHomeListing(mittwochFrueh))
        assertEquals("Xetra Frankfurt öffnet Montag 9:00", isHomeListing(freitagAbend))
    }

    @Test fun homeEnglish() {
        I18n.lang = Lang.EN
        assertEquals("Xetra Frankfurt opens tomorrow at 9:00", isHomeListing(mittwochAbend))
        assertEquals("Xetra Frankfurt opens today at 9:00", isHomeListing(mittwochFrueh))
        assertEquals("Xetra Frankfurt opens Monday at 9:00", isHomeListing(freitagAbend))
    }

    @Test fun generalGerman() {
        I18n.lang = Lang.DE
        assertEquals("Börse öffnet morgen 7:30", generalStub(utc(2026, 12, 2, 22, 30)))
        assertEquals("Börse öffnet heute 7:30", generalStub(utc(2026, 12, 2, 5)))
        assertEquals("Börse öffnet Montag 7:30", generalStub(utc(2026, 12, 4, 22, 30)))
    }

    @Test fun generalEnglish() {
        I18n.lang = Lang.EN
        assertEquals("Market opens tomorrow at 7:30", generalStub(utc(2026, 12, 2, 22, 30)))
        assertEquals("Market opens today at 7:30", generalStub(utc(2026, 12, 2, 5)))
        assertEquals("Market opens Monday at 7:30", generalStub(utc(2026, 12, 4, 22, 30)))
    }

    @Test fun noClosedNoClockWord() {
        for (l in listOf(Lang.DE, Lang.EN)) {
            I18n.lang = l
            for (t in listOf(mittwochAbend, mittwochFrueh, freitagAbend)) {
                for (s in listOf(isHomeListing(t), generalStub(t))) {
                    assertFalse(s, s.contains("Uhr") || s.contains("geschlossen") || s.contains("closed") || s.contains("  "))
                }
            }
        }
    }
}
