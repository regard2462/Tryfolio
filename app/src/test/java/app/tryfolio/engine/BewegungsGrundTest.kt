package app.tryfolio.engine

import app.tryfolio.engine.BewegungsGrund.Art
import app.tryfolio.engine.BewegungsGrund.Kandidat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Why is the stock moving (engine/BewegungsGrund.kt): time window, ranking and direction, computed by hand.
class BewegungsGrundTest {

    // 29 trading days (days 0 to 28) alternating 100 and 101 (+1 %, then -0.99 %), on day 29 a jump to 111
    private val tage = LongArray(30) { it.toLong() }
    private fun pricesOf(letzter: Double) = DoubleArray(30) { if (it == 29) letzter else if (it % 2 == 0) 100.0 else 101.0 }

    private fun k(art: Art, tag: Long, titel: String, richtung: Int = 0, zeitBekannt: Boolean = false, punkte: Int = 0) =
        Kandidat(art, tag, titel, "", "", null, richtung, zeitBekannt, punkte)

    @Test
    fun jumpOnlyOnLastTradingDay() {
        val s = BewegungsGrund.lastJump(tage, pricesOf(111.0))
        assertNotNull(s)
        // 111/100 - 1 = 11 % against 1 % volatility: far above 2.5 times
        assertEquals(29, s!!.index)
        assertEquals(0.11, s.aenderung, 1e-9)
        assertTrue(s.vielfaches > 2.5)
        // A calm last candle (100): no jump
        assertNull(BewegungsGrund.lastJump(tage, pricesOf(100.0)))
        // Too few days: no jump
        assertNull(BewegungsGrund.lastJump(LongArray(10) { it.toLong() }, DoubleArray(10) { 100.0 }))
    }

    @Test
    fun windowAndDirection() {
        val s = BewegungsGrund.lastJump(tage, pricesOf(111.0))!!
        val kand = listOf(
            k(Art.ZAHLEN, 29, "Zahlen heute"),
            k(Art.ZAHLEN, 28, "Zahlen gestern"),
            k(Art.ZAHLEN, 27, "Zahlen vorgestern"),
            k(Art.ZAHLEN, 30, "Zahlen morgen"),
            k(Art.MELDUNG, 28, "Schlagzeile Vortag", zeitBekannt = true, punkte = 3),
            k(Art.MELDUNG, 29, "Schlagzeile heute", zeitBekannt = true, punkte = 3),
            k(Art.ANALYST, 29, "Abstufung", richtung = -1),
            k(Art.ANALYST, 28, "Hochstufung", richtung = 1),
        )
        val titel = BewegungsGrund.moveReasons(s, tage, kand).map { it.kandidat.titel }
        // Figures from the same day before figures from the previous day, then the upgrade (direction fits), then today's headline.
        // The day before yesterday and tomorrow are missing, the downgrade contradicts the direction, the previous day's headline has a time.
        // MAX_GRUENDE = 4 cuts nothing off, exactly four remain.
        assertEquals(listOf("Zahlen heute", "Zahlen gestern", "Hochstufung", "Schlagzeile heute"), titel)
    }

    @Test
    fun rankingByKindThenDayThenScore() {
        val s = BewegungsGrund.lastJump(tage, pricesOf(111.0))!!
        val kand = listOf(
            k(Art.MELDUNG, 29, "klein", zeitBekannt = true, punkte = 2),
            k(Art.MELDUNG, 29, "mittel", zeitBekannt = true, punkte = 4),
            k(Art.MELDUNG_WICHTIG, 29, "wichtig", zeitBekannt = true, punkte = 6),
            k(Art.GROSSHALTER, 28, "13D"),
            k(Art.UEBERNAHME, 29, "Uebernahme"),
            k(Art.WARNZEICHEN, 29, "Warnzeichen"),
        )
        val titel = BewegungsGrund.moveReasons(s, tage, kand).map { it.kandidat.titel }
        assertEquals(listOf("Uebernahme", "Warnzeichen", "13D", "wichtig"), titel)
        // Within one kind the score counts
        val nur = BewegungsGrund.moveReasons(s, tage, kand.filter { it.art == Art.MELDUNG }).map { it.kandidat.titel }
        assertEquals(listOf("mittel", "klein"), nur)
    }

    @Test
    fun sameKindWithSameTitleOnlyOnce() {
        val s = BewegungsGrund.lastJump(tage, pricesOf(111.0))!!
        val kand = listOf(k(Art.ZAHLEN, 28, "Quartalszahlen"), k(Art.ZAHLEN, 29, "Quartalszahlen"))
        val g = BewegungsGrund.moveReasons(s, tage, kand)
        assertEquals(1, g.size)
        // the one from the same day stays
        assertEquals(0, g[0].abstand)
    }

    @Test
    fun fallingJumpSkipsUpgrade() {
        // Last price 89 (-11 %): upgrade does not fit, downgrade does
        val s = BewegungsGrund.lastJump(tage, pricesOf(89.0))!!
        val kand = listOf(k(Art.ANALYST, 29, "Hochstufung", richtung = 1), k(Art.ANALYST, 28, "Abstufung", richtung = -1))
        assertEquals(listOf("Abstufung"), BewegungsGrund.moveReasons(s, tage, kand).map { it.kandidat.titel })
    }

    @Test
    fun weekendLandsOnMonday() {
        // Days 0 to 29 with a gap of three days before the jump day: day 28 and then day 31 (Monday after Friday 28)
        val t = LongArray(30) { if (it == 29) 31L else it.toLong() }
        val s = BewegungsGrund.lastJump(t, pricesOf(111.0))!!
        // An event on Saturday (day 29) or Sunday (day 30) belongs to trading day 31, i.e. to the jump day
        val g = BewegungsGrund.moveReasons(s, t, listOf(k(Art.ZAHLEN, 29, "Samstag"), k(Art.ZAHLEN, 30, "Sonntag"), k(Art.ANALYST, 28, "Freitag", richtung = 1)))
        // With equal rank the more recent filing day comes first
        assertEquals(listOf("Sonntag", "Samstag", "Freitag"), g.map { it.kandidat.titel })
        assertEquals(listOf(0, 0, -1), g.map { it.abstand })
    }

    @Test
    fun explainReturnsDeviationAndEmptyReasons() {
        val e = BewegungsGrund.explainMessages(tage, pricesOf(111.0), emptyList())!!
        assertTrue(e.gruende.isEmpty())
        assertEquals(29L, e.tag)
        // Spread = absolute change divided by the multiple, roughly 1 %
        assertEquals(0.01, e.streuung, 0.002)
        assertNull(BewegungsGrund.explainMessages(tage, pricesOf(100.0), emptyList()))
    }

    @Test
    fun headlineNeedsScore() {
        assertNull(BewegungsGrund.candidateFromHeadline("Zehn Aktien zum Kaufen", 29, 0, 5))
        assertEquals(Art.MELDUNG, BewegungsGrund.candidateFromHeadline("Firma meldet Rueckruf", 29, 3, 5)!!.art)
        assertEquals(Art.MELDUNG_WICHTIG, BewegungsGrund.candidateFromHeadline("Firma uebernimmt Konkurrenten", 29, 5, 5)!!.art)
        assertTrue(BewegungsGrund.candidateFromHeadline("x", 29, 5, 5)!!.zeitBekannt)
    }

    @Test
    fun fromEventsTakesOnlyTriggers() {
        val liste = listOf(
            ChartEreignisse.Ereignis(10, ChartEreignisse.Art.ZAHLEN, "Zahlen"),
            ChartEreignisse.Ereignis(10, ChartEreignisse.Art.DIVIDENDE, "Dividende"),
            ChartEreignisse.Ereignis(10, ChartEreignisse.Art.SPLIT, "Split"),
            ChartEreignisse.Ereignis(10, ChartEreignisse.Art.INSIDER_KAUF, "Insider"),
            ChartEreignisse.Ereignis(10, ChartEreignisse.Art.ANALYST_RUNTER, "Abstufung"),
            ChartEreignisse.Ereignis(10, ChartEreignisse.Art.ANALYST_HOCH, "Hochstufung", bekannt = 12),
        )
        val k = BewegungsGrund.candidatesFromEvents(liste)
        assertEquals(listOf(Art.ZAHLEN, Art.ANALYST, Art.ANALYST), k.map { it.art })
        assertEquals(listOf(0, -1, 1), k.map { it.richtung })
        // The filing day 12 applies, not day 10 of the event
        assertEquals(12L, k[2].tag)
    }
}
