// Version 0.68: time of the daily review adjustable. Next run, due date and provisional state
// depending on the time (evening or morning), plus the grouping of the notification types.
package app.tryfolio.engine

import app.tryfolio.data.MITTEILUNG_ALLE
import app.tryfolio.data.MITTEILUNG_AUS
import app.tryfolio.data.MITTEILUNG_WICHTIGE
import app.tryfolio.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class Fassung068RueckblickTest {
    private val zone = ZoneId.of("Europe/Berlin")

    private fun ms(j: Int, m: Int, t: Int, h: Int, min: Int): Long =
        LocalDateTime.of(j, m, t, h, min).atZone(zone).toInstant().toEpochMilli()

    private fun dayOf(j: Int, m: Int, t: Int): Long = LocalDate.of(j, m, t).toEpochDay()

    private val leer = Tagesrueckblick.Archiv(emptyList())

    @Test fun eveningNextRun() {
        val ab = Tagesrueckblick.AB_MINUTE
        assertEquals(ms(2026, 11, 4, 22, 10), Tagesrueckblick.nextReviewRun(ms(2026, 11, 4, 12, 0), ab, zone))
        assertEquals(ms(2026, 11, 5, 22, 10), Tagesrueckblick.nextReviewRun(ms(2026, 11, 4, 22, 10), ab, zone))
        assertEquals(ms(2026, 11, 9, 22, 10), Tagesrueckblick.nextReviewRun(ms(2026, 11, 6, 23, 0), ab, zone))
    }

    @Test fun morningNextRun() {
        val ab = 7 * 60
        assertEquals(ms(2026, 11, 7, 7, 0), Tagesrueckblick.nextReviewRun(ms(2026, 11, 6, 8, 0), ab, zone))
        assertEquals(ms(2026, 11, 10, 7, 0), Tagesrueckblick.nextReviewRun(ms(2026, 11, 7, 8, 0), ab, zone))
    }

    @Test fun daylightSavingKeepsLocalTime() {
        assertEquals(ms(2026, 3, 30, 22, 10), Tagesrueckblick.nextReviewRun(ms(2026, 3, 27, 23, 0), Tagesrueckblick.AB_MINUTE, zone))
    }

    @Test fun dueInEveningAt18() {
        val ab = 18 * 60
        assertEquals(dayOf(2026, 11, 4), Tagesrueckblick.dueOnes(ms(2026, 11, 4, 18, 30), leer, zone, ab))
        assertNull(Tagesrueckblick.dueOnes(ms(2026, 11, 4, 17, 0), leer, zone, ab))
        assertEquals(dayOf(2026, 11, 4), Tagesrueckblick.dueOnes(ms(2026, 11, 5, 7, 0), leer, zone, ab))
    }

    @Test fun dueInMorningAt7() {
        val ab = 7 * 60
        assertEquals(dayOf(2026, 11, 4), Tagesrueckblick.dueOnes(ms(2026, 11, 5, 7, 30), leer, zone, ab))
        assertNull(Tagesrueckblick.dueOnes(ms(2026, 11, 5, 6, 30), leer, zone, ab))
        assertNull(Tagesrueckblick.dueOnes(ms(2026, 11, 9, 7, 30), leer, zone, ab))
    }

    @Test fun dueWithArchive() {
        val t = dayOf(2026, 11, 4)
        val jetzt = ms(2026, 11, 4, 22, 30)
        val fertig = Tagesrueckblick.Archiv(listOf(Tagesrueckblick.Rueckblick(t, 0L, vorlaeufig = false)))
        val vorl = Tagesrueckblick.Archiv(listOf(Tagesrueckblick.Rueckblick(t, 0L, vorlaeufig = true)))
        assertNull(Tagesrueckblick.dueOnes(jetzt, fertig, zone))
        assertEquals(t, Tagesrueckblick.dueOnes(jetzt, vorl, zone))
    }

    @Test fun dueWithoutStartAsBefore() {
        assertEquals(dayOf(2026, 11, 4), Tagesrueckblick.dueOnes(ms(2026, 11, 4, 22, 30), leer, zone))
        assertNull(Tagesrueckblick.dueOnes(ms(2026, 11, 4, 21, 0), leer, zone))
    }

    @Test fun preliminaryDependingOnTime() {
        assertTrue(Tagesrueckblick.isProvisional(ms(2026, 11, 4, 20, 0), Tagesrueckblick.AB_MINUTE, zone))
        assertFalse(Tagesrueckblick.isProvisional(ms(2026, 11, 4, 22, 30), Tagesrueckblick.AB_MINUTE, zone))
        assertTrue(Tagesrueckblick.isProvisional(ms(2026, 11, 4, 23, 0), 7 * 60, zone))
    }

    @Test fun timeWithZero() {
        assertEquals("07:00", Tagesrueckblick.formatMinuteOfDay(7 * 60))
        assertEquals("22:10", Tagesrueckblick.formatMinuteOfDay(22 * 60 + 10))
    }

    @Test fun newsOnOffOnRestoresLevel() {
        val s = Settings().copy(newsMitteilung = MITTEILUNG_ALLE)
        val aus = Mitteilungsarten.setTo(s, Mitteilungsarten.Art.NEWS, false)
        assertEquals(MITTEILUNG_AUS, aus.newsMitteilung)
        assertFalse(Mitteilungsarten.an(aus, Mitteilungsarten.Art.NEWS))
        assertEquals(MITTEILUNG_ALLE, Mitteilungsarten.setTo(aus, Mitteilungsarten.Art.NEWS, true).newsMitteilung)
    }

    @Test fun newsOnOffFactoryDefaultGivesImportant() {
        val s = Settings().copy(newsMitteilung = MITTEILUNG_AUS, newsMitteilungZuletzt = "")
        assertEquals(MITTEILUNG_WICHTIGE, Mitteilungsarten.setTo(s, Mitteilungsarten.Art.NEWS, true).newsMitteilung)
    }

    @Test fun reviewNotificationAlsoEnablesReview() {
        val s = Settings().copy(tagesrueckblick = false, rueckblickMitteilung = false)
        val an = Mitteilungsarten.setTo(s, Mitteilungsarten.Art.RUECKBLICK, true)
        assertTrue(an.tagesrueckblick)
        assertTrue(an.rueckblickMitteilung)
        val aus = Mitteilungsarten.setTo(an, Mitteilungsarten.Art.RUECKBLICK, false)
        assertTrue(aus.tagesrueckblick)
        assertFalse(aus.rueckblickMitteilung)
    }

    @Test fun blockedChannels() {
        assertEquals(setOf("trades", "cash"), Mitteilungsarten.blockedChannels(Settings().copy(mitteilungDepot = false)))
        assertEquals(emptySet<String>(), Mitteilungsarten.blockedChannels(Settings()))
        assertEquals(setOf("copytrading"), Mitteilungsarten.blockedChannels(Settings().copy(mitteilungCopy = false)))
    }

    @Test fun activeCountsUpdatesOnlyWhenUpdatable() {
        val s = Settings().copy(
            mitteilungDepot = false, mitteilungAlarme = false, mitteilungCopy = false, mitteilungWelt = false,
            tagesrueckblick = false, newsMitteilung = MITTEILUNG_AUS, updateHinweis = true,
        )
        assertEquals(0, Mitteilungsarten.activeOnes(s, false))
        assertEquals(1, Mitteilungsarten.activeOnes(s, true))
    }
}
