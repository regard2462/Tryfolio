package app.tryfolio.engine

import app.tryfolio.engine.SignalHaeufung.Gruppe
import app.tryfolio.engine.SignalHaeufung.Signal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Signal-Haeufung (0.88 Welle 2): Fenster, Unabhaengigkeit der Quellen, Richtung, Schwellen, Meldetag des Hausfalls.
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
        // juengste zuerst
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
        // Zehn Insiderverkaeufe und ein Warnzeichen sind zwei Quellen, keine Haeufung
        val l = List(10) { s(Gruppe.INSIDER, -1, it.toLong()) } + s(Gruppe.WARNZEICHEN, -1)
        assertNull(SignalHaeufung.rechnen(l, heute))
        val t = SignalHaeufung.teile(l, heute).first { it.gruppe == Gruppe.INSIDER }
        assertEquals(10, t.anzahl)
    }

    @Test fun fensterBeginntAm30TagVorHeute() {
        val l = listOf(s(Gruppe.INSIDER, -1, 29), s(Gruppe.WARNZEICHEN, -1, 30), s(Gruppe.ANALYSTEN, -1, 0), s(Gruppe.LEERVERKAUF, -1, 0))
        val t = SignalHaeufung.teile(l, heute)
        // Tag 29 vor heute ist noch drin, Tag 30 nicht
        assertTrue(t.any { it.gruppe == Gruppe.INSIDER })
        assertTrue(t.none { it.gruppe == Gruppe.WARNZEICHEN })
        // Ohne das Warnzeichen bleiben Insider, Analysten und Leerverkauf: drei Quellen
        assertEquals(3, SignalHaeufung.rechnen(l, heute)!!.quellen)
    }

    @Test fun zukunftZaehltNicht() {
        assertTrue(SignalHaeufung.teile(listOf(Signal(Gruppe.INSIDER, 1, heute + 1)), heute).isEmpty())
    }

    @Test fun eineQuelleMitGemischterRichtungNachMehrheit() {
        // Drei Kaeufe, ein Verkauf: Richtung dafuer, gezaehlt werden die drei Kaeufe
        val l = listOf(s(Gruppe.INSIDER, 1, 1), s(Gruppe.INSIDER, 1, 2), s(Gruppe.INSIDER, 1, 3), s(Gruppe.INSIDER, -1, 4))
        val t = SignalHaeufung.teile(l, heute).single()
        assertEquals(1, t.richtung)
        assertEquals(3, t.anzahl)
        assertEquals(heute - 1, t.juengster)
        // Gleich viele: die Quelle sagt nichts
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
        // Wenige Wetten: nichts, auch wenn sie fallen oder steigen
        assertNull(SignalHaeufung.leerSignal(0, true, heute))
        assertNull(SignalHaeufung.leerSignal(0, false, heute))
        // Einige Wetten und fallend: dafuer; einige und gleich: nichts
        assertEquals(1, SignalHaeufung.leerSignal(1, true, heute)!!.richtung)
        assertNull(SignalHaeufung.leerSignal(1, false, heute))
        // Viele Wetten: dagegen, ausser sie fallen
        assertEquals(-1, SignalHaeufung.leerSignal(2, false, heute)!!.richtung)
        assertEquals(-1, SignalHaeufung.leerSignal(3, false, heute)!!.richtung)
        assertEquals(1, SignalHaeufung.leerSignal(3, true, heute)!!.richtung)
    }

    @Test fun hausfallZaehltErstNachDerMeldefristDesQuartals() {
        val einstufung = LocalDate.of(2026, 10, 5).toEpochDay() * 86_400_000L
        // Quartal bis 30.09.: 13F bis 14.11. Der Fall ist vorher nicht oeffentlich, auch wenn die Einstufung im Oktober fiel
        assertEquals(LocalDate.of(2026, 11, 14).toEpochDay(), SignalHaeufung.gegenlaufTag(einstufung, "2026-09-30"))
        // Liegt die Einstufung nach der Frist, gilt ihr Tag
        val spaet = LocalDate.of(2026, 11, 20).toEpochDay() * 86_400_000L
        assertEquals(LocalDate.of(2026, 11, 20).toEpochDay(), SignalHaeufung.gegenlaufTag(spaet, "2026-09-30"))
        // Ohne lesbaren Stichtag zaehlt die Einstufung
        assertEquals(LocalDate.of(2026, 10, 5).toEpochDay(), SignalHaeufung.gegenlaufTag(einstufung, ""))
    }

    @Test fun hausfallAusserhalbDesFenstersZaehltNicht() {
        // Frist am 14.11.: am 20.12. liegt der Fall 36 Tage zurueck
        val spaeter = LocalDate.of(2026, 12, 20).toEpochDay()
        val t = SignalHaeufung.gegenlaufTag(LocalDate.of(2026, 10, 5).toEpochDay() * 86_400_000L, "2026-09-30")
        assertTrue(SignalHaeufung.teile(listOf(Signal(Gruppe.HAUS_GEGENLAUF, -1, t)), spaeter).isEmpty())
        assertNotNull(SignalHaeufung.teile(listOf(Signal(Gruppe.HAUS_GEGENLAUF, -1, t)), LocalDate.of(2026, 12, 8).toEpochDay()).singleOrNull())
    }
}
