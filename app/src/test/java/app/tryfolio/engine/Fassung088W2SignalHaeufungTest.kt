package app.tryfolio.engine

import app.tryfolio.engine.SignalHaeufung.Gruppe
import app.tryfolio.engine.SignalHaeufung.Signal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Signal clustering (0.88 wave 2): window, independence of the sources, direction, thresholds, reporting day of the house case.
class Fassung088W2SignalHaeufungTest {
    private val heute = LocalDate.of(2026, 12, 8).toEpochDay()

    private fun s(g: Gruppe, r: Int, vor: Long = 0, n: Int = 1) = Signal(g, r, heute - vor, n)

    @Test fun dreiQuellenDagegenSindEineHaeufung() {
        val h = SignalHaeufung.rechnen(
            listOf(s(Gruppe.INSIDER, -1, 3), s(Gruppe.WARNZEICHEN, -1, 10), s(Gruppe.ANALYSTEN, -1, 0)), heute,
        )!!
        assertEquals(-1, h.richtung)
        assertEquals(3, h.quellen)
        assertEquals(SignalHaeufung.Stufe.HAEUFUNG, h.stufe)
        // newest first
        assertEquals(listOf(Gruppe.ANALYSTEN, Gruppe.INSIDER, Gruppe.WARNZEICHEN), h.teile.map { it.gruppe })
    }

    @Test fun zweiQuellenSindKeineHaeufung() {
        assertNull(SignalHaeufung.rechnen(listOf(s(Gruppe.INSIDER, 1), s(Gruppe.GROSSHALTER, 1)), heute))
    }

    @Test fun vierQuellenSindStark() {
        val h = SignalHaeufung.rechnen(
            listOf(s(Gruppe.INSIDER, 1), s(Gruppe.GROSSHALTER, 1, 5), s(Gruppe.ANALYSTEN, 1), s(Gruppe.LEERVERKAUF, 1)), heute,
        )!!
        assertEquals(1, h.richtung)
        assertEquals(SignalHaeufung.Stufe.STARK, h.stufe)
    }

    @Test fun mehrereMeldungenEinerQuelleZaehlenEinmal() {
        // Ten insider sales and one warning sign are two sources, no clustering
        val l = List(10) { s(Gruppe.INSIDER, -1, it.toLong()) } + s(Gruppe.WARNZEICHEN, -1)
        assertNull(SignalHaeufung.rechnen(l, heute))
        val t = SignalHaeufung.teile(l, heute).first { it.gruppe == Gruppe.INSIDER }
        assertEquals(10, t.anzahl)
    }

    @Test fun fensterBeginntAm30TagVorHeute() {
        val l = listOf(s(Gruppe.INSIDER, -1, 29), s(Gruppe.WARNZEICHEN, -1, 30), s(Gruppe.ANALYSTEN, -1, 0), s(Gruppe.LEERVERKAUF, -1, 0))
        val t = SignalHaeufung.teile(l, heute)
        // Day 29 before today is still in, day 30 is not
        assertTrue(t.any { it.gruppe == Gruppe.INSIDER })
        assertTrue(t.none { it.gruppe == Gruppe.WARNZEICHEN })
        // Without the warning sign insiders, analysts and short sale remain: three sources
        assertEquals(3, SignalHaeufung.rechnen(l, heute)!!.quellen)
    }

    @Test fun zukunftZaehltNicht() {
        assertTrue(SignalHaeufung.teile(listOf(Signal(Gruppe.INSIDER, 1, heute + 1)), heute).isEmpty())
    }

    @Test fun eineQuelleMitGemischterRichtungNachMehrheit() {
        // Three buys, one sale: direction in favor, the three buys are counted
        val l = listOf(s(Gruppe.INSIDER, 1, 1), s(Gruppe.INSIDER, 1, 2), s(Gruppe.INSIDER, 1, 3), s(Gruppe.INSIDER, -1, 4))
        val t = SignalHaeufung.teile(l, heute).single()
        assertEquals(1, t.richtung)
        assertEquals(3, t.anzahl)
        assertEquals(heute - 1, t.juengster)
        // Equal numbers: the source says nothing
        assertTrue(SignalHaeufung.teile(listOf(s(Gruppe.INSIDER, 1), s(Gruppe.INSIDER, -1)), heute).isEmpty())
    }

    @Test fun gegenseiteMitGleichVielenQuellenGibtKeineMarke() {
        val l = listOf(
            s(Gruppe.INSIDER, 1), s(Gruppe.GROSSHALTER, 1), s(Gruppe.ANALYSTEN, 1),
            s(Gruppe.WARNZEICHEN, -1), s(Gruppe.LEERVERKAUF, -1), s(Gruppe.HAUS_GEGENLAUF, -1),
        )
        assertNull(SignalHaeufung.rechnen(l, heute))
    }

    @Test fun gegenseiteBleibtImErgebnisSichtbar() {
        val l = listOf(
            s(Gruppe.INSIDER, 1), s(Gruppe.GROSSHALTER, 1), s(Gruppe.ANALYSTEN, 1), s(Gruppe.HAUS_GEGENLAUF, 1), s(Gruppe.LEERVERKAUF, -1),
        )
        val h = SignalHaeufung.rechnen(l, heute)!!
        assertEquals(4, h.quellen)
        assertEquals(listOf(Gruppe.LEERVERKAUF), h.gegen.map { it.gruppe })
    }

    @Test fun aktuellIstDerStandBeiAnalystenUndLeerverkauf() {
        val l = listOf(SignalHaeufung.stufenSignal(3, 1, heute)!!, SignalHaeufung.leerSignal(2, false, heute)!!)
        val t = SignalHaeufung.teile(l, heute)
        assertTrue(t.all { it.aktuell })
        assertEquals(2, t.first { it.gruppe == Gruppe.ANALYSTEN }.anzahl)
    }

    @Test fun stufungenGleichVielGebenNichts() {
        assertNull(SignalHaeufung.stufenSignal(2, 2, heute))
        assertEquals(-1, SignalHaeufung.stufenSignal(0, 3, heute)!!.richtung)
    }

    @Test fun leerverkaufRichtung() {
        // Few bets: nothing, even if they fall or rise
        assertNull(SignalHaeufung.leerSignal(0, true, heute))
        assertNull(SignalHaeufung.leerSignal(0, false, heute))
        // Some bets and falling: in favor; some and flat: nothing
        assertEquals(1, SignalHaeufung.leerSignal(1, true, heute)!!.richtung)
        assertNull(SignalHaeufung.leerSignal(1, false, heute))
        // Many bets: against, unless they are falling
        assertEquals(-1, SignalHaeufung.leerSignal(2, false, heute)!!.richtung)
        assertEquals(-1, SignalHaeufung.leerSignal(3, false, heute)!!.richtung)
        assertEquals(1, SignalHaeufung.leerSignal(3, true, heute)!!.richtung)
    }

    @Test fun hausfallZaehltErstNachDerMeldefristDesQuartals() {
        val einstufung = LocalDate.of(2026, 10, 5).toEpochDay() * 86_400_000L
        // Quarter to 30.09.: 13F by 14.11. The case is not public before that, even if the classification was made in October
        assertEquals(LocalDate.of(2026, 11, 14).toEpochDay(), SignalHaeufung.gegenlaufTag(einstufung, "2026-09-30"))
        // If the classification is after the deadline, its day applies
        val spaet = LocalDate.of(2026, 11, 20).toEpochDay() * 86_400_000L
        assertEquals(LocalDate.of(2026, 11, 20).toEpochDay(), SignalHaeufung.gegenlaufTag(spaet, "2026-09-30"))
        // Without a readable reference date the classification counts
        assertEquals(LocalDate.of(2026, 10, 5).toEpochDay(), SignalHaeufung.gegenlaufTag(einstufung, ""))
    }

    @Test fun hausfallAusserhalbDesFenstersZaehltNicht() {
        // Deadline on 14.11.: on 20.12. the case is 36 days old
        val spaeter = LocalDate.of(2026, 12, 20).toEpochDay()
        val t = SignalHaeufung.gegenlaufTag(LocalDate.of(2026, 10, 5).toEpochDay() * 86_400_000L, "2026-09-30")
        assertTrue(SignalHaeufung.teile(listOf(Signal(Gruppe.HAUS_GEGENLAUF, -1, t)), spaeter).isEmpty())
        assertNotNull(SignalHaeufung.teile(listOf(Signal(Gruppe.HAUS_GEGENLAUF, -1, t)), LocalDate.of(2026, 12, 8).toEpochDay()).singleOrNull())
    }
}
