package app.tryfolio.engine

import app.tryfolio.i18n.Runde7eTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// r/wallstreetbets 0.84: several days together, minimum sample, value from the average tone, invented values.
class Fassung084WsbStichprobeTest {

    private val sb = Stimmungsbarometer

    private fun w(ticker: String, punkte: Double, kommentare: Int) =
        Stimmungsbarometer.WsbWert(ticker, punkte > 0, punkte, kommentare)

    @Test fun tageWerdenJeTickerZusammengezaehlt() {
        val z = sb.wsbZusammen(listOf(
            listOf(w("SPY", 0.3, 10), w("QQQ", -0.1, 5)),
            listOf(w("spy", 0.0, 30)),
        ))
        assertEquals(listOf("SPY", "QQQ"), z.map { it.ticker })
        val spy = z.first()
        assertEquals(40, spy.kommentare)
        // weighted: (0.3 * 10 + 0 * 30) / 40
        assertEquals(0.075, spy.punkte, 1e-9)
        assertTrue(spy.steigend)
        assertTrue(sb.wsbZusammen(emptyList()).isEmpty())
    }

    @Test fun zuWenigKommentareGebenKeinenWert() {
        // 99 comments with very positive tone: just below the limit
        val r = sb.wsbStimmung(listOf(w("SPY", 0.5, 99)), emptyMap(), 3, 1L)!!
        assertTrue(r.lage!!.unklar)
        assertEquals(99, r.lage!!.stichprobe)
        assertEquals(3, r.lage!!.tage)
        // the value stays neutral so that nothing guessed is in circulation
        assertEquals(50.0, r.barometer.wert, 1e-9)
    }

    @Test fun abMindestzahlGiltDerMittlereTon() {
        val r = sb.wsbStimmung(listOf(w("SPY", 0.125, 100)), emptyMap(), 3, 1L)!!
        assertFalse(r.lage!!.unklar)
        // half scale width: 50 + 50 * 0.125 / 0.25
        assertEquals(75.0, r.barometer.wert, 1e-9)
        // ends of the scale, even with a large deflection
        assertEquals(100.0, sb.wsbStimmung(listOf(w("A", 0.9, 200)), emptyMap(), 3, 1L)!!.barometer.wert, 1e-9)
        assertEquals(0.0, sb.wsbStimmung(listOf(w("A", -0.9, 200)), emptyMap(), 3, 1L)!!.barometer.wert, 1e-9)
        assertEquals(50.0, sb.wsbStimmung(listOf(w("A", 0.2, 50), w("B", -0.2, 50)), emptyMap(), 3, 1L)!!.barometer.wert, 1e-9)
    }

    @Test fun grosseWerteWiegenMehrAlsKleine() {
        // 150 comments slightly positive, 5 comments strongly negative: the tone stays positive
        val r = sb.wsbStimmung(listOf(w("SPY", 0.1, 150), w("X", -0.8, 5)), emptyMap(), 3, 1L)!!
        assertTrue(r.barometer.wert > 50.0)
        assertEquals("SPY", r.werte.first().ticker)
    }

    @Test fun ohneKommentareKeineLage() {
        assertNull(sb.wsbStimmung(emptyList(), emptyMap(), 3, 1L))
        assertNull(sb.wsbStimmung(listOf(w("A", 0.3, 0)), emptyMap(), 3, 1L))
    }

    @Test fun anlassMitStarkerKursbewegung() {
        val r = sb.wsbStimmung(listOf(w("A", 0.0, 100), w("B", 0.0, 50)), mapOf("B" to -12.0, "A" to 3.0), 3, 1L)!!
        assertEquals("B", r.lage!!.anlass!!.ticker)
        assertNull(sb.wsbStimmung(listOf(w("A", 0.0, 100)), mapOf("A" to 3.0), 3, 1L)!!.lage!!.anlass)
    }

    @Test fun zuWenigDatenBleibtAusDerGesamtstimmung() {
        fun aufruf(lage: Stimmungsbarometer.WsbLage?) = Gesamtstimmung.eingaben(
            cnn = null, aktien = null, vix = null, sicher = null, aaii = null, krypto = null,
            wsb = Stimmungsbarometer.RedditBarometer(Stimmungsbarometer.Barometer(60.0, Stimmungsbarometer.Stufe.GIER, stand = 1L), emptyList(), lage),
            sorgen = null, zeichen = emptyList(), cot = emptyList(), zusatz = emptyMap(),
        )
        assertFalse("wsb" in aufruf(sb.wsbStimmung(listOf(w("SPY", 0.2, 40)), emptyMap(), 3, 1L)!!.lage))
        val genug = sb.wsbStimmung(listOf(w("SPY", 0.2, 140)), emptyMap(), 3, 1L)!!
        val e = aufruf(genug.lage)
        assertNotNull(e["wsb"])
    }

    @Test fun tonlisten() {
        assertTrue(sb.wsbTonPositiv(w("A", 0.1, 1)))
        assertFalse(sb.wsbTonPositiv(w("A", 0.09, 500)))
        assertTrue(sb.wsbTonNegativ(w("A", -0.1, 1)))
        assertFalse(sb.wsbTonNegativ(w("A", 0.0, 1)))
    }

    @Test fun adresseEinesTages() {
        val tag = java.time.LocalDate.of(2026, 11, 27).toEpochDay()
        assertEquals("https://tradestie.com/api/v1/apps/reddit?date=2026-11-27", sb.wsbAdresse(tag))
        assertEquals("https://tradestie.com/api/v1/apps/reddit?date=2026-11-26", sb.wsbAdresse(tag - 1))
        assertEquals(3, sb.WSB_TAGE)
    }

    @Test fun wsbLesenKenntFehlendenScore() {
        val l = sb.wsbLesen("""[{"no_of_comments": 4, "sentiment": "Neutral", "sentiment_score": null, "ticker": "spy"},
            {"no_of_comments": 1, "sentiment": "Bullish", "sentiment_score": 0.5, "ticker": "ARKK"}]""")
        assertEquals(2, l.size)
        assertEquals("SPY", l[0].ticker)
        assertEquals(0.0, l[0].punkte, 1e-9)
    }

    @Test fun kachelzeileBleibtKurz() {
        // half tile at 360 dp: about 140 dp of space, bodySmall (12 sp) needs about 6.5 dp per character
        for (de in listOf(true, false)) {
            val z = Runde7eTexte.text(de, "wsb.zuwenig")
            assertTrue(z, z.length <= 16)
            assertFalse(z.contains("\n"))
        }
        assertEquals(
            "Grundlage: 161 Kommentare zu 12 Werten aus 3 Tagen.",
            Runde7eTexte.text(true, "wsb.basis", "161", "12", "3"),
        )
    }
}
