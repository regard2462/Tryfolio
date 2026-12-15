package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import app.tryfolio.market.Zweitnotiz
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

// Erster Kurs des Tagescharts (Ticks.ohneStartAusreisser) und Aktienzahl bei mehreren Gattungen (Aktienzahl, ProfilPlausibel). Erfundene Werte.
class Fassung086TickAktienzahlTest {

    private fun reihe(vararg kurse: Double) = kurse.mapIndexed { i, v -> Candle(i * 120_000L, v, v, v, v) }

    // ---------------------------------------------------------------- erster Kurs

    @Test fun ersterKursWeitDanebenFaelltWeg() {
        val r = reihe(97.0, 100.0, 100.1, 99.9, 100.2, 100.0)
        val sauber = Ticks.ohneStartAusreisser(r)
        assertEquals(listOf(100.0, 100.1, 99.9, 100.2, 100.0), sauber.map { it.close })
        // Die uebrigen Kurse behalten ihre Uhrzeit
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L).map { it * 120_000L }, sauber.map { it.t })
        // Auch nach oben
        assertEquals(listOf(100.0, 100.1, 99.9, 100.2, 100.0), Ticks.ohneStartAusreisser(reihe(104.0, 100.0, 100.1, 99.9, 100.2, 100.0)).map { it.close })
    }

    @Test fun eroeffnungssprungUeberMehrereKurseBleibt() {
        // Nachrichten: der Kurs laeuft ueber mehrere Kurse auf das neue Niveau
        val anlauf = reihe(100.0, 101.5, 103.0, 104.0, 104.1, 104.0)
        assertSame(anlauf, Ticks.ohneStartAusreisser(anlauf))
        // Der erste Kurs liegt schon auf dem neuen Niveau, der Verlauf bleibt dort
        val luecke = reihe(106.0, 106.3, 106.1, 106.4, 106.2)
        assertSame(luecke, Ticks.ohneStartAusreisser(luecke))
        // Zwei Kurse bleiben auf dem neuen Niveau und der naechste ebenfalls: kein Einzelkurs am Rand mit Rueckkehr
        val stufe = reihe(100.0, 102.0, 105.0, 105.2, 105.1)
        assertSame(stufe, Ticks.ohneStartAusreisser(stufe))
    }

    @Test fun kleineAbweichungUndKurzeReihenBleiben() {
        val rauschen = reihe(100.0, 100.8, 100.7, 100.9, 100.8)
        assertSame(rauschen, Ticks.ohneStartAusreisser(rauschen))
        val kurz = reihe(90.0, 100.0, 100.0)
        assertSame(kurz, Ticks.ohneStartAusreisser(kurz))
        assertSame(emptyList<Candle>(), Ticks.ohneStartAusreisser(emptyList()))
    }

    @Test fun duenneReiheMitGrossemAbstandBleibt() {
        // Kurse im Stundenabstand: ein Sprung dazwischen kann eine echte Bewegung sein
        val duenn = listOf(Candle(0L, 97.0, 97.0, 97.0, 97.0), Candle(3_600_000L, 100.0, 100.0, 100.0, 100.0),
            Candle(7_200_000L, 100.1, 100.1, 100.1, 100.1), Candle(10_800_000L, 100.0, 100.0, 100.0, 100.0))
        assertSame(duenn, Ticks.ohneStartAusreisser(duenn))
    }

    @Test fun nurEinKursFaelltWeg() {
        // Zwei Kurse weit daneben: nur der erste ist ohne Vorgaenger pruefbar, der zweite bestaetigt den Verlauf nicht
        val r = reihe(97.0, 97.2, 100.0, 100.1, 100.0)
        assertSame(r, Ticks.ohneStartAusreisser(r))
    }

    // ---------------------------------------------------------------- Kurse mehrerer Plaetze

    private fun minute(m: Int, kurs: Double) = Candle(m * 60_000L, kurs, kurs, kurs, kurs)

    @Test fun vorboerseKursEinesPlatzesNebenDenAnderenFaelltWeg() {
        // Haupt und drei Plaetze vor der Eroeffnung: B meldet noch den Kurs von gestern (1,8 % ueber den anderen), D einen Fehlkurs
        val a = listOf(minute(0, 100.0), minute(4, 99.8), minute(12, 100.1))
        val b = listOf(minute(0, 101.6), minute(6, 100.0))
        val c = listOf(minute(1, 99.9), minute(5, 99.7))
        val d = listOf(minute(4, 98.5), minute(9, 100.0))
        val sauber = Zweitnotiz.ohnePlatzAusreisser(listOf(a, b, c, d))
        assertEquals(listOf(minute(6, 100.0)), sauber[1])
        assertEquals(listOf(minute(9, 100.0)), sauber[3])
        // Die uebrigen Plaetze bleiben unveraendert (selbe Liste)
        assertSame(a, sauber[0])
        assertSame(c, sauber[2])
        // Nicht gemittelt: der dichteste Platz fuehrt, kein Kurs von gestern am Anfang
        val vereint = Zweitnotiz.vereine(a, listOf(b, c, d))
        assertEquals(listOf(100.0, 99.8, 100.1), vereint.map { it.close })
    }

    @Test fun echterSprungInAllenPlaetzenBleibt() {
        // Nachrichten: alle Plaetze handeln ab Minute 10 sechs Prozent tiefer
        fun platz(versatz: Int) = (0..20 step 2).map { m -> minute(m + versatz, if (m < 10) 100.0 else 94.0) }
        val plaetze = listOf(platz(0), platz(1), platz(0), platz(1))
        val sauber = Zweitnotiz.ohnePlatzAusreisser(plaetze)
        for (l in sauber) {
            assertEquals(100.0, l.first().close, 0.0)
            assertEquals(94.0, l.last().close, 0.0)
            // Das neue Niveau bleibt vollstaendig
            assertEquals(6, l.count { it.close == 94.0 })
        }
    }

    @Test fun wenigeVergleichskurseLassenAllesStehen() {
        val a = listOf(minute(0, 100.0), minute(4, 100.2))
        val b = listOf(minute(1, 104.0))
        // Nur zwei Kurse der anderen Plaetze im Fenster: kein Urteil
        assertSame(b, Zweitnotiz.ohnePlatzAusreisser(listOf(a, b))[1])
        // Ein einzelner Platz hat nichts zum Vergleichen
        assertSame(a, Zweitnotiz.ohnePlatzAusreisser(listOf(a))[0])
    }

    @Test fun einzelkursUeberHalbesProzentFaelltImGanzenVerlaufWeg() {
        val r = reihe(100.0, 100.1, 100.7, 100.1, 100.0, 99.9)
        assertEquals(listOf(100.0, 100.1, 100.1, 100.0, 99.9), Ticks.despike(r, 0.005, 20 * 60_000L).map { it.close })
        // Eine Bewegung ueber mehrere Kurse bleibt
        val weg = reihe(100.0, 100.1, 100.8, 101.0, 101.1, 101.0)
        assertSame(weg, Ticks.despike(weg, 0.005, 20 * 60_000L))
    }

    private fun reiheMin(start: Int, schritt: Int, anzahl: Int, kurs: Double) =
        (0 until anzahl).map { minute(start + it * schritt, kurs + (it % 3) * 0.02) }

    @Test fun vorkurseBeginnenNurBeiEinProzentAbstandZumStart() {
        val zone = java.time.ZoneId.of("Europe/Copenhagen")
        val tag = java.time.LocalDate.of(2026, 12, 1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() / 60_000L
        fun heimat() = app.tryfolio.data.Series(reiheMin((tag + 480).toInt(), 2, 60, 100.0), (tag + 420) * 60_000L, (tag + 960) * 60_000L)
        fun vor(faktor: Double) = app.tryfolio.data.Series(reiheMin((tag + 420).toInt(), 5, 10, 100.0 * faktor), (tag + 420) * 60_000L, (tag + 960) * 60_000L)
        // 2,4 % daneben: die Vorkurse fallen weg, der Tag beginnt mit der Heimatboerse
        val h = heimat()
        val weit = Zweitnotiz.mische(h, vor(0.976), zone)
        assertEquals(h.candles.first().t, weit.candles.first().t)
        // 0,5 % daneben: die Vorkurse bleiben
        val nah = Zweitnotiz.mische(h, vor(0.995), zone)
        assertEquals((tag + 420) * 60_000L, nah.candles.first().t)
        assertTrue(nah.candles.size > h.candles.size)
    }

    // ---------------------------------------------------------------- Aktienzahl

    @Test fun gesamtzahlAusDerQuelleGehtVor() {
        // B-Aktien 3,33 Mrd., alle Gattungen 4,41 Mrd., Boersenwert durch Kurs ergibt dieselbe Zahl
        val z = Aktienzahl.waehle(3.33e9, 4.41e9, 1_235e9, 280.0)
        assertEquals(4.41e9, z.aktien, 0.0)
        assertFalse(z.nurGattung)
    }

    @Test fun ohneImpliziteZahlGiltBoersenwertDurchKurs() {
        val z = Aktienzahl.waehle(3.33e9, null, 1_235e9, 280.0)
        assertEquals(1_235e9 / 280.0, z.aktien, 1.0)
        assertFalse(z.nurGattung)
    }

    @Test fun einGattungsFirmaBleibtUnveraendert() {
        // Boersenwert durch Kurs liegt innerhalb von 5 % der gemeldeten Zahl
        val z = Aktienzahl.waehle(712e6, 713e6, 22.8e9, 32.0)
        assertEquals(712e6, z.aktien, 0.0)
        assertFalse(z.nurGattung)
        // Gemeldete Zahl ueber der gerechneten (Hinterlegungsschein, eigene Aktien): bleibt
        assertEquals(5.0e9, Aktienzahl.waehle(5.0e9, null, 100e9, 100.0).aktien, 0.0)
    }

    @Test fun widerspruechlicheWegeGebenKeineGesamtzahlAberEinenHinweis() {
        // implizit 4,4 Mrd., Boersenwert durch Kurs 5,0 Mrd.: keine verlaessliche Gesamtzahl, beide klar ueber den gezaehlten 3,3 Mrd.
        val z = Aktienzahl.waehle(3.3e9, 4.4e9, 500e9, 100.0)
        assertEquals(3.3e9, z.aktien, 0.0)
        assertTrue(z.nurGattung)
        // Widerspruch ohne klaren Abstand zur gemeldeten Zahl: kein Hinweis
        assertFalse(Aktienzahl.waehle(4.3e9, 4.4e9, 500e9, 100.0).nurGattung)
    }

    @Test fun mehrAlsDasDreifacheIstEineVerwechslung() {
        val z = Aktienzahl.waehle(1e9, 10e9, 1_000e9, 100.0)
        assertEquals(1e9, z.aktien, 0.0)
        assertFalse(z.nurGattung)
    }

    @Test fun ohneGemeldeteZahlGiltDieGesamtzahl() {
        assertEquals(4.41e9, Aktienzahl.waehle(0.0, 4.41e9, null, null).aktien, 0.0)
        assertEquals(0.0, Aktienzahl.waehle(0.0, null, null, null).aktien, 0.0)
    }

    @Test fun hinterlegungsscheinBehaeltDieGemeldeteZahl() {
        // Bezugsverhaeltnis 1 : 0,5 sieht wie eine zweite Gattung aus (Gesamtzahl doppelt so gross)
        val z = Aktienzahl.waehle(1e9, 2e9, 200e9, 100.0, hinterlegung = true)
        assertEquals(1e9, z.aktien, 0.0)
        assertFalse(z.nurGattung)
        assertTrue(Aktienzahl.hinterlegung("Muster Holding A/S Sponsored ADR", "", "USD"))
        assertTrue(Aktienzahl.hinterlegung("Muster Holding A/S", "Denmark", "USD"))
        assertFalse(Aktienzahl.hinterlegung("Muster Holding A/S", "Denmark", "DKK"))
        assertFalse(Aktienzahl.hinterlegung("Beispiel Corp", "United States", "USD"))
        assertFalse(Aktienzahl.hinterlegung("Paradise Inc", "", "USD"))
    }

    @Test fun profilEinesScheinsBleibtUnveraendert() {
        val p = profil(1e9).copy(country = "Denmark", longName = "Muster Holding A/S")
        assertSame(p, ProfilPlausibel.bereinigt(p, kurs = 280.0, boersenwert = 560e9, handelsWaehrung = "USD"))
    }

    // ---------------------------------------------------------------- Profil

    private fun profil(aktien: Double, nurGattung: Boolean = false) = MarketApi.Profile(
        financialCurrency = "DKK", marketCap = 1_235e9, currentPrice = 280.0,
        mehr = MarketApi.MehrKennzahlen(aktien = aktien, aktienNurGattung = nurGattung),
    )

    @Test fun gemerktesProfilBekommtDieGesamtzahl() {
        val p = ProfilPlausibel.bereinigt(profil(3.33e9), kurs = 280.0, boersenwert = 1_235e9, handelsWaehrung = "DKK")
        assertEquals(1_235e9 / 280.0, p.mehr.aktien, 1.0)
        assertFalse(p.mehr.aktienNurGattung)
    }

    @Test fun profilOhneKursBleibtUnveraendert() {
        val p = profil(3.33e9)
        assertSame(p, ProfilPlausibel.bereinigt(p, handelsWaehrung = "DKK"))
    }

    @Test fun erkannterHinweisBleibtErhalten() {
        val p = profil(3.3e9, nurGattung = true)
        val q = ProfilPlausibel.bereinigt(p, kurs = 280.0, boersenwert = 1_235e9, handelsWaehrung = "DKK")
        assertEquals(3.3e9, q.mehr.aktien, 0.0)
        assertTrue(q.mehr.aktienNurGattung)
    }
}
