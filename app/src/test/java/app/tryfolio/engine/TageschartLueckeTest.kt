package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Series
import app.tryfolio.data.Range
import app.tryfolio.market.Zweitnotiz
import app.tryfolio.ui.dayAxis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

// Tageschart: keine Gerade ueber Handelsluecken (Badger Meter, 28.11.2026) und keine Zacken durch Kurse einzelner Plaetze.
class TageschartLueckeTest {

    private val min = 60_000L
    private val h = 3_600_000L
    private fun c(t: Long, v: Double) = Candle(t, v, v, v, v)

    @Test
    fun abschnitteTrennenNurGrosseLuecken() {
        val zeiten = listOf(0L, 2 * min, 10 * min, 26 * min, 26 * min + 2 * min)
        // Pausen bis 24 Minuten (Heimatboerse, Regionalplaetze im Takt von 16 Minuten) bleiben eine Linie
        assertEquals(listOf(0..4), Ticks.abschnitte(zeiten))
        assertEquals(emptyList<IntRange>(), Ticks.abschnitte(emptyList()))
        assertEquals(listOf(0..0), Ticks.abschnitte(listOf(5L)))
        // Genau an der Grenze noch zusammen, darueber getrennt
        assertEquals(listOf(0..1), Ticks.abschnitte(listOf(0L, Ticks.LUECKE_MS)))
        assertEquals(listOf(0..0, 1..1), Ticks.abschnitte(listOf(0L, Ticks.LUECKE_MS + 1)))
    }

    @Test
    fun nachzuegler_nach_schluss_steht_allein() {
        // Heimatplatz: dichte Kurse bis 18:00, danach ein einzelner deutscher Umsatz um 20:46 (Badger Meter)
        val dicht = (0..90).map { c(it * 2 * min, 150.0 + (it % 5) * 0.3) }
        val spaet = c(dicht.last().t + 2 * h + 46 * min, 153.8)
        val teile = Ticks.abschnitte((dicht + spaet).map { it.t })
        assertEquals(2, teile.size)
        assertEquals(0..90, teile[0])
        assertEquals(91..91, teile[1])
    }

    @Test
    fun stundenabstandOhneBrueckeAuchBeiMehrerenNachzueglern() {
        val z = (0..29).map { it * 2 * min } + listOf(3 * h, 4 * h, 5 * h)
        // Nach dichtem Handel ist jeder Nachzuegler im Stundenabstand ein eigener Abschnitt
        assertEquals(listOf(0..29, 30..30, 31..31, 32..32), Ticks.abschnitte(z))
    }

    @Test
    fun einzelnerPlatzSpruengtErzeugtKeineZacke() {
        // Vereinte deutsche Reihe: Stuttgart 154,9 und ein einzelner Frankfurter Kurs 156,2 zwischen den Nachbarn
        val reihe = listOf(154.9, 154.9, 156.2, 154.9, 154.8, 154.9).mapIndexed { i, v -> c(i * 2 * min, v) }
        val sauber = Ticks.despike(reihe, Zweitnotiz.PLATZ_SPITZE, Zweitnotiz.PLATZ_SPITZE_ABSTAND)
        assertEquals(listOf(154.9, 154.9, 154.9, 154.8, 154.9), sauber.map { it.close })
    }

    @Test
    fun echteBewegungBleibtErhalten() {
        // Stufe, die bleibt, und eine Bewegung ueber mehrere Kurse werden nicht geglaettet
        val stufe = (0 until 8).map { c(it * 2 * min, if (it < 4) 154.0 else 155.2) }
        assertTrue(Ticks.despike(stufe, Zweitnotiz.PLATZ_SPITZE, Zweitnotiz.PLATZ_SPITZE_ABSTAND) === stufe)
        val lauf = listOf(154.0, 154.4, 154.9, 155.3, 155.8, 156.1).mapIndexed { i, v -> c(i * 2 * min, v) }
        assertTrue(Ticks.despike(lauf, Zweitnotiz.PLATZ_SPITZE, Zweitnotiz.PLATZ_SPITZE_ABSTAND) === lauf)
        // Die Heimatreihe behaelt ihre Schwelle: eine Schwankung von 0,8 % im liquiden Handel bleibt
        val unruhig = listOf(150.0, 151.2, 150.0, 151.2, 150.0).mapIndexed { i, v -> c(i * 2 * min, v) }
        assertTrue(Ticks.despike(unruhig) === unruhig)
    }

    @Test
    fun nachboerseLueckeInDerHeimatreiheWirdMitDeutschenKursenGefuellt() {
        // Badger Meter: Heimatplatz mit Vor- und Nachboerse, Schluss 18:02, naechster Umsatz 20:58 (UTC); Stuttgart quotiert dazwischen
        val zone = ZoneId.of("Europe/Berlin")
        val t0 = 1_795_789_800_000L
        val dicht = (0..90).map { c(t0 + it * 2 * min, 154.0 + (it % 4) * 0.25) }
        val nachzuegler = c(dicht.last().t + 2 * h + 56 * min, 153.6)
        val heimat = Series(dicht + nachzuegler, t0 - 5 * h, t0 + 10 * h)
        val stuttgart = (0..9).map { c(dicht.last().t + 16 * min * (it + 1), 154.9) } // alle 16 Minuten, bis kurz vor dem Nachzuegler
        val gemischt = Zweitnotiz.mische(heimat, Series(stuttgart, t0 - 7 * h, t0 + 10 * h), zone).candles
        // Die Kurse der Luecke stehen in der Reihe, nichts bleibt ueber eine Handelsluecke verbunden
        val teile = Ticks.abschnitte(gemischt.map { it.t })
        assertEquals(1, teile.size)
        assertTrue(gemischt.zipWithNext().all { (a, b) -> b.t - a.t <= Ticks.LUECKE_MS })
        assertEquals(nachzuegler.close, gemischt.last().close, 1e-9)
        assertEquals(dicht.size + stuttgart.size + 1, gemischt.size)
    }

    @Test
    fun heimatplatzHandeltDichtDannZaehltErAllein() {
        // Keine Luecke ueber 45 Minuten: deutsche Kurse zwischen den Heimatkursen kommen nicht hinein
        val zone = ZoneId.of("Europe/Berlin")
        val t0 = 1_795_789_800_000L
        val heimat = Series((0..60).map { c(t0 + it * 2 * min, 154.0) }, t0, t0 + 6 * h)
        val zweit = Series(listOf(c(t0 + 31 * min, 156.0), c(t0 + 61 * min, 156.0)), t0, t0 + 6 * h)
        assertEquals(heimat.candles, Zweitnotiz.mische(heimat, zweit, zone).candles)
    }

    @Test
    fun gemischterTagMitNachboerseHatLueckeAmEnde() {
        val zone = ZoneId.of("Europe/Berlin")
        val t0 = 1_795_789_800_000L // 14:30 UTC
        val heimat = Series((0..60).map { c(t0 + it * 2 * min, 154.0 + (it % 4) * 0.25) }, t0, t0 + 6 * h)
        val zweit = Series(
            listOf(c(t0 - 6 * h, 153.0), c(t0 - 5 * h, 153.2), c(t0 + 3 * h + 20 * min, 154.9), c(t0 + 6 * h - 14 * min, 153.8)),
            t0 - 7 * h, t0 + 6 * h,
        )
        val gemischt = Zweitnotiz.mische(heimat, zweit, zone).candles
        val teile = Ticks.abschnitte(gemischt.map { it.t })
        // Vorboerse (zwei Kurse im Stundenabstand), Heimatverlauf, dann zwei einzelne Nachboersen-Umsaetze
        assertEquals(gemischt.size, teile.sumOf { it.last - it.first + 1 })
        assertTrue(teile.size >= 3)
        assertEquals(153.8, gemischt.last().close, 1e-9)
        assertEquals(1, teile.last().last - teile.last().first + 1)
        // Der Heimatverlauf selbst bleibt ein zusammenhaengender Abschnitt
        assertTrue(teile.any { it.last - it.first + 1 >= 61 })
    }

    @Test
    fun achseEinesBeendetenTagsEndetBeimLetztenKurs() {
        val start = 1_795_760_000_000L
        val ende = start + 18 * h
        val kerzen = (0..20).map { c(start + 7 * h + it * 10 * min, 154.0) } + c(start + 13 * h + 58 * min, 153.6)
        // [0.88] Die Luecke vor dem Nachzuegler um 13:58 nimmt keine Breite ein (Handelspausen.luecken): die Achse endet bei ihm
        val letzter = kerzen.last().t
        // Fenster vorbei: die Linie fuellt die Breite bis zum letzten Kurs
        val achse = dayAxis(Range.D1, start, ende, kerzen, ende + h)!!
        assertEquals(kerzen.first().t to letzter, achse.first to achse.second)
        assertTrue(achse.pauseZwischen(kerzen[20].t, letzter))
        // Fenster laeuft noch: Fensterende, unabhaengig von der Uhrzeit innerhalb des Fensters
        assertEquals(kerzen.first().t to ende, dayAxis(Range.D1, start, ende, kerzen, start + 14 * h)?.let { it.first to it.second })
        // Ohne Uhrzeit wie bisher
        assertEquals(kerzen.first().t to ende, dayAxis(Range.D1, start, ende, kerzen)?.let { it.first to it.second })
    }

    @Test
    fun duenneReiheMitViertelstundenAbstandBleibtUngeglaettet() {
        // Kurse im Abstand von 16 Minuten: der Sprung dazwischen kann eine echte Bewegung sein, nichts wird entfernt
        val duenn = listOf(154.9, 154.9, 156.2, 154.9, 154.9).mapIndexed { i, v -> c(i * 16 * min, v) }
        assertTrue(Ticks.despike(duenn, Zweitnotiz.PLATZ_SPITZE, Zweitnotiz.PLATZ_SPITZE_ABSTAND) === duenn)
    }

    @Test
    fun achseOhneZweitnotizEndetVorNachzueglernNachSchluss() {
        // Normaler Tag, Heimatplatz allein: dichter Handel bis Fensterende, danach zwei einzelne Nachboersenkurse
        val start = 1_795_760_000_000L
        val ende = start + 12 * h
        val dicht = (0..100).map { c(start + 2 * h + it * 5 * min, 150.0 + (it % 3) * 0.2) }
        val kerzen = dicht + c(ende + 75 * min, 149.0) + c(ende + 3 * h + 40 * min, 149.5)
        // [0.88] Die Luecken vor den Nachzueglern nehmen keine Breite ein: die Achse endet beim letzten Kurs, ohne leeres Fuenftel
        val achse = dayAxis(Range.D1, start, ende + 4 * h, kerzen, ende + 5 * h)!!
        assertEquals(kerzen.first().t to kerzen.last().t, achse.first to achse.second)
        assertTrue(achse.laenge < kerzen.last().t - kerzen.first().t - 4 * h)
    }

    @Test
    fun duenneReiheStundenabstandBleibtEineLinie() {
        // Wenig gehandelter Wert: ein Kurs je Stunde den ganzen Tag, keine Punktwolke
        val z = (0..9).map { it * h }
        assertEquals(listOf(0..9), Ticks.abschnitte(z))
        // Nach dichtem Handel trennt ein Loch weiterhin
        val dicht = (0..60).map { it * 2 * min } + (6 * h)
        assertEquals(2, Ticks.abschnitte(dicht).size)
    }

    @Test
    fun doppelterNachzueglerZaehltNichtAlsAbschnitt() {
        // Yahoo liefert den letzten Kurs zweimal mit gleicher Zeit (20:58 UTC): die Achse endet trotzdem am dichten Abschnitt
        val start = 1_795_760_000_000L
        val ende = start + 12 * h
        val dicht = (0..100).map { c(start + 2 * h + it * 5 * min, 150.0 + (it % 3) * 0.2) }
        val spaet = c(ende + 3 * h, 149.0)
        val kerzen = dicht + spaet + spaet
        // [0.88] Die Luecke davor nimmt keine Breite ein, der doppelte Kurs verlaengert die Achse nicht
        assertEquals(kerzen.first().t to spaet.t, dayAxis(Range.D1, start, ende + 4 * h, kerzen, ende + 5 * h)?.let { it.first to it.second })
    }
}
